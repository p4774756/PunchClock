package com.example.service;

import com.example.plugin.CloudGameInfo;
import com.example.plugin.CloudGames;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * 核心給外掛的私人雲端遊戲庫（#1665）：沿用心跳的伺服器網址、Bearer 密鑰與 {@link HttpClient}（含代理與「信任所有 SSL」）。
 * 上傳下載都串流處理，不把整包遊戲讀進記憶體；下載先寫暫存檔、核對 sha256 後才原子改名。
 * 沒開雲端連線、沒有網址或密鑰時 {@link #isAvailable()} 為 false；所有錯誤只丟 {@link IOException}，不跳任何視窗。
 */
public final class CloudGameClient implements CloudGames {

    static final String PATH = "/api/cloud-games";
    static final String NAME_HEADER = "X-Game-Name";
    static final String EXT_HEADER = "X-Game-Ext";
    static final Duration LIST_TIMEOUT = Duration.ofSeconds(30);
    /** 下載：等到回應標頭的時間（內容本身串流，不受限）。 */
    static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(2);
    /** 上傳：整個 body 傳完才有回應，給大檔與慢速網路足夠時間。 */
    static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(20);

    private final Supplier<String> serverUrl;
    private final Supplier<String> token;
    private final Supplier<HttpClient> http;

    public CloudGameClient(Supplier<String> serverUrl, Supplier<String> token, Supplier<HttpClient> http) {
        this.serverUrl = serverUrl;
        this.token = token;
        this.http = http;
    }

    @Override
    public boolean isAvailable() {
        return base() != null && !blank(safe(token)) && safeHttp() != null;
    }

    @Override
    public List<CloudGameInfo> list(String platform) throws IOException {
        HttpResponse<byte[]> r = sendBytes(request(platformPath(platform), LIST_TIMEOUT).GET());
        if (r.statusCode() != 200) {
            throw failure(r.statusCode(), r.body());
        }
        JsonObject body = parse(r.body());
        JsonArray games = body.has("games") && body.get("games").isJsonArray() ? body.getAsJsonArray("games")
                : new JsonArray();
        List<CloudGameInfo> out = new ArrayList<>();
        for (JsonElement e : games) {
            if (e.isJsonObject()) {
                out.add(info(e.getAsJsonObject()));
            }
        }
        return out;
    }

    @Override
    public CloudGameInfo download(String platform, String id, Path target, BiConsumer<Long, Long> progress)
            throws IOException {
        if (target == null) {
            throw new IOException("沒有指定下載位置");
        }
        HttpClient client = client();
        HttpResponse<InputStream> r;
        try {
            r = client.send(request(gamePath(platform, id), DOWNLOAD_TIMEOUT).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已取消", e);
        }
        try (InputStream in = r.body()) {
            if (r.statusCode() == 404) {
                return null;
            }
            if (r.statusCode() != 200) {
                throw failure(r.statusCode(), in.readNBytes(64 * 1024));
            }
            long total = r.headers().firstValueAsLong("Content-Length").orElse(-1L);
            String expected = r.headers().firstValue("X-Game-Sha256").orElse("");
            Path parent = target.toAbsolutePath().getParent();
            Files.createDirectories(parent);
            Path tmp = Files.createTempFile(parent, ".download-", ".tmp");
            try {
                MessageDigest md = sha256();
                long done = 0;
                try (OutputStream os = Files.newOutputStream(tmp)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    report(progress, 0, total);
                    while ((n = in.read(buf)) > 0) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw new IOException("已取消");
                        }
                        md.update(buf, 0, n);
                        os.write(buf, 0, n);
                        done += n;
                        report(progress, done, total);
                    }
                }
                if (total >= 0 && done != total) {
                    throw new IOException("下載不完整（" + done + "／" + total + " bytes）");
                }
                String sha = hex(md.digest());
                if (!expected.isEmpty() && !expected.equalsIgnoreCase(sha)) {
                    throw new IOException("下載內容校驗失敗");
                }
                move(tmp, target);
                String name = decode(r.headers().firstValue(NAME_HEADER).orElse(id));
                long updated = r.headers().firstValueAsLong("X-Game-Updated-At").orElse(0L);
                return new CloudGameInfo(id, name, r.headers().firstValue(EXT_HEADER).orElse(""), done, sha, updated);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
    }

    @Override
    public CloudGameInfo upload(String platform, String id, String name, Path source, BiConsumer<Long, Long> progress)
            throws IOException {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IOException("找不到要上傳的檔案");
        }
        long size = Files.size(source);
        if (size == 0) {
            throw new IOException("檔案是空的");
        }
        if (size > MAX_GAME_BYTES) {
            throw new IOException("檔案超過單款上限 50 MB");
        }
        String ext = extOf(source.getFileName().toString());
        HttpRequest.Builder b = request(gamePath(platform, id), UPLOAD_TIMEOUT)
                .header("Content-Type", "zip".equals(ext) ? "application/zip" : "application/octet-stream");
        if (name != null && !name.isBlank()) {
            b.header(NAME_HEADER, encode(name.trim()));
        }
        if (!ext.isEmpty()) {
            b.header(EXT_HEADER, ext);
        }
        HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.fromPublisher(
                HttpRequest.BodyPublishers.ofInputStream(() -> {
                    try {
                        return new Counting(Files.newInputStream(source), size, progress);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }), size);
        report(progress, 0, size);
        HttpResponse<byte[]> r = sendBytes(b.PUT(body));
        if (r.statusCode() != 200) {
            throw failure(r.statusCode(), r.body());
        }
        return info(parse(r.body()));
    }

    @Override
    public boolean delete(String platform, String id) throws IOException {
        HttpResponse<byte[]> r = sendBytes(request(gamePath(platform, id), LIST_TIMEOUT).DELETE());
        if (r.statusCode() == 404) {
            return false;
        }
        if (r.statusCode() != 200 && r.statusCode() != 204) {
            throw failure(r.statusCode(), r.body());
        }
        return true;
    }

    // ---- 內部 ----

    /** 邊讀邊回報進度。 */
    private static final class Counting extends FilterInputStream {
        private final long total;
        private final BiConsumer<Long, Long> progress;
        private long done;

        Counting(InputStream in, long total, BiConsumer<Long, Long> progress) {
            super(in);
            this.total = total;
            this.progress = progress;
        }

        @Override
        public int read() throws IOException {
            int c = super.read();
            if (c >= 0) {
                done++;
                report(progress, done, total);
            }
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                done += n;
                report(progress, done, total);
            }
            return n;
        }
    }

    static void report(BiConsumer<Long, Long> progress, long done, long total) {
        if (progress == null) {
            return;
        }
        try {
            progress.accept(done, total);
        } catch (RuntimeException ignored) {
            // 外掛的回呼出錯不影響傳輸
        }
    }

    static String extOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    private String base() {
        String url = safe(serverUrl);
        if (blank(url)) {
            return null;
        }
        url = url.trim();
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url.isEmpty() ? null : url;
    }

    private static String platformPath(String platform) throws IOException {
        if (!CloudGames.isValidPlatform(platform)) {
            throw new IOException("不支援的平台：" + platform);
        }
        return PATH + "/" + platform;
    }

    private static String gamePath(String platform, String id) throws IOException {
        if (!CloudGames.isValidId(id)) {
            throw new IOException("遊戲代號不合法：" + id);
        }
        return platformPath(platform) + "/" + id;
    }

    private HttpRequest.Builder request(String path, Duration timeout) throws IOException {
        String b = base();
        String t = safe(token);
        if (b == null || blank(t)) {
            throw new IOException("未啟用雲端連線");
        }
        try {
            return HttpRequest.newBuilder(URI.create(b + path))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + t.trim());
        } catch (IllegalArgumentException e) {
            throw new IOException("雲端網址不正確：" + b, e);
        }
    }

    private HttpClient client() throws IOException {
        HttpClient client = safeHttp();
        if (client == null) {
            throw new IOException("未啟用雲端連線");
        }
        return client;
    }

    private HttpResponse<byte[]> sendBytes(HttpRequest.Builder b) throws IOException {
        try {
            return client().send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已取消", e);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    private static JsonObject parse(byte[] body) throws IOException {
        try {
            JsonElement e = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            if (e.isJsonObject()) {
                return e.getAsJsonObject();
            }
        } catch (RuntimeException ignored) {
            // 落到下面
        }
        throw new IOException("雲端回應格式不正確");
    }

    private static CloudGameInfo info(JsonObject o) throws IOException {
        if (!o.has("id")) {
            throw new IOException("雲端回應格式不正確");
        }
        return new CloudGameInfo(o.get("id").getAsString(),
                o.has("name") ? o.get("name").getAsString() : null,
                o.has("ext") ? o.get("ext").getAsString() : "",
                o.has("sizeBytes") ? o.get("sizeBytes").getAsLong() : 0,
                o.has("sha256") ? o.get("sha256").getAsString() : "",
                o.has("updatedAt") ? o.get("updatedAt").getAsLong() : 0);
    }

    private static IOException failure(int status, byte[] body) {
        String message = "";
        try {
            JsonElement e = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            if (e.isJsonObject() && e.getAsJsonObject().has("message")) {
                message = e.getAsJsonObject().get("message").getAsString();
            }
        } catch (RuntimeException ignored) {
            // 沒有訊息
        }
        switch (status) {
            case 401:
                return new IOException("雲端密鑰不正確");
            case 404:
                return new IOException("伺服器還不支援雲端遊戲庫");
            case 413:
                return new IOException(message.isEmpty() ? "遊戲檔太大" : message);
            default:
                return new IOException(message.isEmpty() ? "雲端回應 " + status : message);
        }
    }

    static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String decode(String s) {
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] h) {
        StringBuilder sb = new StringBuilder(64);
        for (byte b : h) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private HttpClient safeHttp() {
        try {
            return http == null ? null : http.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safe(Supplier<String> s) {
        try {
            return s == null ? null : s.get();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
