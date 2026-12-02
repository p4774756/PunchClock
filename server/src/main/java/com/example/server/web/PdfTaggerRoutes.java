package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.pdftagger.PdfSession;
import com.example.server.pdftagger.PdfTaggerStore;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 登入後工具：PDF 標籤工具（#1251）。上傳 → 標 AcroForm 欄位 → 下載，全程只在記憶體。
 * 頁面與所有 API 都要站長登入；會改狀態的 API 另外檢查 CSRF。
 * 沒有任何伺服器資料夾瀏覽、開檔或存檔功能。
 */
public final class PdfTaggerRoutes {

    public static final String PAGE_PATH = "/tools/pdf-tagger";
    public static final String API_PREFIX = "/api/pdf-tagger";
    private static final String PAGE_RESOURCE = "/public/tools/pdf-tagger.html";
    private static final String LOGIN_REDIRECT = "/login?next=%2Fconsole";

    private final AuthService authService;
    private final HttpSecurity httpSecurity;
    private final PdfTaggerStore store;

    public PdfTaggerRoutes(AuthService authService, HttpSecurity httpSecurity, PdfTaggerStore store) {
        this.authService = authService;
        this.httpSecurity = httpSecurity;
        this.store = store;
    }

    public void register(Javalin app) {
        app.before(API_PREFIX, this::requireLoginApi);
        app.before(API_PREFIX + "/*", this::requireLoginApi);
        app.get(PAGE_PATH, this::page);
        app.get(PAGE_PATH + ".html", ctx -> ctx.redirect(PAGE_PATH));
        app.post(API_PREFIX + "/upload", this::upload);
        app.get(API_PREFIX + "/page", this::pagePng);
        app.post(API_PREFIX + "/fields", this::fields);
        app.post(API_PREFIX + "/download", this::download);
        app.post(API_PREFIX + "/close", this::close);
    }

