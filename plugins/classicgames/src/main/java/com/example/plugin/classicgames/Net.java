package com.example.plugin.classicgames;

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

/** 連網（GitHub API、下載檔案）。測試換成讀本機檔的假實作。所有方法都會連網，不要在事件緒呼叫。 */
interface Net {

    /** 下載進度：{@code total} 未知時為 -1。 */
    interface Progress {
        void update(long done, long total);
    }

    Progress NO_PROGRESS = (done, total) -> { };

    String text(String url) throws IOException;

    /** 下載到 {@code target}（先寫暫存檔，完成才改名，不會留下半個檔案）。 */
    void download(String url, Path target, Progress progress) throws IOException;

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
        public void download(String url, Path target, Progress progress) throws IOException {
            Path part = target.resolveSibling(target.getFileName() + ".part");
            Files.createDirectories(target.toAbsolutePath().getParent());
            try {
                HttpResponse<InputStream> r = client.send(request(url), HttpResponse.BodyHandlers.ofInputStream());
                if (r.statusCode() != 200) {
                    r.body().close();
                    throw new IOException("HTTP " + r.statusCode());
                }
                long total = r.headers().firstValueAsLong("Content-Length").orElse(-1L);
                try (InputStream in = r.body(); OutputStream out = Files.newOutputStream(part)) {
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    long lastReport = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw new IOException("下載已取消");
                        }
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
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("下載被中斷", e);
            } finally {
                Files.deleteIfExists(part);
            }
        }
    };
}
