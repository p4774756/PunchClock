package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.HomeAboutStore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 「關於我」文字。
 * <ul>
 *   <li>公開：{@code GET /api/home-about}，回 JSON {@code {"text": "...", "custom": false}}。網站首頁和
 *       SysHelper「關於」分頁都讀這個網址。</li>
 *   <li>站長（登入＋CSRF）：{@code PUT /api/admin/home-about}（JSON {@code {"text": "..."}}）、
 *       {@code DELETE /api/admin/home-about}（恢復預設），主控台「圖庫」分頁使用。</li>
 * </ul>
 * 文字一律以純文字處理，放進 HTML 前要跳脫（見 {@link #escapeHtml}）。
 */
public final class HomeAboutRoutes {

    public static final String PUBLIC_PATH = "/api/home-about";
    public static final String ADMIN_PATH = "/api/admin/home-about";
    private static final int MAX_BODY_BYTES = 16 * 1024;

    private final AuthService authService;
    private final HomeAboutStore store;
    private HttpSecurity httpSecurity;

    public HomeAboutRoutes(AuthService authService, HomeAboutStore store) {
        this.authService = authService;
        this.store = store;
    }

    public void bindHttpSecurity(HttpSecurity httpSecurity) {
        this.httpSecurity = httpSecurity;
    }

    public void register(Javalin app) {
        app.get(PUBLIC_PATH, this::publicText);
        app.get(ADMIN_PATH, this::adminStatus);
        app.put(ADMIN_PATH, this::update);
        app.delete(ADMIN_PATH, this::reset);
    }

    private void publicText(Context ctx) {
        ctx.header("Cache-Control", "no-cache");
        respond(ctx, 200, "");
    }

    private void adminStatus(Context ctx) {
        if (!authService.isAuth(ctx)) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return;
        }
        ctx.header("Cache-Control", "no-store");
        respond(ctx, 200, "");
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

    private void update(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        byte[] body = ctx.bodyAsBytes();
        if (body.length > MAX_BODY_BYTES) {
            fail(ctx, 413, "內容太大");
            return;
        }
        String text;
        try {
            JsonObject json = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
            text = json.has("text") && json.get("text").isJsonPrimitive() ? json.get("text").getAsString() : null;
        } catch (RuntimeException e) {
            text = null;
        }
        if (text == null) {
            fail(ctx, 400, "格式不對，請送 JSON {\"text\": \"...\"}");
            return;
        }
        finish(ctx, store.set(text));
    }

    private void reset(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        finish(ctx, store.reset());
    }

    private void finish(Context ctx, HomeAboutStore.Result result) {
        if (!result.ok) {
            fail(ctx, result.status, result.message);
            return;
        }
        respond(ctx, 200, result.message);
    }

    private void respond(Context ctx, int status, String message) {
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("message", message);
        body.addProperty("text", store.text());
        body.addProperty("custom", store.isCustom());
        body.addProperty("defaultText", HomeAboutStore.DEFAULT_TEXT);
        body.addProperty("maxLength", HomeAboutStore.MAX_LENGTH);
        ctx.status(status).contentType("application/json; charset=utf-8").result(body.toString());
    }

    private static void fail(Context ctx, int status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", message);
        ctx.status(status).json(body);
    }

    /** 純文字轉成可安全放進 HTML 的內容；換行轉成 {@code <br>}。 */
    public static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        String escaped = text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
        return escaped.replace("\r\n", "\n").replace("\n", "<br>\n");
    }
}
