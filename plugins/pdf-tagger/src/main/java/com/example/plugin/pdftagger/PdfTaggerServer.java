package com.example.plugin.pdftagger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PDF 標籤工具的本機 HTTP 伺服器（#1276）。只綁 {@code 127.0.0.1}、隨機埠，
 * 讓瀏覽器編輯器讀寫使用者選的那一個資料夾裡的 PDF；不會連到任何外部伺服器。
 *
 * <p>防護：
 * <ul>
 *   <li>只接受 Host 為 {@code 127.0.0.1:埠} 或 {@code localhost:埠} 的請求（擋 DNS rebinding）。</li>
 *   <li>啟動時產生一次性金鑰，只有帶金鑰開啟的分頁會拿到 HttpOnly + SameSite=Strict cookie；
 *       所有 API 都要這個 cookie，會改檔的 API 另外要 {@code X-Csrf-Token} 標頭。</li>
 *   <li>檔名只能是資料夾內第一層的 {@code .pdf}，不能有路徑分隔符號，也不跟隨捷徑／符號連結。</li>
 * </ul>
 */
public final class PdfTaggerServer implements AutoCloseable {

    public static final String API = "/api/pdf-tagger";
    static final String COOKIE = "pdft";
    static final String PAGE_RESOURCE = "/pdftagger/editor.html";
    /** 本機檔案上限：比網站版寬鬆，但避免誤開超大檔吃光記憶體。 */
    public static final long MAX_FILE_BYTES = 100L * 1024L * 1024L;
    static final int MAX_JSON_BYTES = 64 * 1024;
    static final int MAX_DTO_JSON_BYTES = 2 * 1024 * 1024;

    private final Path folder;
    private final String key;
    private final Object lock = new Object();
    private HttpServer server;
    private ExecutorService executor;
    private PdfSession session;
    private String sessionToken;
    private Path sessionFile;

    public PdfTaggerServer(Path folder) {
        this.folder = Objects.requireNonNull(folder, "folder").toAbsolutePath().normalize();
        byte[] raw = new byte[24];
        new SecureRandom().nextBytes(raw);
        this.key = hex(raw);
    }

