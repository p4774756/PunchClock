package com.example.server.web;

import com.example.PeerFileRules;
import com.example.server.auth.AuthService;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.sse.SseHandler;

import java.util.Map;

/**
 * {@code GET /api/client/events?deviceId=...}：桌面端 SSE 即時提示（與心跳同一把 Bearer 密鑰）。
 * 純 HTTP 長連線、不需要 Upgrade，公司 Proxy 通常放行；連不上或被擋時桌面端自動退回輪詢。
 */
public final class ClientEventRoutes {

    public static final String PATH = "/api/client/events";

    private final AuthService authService;
    private final ClientEventHub hub;
    private final SseHandler sseHandler;

    public ClientEventRoutes(AuthService authService, ClientEventHub hub) {
        this.authService = authService;
        this.hub = hub;
        this.sseHandler = new SseHandler(client -> {
            String deviceId = PeerFileRules.normalizeClientId(client.ctx().queryParam("deviceId"));
            hub.register(deviceId, client);
        });
    }

    public void register(Javalin app) {
        app.get(PATH, this::subscribe);
    }

    private void subscribe(Context ctx) {
        // 必須在串流開始前驗證：SSE 開始後就送出 200，沒辦法再改狀態碼。
        String owner = authService.heartbeatOwner(ctx);
        if (owner == null) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(RouteSupport.unauthorized());
            return;
        }
        String deviceId = PeerFileRules.normalizeClientId(ctx.queryParam("deviceId"));
        if (deviceId.isEmpty()) {
            ctx.status(HttpStatus.BAD_REQUEST).json(Map.of("success", false, "message", "缺少 deviceId"));
            return;
        }
        // #1926 不能訂閱別的帳號的裝置（會收到別人的訊息與指令）
        if (!authService.canUseDevice(owner, deviceId)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of("success", false, "code", "DEVICE_OWNED",
                    "message", "這個裝置 ID 已經屬於其他帳號"));
            return;
        }
        String accept = ctx.header("Accept");
        if (accept == null || !accept.trim().equals("text/event-stream")) {
            ctx.status(HttpStatus.NOT_ACCEPTABLE).json(Map.of("success", false,
                    "message", "請以 Accept: text/event-stream 連線"));
            return;
        }
        if (!hub.hasCapacity()) {
            ctx.status(HttpStatus.SERVICE_UNAVAILABLE).json(Map.of("success", false,
                    "message", "即時連線已滿，請改用輪詢"));
            return;
        }
        // Cache-Control: no-cache、X-Accel-Buffering: no 與 text/event-stream 由 SseHandler 設定。
        sseHandler.handle(ctx);
    }
}
