package com.example.plugin.classicgames;

import java.io.Closeable;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 連網（GitHub API、下載檔案）。測試換成讀本機檔的假實作。所有方法都會連網，不要在事件緒呼叫。 */
interface Net {

    /** 下載進度：{@code total} 未知時為 -1。 */
    interface Progress {
        void update(long done, long total);
    }

    Progress NO_PROGRESS = (done, total) -> { };

    String text(String url) throws IOException;

    /** 可取消的 {@link #text(String)}（#1724）：取消時丟 {@link CancelToken.Cancelled}。 */
    default String text(String url, CancelToken cancel) throws IOException {
        cancel.throwIfCancelled();
        String t = text(url);
        cancel.throwIfCancelled();
        return t;
    }

    /** 下載到 {@code target}（先寫暫存檔，完成才改名，不會留下半個檔案）。 */
    default void download(String url, Path target, Progress progress) throws IOException {
        download(url, target, progress, CancelToken.NONE);
    }

    /**
     * 可取消的下載（#1724）：每讀一段前後都檢查 {@code cancel}，取消時立刻關掉連線、刪掉暫存檔並丟
     * {@link CancelToken.Cancelled}；不會留下半個檔案。
     */
    void download(String url, Path target, Progress progress, CancelToken cancel) throws IOException;

    Net SYSTEM = new Net() {
        private final HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        private HttpRequest request(String url) {
            return HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("User-Agent", "SysHelper-classicgames")
                    .header("Accept", url.contains("api.github.com") ? "application/vnd.github+json" : "*/*")
                    .GET().build();
        }

        /** 送出請求並等回應；等的時候每 0.1 秒看一次有沒有被取消（連線中、等標頭時也能馬上取消）。 */
        private <T> HttpResponse<T> send(String url, HttpResponse.BodyHandler<T> handler, CancelToken cancel)
                throws IOException {
            cancel.throwIfCancelled();
            CompletableFuture<HttpResponse<T>> f = client.sendAsync(request(url), handler);
            try {
                while (true) {
                    if (cancel.isCancelled()) {
                        f.cancel(true);
                        // 回應晚一步才到時把串流關掉，不佔著連線
                        f.thenAccept(r -> {
                            if (r.body() instanceof Closeable) {
                                try {
                                    ((Closeable) r.body()).close();
                                } catch (IOException ignored) {
                                    // 已取消，關不掉也無妨
                                }
                            }
                        });
                        throw new CancelToken.Cancelled();
                    }
                    try {
                        return f.get(100, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException ignored) {
                        // 繼續等
                    }
                }
            } catch (InterruptedException e) {
                f.cancel(true);
                Thread.currentThread().interrupt();
                throw cancel.translate(new IOException("下載被中斷", e));
            } catch (ExecutionException e) {
                Throwable c = e.getCause();
                throw cancel.translate(c instanceof IOException ? (IOException) c
                        : new IOException(c == null ? "連線失敗" : c.getMessage(), c));
            }
        }

        @Override
        public String text(String url) throws IOException {
            return text(url, CancelToken.NONE);
        }

        @Override
        public String text(String url, CancelToken cancel) throws IOException {
            HttpResponse<String> r = send(url, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8), cancel);
            if (r.statusCode() != 200) {
                throw new IOException("HTTP " + r.statusCode());
            }
            cancel.throwIfCancelled();
            return r.body();
        }

        @Override
        public void download(String url, Path target, Progress progress, CancelToken cancel) throws IOException {
            Path part = target.resolveSibling(target.getFileName() + ".part");
            Files.createDirectories(target.toAbsolutePath().getParent());
            InputStream body = null;
            try {
                HttpResponse<InputStream> r = send(url, HttpResponse.BodyHandlers.ofInputStream(), cancel);
                body = r.body();
                cancel.onCancel(body); // 取消時關掉串流，卡在 read() 的執行緒立刻醒來
                if (r.statusCode() != 200) {
                    throw new IOException("HTTP " + r.statusCode());
                }
                long total = r.headers().firstValueAsLong("Content-Length").orElse(-1L);
                try (InputStream in = body; OutputStream out = Files.newOutputStream(part)) {
                    copy(in, out, total, progress, cancel);
                }
                cancel.throwIfCancelled();
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw cancel.translate(e);
            } finally {
                if (body != null) {
                    cancel.remove(body);
                    try {
                        body.close();
                    } catch (IOException ignored) {
                        // 已讀完或已取消
                    }
                }
                Files.deleteIfExists(part);
            }
        }
    };

    /**
     * 把串流寫進檔案並回報進度；每讀一段前後都檢查取消與執行緒中斷（#1724）。{@code total} 未知時為 -1，
     * 知道大小但沒收齊時丟錯（不留半個檔案由呼叫端負責刪暫存檔）。
     */
    static long copy(InputStream in, OutputStream out, long total, Progress progress, CancelToken cancel)
            throws IOException {
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        long lastReport = 0;
        while (true) {
            if (cancel.isCancelled() || Thread.currentThread().isInterrupted()) {
                throw new CancelToken.Cancelled();
            }
            int n;
            try {
                n = in.read(buf);
            } catch (IOException e) {
                throw cancel.translate(e);
            }
            if (n < 0) {
                break;
            }
            cancel.throwIfCancelled();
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
