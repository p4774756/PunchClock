package com.example.service;

import com.example.ClientUpdatePolicy;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 下載桌面端更新檔（留在主程式，跟好友外掛無關）。直連 GitHub Releases；
 * 有開雲端連線時，失敗可改走雲端或區網中繼 Proxy 代抓。沒開雲端連線時只直連 GitHub。
 */
public final class ClientUpdateDownloader {

    /** 下載當下的網路設定。 */
    public interface Source {
        HttpClient client();

        /** 目前連的雲端（或區網中繼）網址；沒連時空字串。 */
        String url();

        String workerId();

        /** 雲端連線是否在跑（只看「啟用連線」與心跳是否已啟動）；沒在跑就只允許直連 GitHub。 */
        boolean active();
    }

    private final Source source;

    public ClientUpdateDownloader(Source source) {
        this.source = source;
    }

    private HttpResponse<java.io.InputStream> getUpdateWithRedirects(URI start, TransferCancel cancel)
            throws IOException, InterruptedException {
        URI uri = start;
        for (int hop = 0; hop < 6; hop++) {
            if (cancel != null) {
                cancel.throwIfCancelled();
            }
            java.util.concurrent.CompletableFuture<HttpResponse<java.io.InputStream>> request = source.client()
                    .sendAsync(buildDownloadRequest(uri), HttpResponse.BodyHandlers.ofInputStream());
            if (cancel != null) {
                cancel.cancelOnCancel(request);
            }
            HttpResponse<java.io.InputStream> response;
            try {
                response = request.get();
            } catch (java.util.concurrent.CancellationException ex) {
                throw new TransferIo.CancelledException();
            } catch (java.util.concurrent.ExecutionException ex) {
                Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                throw cause instanceof IOException ? (IOException) cause : new IOException(cause);
            }
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse("");
                if (location.isEmpty()) {
                    response.body().close();
                    throw new IOException("下載轉址缺少 Location");
                }
                URI next = uri.resolve(location);
                if (!isAllowedUpdateSource(next.toString())) {
                    response.body().close();
                    throw new IOException("更新轉址不被允許");
                }
                response.body().close();
                uri = next;
                continue;
            }
            return response;
        }
        throw new IOException("下載轉址過多");
    }

    private HttpRequest buildDownloadRequest(URI uri) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(CloudHttp.FILE_TRANSFER_TIMEOUT)
                .GET();
        // JDK 17+（Mac 常見）不接受非 ASCII header；Worker ID 只放 URL-safe 編碼。
        String encodedClient = urlEncode(source.workerId());
        if (isAsciiHeaderValue(encodedClient)) {
            builder.header("X-PunchClock-Client", encodedClient);
        }
        return builder.build();
    }

    private static boolean isAsciiHeaderValue(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c > 0x7e) {
                return false;
            }
        }
        return true;
    }

    private static final ThreadLocal<Boolean> SIMULATE_DIRECT_FAILURE_FOR_TESTS = new ThreadLocal<>();

    public static void setSimulateDirectDownloadFailureForTests(boolean enabled) {
        if (enabled) {
            SIMULATE_DIRECT_FAILURE_FOR_TESTS.set(true);
        } else {
            SIMULATE_DIRECT_FAILURE_FOR_TESTS.remove();
        }
    }

    public static boolean isAllowedUpdateSource(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        if (ClientUpdatePolicy.isAllowedClientUpdateUrl(path)) {
            return true;
        }
        try {
            return RelayProxyService.isAllowedClientUpdateDownload(URI.create(path.trim()));
        } catch (Exception ex) {
            return false;
        }
    }

    public static boolean isClientUpdateRelayUri(URI uri) {
        if (uri == null || uri.getPath() == null) {
            return false;
        }
        String path = uri.getPath();
        return path.equals(RelayProxyService.CLIENT_UPDATE_PATH)
                || path.startsWith(RelayProxyService.CLIENT_UPDATE_PATH + "/");
    }

    public static URI toClientUpdateRelayUri(String endpointUrl, URI target) {
        String base = CloudEndpointSettings.preferredRelayBase(endpointUrl);
        if (base == null || target == null || isClientUpdateRelayUri(target)) {
            return null;
        }
        if (!isAllowedUpdateSource(target.toString())) {
            return null;
        }
        return URI.create(base + RelayProxyService.CLIENT_UPDATE_PATH
                + "?url=" + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8));
    }

    /**
     * 下載伺服器附帶的桌面端 jar 到 {@code ~/.punchclock/updates/}。
     * 使用與心跳相同的 HttpClient（含信任所有 SSL）。
     * 若目前連的是區網中繼 Proxy，或直連 GitHub 失敗，改走 {@code /relay/client-update} 代抓。
     */
    public Path downloadClientUpdate(String path) throws IOException, InterruptedException {
        return downloadClientUpdate(path, 0L, null, null);
    }

    /**
     * @param expectedSize 心跳 {@code update.size}；回應沒有 Content-Length 時用來算百分比，未知傳 0
     * @param progress     已下載／總長度；可為 null
     * @param cancel       使用者取消時以 {@link TransferIo.CancelledException} 結束；可為 null
     */
    public Path downloadClientUpdate(String path, long expectedSize, TransferIo.Progress progress,
                                     TransferCancel cancel) throws IOException, InterruptedException {
        boolean cloud = source.active() && !source.url().isBlank();
        // 沒連雲端也能直接從 GitHub Releases 下載（#1296）；其他來源仍需雲端。
        if (!cloud && !ClientUpdatePolicy.isAllowedClientUpdateUrl(path)) {
            throw new IOException("雲端未連線");
        }
        if (!isAllowedUpdateSource(path)) {
            throw new IOException("更新路徑無效");
        }
        Path dir = ClientUpdateInstaller.updateDir();
        Files.createDirectories(dir);
        Path part = dir.resolve("punchclock-client-next.jar.part");
        Path dest = dir.resolve("punchclock-client-next.jar");
        deleteQuietly(part);
        URI uri = URI.create(path.trim());
        if (cancel != null) {
            cancel.throwIfCancelled();
        }
        URI relayUri = cloud ? toClientUpdateRelayUri(source.url(), uri) : null;
        boolean simulateDirectFailure = Boolean.TRUE.equals(SIMULATE_DIRECT_FAILURE_FOR_TESTS.get());
        List<URI> attempts = new ArrayList<>();
        if (relayUri != null) {
            attempts.add(relayUri);
            if (!simulateDirectFailure) {
                attempts.add(uri);
            }
        } else if (!simulateDirectFailure) {
            attempts.add(uri);
        } else {
            throw new IOException("模擬直連失敗");
        }
        IOException lastFailure = null;
        for (URI target : attempts) {
            try {
                return saveClientUpdate(getUpdateWithRedirects(target, cancel), expectedSize, progress, cancel, part, dest);
            } catch (TransferIo.CancelledException ex) {
                deleteQuietly(part);
                throw ex;
            } catch (IOException ex) {
                deleteQuietly(part);
                lastFailure = ex;
            }
        }
        if (lastFailure != null && relayUri != null) {
            throw new IOException(lastFailure.getMessage() + "；中繼備援失敗", lastFailure);
        }
        if (lastFailure != null) {
            throw lastFailure;
        }
        throw new IOException("下載失敗");
    }

    private Path saveClientUpdate(HttpResponse<java.io.InputStream> response, long expectedSize,
            TransferIo.Progress progress, TransferCancel cancel, Path part, Path dest) throws IOException {
        try (java.io.InputStream in = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("下載失敗，狀態碼：" + response.statusCode());
            }
            long total = response.headers().firstValueAsLong("Content-Length").orElse(expectedSize);
            if (total <= 0) {
                total = expectedSize;
            }
            if (cancel != null) {
                // 正在等資料時 read 不會自己醒來，取消時直接關掉串流
                cancel.onCancel(() -> {
                    try {
                        in.close();
                    } catch (Exception ignored) {
                        // best-effort
                    }
                });
            }
            try (java.io.OutputStream out = Files.newOutputStream(part)) {
                TransferIo.copy(in, out, total, progress, cancel);
            } catch (IOException ex) {
                if (cancel != null && cancel.isCancelled() && !(ex instanceof TransferIo.CancelledException)) {
                    throw new TransferIo.CancelledException();
                }
                throw ex;
            }
        } catch (IOException ex) {
            deleteQuietly(part);
            throw ex;
        } catch (RuntimeException ex) {
            deleteQuietly(part);
            throw ex;
        }
        Files.move(part, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return dest;
    }

    private static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
            // best-effort
        }
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
