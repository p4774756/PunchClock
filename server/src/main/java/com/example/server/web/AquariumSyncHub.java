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

    public static final Set<String> TYPES = Set.of("feed", "bubble", "poke", "scrub", "torpedo");
    /** #1468 泡泡魚雷：單一 client 每秒最多幾發（客戶端冷卻約 0.9 秒，這裡再擋一次防洗版）。 */
    public static final int TORPEDO_PER_SECOND = 2;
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

    public enum Outcome { OK, BAD_REQUEST, RATE_LIMITED, CONFLICT, FULL }

    /** #1360 潛水艇事件名稱與動作白名單。 */
    public static final String SUB_EVENT = "sub";
    public static final Set<String> SUB_ACTIONS = Set.of("claim", "pose", "release", "peace", "item");
    /** #1513 對戰事件（hit／respawn）；舊版 App 不認得會忽略。 */
    public static final String BATTLE_EVENT = "battle";
    /** #1513 對戰判定頻率。 */
    static final long BATTLE_TICK_MS = 50L;
    /** 駕駛位置更新每秒上限（客戶端約 8 Hz，留一點餘裕）。 */
    public static final int SUB_EVENTS_PER_SECOND = 12;
    public static final int SUB_IP_EVENTS_PER_SECOND = 40;
    private static final long SUB_TICK_MS = 1000L;

    public static final class Result {
        public final Outcome outcome;
        public final String message;
        /** feed 事件實際採用的飼料（其他類型為 null）。 */
        public final String foodType;
        /** 潛水艇動作的結果快照（其他情況為 null）。 */
        public final Map<String, Object> sub;

        private Result(Outcome outcome, String message, Map<String, Object> sub) {
            this.outcome = outcome;
            this.message = message;
            this.foodType = null;
            this.sub = sub;
        }

        private Result(Outcome outcome, String message) {
            this(outcome, message, (String) null);
        }

        private Result(Outcome outcome, String message, String foodType) {
            this.outcome = outcome;
            this.message = message;
            this.foodType = foodType;
            this.sub = null;
        }
    }

    private final Gson gson = new Gson();
    private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();
    private final SlidingWindowLimiter clientLimiter;
    private final SlidingWindowLimiter ipLimiter;
    private final SlidingWindowLimiter subClientLimiter;
    private final SlidingWindowLimiter subIpLimiter;
    private final SlidingWindowLimiter torpedoLimiter;
    private final AquariumSubControl subControl;
    private final int maxSubscribers;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> heartbeatTask;
    private ScheduledFuture<?> subTickTask;
    private ScheduledFuture<?> battleTickTask;

    public AquariumSyncHub() {
        this(MAX_SUBSCRIBERS, EVENTS_PER_SECOND, IP_EVENTS_PER_SECOND, System::nanoTime);
    }

    public AquariumSyncHub(int maxSubscribers, int perClientPerSecond, int perIpPerSecond, LongSupplier nanoClock) {
        this(maxSubscribers, perClientPerSecond, perIpPerSecond, nanoClock, new AquariumSubControl());
    }

    public AquariumSyncHub(int maxSubscribers, int perClientPerSecond, int perIpPerSecond, LongSupplier nanoClock,
                           AquariumSubControl subControl) {
        this.subControl = subControl;
        this.subClientLimiter = new SlidingWindowLimiter(SUB_EVENTS_PER_SECOND, nanoClock);
        this.subIpLimiter = new SlidingWindowLimiter(SUB_IP_EVENTS_PER_SECOND, nanoClock);
        this.torpedoLimiter = new SlidingWindowLimiter(TORPEDO_PER_SECOND, nanoClock);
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
        sendSubSnapshot(subscriber);
        broadcastViewers();
        return true;
    }

    public AquariumSubControl subControl() {
        return subControl;
    }

    /** #1360 新連線一連上就先告訴它目前潛水艇狀態。 */
    private void sendSubSnapshot(Subscriber s) {
        try {
            s.sendEvent(SUB_EVENT, gson.toJson(subControl.snapshotFor(s.clientId())));
        } catch (Exception e) {
            if (drop(s)) {
                broadcastViewersOnce();
            }
        }
    }

    /** 連線結束（關閉、逾時、錯誤）時呼叫；重複呼叫無害。 */
    public void unregister(Subscriber subscriber) {
        boolean removed;
        synchronized (subscribers) {
            removed = subscribers.remove(subscriber);
        }
        if (removed) {
            broadcastViewersSoon();
            String id = subscriber.clientId();
            if (id != null && !hasSubscriber(id) && subControl.disconnected(id)) {
                runSoon(() -> broadcastSub(null));
            }
        }
    }

    private boolean hasSubscriber(String clientId) {
        for (Subscriber s : subscribers) {
            if (clientId.equals(s.clientId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * #1360／#1466 潛水艇動作：claim（開出自己的艇）、pose（送自己那台的位置）、release（收起）。
     * 開出／收起廣播給所有人；位置廣播給其他人（不回送給發送者）。滿 {@link AquariumSubControl#MAX_SUBS} 台回 FULL。
     */
    public Result subAction(String clientId, String action, Double nx, Double u, Double vx, Double vy,
                            Integer dir, boolean input, String ip) {
        return subAction(clientId, action, nx, u, vx, vy, dir, input, ip, null);
    }

    /** #1516 帶深度 z（0..1，可為 null＝不改）；claim／pose 成功後才更新。 */
    public Result subAction(String clientId, String action, Double nx, Double u, Double vx, Double vy,
                            Integer dir, boolean input, String ip, Double z) {
        if (!isValidClientId(clientId)) {
            return new Result(Outcome.BAD_REQUEST, "clientId 不合法");
        }
        String a = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        if (!SUB_ACTIONS.contains(a)) {
            return new Result(Outcome.BAD_REQUEST, "action 不在白名單");
        }
        if ("peace".equals(a)) {
            return peaceAction(clientId, null, ip);
        }
        if ("item".equals(a)) {
            return itemAction(clientId, null, ip);
        }
        boolean needPose = "pose".equals(a);
        boolean hasPose = nx != null && u != null && finite(nx) && finite(u);
        if (needPose && !hasPose) {
            return new Result(Outcome.BAD_REQUEST, "nx／u 須為 0~1 數字");
        }
        if ((nx != null && !finite(nx)) || (u != null && !finite(u))
                || (vx != null && !finite(vx)) || (vy != null && !finite(vy))) {
            return new Result(Outcome.BAD_REQUEST, "座標須為有限數字");
        }
        String ipKey = ip == null || ip.isBlank() ? "unknown" : ip;
        if (!subIpLimiter.tryAcquire(ipKey) || !subClientLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "事件太頻繁");
        }
        double dvx = vx == null ? 0 : vx;
        double dvy = vy == null ? 0 : vy;
        int ddir = dir == null ? 1 : dir;
        boolean hadBoat = subControl.hasBoat(clientId);
        AquariumSubControl.Outcome out;
        boolean stateChange;
        switch (a) {
            case "release":
                stateChange = subControl.release(clientId);
                out = AquariumSubControl.Outcome.OK;
                break;
            case "claim":
                out = subControl.claim(clientId, hasPose, hasPose ? nx : 0, hasPose ? u : 0, dvx, dvy, ddir);
                stateChange = out == AquariumSubControl.Outcome.OK && !hadBoat;
                break;
            default:
                out = subControl.pose(clientId, nx, u, dvx, dvy, ddir, input);
                stateChange = out == AquariumSubControl.Outcome.OK && !hadBoat;
                break;
        }
        if (out == AquariumSubControl.Outcome.OK && z != null && finite(z) && !"release".equals(a)) {
            subControl.setDepth(clientId, z);
        }
        Map<String, Object> mine = subControl.snapshotFor(clientId);
        if (out == AquariumSubControl.Outcome.FULL) {
            return new Result(Outcome.FULL, "潛水員滿了（最多 " + AquariumSubControl.MAX_SUBS + " 位），等一下再下水", mine);
        }
        if (out == AquariumSubControl.Outcome.CONFLICT) {
            return new Result(Outcome.CONFLICT, "潛水員已上岸", mine);
        }
        if (stateChange || "release".equals(a) || "claim".equals(a)) {
            broadcastSub(null);
        } else {
            broadcastSub(clientId);
        }
        return new Result(Outcome.OK, "ok", mine);
    }

    /**
     * #1513 和平模式（{@code POST /api/aquarium/sub} 的 action=peace，on 必填）：打不到別人也不會被打。
     * 沒開艇回 CONFLICT；成功後廣播新快照給所有人。
     */
    public Result peaceAction(String clientId, Boolean on, String ip) {
        if (!isValidClientId(clientId)) {
            return new Result(Outcome.BAD_REQUEST, "clientId 不合法");
        }
        if (on == null) {
            return new Result(Outcome.BAD_REQUEST, "peace 需要 on（true／false）");
        }
        String ipKey = ip == null || ip.isBlank() ? "unknown" : ip;
        if (!subIpLimiter.tryAcquire(ipKey) || !subClientLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "事件太頻繁");
        }
        boolean ok = subControl.setPeace(clientId, on);
        Map<String, Object> mine = subControl.snapshotFor(clientId);
        if (!ok) {
            return new Result(Outcome.CONFLICT, "潛水員已上岸", mine);
        }
        broadcastSub(null);
        return new Result(Outcome.OK, "ok", mine);
    }

    /**
     * #1517 用道具（{@code POST /api/aquarium/sub} 的 action=item，phase=press／release）。
     * 判定都在伺服器；結果事件（charge、laser、homing、mine、sonar、shield、hit…）廣播給所有人。
     */
    public Result itemAction(String clientId, String phase, String ip) {
        if (!isValidClientId(clientId)) {
            return new Result(Outcome.BAD_REQUEST, "clientId 不合法");
        }
        String ph = phase == null ? "" : phase.trim().toLowerCase(Locale.ROOT);
        if (!"press".equals(ph) && !"release".equals(ph)) {
            return new Result(Outcome.BAD_REQUEST, "phase 須為 press 或 release");
        }
        String ipKey = ip == null || ip.isBlank() ? "unknown" : ip;
        if (!subIpLimiter.tryAcquire(ipKey) || !subClientLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "事件太頻繁");
        }
        AquariumSubControl.UseResult r = subControl.useItem(clientId, "press".equals(ph));
        if ("NO_BOAT".equals(r.outcome)) {
            return new Result(Outcome.CONFLICT, "要先讓潛水員下水", subControl.snapshotFor(clientId));
        }
        for (Map<String, Object> e : r.events) {
            broadcast(BATTLE_EVENT, gson.toJson(e), null);
        }
        if (!r.events.isEmpty()) {
            broadcastSub(null);
        }
        Map<String, Object> mine = subControl.snapshotFor(clientId);
        if ("TOO_SOON".equals(r.outcome)) {
            return new Result(Outcome.RATE_LIMITED, "道具冷卻中", mine);
        }
        return new Result(Outcome.OK, r.outcome.toLowerCase(Locale.ROOT), mine);
    }

    private static boolean finite(Double d) {
        return !d.isNaN() && !d.isInfinite();
    }

    /**
     * #1513 定期呼叫（約 50ms）：伺服器判定魚雷命中、擊沉與重生，廣播 battle 事件與新的潛水艇快照。
     * 回傳這次廣播的事件數。
     */
    public int battleTick() {
        List<Map<String, Object>> events = subControl.battleTick();
        if (events.isEmpty()) {
            return 0;
        }
        for (Map<String, Object> e : events) {
            broadcast(BATTLE_EVENT, gson.toJson(e), null);
        }
        broadcastSub(null);
        return events.size();
    }

    /** 定期呼叫：駕駛閒置逾時就交還並通知大家。 */
    public void subTick() {
        if (subControl.expire()) {
            broadcastSub(null);
        }
    }

    /**
     * 送出潛水艇快照給每個訂閱者（有開艇的人各自一份，標出 mine；沒開的人共用一份）。
     * skipClientId 不為 null 時略過該發送者（只是位置更新）。
     */
    private void broadcastSub(String skipClientId) {
        Map<String, String> json = new java.util.HashMap<>();
        boolean dropped = false;
        for (Subscriber s : subscribers) {
            String id = s.clientId();
            if (skipClientId != null && skipClientId.equals(id)) {
                continue;
            }
            String cacheKey = subControl.hasBoat(id) ? "boat:" + id : "-";
            String data = json.computeIfAbsent(cacheKey, k -> gson.toJson(subControl.snapshotFor(id)));
            try {
                s.sendEvent(SUB_EVENT, data);
            } catch (Exception e) {
                dropped |= drop(s);
            }
        }
        if (dropped) {
            broadcastViewersOnce();
        }
    }

    private void runSoon(Runnable r) {
        ScheduledExecutorService s;
        synchronized (this) {
            s = scheduler;
        }
        if (s == null) {
            r.run();
            return;
        }
        try {
            s.execute(r);
        } catch (RuntimeException rejected) {
            r.run();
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
        return publish(clientId, type, x, y, ip, foodType, null);
    }

    /**
     * 同上；#1468 torpedo 另帶 dir（-1／1），而且發射者要有開出的潛水艇，另有更嚴的每秒上限。
     */
    public Result publish(String clientId, String type, Double x, Double y, String ip, String foodType, Double dir) {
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
        boolean torpedo = "torpedo".equals(t);
        if (torpedo && !subControl.hasBoat(clientId)) {
            return new Result(Outcome.CONFLICT, "要先讓潛水員下水才能發射");
        }
        if (torpedo && subControl.isSunk(clientId)) {
            return new Result(Outcome.CONFLICT, "潛水員被擊中了，等一下重生");
        }
        String ipKey = ip == null || ip.isBlank() ? "unknown" : ip;
        if (!ipLimiter.tryAcquire(ipKey) || !clientLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "事件太頻繁");
        }
        if (torpedo && !torpedoLimiter.tryAcquire(clientId)) {
            return new Result(Outcome.RATE_LIMITED, "泡泡槍冷卻中");
        }
        if (torpedo) {
            // 發射也算在操作（閒置計時重來）；#1513 以伺服器上的艇位置建立判定用魚雷
            subControl.fire(clientId);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("clientId", clientId);
        payload.put("type", t);
        payload.put("x", clamp01(x));
        payload.put("y", clamp01(y));
        if (food != null) {
            payload.put("foodType", food);
        }
        if (torpedo) {
            payload.put("dir", dir != null && dir < 0 ? -1 : 1);
            // #1516 附上發射那台在伺服器上的深度，別人的 App 才知道這顆魚雷在哪一層
            Double z = subControl.depthOf(clientId);
            if (z != null) {
                payload.put("z", clamp01(z));
            }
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
        subTickTask = scheduler.scheduleAtFixedRate(() -> {
            try {
                subTick();
            } catch (RuntimeException ignored) {
                // 逾時檢查失敗不可讓排程停掉
            }
        }, SUB_TICK_MS, SUB_TICK_MS, TimeUnit.MILLISECONDS);
        battleTickTask = scheduler.scheduleAtFixedRate(() -> {
            try {
                battleTick();
            } catch (RuntimeException ignored) {
                // 對戰判定失敗不可讓排程停掉
            }
        }, BATTLE_TICK_MS, BATTLE_TICK_MS, TimeUnit.MILLISECONDS);
    }

    /** 停止心跳並關閉所有連線（伺服器關閉時）。 */
    public synchronized void shutdown() {
        if (heartbeatTask != null) {
            heartbeatTask.cancel(false);
            heartbeatTask = null;
        }
        if (subTickTask != null) {
            subTickTask.cancel(false);
            subTickTask = null;
        }
        if (battleTickTask != null) {
            battleTickTask.cancel(false);
            battleTickTask = null;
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
