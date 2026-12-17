package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.AccountStore;
import com.google.gson.Gson;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * #1926 裝置主控台帳號管理（只有 admin）：
 * {@code GET/POST /api/admin/accounts}、{@code POST /api/admin/accounts/{username}/password|token|enabled}、
 * {@code DELETE /api/admin/accounts/{username}}。寫入都要 CSRF；一般帳號一律 403。
 */
public final class AccountRoutes {

    public static final String PATH = "/api/admin/accounts";

    private final AuthService authService;
    private final AccountStore store;
    private final HttpSecurity httpSecurity;
    /** 帳號被停用或刪除時呼叫（帳號, 名下裝置）：踢登入、斷線。 */
    private final BiConsumer<String, List<String>> onLockedOut;
    private final Gson gson = new Gson();

    public AccountRoutes(AuthService authService, AccountStore store, HttpSecurity httpSecurity,
                         BiConsumer<String, List<String>> onLockedOut) {
        this.authService = authService;
        this.store = store;
        this.httpSecurity = httpSecurity;
        this.onLockedOut = onLockedOut;
    }

    public void register(Javalin app) {
        app.get(PATH, this::list);
        app.post(PATH, this::create);
        app.post(PATH + "/{username}/password", this::resetPassword);
        app.post(PATH + "/{username}/token", this::resetToken);
        app.post(PATH + "/{username}/enabled", this::setEnabled);
        app.delete(PATH + "/{username}", this::delete);
    }

    private boolean requireAdminRead(Context ctx) {
        String user = authService.sessionUser(ctx);
        if (user == null) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return false;
        }
        if (!AuthService.ADMIN.equals(user)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of("success", false, "message", "只有管理員可以管理帳號"));
            return false;
        }
        return true;
    }

    /** 一般帳號回 403（不是 401），讓前端知道是權限不足而不是沒登入。 */
    private boolean requireAdminWrite(Context ctx) {
        if (!requireAdminRead(ctx)) {
            return false;
        }
        return httpSecurity.requireAdminWrite(ctx);
    }

    private void list(Context ctx) {
        if (!requireAdminRead(ctx)) {
            return;
        }
        ctx.header("Cache-Control", "no-store");
        ctx.json(Map.of("success", true, "accounts", store.list()));
    }

    private void create(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        Map<String, Object> body = body(ctx);
        AccountStore.Result r = store.create(str(body.get("username")), str(body.get("password")));
        respond(ctx, r, true);
    }

    private void resetPassword(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        String username = ctx.pathParam("username");
        AccountStore.Result r = store.resetPassword(username, str(body(ctx).get("password")));
        if (r.ok) {
            // 換密碼後舊的登入一起失效
            authService.revokeSessionsFor(username);
        }
        respond(ctx, r, false);
    }

    private void resetToken(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        respond(ctx, store.resetToken(ctx.pathParam("username")), true);
    }

    private void setEnabled(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        String username = ctx.pathParam("username");
        Object raw = body(ctx).get("enabled");
        if (!(raw instanceof Boolean)) {
            ctx.status(HttpStatus.BAD_REQUEST).json(Map.of("success", false, "message", "缺少 enabled"));
            return;
        }
        boolean enabled = (Boolean) raw;
        AccountStore.Result r = store.setEnabled(username, enabled);
        if (r.ok && !enabled && onLockedOut != null) {
            onLockedOut.accept(AccountStore.normalizeUsername(username), store.devicesOf(username));
        }
        respond(ctx, r, false);
    }

    private void delete(Context ctx) {
        if (!requireAdminWrite(ctx)) {
            return;
        }
        String username = ctx.pathParam("username");
        AccountStore.Result r = store.delete(username);
        if (r.ok && onLockedOut != null) {
            onLockedOut.accept(AccountStore.normalizeUsername(username), r.devices);
        }
        respond(ctx, r, false);
    }

    private void respond(Context ctx, AccountStore.Result r, boolean withToken) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("success", r.ok);
        out.put("message", r.message);
        if (r.ok && withToken && r.token != null) {
            out.put("heartbeatToken", r.token);
        }
        ctx.header("Cache-Control", "no-store");
        ctx.status(r.ok ? 200 : r.status).json(out);
    }

    private Map<String, Object> body(Context ctx) {
        try {
            Map<String, Object> m = gson.fromJson(ctx.body(), RouteSupport.MAP_TYPE);
            return m != null ? m : Map.of();
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
