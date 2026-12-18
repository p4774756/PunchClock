package com.example.server.web;

import com.example.server.auth.AuthService;
import com.example.server.store.AccountStore;
import com.google.gson.Gson;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.util.Map;

/**
 * 一般帳號在裝置管理自助改密碼：{@code POST /api/account/password}，JSON {@code { currentPassword, newPassword }}。
 * 須已登入並帶有效 CSRF；{@code admin} 的密碼由伺服器設定（ADMIN_PASSWORD）管理，一律 403。
 * 改完不撤銷登入，使用者目前的登入維持不變；舊密碼下次登入立即失效。
 */
public final class SelfPasswordRoutes {

    public static final String PATH = "/api/account/password";

    private final AuthService authService;
    private final AccountStore store;
    private final HttpSecurity httpSecurity;
    private final Gson gson = new Gson();

    public SelfPasswordRoutes(AuthService authService, AccountStore store, HttpSecurity httpSecurity) {
        this.authService = authService;
        this.store = store;
        this.httpSecurity = httpSecurity;
    }

    public void register(Javalin app) {
        app.post(PATH, this::changePassword);
    }

    private void changePassword(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        String user = authService.sessionUser(ctx);
        if (user == null) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return;
        }
        if (AuthService.ADMIN.equals(user)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of(
                    "success", false,
                    "message", "管理員密碼由伺服器設定管理，不能在這裡修改"));
            return;
        }
        if (!httpSecurity.validateCsrf(ctx)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of("success", false, "message", "CSRF 驗證失敗"));
            return;
        }
        Map<String, Object> body = body(ctx);
        AccountStore.Result r = store.changeOwnPassword(user, str(body.get("currentPassword")), str(body.get("newPassword")));
        ctx.status(r.ok ? 200 : r.status).json(Map.of("success", r.ok, "message", r.message));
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
        return o instanceof String ? (String) o : null;
    }
}
