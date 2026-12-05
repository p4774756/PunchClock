package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.HomeIllustrationStore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.UploadedFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首頁插圖圖庫（#1368）。
 * <ul>
 *   <li>公開：{@code GET /api/syshelper/illustrations}（桌面端清單）、{@code GET /syshelper/illustrations/{file}}</li>
 *   <li>站長（登入＋CSRF）：上傳、改名、刪除、排序，主控台「圖庫」分頁使用</li>
 * </ul>
 */
public final class HomeIllustrationRoutes {

    public static final String API_PATH = "/api/syshelper/illustrations";
    public static final String FILE_PREFIX = "/syshelper/illustrations/";
    public static final String ADMIN_PATH = "/api/admin/illustrations";

    private final AuthService authService;
    private final HomeIllustrationStore store;
    private HttpSecurity httpSecurity;

    public HomeIllustrationRoutes(AuthService authService, HomeIllustrationStore store) {
        this.authService = authService;
        this.store = store;
    }

    public void bindHttpSecurity(HttpSecurity httpSecurity) {
        this.httpSecurity = httpSecurity;
    }

    public void register(Javalin app) {
        app.get(API_PATH, this::manifest);
        app.get(FILE_PREFIX + "{file}", this::file);
        app.post(ADMIN_PATH, this::upload);
        app.post(ADMIN_PATH + "/order", this::reorder);
        app.post(ADMIN_PATH + "/{id}/title", this::rename);
        app.delete(ADMIN_PATH + "/{id}", this::delete);
    }

    private void manifest(Context ctx) {
        ctx.header("Cache-Control", "no-cache");
        ctx.contentType("application/json; charset=utf-8");
        ctx.result(manifestJson(store.list()));
    }

    static String manifestJson(List<HomeIllustrationStore.Item> items) {
        JsonArray list = new JsonArray();
        for (HomeIllustrationStore.Item item : items) {
            list.add(itemJson(item));
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("illustrations", list);
        return root.toString();
    }

    static JsonObject itemJson(HomeIllustrationStore.Item item) {
        JsonObject o = new JsonObject();
        o.addProperty("id", item.id);
        o.addProperty("title", item.title);
        o.addProperty("url", FILE_PREFIX + item.id + ".jpg");
        o.addProperty("size", item.size);
        o.addProperty("sha256", item.sha256);
        o.addProperty("thumbUrl", FILE_PREFIX + item.id + "-thumb.jpg");
        o.addProperty("thumbSize", item.thumbSize);
        o.addProperty("thumbSha256", item.thumbSha256);
        o.addProperty("width", item.width);
        o.addProperty("height", item.height);
        return o;
    }

    private void file(Context ctx) {
        byte[] body = store.readFile(ctx.pathParam("file"));
        if (body == null) {
            ctx.status(404);
            return;
        }
        ctx.contentType("image/jpeg");
        // 同一 id 的內容不會變（重新上傳會是新 id），可以放心快取
        ctx.header("Cache-Control", "public, max-age=86400");
        ctx.result(body);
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
        String title = ctx.formParam("title");
        if (title == null || title.isBlank()) {
            String name = file.filename();
            if (name != null) {
                int dot = name.lastIndexOf('.');
                title = dot > 0 ? name.substring(0, dot) : name;
            }
        }
        respond(ctx, store.upload(title, raw), 201);
    }

    private void rename(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String title = null;
        try {
            JsonObject body = JsonParser.parseString(ctx.body()).getAsJsonObject();
            title = body.has("title") ? body.get("title").getAsString() : null;
        } catch (RuntimeException ignored) {
            title = ctx.formParam("title");
        }
        respond(ctx, store.rename(ctx.pathParam("id"), title), 200);
    }

    private void delete(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        respond(ctx, store.delete(ctx.pathParam("id")), 200);
    }

    private void reorder(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        List<String> ids = new ArrayList<>();
        try {
            JsonObject body = JsonParser.parseString(ctx.body()).getAsJsonObject();
            for (JsonElement el : body.getAsJsonArray("ids")) {
                ids.add(el.getAsString());
            }
        } catch (RuntimeException e) {
            fail(ctx, 400, "順序格式不對");
            return;
        }
        respond(ctx, store.reorder(ids), 200);
    }

    private void respond(Context ctx, HomeIllustrationStore.Result result, int okStatus) {
        if (!result.ok) {
            fail(ctx, result.status, result.message);
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("message", result.message);
        if (result.item != null) {
            body.add("item", itemJson(result.item));
        }
        body.add("illustrations", JsonParser.parseString(manifestJson(store.list()))
                .getAsJsonObject().getAsJsonArray("illustrations"));
        ctx.status(okStatus).contentType("application/json; charset=utf-8").result(body.toString());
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
}
