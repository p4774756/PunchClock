package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.PrivateGalleryStore;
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
 * admin 專用「私人圖庫」。所有端點（含清單與圖片本身）都只給 admin：
 * 沒登入 401、一般帳號 403；寫入另須 CSRF。回應一律 {@code Cache-Control: private, no-store}。
 */
public final class PrivateGalleryRoutes {

    public static final String API_PATH = "/api/admin/private-gallery";
    public static final String CACHE_CONTROL = "private, no-store";

    private final AuthService authService;
    private final PrivateGalleryStore store;
    private HttpSecurity httpSecurity;

    public PrivateGalleryRoutes(AuthService authService, PrivateGalleryStore store) {
        this.authService = authService;
        this.store = store;
    }

    public void bindHttpSecurity(HttpSecurity httpSecurity) {
        this.httpSecurity = httpSecurity;
    }

    public void register(Javalin app) {
        app.get(API_PATH, this::list);
        app.post(API_PATH, this::upload);
        app.post(API_PATH + "/order", this::reorder);
        app.put(API_PATH + "/order", this::reorder);
        app.get(API_PATH + "/{id}/image", ctx -> image(ctx, false));
        app.get(API_PATH + "/{id}/thumb", ctx -> image(ctx, true));
        app.post(API_PATH + "/{id}/title", this::rename);
        app.put(API_PATH + "/{id}", this::rename);
        app.patch(API_PATH + "/{id}", this::rename);
        app.delete(API_PATH + "/{id}", this::delete);
    }

    private static void noStore(Context ctx) {
        ctx.header("Cache-Control", CACHE_CONTROL);
        ctx.header("Pragma", "no-cache");
        ctx.header("X-Content-Type-Options", "nosniff");
    }

    /** 讀取：沒登入 401，登入但不是 admin 403。 */
    private boolean requireAdminRead(Context ctx) {
        noStore(ctx);
        String user = authService.sessionUser(ctx);
        if (user == null) {
            fail(ctx, HttpStatus.UNAUTHORIZED.getCode(), "未登入或權限不足");
            return false;
        }
        if (!AuthService.ADMIN.equals(user)) {
            fail(ctx, HttpStatus.FORBIDDEN.getCode(), "只有管理員可以使用這個功能");
            return false;
        }
        return true;
    }

    /** 寫入：admin（沒登入 401）＋ CSRF。 */
    private boolean requireAdminWrite(Context ctx) {
        noStore(ctx);
        if (httpSecurity != null) {
            if (!httpSecurity.requireAdminWrite(ctx)) {
                if (!authService.isAuth(ctx)) {
                    String user = authService.sessionUser(ctx);
                    if (user != null) {
                        fail(ctx, HttpStatus.FORBIDDEN.getCode(), "只有管理員可以使用這個功能");
                    }
                }
                return false;
            }
            return true;
        }
        if (!requireAdminRead(ctx)) {
            return false;
        }
        return true;
    }

    private void list(Context ctx) {
        if (!requireAdminRead(ctx)) {
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.add("items", itemsJson(store.list()));
        body.addProperty("maxItems", PrivateGalleryStore.MAX_ITEMS);
        ctx.contentType("application/json; charset=utf-8").result(body.toString());
    }

    private void image(Context ctx, boolean thumb) {
        if (!requireAdminRead(ctx)) {
            return;
        }
        byte[] body = store.readImage(ctx.pathParam("id"), thumb);
        if (body == null) {
            ctx.status(404);
            return;
        }
        ctx.contentType("image/jpeg");
        ctx.header("Content-Disposition", "inline");
        ctx.result(body);
    }

    private void upload(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        String declared = ctx.header("Content-Length");
        if (declared != null) {
            try {
                if (Long.parseLong(declared.trim()) > PrivateGalleryStore.MAX_UPLOAD_BYTES + 64 * 1024) {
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
            raw = readLimited(in, PrivateGalleryStore.MAX_UPLOAD_BYTES);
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
                name = name.replace('\\', '/');
                name = name.substring(name.lastIndexOf('/') + 1);
                int dot = name.lastIndexOf('.');
                title = dot > 0 ? name.substring(0, dot) : name;
            }
        }
        respond(ctx, store.upload(title, raw), 201);
    }

    private void rename(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        String title = null;
        try {
            JsonObject body = JsonParser.parseString(ctx.body()).getAsJsonObject();
            title = body.has("title") && !body.get("title").isJsonNull() ? body.get("title").getAsString() : null;
        } catch (RuntimeException ignored) {
            title = ctx.formParam("title");
        }
        respond(ctx, store.rename(ctx.pathParam("id"), title), 200);
    }

    private void delete(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        respond(ctx, store.delete(ctx.pathParam("id")), 200);
    }

    private void reorder(Context ctx) {
        if (!requireAdminWrite(ctx)) {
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

    static JsonObject itemJson(PrivateGalleryStore.Item item) {
        JsonObject o = new JsonObject();
        o.addProperty("id", item.id);
        o.addProperty("title", item.title);
        o.addProperty("url", API_PATH + "/" + item.id + "/image");
        o.addProperty("thumbUrl", API_PATH + "/" + item.id + "/thumb");
        o.addProperty("size", item.size);
        o.addProperty("width", item.width);
        o.addProperty("height", item.height);
        o.addProperty("createdAt", item.createdAt);
        return o;
    }

    static JsonArray itemsJson(List<PrivateGalleryStore.Item> items) {
        JsonArray list = new JsonArray();
        for (PrivateGalleryStore.Item item : items) {
            list.add(itemJson(item));
        }
        return list;
    }

    private void respond(Context ctx, PrivateGalleryStore.Result result, int okStatus) {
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
        body.add("items", itemsJson(store.list()));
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