    public Path folder() {
        return folder;
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        if (!Files.isDirectory(folder)) {
            throw new IOException("找不到資料夾：" + folder);
        }
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "pdf-tagger-http");
            t.setDaemon(true);
            return t;
        });
        s.setExecutor(executor);
        s.createContext("/", this::handle);
        s.start();
        server = s;
    }

    public synchronized boolean isRunning() {
        return server != null;
    }

    public synchronized int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    /** 給瀏覽器開啟的網址（含一次性金鑰）。 */
    public synchronized URI launchUri() {
        if (server == null) {
            throw new IllegalStateException("尚未啟動");
        }
        return URI.create("http://127.0.0.1:" + port() + "/?k=" + key);
    }

    String key() {
        return key;
    }

    @Override
    public void close() {
        HttpServer s;
        ExecutorService e;
        synchronized (this) {
            s = server;
            e = executor;
            server = null;
            executor = null;
        }
        if (s != null) {
            s.stop(0);
        }
        if (e != null) {
            e.shutdownNow();
        }
        synchronized (lock) {
            closeSessionLocked();
        }
    }

    // ---- HTTP ----

    private void handle(HttpExchange ex) throws IOException {
        try {
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            if (!hostAllowed(ex.getRequestHeaders().getFirst("Host"))) {
                sendText(ex, 403, "forbidden");
                return;
            }
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (("/".equals(path) || "/index.html".equals(path)) && "GET".equals(method)) {
                page(ex);
                return;
            }
            if ("/favicon.ico".equals(path)) {
                sendBytes(ex, 204, "image/x-icon", new byte[0]);
                return;
            }
            if (!path.startsWith(API + "/")) {
                sendText(ex, 404, "not found");
                return;
            }
            if (!constantEquals(cookie(ex), key)) {
                sendJson(ex, 401, error("請從 SysHelper 重新開啟編輯器"));
                return;
            }
            boolean post = "POST".equals(method);
            if (post && !constantEquals(ex.getRequestHeaders().getFirst("X-Csrf-Token"), key)) {
                sendJson(ex, 403, error("請從 SysHelper 重新開啟編輯器"));
                return;
            }
            String op = path.substring(API.length() + 1);
            try {
                route(ex, op, post);
            } catch (IllegalArgumentException | IllegalStateException e) {
                sendJson(ex, 400, error(e.getMessage()));
            } catch (JSONException e) {
                sendJson(ex, 400, error("格式不正確"));
            } catch (IOException e) {
                sendJson(ex, 500, error("讀寫失敗：" + e.getMessage()));
            }
        } catch (RuntimeException e) {
            sendJson(ex, 500, error("發生錯誤"));
        } finally {
            ex.close();
        }
    }

    private void route(HttpExchange ex, String op, boolean post) throws IOException {
        if ("list".equals(op) && !post) {
            sendJson(ex, 200, listJson());
        } else if ("open".equals(op) && post) {
            JSONObject body = jsonBody(ex);
            sendJson(ex, 200, open(body.optString("name", "")));
        } else if ("page".equals(op) && !post) {
            String query = ex.getRequestURI().getRawQuery();
            String token = queryParam(query, "token");
            int index;
            try {
                index = Integer.parseInt(String.valueOf(queryParam(query, "page")));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("頁碼不正確");
            }
            byte[] png;
            synchronized (lock) {
                png = require(token).pagePng(index);
            }
            sendBytes(ex, 200, "image/png", png);
        } else if ("fields".equals(op) && post) {
            sendJson(ex, 200, fields(jsonBody(ex)));
        } else if ("save".equals(op) && post) {
            sendJson(ex, 200, save(jsonBody(ex).optString("token", "")));
        } else if ("close".equals(op) && post) {
            String token = jsonBody(ex).optString("token", "");
            synchronized (lock) {
                if (token.equals(sessionToken)) {
                    closeSessionLocked();
                }
            }
            sendJson(ex, 200, new JSONObject().put("closed", true));
        } else if ("detect".equals(op) && post) {
            sendJson(ex, 200, detect(jsonBody(ex, MAX_DTO_JSON_BYTES)));
        } else if ("parse-dto".equals(op) && post) {
            sendJson(ex, 200, parseDto(jsonBody(ex, MAX_DTO_JSON_BYTES)));
        } else {
            sendJson(ex, 404, error("找不到"));
        }
    }

    private void page(HttpExchange ex) throws IOException {
        String query = ex.getRequestURI().getRawQuery();
        String given = queryParam(query, "k");
        boolean viaKey = constantEquals(given, key);
        if (!viaKey && !constantEquals(cookie(ex), key)) {
            sendText(ex, 403, "這個網址已失效，請從 SysHelper 的「PDF 標籤」分頁重新開啟編輯器。");
            return;
        }
        if (viaKey) {
            ex.getResponseHeaders().add("Set-Cookie",
                    COOKIE + "=" + key + "; Path=/; HttpOnly; SameSite=Strict");
            // 去掉網址上的金鑰，避免留在瀏覽紀錄或被複製出去。
            ex.getResponseHeaders().set("Location", "/");
            ex.sendResponseHeaders(303, -1);
            return;
        }
        String html = readResource(PAGE_RESOURCE)
                .replace("{{CSRF_TOKEN}}", key)
                .replace("{{FOLDER_NAME}}", htmlEscape(folderLabel()));
        ex.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline'; "
                        + "script-src 'self' 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'");
        sendBytes(ex, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    // ---- 檔案操作 ----

    JSONObject listJson() throws IOException {
        List<Path> pdfs = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder)) {
            for (Path p : ds) {
                if (isPdfName(p.getFileName().toString()) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    pdfs.add(p);
                }
            }
        }
        pdfs.sort((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()));
        JSONArray files = new JSONArray();
        for (Path p : pdfs) {
            JSONObject f = new JSONObject();
            f.put("name", p.getFileName().toString());
            f.put("size", Files.size(p));
            files.put(f);
        }
        JSONObject json = new JSONObject();
        json.put("folder", folderLabel());
        json.put("files", files);
        synchronized (lock) {
            json.put("open", sessionFile == null ? "" : sessionFile.getFileName().toString());
        }
        return json;
    }

    JSONObject open(String name) throws IOException {
        Path file = resolve(name);
        long size = Files.size(file);
        if (size > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("PDF 超過 100MB");
        }
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F') {
            throw new IllegalArgumentException("這不是 PDF");
        }
        synchronized (lock) {
            closeSessionLocked();
            session = PdfSession.open(file.getFileName().toString(), bytes, "");
            byte[] t = new byte[12];
            new SecureRandom().nextBytes(t);
            sessionToken = hex(t);
            sessionFile = file;
            JSONObject json = session.describe();
            json.put("token", sessionToken);
            return json;
        }
    }

    JSONObject detect(JSONObject body) throws IOException {
        String token = body.optString("token", "");
        JSONArray dtoFields = body.optJSONArray("dtoFields");
        JSONObject dictionary = body.optJSONObject("dictionary");
        JSONArray drafts;
        synchronized (lock) {
            drafts = require(token).detectDraftFields(dtoFields, dictionary);
        }
        return new JSONObject().put("drafts", drafts);
    }

    static JSONObject parseDto(JSONObject body) {
        JSONArray files = body.optJSONArray("files");
        if (files == null || files.length() == 0) {
            throw new IllegalArgumentException("請提供至少一個 Java 檔");
        }
        JSONArray fields = JavaDtoParser.parseUpload(files);
        return new JSONObject().put("fields", fields);
    }

    JSONObject fields(JSONObject body) throws IOException {
        String action = body.optString("action", "");
        JSONArray fields;
        synchronized (lock) {
            PdfSession open = require(body.optString("token", ""));
            switch (action) {
                case "create":
                    fields = open.createField(body.optString("type", ""), body.optString("name", ""),
                            body.optInt("page", -1), (float) body.optDouble("x"), (float) body.optDouble("y"),
                            (float) body.optDouble("w"), (float) body.optDouble("h"), body.optString("onValue", ""));
                    break;
                case "update":
                    fields = open.updateField(body.optString("id", ""), body.optString("name", ""),
                            body.optInt("page", -1), (float) body.optDouble("x"), (float) body.optDouble("y"),
                            (float) body.optDouble("w"), (float) body.optDouble("h"), body.optString("onValue", ""));
                    break;
                case "delete":
                    fields = open.deleteField(body.optString("id", ""));
                    break;
                default:
                    throw new IllegalArgumentException("不認識的操作");
            }
        }
        return new JSONObject().put("fields", fields);
    }

    /** 存回原檔：先寫同資料夾暫存檔，再整個換掉，寫到一半失敗也不會弄壞原檔。 */
    JSONObject save(String token) throws IOException {
        synchronized (lock) {
            PdfSession open = require(token);
            byte[] bytes = open.pdfBytes();
            Path target = sessionFile;
            Path tmp = target.resolveSibling("." + target.getFileName() + ".pdftagger.tmp");
            try {
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                Files.deleteIfExists(tmp);
                throw new IOException("存不進去，檔案可能正被其他程式開著");
            }
            JSONObject json = new JSONObject();
            json.put("saved", true);
            json.put("fileName", target.getFileName().toString());
            json.put("size", bytes.length);
            return json;
        }
    }

    Path resolve(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.contains("/") || n.contains("\\") || n.contains(":") || n.contains("\0")
                || n.equals(".") || n.equals("..") || !isPdfName(n)) {
            throw new IllegalArgumentException("檔名不正確");
        }
        Path p = folder.resolve(n).normalize();
        if (!folder.equals(p.getParent())) {
            throw new IllegalArgumentException("檔名不正確");
        }
        if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("找不到這個檔案");
        }
        return p;
    }

    private PdfSession require(String token) {
        if (session == null || token == null || !token.equals(sessionToken)) {
            throw new IllegalStateException("這份 PDF 已關閉，請從左側重新開啟");
        }
        return session;
    }

    private void closeSessionLocked() {
        if (session != null) {
            try {
                session.close();
            } catch (IOException ignored) {
                // 關閉失敗也不影響下一份
            }
        }
        session = null;
        sessionToken = null;
        sessionFile = null;
    }

    private String folderLabel() {
        Path name = folder.getFileName();
        return name == null ? folder.toString() : name.toString();
    }

    static boolean isPdfName(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".pdf") && !name.startsWith(".");
    }

    // ---- 小工具 ----

    boolean hostAllowed(String host) {
        if (host == null) {
            return false;
        }
        int port = port();
        String h = host.trim().toLowerCase(Locale.ROOT);
        return h.equals("127.0.0.1:" + port) || h.equals("localhost:" + port);
    }

    private static String cookie(HttpExchange ex) {
        List<String> headers = ex.getRequestHeaders().get("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String part : header.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) {
                    return p.substring(COOKIE.length() + 1);
                }
            }
        }
        return null;
    }

    static String queryParam(String rawQuery, String name) {
        if (rawQuery == null) {
            return null;
        }
        for (String pair : rawQuery.split("&")) {
            int i = pair.indexOf('=');
            String k = i < 0 ? pair : pair.substring(0, i);
            if (k.equals(name)) {
                return i < 0 ? "" : java.net.URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    static boolean constantEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static JSONObject jsonBody(HttpExchange ex) throws IOException {
        return jsonBody(ex, MAX_JSON_BYTES);
    }

    private static JSONObject jsonBody(HttpExchange ex, int maxBytes) throws IOException {
        byte[] raw = readLimited(ex.getRequestBody(), maxBytes);
        String text = new String(raw, StandardCharsets.UTF_8).trim();
        return text.isEmpty() ? new JSONObject() : new JSONObject(text);
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (out.size() + n > max) {
                throw new IllegalArgumentException("內容太大");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static JSONObject error(String message) {
        return new JSONObject().put("success", false).put("error", message == null ? "失敗" : message);
    }

    private static void sendJson(HttpExchange ex, int status, JSONObject json) throws IOException {
        sendBytes(ex, status, "application/json; charset=utf-8", json.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void sendText(HttpExchange ex, int status, String text) throws IOException {
        sendBytes(ex, status, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }

    static String readResource(String resource) throws IOException {
        try (InputStream in = PdfTaggerServer.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("缺少 " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String hex(byte[] raw) {
        StringBuilder sb = new StringBuilder(raw.length * 2);
        for (byte b : raw) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String htmlEscape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
