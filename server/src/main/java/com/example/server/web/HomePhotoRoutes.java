package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.HomeIllustrationStore;
import com.example.server.store.HomePhotoLowFi;
import com.example.server.store.HomePhotoStore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.UploadedFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 首頁照片（#1493）。
 * <ul>
 *   <li>公開：{@code GET /api/home-photo}，永遠回一張 16 色抖色 PNG（站長設定的，沒有就回內建預設；#1647 原圖不外流）。網站首頁和
 *       SysHelper「關於」分頁都讀這個網址。</li>
 *   <li>站長（登入＋CSRF）：{@code GET/POST/DELETE /api/admin/home-photo}、
 *       {@code POST /api/admin/home-photo/from-gallery}，主控台「圖庫」分頁使用。</li>
 *   <li>站長（登入）：{@code GET /api/admin/home-photo/image}，回伺服器保存的原圖（不套抖色），
 *       主控台「關於我」分頁的預覽用；訪客一律 401，原圖仍然不公開。</li>
 * </ul>
 */
public final class HomePhotoRoutes {

    public static final String PUBLIC_PATH = "/api/home-photo";
    public static final String ADMIN_PATH = "/api/admin/home-photo";
    /** 主控台預覽用的原圖（只給登入的站長）。 */
    public static final String ADMIN_IMAGE_PATH = ADMIN_PATH + "/image";

    private final AuthService authService;
    private final HomePhotoStore store;
    private final HomeIllustrationStore gallery;
    private final byte[] defaultPhoto;
    private final String defaultEtag;
    private final HomePhotoLowFi lowFi = new HomePhotoLowFi();
    private HttpSecurity httpSecurity;

    public HomePhotoRoutes(AuthService authService, HomePhotoStore store, HomeIllustrationStore gallery) {
        this.authService = authService;
        this.store = store;
        this.gallery = gallery;
        this.defaultPhoto = HomePhotoStore.defaultPhoto();
        this.defaultEtag = defaultPhoto == null ? null : "\"" + HomeIllustrationStore.sha256(defaultPhoto) + "\"";
    }

    public void bindHttpSecurity(HttpSecurity httpSecurity) {
        this.httpSecurity = httpSecurity;
    }

    public void register(Javalin app) {
        app.get(PUBLIC_PATH, this::photo);
        app.get(ADMIN_PATH, this::status);
        app.get(ADMIN_IMAGE_PATH, this::adminImage);
        app.post(ADMIN_PATH, this::upload);
        app.post(ADMIN_PATH + "/from-gallery", this::fromGallery);
        app.delete(ADMIN_PATH, this::reset);
    }

    /**
     * 公開照片（#1647）：一律回 16 色抖色的低解析 PNG（跟 App 插圖同一套效果），原圖不對外。
     * 結果依來源快取；站長換圖或恢復預設時重建。
     */
    private void photo(Context ctx) {
        HomePhotoStore.Photo current = store.current();
        byte[] source;
        String key;
        if (current != null) {
            source = current.bytes;
            key = current.sha256;
        } else if (defaultPhoto != null) {
            source = defaultPhoto;
            key = defaultEtag;
        } else {
            ctx.status(HttpStatus.NOT_FOUND);
            return;
        }
        HomePhotoLowFi.Rendered rendered = lowFi.get(key, source);
        if (rendered == null) {
            // 讀不了就不給，絕不退回原圖
            ctx.status(HttpStatus.NOT_FOUND);
            return;
        }
        // 站長隨時會換，所以每次都問一下有沒有更新（沒變就回 304，不重傳）
        ctx.header("Cache-Control", "no-cache");
        ctx.header("ETag", rendered.etag);
        ctx.header(HomePhotoLowFi.STYLE_HEADER, HomePhotoLowFi.STYLE);
        if (rendered.etag.equals(ctx.header("If-None-Match"))) {
            ctx.status(HttpStatus.NOT_MODIFIED);
            return;
        }
        ctx.contentType("image/png");
        ctx.result(rendered.png);
    }

    /** 測試用：目前的抖色快取。 */
    HomePhotoLowFi lowFi() {
        return lowFi;
    }

