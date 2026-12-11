package com.example.plugin.gzdoom;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** 連網下載。測試換成讀本機檔的假實作。會連網，不要在事件緒呼叫。 */
interface Net {

    /** 下載進度：{@code total} 未知時為 -1。 */
    interface Progress {
        void update(long done, long total);
    }

    Progress NO_PROGRESS = (done, total) -> { };

    /** 開一條下載串流；{@code length} 未知時為 -1。 */
    final class Stream {
        final InputStream in;
        final long length;

        Stream(InputStream in, long length) {
            this.in = in;
            this.length = length;
        }
    }

    /** 連到 {@code url}，回傳內容串流（呼叫端負責關閉）。HTTP 不是 200 時丟例外。 */
    Stream open(String url) throws IOException;

    /**
     * 下載到 {@code target}：先寫 {@code 檔名.part}，完成才改名，不會留下半個檔案。
     * 取消（{@link Cancel#cancel()}）時立刻關掉串流、刪掉 .part，丟出 {@link Cancel.Cancelled}。
     */
    default void download(String url, Path target, Progress progress, Cancel cancel) throws IOException {
        Cancel c = cancel == null ? Cancel.none() : cancel;
        c.check();
        Path part = partFile(target);
        Files.createDirectories(target.toAbsolutePath().getParent());
        try {
            Stream s = open(url);
            c.attach(s.in);
            try (InputStream in = s.in; OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                long done = 0;
                long lastReport = 0;
                int n;
                while (true) {
                    c.check();
                    try {
                        n = in.read(buf);
                    } catch (IOException e) {
                        c.check(); // 串流是被「取消下載」關掉的：回報取消而不是讀取錯誤
                        throw e;
                    }
                    if (n < 0) {
                        break;
                    }
                    out.write(buf, 0, n);
                    done += n;
                    if (done - lastReport >= 256 * 1024 || done == s.length) {
                        lastReport = done;
                        progress.update(done, s.length);
                    }
                }
                c.check();
                if (s.length >= 0 && done != s.length) {
                    throw new IOException("下載不完整（" + done + "/" + s.length + " bytes）");
                }
            } finally {
                c.detach();
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** 下載中的暫存檔。 */
    static Path partFile(Path target) {
        return target.resolveSibling(target.getFileName() + ".part");
    }

    Net SYSTEM = new Net() {
        private final HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        @Override
        public Stream open(String url) throws IOException {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(10))
                    .header("User-Agent", "SysHelper-gzdoom")
                    .GET().build();
            try {
                HttpResponse<InputStream> r = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
                if (r.statusCode() != 200) {
                    r.body().close();
                    throw new IOException("HTTP " + r.statusCode());
                }
                return new Stream(r.body(), r.headers().firstValueAsLong("Content-Length").orElse(-1L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("下載被中斷", e);
            }
        }
    };
}
