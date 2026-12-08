package com.example.server.web;

import com.example.server.store.AquariumTankStore;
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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 首頁水族箱跨裝置互動（#1234）。兩條路由都匿名可用，只傳公開、非敏感的互動事件。
 * 本專案用 Javalin（沒有 Spring Security）：未加 auth 守衛的路由本來就匿名放行。
 * <p>
 * #1235 全站共養：{@code GET /api/aquarium/state} 讀同一缸狀態、{@code POST /api/aquarium/fish} 放新幼魚；
 * 餵食（feed + foodType）會記進成長；老去／孵化／稀客／階段變化透過 SSE {@code tank}、{@code notice} 同步。
 */
public final class AquariumSyncRoutes {

    public static final String STREAM_PATH = "/api/aquarium/stream";
    public static final String EVENTS_PATH = "/api/aquarium/events";
    /** POST body 上限；正常事件不到 100 位元組。 */
    static final int MAX_BODY_CHARS = 1024;
    /** #1360 潛水艇駕駛動作。 */
    public static final String SUB_PATH = "/api/aquarium/sub";
    public static final String STATE_PATH = "/api/aquarium/state";
    public static final String FISH_PATH = "/api/aquarium/fish";
    /** 合併廣播間隔：多次餵食在這段時間內只推一次 tank。 */
    static final long BROADCAST_EVERY_MS = 2_000L;
    /** 壽命／孵化／稀客檢查間隔。 */
    static final long LIFE_TICK_EVERY_MS = 15_000L;

    private final AquariumSyncHub hub;
    private final AquariumTankStore tank;
    private final Gson gson = new Gson();
    private final AtomicBoolean tankDirty = new AtomicBoolean(false);
    private ScheduledExecutorService ticker;
    private long lastLifeTick;

    public AquariumSyncRoutes(AquariumSyncHub hub) {
        this(hub, null);
    }

    /** tank 為 null 時只有 #1234 的互動同步，沒有共養狀態路由。 */
    public AquariumSyncRoutes(AquariumSyncHub hub, AquariumTankStore tank) {
        this.hub = hub;
        this.tank = tank;
    }

    public AquariumTankStore tank() {
        return tank;
    }

    public AquariumSyncHub hub() {
        return hub;
    }

    public void register(Javalin app) {
        hub.startHeartbeat();
        app.before(STREAM_PATH, this::rejectWhenFull);
        app.sse(STREAM_PATH, this::stream);
        app.post(EVENTS_PATH, this::postEvent);
        app.post(SUB_PATH, this::postSub);
        if (tank != null) {
            app.get(STATE_PATH, this::getState);
            app.post(FISH_PATH, this::postFish);
            startTicker(BROADCAST_EVERY_MS);
        }
    }

    /** 啟動共養魚缸的背景排程（daemon；重複呼叫無害）。 */
    synchronized void startTicker(long periodMillis) {
        if (ticker != null || tank == null) {
            return;
        }
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "aquarium-tank-life");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(() -> {
            try {
                lifeTick(false);
            } catch (RuntimeException ignored) {
                // 排程不可因單次錯誤停掉
            }
        }, 0, periodMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * 一次背景節拍：到時間就跑壽命檢查並廣播提示；有變動就合併推一次 tank。
     * force 為 true 時無論間隔都跑壽命檢查（測試用）。
     */
    synchronized void lifeTick(boolean force) {
        if (tank == null) {
            return;
        }
        long now = tank.now();
        if (force || lastLifeTick == 0 || now - lastLifeTick >= LIFE_TICK_EVERY_MS) {
            lastLifeTick = now;
            AquariumTankStore.TickResult r = tank.tick();
            for (AquariumTankStore.Notice n : r.notices) {
                hub.broadcastAll("notice", gson.toJson(n.toMap()));
            }
            if (r.changed) {
                tankDirty.set(true);
            }
            tank.saveIfDirty();
        }
        if (tankDirty.getAndSet(false)) {
            broadcastTank();
        }
    }

    private void broadcastTank() {
        hub.broadcastAll("tank", gson.toJson(tank.view(tank.now())));
    }

    /** 伺服器關閉：停排程、存檔、關掉所有 SSE。 */
    public synchronized void shutdown() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
        if (tank != null) {
            tank.saveIfDirty();
        }
        hub.shutdown();
    }