    private boolean requireAdmin(Context ctx) {
        if (httpSecurity != null) {
            return httpSecurity.requireAdminWrite(ctx);
        }
        if (!authService.isAuth(ctx)) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return false;
        }
        return true;
    }

    /**
     * 主控台「關於我」分頁預覽（管理後台不用抖色／模糊）：登入的站長拿到保存的原圖，
     * 沒有自訂照片時回內建預設原圖。公開的 {@link #PUBLIC_PATH} 不受影響，仍只回抖色版。
     */
    private void adminImage(Context ctx) {
        if (!authService.isAuth(ctx)) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return;
        }
        HomePhotoStore.Photo current = store.current();
        byte[] body = current != null ? current.bytes : defaultPhoto;
        if (body == null) {
            ctx.status(HttpStatus.NOT_FOUND);
            return;
        }
        ctx.header("Cache-Control", "private, no-store");
        ctx.header("X-Content-Type-Options", "nosniff");
        ctx.contentType(imageType(body));
        ctx.result(body);
    }

    private void status(Context ctx) {
        if (!authService.isAuth(ctx)) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return;
        }
        ctx.header("Cache-Control", "no-store");
        respond(ctx, 200, "");
    }

    private void respond(Context ctx, int status, String message) {
        HomePhotoStore.Photo current = store.current();
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("message", message);
        body.addProperty("custom", current != null);
        if (current != null) {
            body.addProperty("width", current.width);
            body.addProperty("height", current.height);
            body.addProperty("size", current.bytes.length);
            body.addProperty("updatedAt", current.updatedAt);
            body.addProperty("sha256", current.sha256);
        }
        ctx.status(status).contentType("application/json; charset=utf-8").result(body.toString());
    }

    private void upload(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String declared = ctx.header("Content-Length");
        if (declared != null) {
            try {
                if (Long.parseLong(declared.trim()) > HomeIllustrationStore.MAX_UPLOAD_BYTES + 64 * 1024) {
                    fail(ctx, 413, "圖片太大，上限 15 MB");
                    return;
                }
            } catch (NumberFormatException ignored) {
                // 讀到內容再檢查
            }
        }
        String type = ctx.contentType() == null ? "" : ctx.contentType().toLowerCase();
        if (!type.startsWith("multipart/")) {
            fail(ctx, 400, "請用表單上傳圖片");
            return;
        }
        UploadedFile file = ctx.uploadedFile("image");
        if (file == null) {
            fail(ctx, 400, "請選一張圖片");
            return;
        }
        byte[] raw;
        try (InputStream in = file.content()) {
            raw = readLimited(in, HomeIllustrationStore.MAX_UPLOAD_BYTES);
        } catch (IOException e) {
            fail(ctx, 400, "讀不到上傳的檔案");
            return;
        }
        if (raw == null) {
            fail(ctx, 413, "圖片太大，上限 15 MB");
            return;
        }
        finish(ctx, store.setFromUpload(raw));
    }

    private void fromGallery(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String id;
        try {
            JsonObject body = JsonParser.parseString(ctx.body()).getAsJsonObject();
            id = body.has("id") ? body.get("id").getAsString() : null;
        } catch (RuntimeException e) {
            id = null;
        }
        if (id == null || id.isBlank() || gallery == null || gallery.find(id) == null) {
            fail(ctx, 404, "圖庫找不到這張圖");
            return;
        }
        finish(ctx, store.setFromGalleryJpeg(gallery.readFile(id + ".jpg")));
    }

    private void reset(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        finish(ctx, store.reset());
    }

    private void finish(Context ctx, HomePhotoStore.Result result) {
        // 上傳、從圖庫挑、恢復預設：舊的抖色版作廢，下一次讀取重建
        lowFi.invalidate();
        if (!result.ok) {
            fail(ctx, result.status, result.message);
            return;
        }
        respond(ctx, 200, result.message);
    }

    private static void fail(Context ctx, int status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        ctx.status(status).json(body);
    }

    private static byte[] readLimited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** 依檔頭判斷預設圖的 Content-Type；JPG 桌面端「關於」讀得到，WebP 只有瀏覽器讀得到。 */
    static String imageType(byte[] raw) {
        if (raw != null && raw.length >= 3 && (raw[0] & 0xff) == 0xFF && (raw[1] & 0xff) == 0xD8) {
            return "image/jpeg";
        }
        if (raw != null && raw.length >= 8 && (raw[0] & 0xff) == 0x89 && raw[1] == 'P' && raw[2] == 'N' && raw[3] == 'G') {
            return "image/png";
        }
        return "image/webp";
    }
}
