package com.example.server.web;

import com.example.server.util.IpResolver;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.sse.SseClient;

import java.util.Map;

/**
 * 首頁水族箱跨裝置互動（#1234）。兩條路由都匿名可用，只傳公開、非敏感的互動事件。
 * 本專案用 Javalin（沒有 Spring Security）：未加 auth 守衛的路由本來就匿名放行。
 */
public final class AquariumSyncRoutes {

    public static final String STREAM_PATH = "/api/aquarium/stream";
    public static final String EVENTS_PATH = "/api/aquarium/events";
    /** POST body 上限；正常事件不到 100 位元組。 */
    static final int MAX_BODY_CHARS = 1024;

    private final AquariumSyncHub hub;
    private final Gson gson = new Gson();

    public AquariumSyncRoutes(AquariumSyncHub hub) {
        this.hub = hub;
    }

    public AquariumSyncHub hub() {
        return hub;
    }

    public void register(Javalin app) {
        hub.startHeartbeat();
        app.before(STREAM_PATH, this::rejectWhenFull);
        app.sse(STREAM_PATH, this::stream);
        app.post(EVENTS_PATH, this::postEvent);
    }

    private void rejectWhenFull(Context ctx) {
        if (hub.isFull()) {
            ctx.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header("Retry-After", "30")
                    .json(Map.of("success", false, "message", "魚缸擠滿了"));
            ctx.skipRemainingHandlers();
        }
    }

    private void stream(SseClient client) {
        String clientId = client.ctx().queryParam("clientId");
        if (!AquariumSyncHub.isValidClientId(clientId)) {
            clientId = null;
        }
        client.ctx().header("Cache-Control", "no-cache, no-transform");
        client.ctx().header("X-Accel-Buffering", "no");
        SseSubscriber sub = new SseSubscriber(client, clientId);
        client.keepAlive();
        client.onClose(() -> hub.unregister(sub));
        if (!hub.register(sub)) {
            client.close();
        }
    }

    private void postEvent(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        String body = ctx.body();
        if (body.length() > MAX_BODY_CHARS) {
            ctx.status(HttpStatus.CONTENT_TOO_LARGE).json(Map.of("success", false, "message", "請求太大"));
            return;
        }
        JsonObject json;
        try {
            JsonElement parsed = gson.fromJson(body, JsonElement.class);
            if (parsed == null || !parsed.isJsonObject()) {
                badRequest(ctx, "需要 JSON 物件");
                return;
            }
            json = parsed.getAsJsonObject();
        } catch (JsonParseException e) {
            badRequest(ctx, "JSON 格式錯誤");
            return;
        }
        String clientId = stringField(json, "clientId");
        String type = stringField(json, "type");
        Double x = numberField(json, "x");
        Double y = numberField(json, "y");
        AquariumSyncHub.Result r = hub.publish(clientId, type, x, y, IpResolver.clientIp(ctx));
        switch (r.outcome) {
            case OK:
                ctx.status(HttpStatus.NO_CONTENT);
                break;
            case RATE_LIMITED:
                ctx.status(HttpStatus.TOO_MANY_REQUESTS)
                        .header("Retry-After", "1")
                        .json(Map.of("success", false, "message", r.message));
                break;
            default:
                badRequest(ctx, r.message);
                break;
        }
    }

    private static void badRequest(Context ctx, String message) {
        ctx.status(HttpStatus.BAD_REQUEST).json(Map.of("success", false, "message", message));
    }

    private static String stringField(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        return e.getAsString();
    }

    private static Double numberField(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (!p.isNumber()) {
            return null;
        }
        try {
            return p.getAsDouble();
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Javalin SseClient 轉接；寫入同步化避免多執行緒廣播交錯。 */
    private static final class SseSubscriber implements AquariumSyncHub.Subscriber {
        private final SseClient client;
        private final String clientId;

        SseSubscriber(SseClient client, String clientId) {
            this.client = client;
            this.clientId = clientId;
        }

        @Override
        public String clientId() {
            return clientId;
        }

        @Override
        public synchronized void sendEvent(String event, String data) {
            if (client.terminated()) {
                throw new IllegalStateException("closed");
            }
            client.sendEvent(event, data);
        }

        @Override
        public synchronized void sendComment(String comment) {
            if (client.terminated()) {
                throw new IllegalStateException("closed");
            }
            client.sendComment(comment);
        }

        @Override
        public void close() {
            client.close();
        }
    }
}
