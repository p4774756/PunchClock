package com.example.plugin.doom;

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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 從 Freedoom 官方 GitHub Release 下載 {@code freedoom1.wad}（BSD 授權，#1644）：
 * 下載 zip（驗 sha256）→ 取出 freedoom1.wad 與授權說明 → 原子換上。可隨時取消，取消或失敗都不留半個檔。
 */
final class FreedoomDownloader {

    static final String VERSION = "0.13.0";
    static final String URL =
            "https://github.com/freedoom/freedoom/releases/download/v" + VERSION + "/freedoom-" + VERSION + ".zip";
    /** 官方 freedoom-0.13.0-CHECKSUM 列的 sha256。 */
    static final String SHA256 = "3f9b264f3e3ce503b4fb7f6bdcb1f419d93c7b546f4df3e874dd878db9688f59";
    static final long EXPECTED_SIZE = 24_143_781L;

    interface Progress {
        /** 已下載位元組與總長（不知道總長時為 -1）；在下載執行緒呼叫。 */
        void update(long done, long total);
    }

    static final class Cancelled extends IOException {
        private static final long serialVersionUID = 1L;

        Cancelled() {
            super("已取消下載");
        }
    }

    private final URI uri;
    private final String sha256;
    private final HttpClient http;
    private final AtomicBoolean cancelled = new AtomicBoolean();

    FreedoomDownloader() {
        this(URI.create(URL), SHA256, HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15))
                .build());
    }

    FreedoomDownloader(URI uri, String sha256, HttpClient http) {
        this.uri = uri;
        this.sha256 = sha256;
        this.http = http;
    }

    void cancel() {
        cancelled.set(true);
    }

    boolean isCancelled() {
        return cancelled.get();
    }

    /** 下載並解出到 {@code target}（例如 wads/freedoom1.wad）；成功回傳 target。 */
    Path download(Path target, Progress progress) throws IOException, InterruptedException {
        Path dir = target.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path zip = dir.resolve("freedoom-" + VERSION + ".zip.part");
        Path wadPart = dir.resolve(target.getFileName() + ".part");
        try {
            fetch(zip, progress);
            check();
            extract(zip, target.getFileName().toString(), wadPart, dir);
            check();
            if (WadFiles.kind(wadPart) != WadFiles.Kind.IWAD) {
                throw new IOException("下載的檔案不是有效的 WAD");
            }
            try {
                Files.move(wadPart, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(wadPart, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } finally {
            Files.deleteIfExists(zip);
            Files.deleteIfExists(wadPart);
        }
    }

    private void check() throws Cancelled {
        if (cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new Cancelled();
        }
    }

    private void fetch(Path zip, Progress progress) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(10))
                .header("User-Agent", "SysHelper-doom-plugin").GET().build();
        HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = res.body()) {
            if (res.statusCode() != 200) {
                throw new IOException("下載失敗（HTTP " + res.statusCode() + "）");
            }
            long total = res.headers().firstValueAsLong("content-length").orElse(-1L);
            MessageDigest md = sha();
            long done = 0;
            byte[] buf = new byte[64 * 1024];
            try (OutputStream out = Files.newOutputStream(zip)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    check();
                    out.write(buf, 0, n);
                    md.update(buf, 0, n);
                    done += n;
                    if (progress != null) {
                        progress.update(done, total);
                    }
                }
            }
            check();
            String actual = hex(md.digest());
            if (!actual.equalsIgnoreCase(sha256)) {
                throw new IOException("檔案校驗不符（sha256），已刪除");
            }
        }
    }

    /** 從 zip 取出指定檔名（忽略資料夾層）；COPYING.txt 一併放在旁邊當授權說明。 */
    private void extract(Path zip, String wadName, Path wadPart, Path dir) throws IOException {
        boolean found = false;
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName();
                String base = name.substring(name.lastIndexOf('/') + 1);
                Path out;
                if (base.equalsIgnoreCase(wadName)) {
                    out = wadPart;
                    found = true;
                } else if (base.equalsIgnoreCase("COPYING.txt")) {
                    out = dir.resolve("freedoom-COPYING.txt");
                } else {
                    continue;
                }
                try (InputStream in = zf.getInputStream(e)) {
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
                check();
            }
        }
        if (!found) {
            throw new IOException("壓縮檔裡找不到 " + wadName);
        }
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
