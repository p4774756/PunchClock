package com.example.server.web;

import com.google.gson.Gson;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * 首頁像素水族箱的跨裝置即時互動同步（#1234）。
 * 純記憶體：只放目前連線與頻率計數，不寫資料庫、不存任何個資。
 * #1235：feed 事件可帶 {@code foodType}（flake／shrimp／algae），另可廣播共養魚缸的 tank／notice 事件。
 */
public final class AquariumSyncHub {

    /** 同時 SSE 連線上限。 */
    public static final int MAX_SUBSCRIBERS = 200;
    /** 單一 clientId 每秒最多事件數。 */
    public static final int EVENTS_PER_SECOND = 8;
    /** 單一 IP 每秒最多事件數（同一網路多分頁／NAT 共用，所以比單一 client 寬鬆）。 */
    public static final int IP_EVENTS_PER_SECOND = 40;
    /** 閒置連線防斷線心跳間隔；伺服器也靠這個寫入偵測對方已離開（人數才會及時下降）。 */
    public static final long HEARTBEAT_SECONDS = 5;
    public static final String HEARTBEAT_COMMENT = "keepalive";

    public static final Set<String> TYPES = Set.of("feed", "bubble", "poke", "scrub");
    /** #1235 三種飼料：一般薄片、豐年蝦、海藻沉底錠。 */
    public static final Set<String> FOOD_TYPES = Set.of("flake", "shrimp", "algae");
    public static final String DEFAULT_FOOD = "flake";
    private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");
    private static final long WINDOW_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final int LIMITER_PRUNE_THRESHOLD = 2000;

    /** 一條 SSE 連線；抽象出來讓測試不用真的開 socket。 */
    public interface Subscriber {
        /** 連線所屬 clientId（可為 null）；廣播時不回送給發送者本人。 */
        String clientId();

        void sendEvent(String event, String data) throws Exception;

        void sendComment(String comment) throws Exception;

        void close();
    }

    public enum Outcome { OK, BAD_REQUEST, RATE_LIMITED }

    public static final class Result {
        public final Outcome outcome;
        public final String message;
        /** feed 事件實際採用的飼料（其他類型為 null）。 */
        public final String foodType;

        private Result(Outcome outcome, String message) {
            this(outcome, message, null);
        }

        private Result(Outcome outcome, String message, String foodType) {
            this.outcome = outcome;
            this.message = message;
            this.foodType = foodType;
        }
    }

    private final Gson gson = new Gson();
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final SlidingWindowLimiter clientLimiter;
    private final SlidingWindowLimiter ipLimiter;
    private final int maxSubscribers;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> heartbeatTask;

    public AquariumSyncHub() {
        this(MAX_SUBSCRIBERS, EVENTS_PER_SECOND, IP_EVENTS_PER_SECOND, System::nanoTime);
    }

    public AquariumSyncHub(int maxSubscribers, int perClientPerSecond, int perIpPerSecond, LongSupplier nanoClock) {
        this.maxSubscribers = Math.max(1, maxSubscribers);
        this.clientLimiter = new SlidingWindowLimiter(perClientPerSecond, nanoClock);
        this.ipLimiter = new SlidingWindowLimiter(perIpPerSecond, nanoClock);
    }

    public static boolean isValidClientId(String id) {
        return id != null && CLIENT_ID.matcher(id).matches();
    }

    public int viewerCount() {
        return subscribers.size();
    }

    public boolean isFull() {
        return subscribers.size() >= maxSubscribers;
    }

    /** 加入訂閱者並廣播新人數；已滿回傳 false（呼叫端應關閉連線）。 */
    public boolean register(Subscriber subscriber) {
        synchronized (subscribers) {
            if (subscribers.size() >= maxSubscribers) {
                return false;
            }
            subscribers.add(subscriber);
        }
        broadcastViewers();
        return true;
    }

    /** 連線結束（關閉、逾時、錯誤）時呼叫；重複呼叫無害。 */
    public void unregister(Subscriber subscriber) {
        boolean removed;
        synchronized (subscribers) {
            removed = subscribers.remove(subscriber);
        }
        if (removed) {
            broadcastViewersSoon();
        }
    }

    /**
     * 驗證並廣播一個互動事件。
     * type 須在白名單；x／y 須為有限數字並夾限到 0..1；clientId 須為短英數字串。
     */
    public Result publish(String clientId, String type, Double x, Double y, String ip) {
        return publish(clientId, type, x, y, ip, null);
    }

    /**
     * 同上；feed 可帶 foodType（null／空白視為 flake，其餘須在白名單），非 feed 時忽略 foodType。
     */
    public Result publish(String clientId, String type, Double x, Double y, String ip, String foodType) {
        if (!isValidClientId(clientId)) {
            return new Result(Outcome.BAD_REQUEST, "clientId 不合法");
        }
        String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        if (!TYPES.contains(t)) {
            return new Result(Outcome.BAD_REQUEST, "type 不在白名單");
        }
        if (x == null || y == null || x.isNaN() || y.isNaN() || x.isInfinite() || y.isInfinite()) {
            return new Result(Outcome.BAD_REQUEST, "x／y 須為 0~1 數字");
        }
        String food = null;
        if ("feed".equals(t)) {
            food = foodType == null || foodType.isBlank() ? DEFAULT_FOOD : foodType.trim().toLowerCase(Locale.ROOT);
            if (!FOOD_TYPES.contains(food)) {
                return new Result(Outcome.BAD_REQUEST, "foodType 不在白名單");
            }
        }
        String ipKey = ip == null || ip.isBlank() ? "unknown" : ip;
        if (!ipLimiter.tryAcquire(ipKey) || !clientLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "事件太頻繁");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("clientId", clientId);
        payload.put("type", t);
        payload.put("x", clamp01(x));
        payload.put("y", clamp01(y));
        if (food != null) {
            payload.put("foodType", food);
        }
        broadcast("action", gson.toJson(payload), clientId);
        return new Result(Outcome.OK, "ok", food);
    }