    private void getState(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.putAll(tank.view(tank.now()));
        ctx.json(body);
    }

    private void postFish(Context ctx) {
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
        if (clientId != null && !AquariumSyncHub.isValidClientId(clientId)) {
            badRequest(ctx, "clientId 不合法");
            return;
        }
        String species = stringField(json, "species");
        Double spawnX = optionalUnit(json, "x");
        Double spawnY = optionalUnit(json, "y");
        AquariumTankStore.ReleaseResult r = tank.release(species, IpResolver.clientIp(ctx), clientId, spawnX, spawnY);
        switch (r.outcome) {
            case OK: {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("success", true);
                out.put("id", r.creature.id);
                out.put("generation", r.creature.generation);
                out.put("message", r.notice.text);
                out.put("state", tank.view(tank.now()));
                ctx.status(HttpStatus.CREATED).json(out);
                hub.broadcastAll("notice", gson.toJson(r.notice.toMap()));
                broadcastTank();
                break;
            }
            case TANK_FULL:
                ctx.status(HttpStatus.CONFLICT).json(Map.of("success", false, "message", r.message,
                        "reason", "tank_full"));
                break;
            case RATE_LIMITED:
                ctx.status(HttpStatus.TOO_MANY_REQUESTS)
                        .header("Retry-After", String.valueOf(Math.max(1, (r.retryAfterMs + 999) / 1000)))
                        .json(Map.of("success", false, "message", r.message));
                break;
            default:
                badRequest(ctx, r.message);
                break;
        }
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
        String foodType = stringField(json, "foodType");
        AquariumSyncHub.Result r = hub.publish(clientId, type, x, y, IpResolver.clientIp(ctx), foodType,
                numberField(json, "dir"));
        switch (r.outcome) {
            case OK:
                if (tank != null && r.foodType != null && tank.feed(r.foodType)) {
                    tankDirty.set(true);
                }
                ctx.status(HttpStatus.NO_CONTENT);
                break;
            case CONFLICT:
                ctx.status(HttpStatus.CONFLICT).json(Map.of("success", false, "message", r.message));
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

    private void postSub(Context ctx) {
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
        Double dir = numberField(json, "dir");
        JsonElement input = json.get("input");
        boolean inputFlag = input != null && input.isJsonPrimitive() && input.getAsJsonPrimitive().isBoolean()
                && input.getAsBoolean();
        String action = stringField(json, "action");
        // #1513 和平模式另走 peaceAction（帶 on）；其餘動作不變
        // #1517 用道具另走 itemAction（帶 phase）
        AquariumSyncHub.Result r = "peace".equals(action)
                ? hub.peaceAction(stringField(json, "clientId"), booleanField(json, "on"), IpResolver.clientIp(ctx))
                : "item".equals(action)
                ? hub.itemAction(stringField(json, "clientId"), stringField(json, "phase"), IpResolver.clientIp(ctx))
                : hub.subAction(stringField(json, "clientId"), action,
                numberField(json, "nx"), numberField(json, "u"), numberField(json, "vx"), numberField(json, "vy"),
                dir == null ? null : (dir < 0 ? -1 : 1), inputFlag, IpResolver.clientIp(ctx), numberField(json, "z"));
        switch (r.outcome) {
            case OK:
                ctx.status(HttpStatus.OK).json(Map.of("success", true, "sub", r.sub));
                break;
            case CONFLICT:
                ctx.status(HttpStatus.CONFLICT).json(Map.of("success", false, "message", r.message, "sub", r.sub));
                break;
            case FULL:
                // #1466 潛水艇滿了：409 + reason=full（舊版 App 看到 409 也只是不開）
                ctx.status(HttpStatus.CONFLICT).json(Map.of("success", false, "reason", "full",
                        "message", r.message, "sub", r.sub));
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

    private static Boolean booleanField(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
            return null;
        }
        return e.getAsBoolean();
    }

    private static String stringField(JsonObject o, String name) {
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return null;
        }
        return e.getAsString();
    }

    private static Double optionalUnit(JsonObject o, String name) {
        Double v = numberField(o, name);
        if (v == null || !Double.isFinite(v) || v < 0 || v > 1) {
            return null;
        }
        return v;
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
