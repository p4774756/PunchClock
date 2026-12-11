package com.example.plugin.diablo1;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/** 連網（GitHub API、下載檔案）。測試換成讀本機檔的假實作。所有方法都會連網，不要在事件緒呼叫。 */
interface Net {

    /** 下載進度：{@code total} 未知時為 -1。 */
    interface Progress {
        void update(long done, long total);
    }

    Progress NO_PROGRESS = (done, total) -> { };

    String text(String url) throws IOException;

    /** 下載到 {@code target}（先寫暫存檔，完成才改名，不會留下半個檔案）。 */
    default void download(String url, Path target, Progress progress) throws IOException {
        download(url, target, progress, DownloadCancel.NONE);
    }

    /**
     * 可取消的下載（#1736）：{@code cancel} 被取消時中斷連線、刪掉暫存檔並丟 {@link DownloadCancel.Cancelled}。
     */
    void download(String url, Path target, Progress progress, DownloadCancel cancel) throws IOException;

    Net SYSTEM = new Net() {
        private final HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        private HttpRequest request(String url) {
            return HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("User-Agent", "SysHelper-diablo1")
                    .header("Accept", url.contains("api.github.com") ? "application/vnd.github+json" : "*/*")
                    .GET().build();
        }

        @Override
        public String text(String url) throws IOException {
            try {
                HttpResponse<String> r = client.send(request(url), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (r.statusCode() != 200) {
                    throw new IOException("HTTP " + r.statusCode());
                }
                return r.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("下載被中斷", e);
            }
        }

        @Override
        public void download(String url, Path target, Progress progress, DownloadCancel cancel) throws IOException {
            Path part = target.resolveSibling(target.getFileName() + ".part");
            Files.createDirectories(target.toAbsolutePath().getParent());
            try {
                cancel.check();
                CompletableFuture<HttpResponse<InputStream>> pending =
                        client.sendAsync(request(url), HttpResponse.BodyHandlers.ofInputStream());
                cancel.onCancel(() -> pending.cancel(true));
                HttpResponse<InputStream> r;
                try {
                    r = pending.get();
                } catch (CancellationException e) {
                    throw new DownloadCancel.Cancelled();
                } catch (ExecutionException e) {
                    cancel.check();
                    Throwable c = e.getCause() == null ? e : e.getCause();
                    throw c instanceof IOException ? (IOException) c : new IOException(c.getMessage(), c);
                }
                InputStream body = r.body();
                // 讀串流時卡在網路上也能立刻停：取消時直接關掉串流
                cancel.onCancel(() -> {
                    try {
                        body.close();
                    } catch (IOException ignored) {
                        // 已經關了
                    }
                });
                if (r.statusCode() != 200) {
                    body.close();
                    cancel.check();
                    throw new IOException("HTTP " + r.statusCode());
                }
                long total = r.headers().firstValueAsLong("Content-Length").orElse(-1L);
                try (InputStream in = body; OutputStream out = Files.newOutputStream(part)) {
                    copy(in, out, total, progress, cancel);
                } catch (IOException e) {
                    cancel.check(); // 串流被取消動作關掉時，回報「已取消」而不是讀取錯誤
                    throw e;
                }
                cancel.check();
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DownloadCancel.Cancelled();
            } finally {
                cancel.onCancel(null);
                Files.deleteIfExists(part);
            }
        }
    };

    /**
     * 把下載串流寫進檔案：每讀一塊前後都檢查取消（執行緒被中斷也算取消），長度不符時丟例外。
     * 給 {@link #SYSTEM} 與測試共用。
     */
    static long copy(InputStream in, OutputStream out, long total, Progress progress, DownloadCancel cancel)
            throws IOException {
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        long lastReport = 0;
        int n;
        while (true) {
            cancel.check();
            if (Thread.currentThread().isInterrupted()) {
                throw new DownloadCancel.Cancelled();
            }
            n = in.read(buf);
            if (n <= 0) {
                break;
            }
            cancel.check();
            out.write(buf, 0, n);
            done += n;
            if (done - lastReport >= 256 * 1024 || done == total) {
                lastReport = done;
                progress.update(done, total);
            }
        }
        if (total >= 0 && done != total) {
            throw new IOException("下載不完整（" + done + "/" + total + " bytes）");
        }
        return done;
    }
}