    /** 未登入一律 401，連不存在的子路徑也不透露。 */
    private void requireLoginApi(Context ctx) {
        if (!authService.isAuth(ctx)) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(java.util.Map.of(
                    "success", false,
                    "error", "未登入或權限不足"));
            ctx.skipRemainingHandlers();
            return;
        }
        ctx.header("Cache-Control", "no-store");
    }

    private void page(Context ctx) {
        if (!authService.isAuth(ctx)) {
            ctx.redirect(LOGIN_REDIRECT);
            return;
        }
        String session = ctx.cookie("auth");
        String csrf = session == null ? "" : authService.csrfTokenForSession(session);
        String html = readResource(PAGE_RESOURCE)
                .replace("{{CSRF_TOKEN}}", com.example.server.util.HtmlEscape.escape(csrf));
        ctx.header("Cache-Control", "no-store");
        ctx.html(html);
    }

    private void upload(Context ctx) {
        if (!httpSecurity.requireAdminWrite(ctx)) {
            return;
        }
        handle(ctx, () -> {
            String rawName = ctx.queryParam("name");
            String name = safeFileName(rawName);
            String length = ctx.header("Content-Length");
            if (length != null) {
                try {
                    if (Long.parseLong(length.trim()) > PdfTaggerStore.MAX_UPLOAD_BYTES) {
                        ctx.status(HttpStatus.CONTENT_TOO_LARGE).json(error("PDF 超過 40MB"));
                        return;
                    }
                } catch (NumberFormatException ignored) {
                    // 交給實際讀取時的上限
                }
            }
            byte[] bytes = readLimited(ctx.bodyInputStream(), PdfTaggerStore.MAX_UPLOAD_BYTES);
            if (bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D' || bytes[3] != 'F') {
                throw new IllegalArgumentException("這不是 PDF");
            }
            PdfTaggerStore.Slot slot = store.open(owner(ctx), name, bytes);
            JSONObject json;
            synchronized (slot.docLock()) {
                PdfTaggerStore.ensureOpen(slot);
                json = slot.session().describe();
            }
            json.put("token", slot.token());
            sendJson(ctx, 200, json);
        });
    }

    private void pagePng(Context ctx) {
        handle(ctx, () -> {
            PdfTaggerStore.Slot slot = store.require(owner(ctx), ctx.queryParam("token"));
            int index;
            try {
                index = Integer.parseInt(String.valueOf(ctx.queryParam("page")));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("頁碼不正確");
            }
            byte[] png;
            synchronized (slot.docLock()) {
                PdfTaggerStore.ensureOpen(slot);
                png = slot.session().pagePng(index);
            }
            ctx.header("Cache-Control", "no-store");
            ctx.contentType("image/png").result(png);
        });
    }

    private void fields(Context ctx) {
        if (!httpSecurity.requireAdminWrite(ctx)) {
            return;
        }
        handle(ctx, () -> {
            JSONObject body = jsonBody(ctx);
            PdfTaggerStore.Slot slot = store.require(owner(ctx), body.optString("token", ""));
            String action = body.optString("action", "");
            JSONArray fields;
            synchronized (slot.docLock()) {
                PdfTaggerStore.ensureOpen(slot);
                PdfSession open = slot.session();
                switch (action) {
                    case "create":
                        fields = open.createField(
                                body.optString("type", ""),
                                body.optString("name", ""),
                                body.optInt("page", -1),
                                (float) body.optDouble("x"),
                                (float) body.optDouble("y"),
                                (float) body.optDouble("w"),
                                (float) body.optDouble("h"),
                                body.optString("onValue", ""));
                        break;
                    case "update":
                        fields = open.updateField(
                                body.optString("id", ""),
                                body.optString("name", ""),
                                body.optInt("page", -1),
                                (float) body.optDouble("x"),
                                (float) body.optDouble("y"),
                                (float) body.optDouble("w"),
                                (float) body.optDouble("h"),
                                body.optString("onValue", ""));
                        break;
                    case "delete":
                        fields = open.deleteField(body.optString("id", ""));
                        break;
                    default:
                        throw new IllegalArgumentException("不認識的操作");
                }
            }
            JSONObject json = new JSONObject();
            json.put("fields", fields);
            sendJson(ctx, 200, json);
        });
    }

    /** 下載即結束：回傳標好的 PDF 後，伺服器記憶體裡的這份立刻釋放。 */
    private void download(Context ctx) {
        if (!httpSecurity.requireAdminWrite(ctx)) {
            return;
        }
        handle(ctx, () -> {
            String owner = owner(ctx);
            String token = tokenFromBodyOrForm(ctx);
            PdfTaggerStore.Slot slot = store.require(owner, token);
            byte[] pdf;
            String name;
            synchronized (slot.docLock()) {
                PdfTaggerStore.ensureOpen(slot);
                pdf = slot.session().pdfBytes();
                name = slot.session().fileName();
            }
            store.close(owner, token);
            String downloadName = name.toLowerCase().endsWith(".pdf")
                    ? name.substring(0, name.length() - 4) + ".tagged.pdf"
                    : name + ".tagged.pdf";
            String encoded = URLEncoder.encode(downloadName, StandardCharsets.UTF_8).replace("+", "%20");
            ctx.header("Content-Disposition", "attachment; filename=\""
                    + RouteSupport.asciiFilename(downloadName) + "\"; filename*=UTF-8''" + encoded);
            ctx.header("X-Pdf-Tagger-Purged", "1");
            ctx.header("Cache-Control", "no-store");
            ctx.contentType("application/pdf").result(pdf);
        });
    }

    /** 結束並刪除（按鈕或關閉分頁時 sendBeacon，CSRF 可放在表單欄位）。 */
    private void close(Context ctx) {
        if (!httpSecurity.requireAdminWrite(ctx)) {
            return;
        }
        handle(ctx, () -> {
            boolean closed = store.close(owner(ctx), tokenFromBodyOrForm(ctx));
            JSONObject json = new JSONObject();
            json.put("success", true);
            json.put("closed", closed);
            sendJson(ctx, 200, json);
        });
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void handle(Context ctx, Action action) {
        try {
            action.run();
        } catch (IllegalArgumentException | JSONException e) {
            sendJson(ctx, 400, error(e.getMessage()));
        } catch (Exception e) {
            System.err.println("[pdf-tagger] " + e.getClass().getSimpleName() + ": " + e.getMessage());
            sendJson(ctx, 500, error("處理失敗"));
        }
    }

    private String owner(Context ctx) {
        String session = ctx.cookie("auth");
        if (session == null || session.isEmpty()) {
            throw new IllegalArgumentException("請先登入");
        }
        return sha256(session);
    }

    private static String tokenFromBodyOrForm(Context ctx) {
        String type = ctx.contentType();
        if (type != null && type.toLowerCase().startsWith("application/json")) {
            return jsonBody(ctx).optString("token", "");
        }
        String token = ctx.formParam("token");
        return token == null ? "" : token;
    }

    private static JSONObject jsonBody(Context ctx) {
        String raw = ctx.body();
        if (raw == null || raw.isBlank()) {
            return new JSONObject();
        }
        return new JSONObject(raw);
    }

    static String safeFileName(String rawName) {
        String name = rawName == null ? "upload.pdf" : rawName;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\r\\n\\t\"]", "").trim();
        if (name.isEmpty() || name.contains("..") || !name.toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("請上傳 .pdf");
        }
        if (name.length() > 180) {
            name = name.substring(name.length() - 180);
        }
        return name;
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > max) {
                throw new IllegalArgumentException("PDF 超過 40MB");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static JSONObject error(String message) {
        JSONObject json = new JSONObject();
        json.put("success", false);
        json.put("error", message == null ? "處理失敗" : message);
        return json;
    }

    private static void sendJson(Context ctx, int status, JSONObject json) {
        ctx.status(status).contentType("application/json; charset=utf-8").result(json.toString());
    }

    private static String sha256(String input) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readResource(String path) {
        try (InputStream in = PdfTaggerRoutes.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read resource: " + path, e);
        }
    }
}