    static double clamp01(double v) {
        double c = Math.max(0.0, Math.min(1.0, v));
        return Math.round(c * 10000.0) / 10000.0;
    }

    /** #1235：對所有連線（含發送者）廣播一個事件，例如共養魚缸的 tank／notice。 */
    public void broadcastAll(String event, String data) {
        broadcast(event, data, null);
    }

    /** 對所有連線送 heartbeat comment；寫入失敗者視為斷線並清掉。 */
    public void sendHeartbeat() {
        boolean dropped = false;
        for (Subscriber s : subscribers) {
            try {
                s.sendComment(HEARTBEAT_COMMENT);
            } catch (Exception e) {
                dropped |= drop(s);
            }
        }
        if (dropped) {
            broadcastViewers();
        }
    }

    /** 啟動週期 heartbeat（daemon thread，重複呼叫無害）。 */
    public void startHeartbeat() {
        startHeartbeat(TimeUnit.SECONDS.toMillis(HEARTBEAT_SECONDS));
    }

    /** 自訂間隔（毫秒）；測試用。已啟動則忽略。 */
    public synchronized void startHeartbeat(long periodMillis) {
        if (scheduler != null) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "aquarium-sync-heartbeat");
            t.setDaemon(true);
            return t;
        });
        heartbeatTask = scheduler.scheduleAtFixedRate(() -> {
            try {
                sendHeartbeat();
            } catch (RuntimeException ignored) {
                // 心跳失敗不可讓排程停掉
            }
        }, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
    }

    /** 停止心跳並關閉所有連線（伺服器關閉時）。 */
    public synchronized void shutdown() {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        for (Subscriber s : subscribers) {
            try {
                s.close();
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
        subscribers.clear();
    }

    /**
     * 連線關閉常發生在別條連線的寫入鎖裡（Javalin 寫失敗時會自己關），
     * 排程器在跑時改丟到心跳執行緒廣播，避免兩條連線互等鎖。
     */
    private void broadcastViewersSoon() {
        ScheduledExecutorService s;
        synchronized (this) {
            s = scheduler;
        }
        if (s == null) {
            broadcastViewers();
            return;
        }
        try {
            s.execute(this::broadcastViewers);
        } catch (RuntimeException rejected) {
            broadcastViewers();
        }
    }

    private void broadcastViewers() {
        String data = gson.toJson(Map.of("count", subscribers.size()));
        broadcast("viewers", data, null);
    }

    private void broadcast(String event, String data, String skipClientId) {
        boolean dropped = false;
        for (Subscriber s : subscribers) {
            if (skipClientId != null && skipClientId.equals(s.clientId())) {
                continue;
            }
            try {
                s.sendEvent(event, data);
            } catch (Exception e) {
                dropped |= drop(s);
            }
        }
        if (dropped) {
            // 人數變了：再通知剩下的人（只送 viewers，不會遞迴到無限）
            broadcastViewersOnce();
        }
    }

    private void broadcastViewersOnce() {
        String data = gson.toJson(Map.of("count", subscribers.size()));
        boolean dropped = false;
        for (Subscriber s : subscribers) {
            try {
                s.sendEvent("viewers", data);
            } catch (Exception e) {
                dropped |= drop(s);
            }
        }
        if (dropped) {
            broadcastViewersOnce();
        }
    }

    private boolean drop(Subscriber s) {
        boolean removed;
        synchronized (subscribers) {
            removed = subscribers.remove(s);
        }
        try {
            s.close();
        } catch (RuntimeException ignored) {
            // ignore
        }
        return removed;
    }

    /** 每個 key 一秒滑動視窗最多 limit 次。 */
    static final class SlidingWindowLimiter {
        private final int limit;
        private final LongSupplier nanoClock;
        private final Map<String, ArrayDeque<Long>> hits = new ConcurrentHashMap<>();

        SlidingWindowLimiter(int limit, LongSupplier nanoClock) {
            this.limit = Math.max(1, limit);
            this.nanoClock = nanoClock;
        }

        boolean tryAcquire(String key) {
            long now = nanoClock.getAsLong();
            if (hits.size() > LIMITER_PRUNE_THRESHOLD) {
                prune(now);
            }
            ArrayDeque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
            synchronized (q) {
                while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_NANOS) {
                    q.pollFirst();
                }
                if (q.size() >= limit) {
                    return false;
                }
                q.addLast(now);
                return true;
            }
        }

        private void prune(long now) {
            Iterator<Map.Entry<String, ArrayDeque<Long>>> it = hits.entrySet().iterator();
            while (it.hasNext()) {
                ArrayDeque<Long> q = it.next().getValue();
                synchronized (q) {
                    Long last = q.peekLast();
                    if (last == null || now - last >= WINDOW_NANOS) {
                        it.remove();
                    }
                }
            }
        }

        int trackedKeys() {
            return hits.size();
        }
    }
}
