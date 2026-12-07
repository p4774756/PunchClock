package com.example.server.web;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * #1360／#1466 水族箱潛水艇（純記憶體、伺服器為準）：每個 client 各開自己的一台，同時最多 {@link #MAX_SUBS} 台。
 * 座標都是相對值：nx＝x／缸寬，u＝(y－水面)／(沙地頂－水面)，速度為每秒的相對變化。
 * 自己那台超過 {@link #IDLE_MS} 沒有「操作」（pose 的 input=true）、主動交還或斷線就收起來。
 * <p>相容舊版 App（單艇模型）：快照仍帶 role／nx／u 等欄位，代表「自己那台」或最早開出的那台；
 * 新增 {@code subs} 陣列列出所有艇，只帶短代號與色號，不帶 clientId。
 */
public final class AquariumSubControl {

    /** 自己那台閒置多久沒操作就收起來。 */
    public static final long IDLE_MS = 25_000L;
    /** 同時最多幾台潛水艇。 */
    public static final int MAX_SUBS = 4;
    static final double MAX_SPEED = 3.0;

    public enum Outcome { OK, CONFLICT, FULL }

    private static final class Boat {
        final String clientId;
        final String key;
        final int slot;
        long lastInputAt;
        boolean hasPose;
        double nx;
        double u;
        double vx;
        double vy;
        int dir = 1;
        /** #1516 深度 0（最前）..1（最深）；沒送過為 0。 */
        double z;
        long poseAt;

        Boat(String clientId, String key, int slot) {
            this.clientId = clientId;
            this.key = key;
            this.slot = slot;
        }
    }

    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    /** 依開出順序；最早的一台給舊版 App 的單艇欄位用。 */
    private final Map<String, Boat> boats = new LinkedHashMap<>();
    private long releasedAt;
    private long seq;

    public AquariumSubControl() {
        this(System::currentTimeMillis);
    }

    public AquariumSubControl(LongSupplier clock) {
        this.clock = clock;
    }

    /** 最早開出的那台的 clientId（沒人開為 null）；舊單艇語意，測試與相容用。 */
    public synchronized String driver() {
        return boats.isEmpty() ? null : boats.values().iterator().next().clientId;
    }

    public synchronized boolean hasBoat(String clientId) {
        return clientId != null && boats.containsKey(clientId);
    }

    public synchronized int boatCount() {
        return boats.size();
    }

    public synchronized long seq() {
        return seq;
    }

    /**
     * 開出（或續約）自己的潛水艇。已滿 {@link #MAX_SUBS} 台回 FULL。
     * 帶了 pose 就一併更新位置。
     */
    public synchronized Outcome claim(String clientId, boolean hasNewPose, double nx, double u,
                                      double vx, double vy, int dir) {
        long now = clock.getAsLong();
        expireLocked(now);
        Boat b = boats.get(clientId);
        if (b == null) {
            b = launchLocked(clientId);
            if (b == null) {
                return Outcome.FULL;
            }
        }
        b.lastInputAt = now;
        if (hasNewPose) {
            setPose(b, nx, u, vx, vy, dir, now);
        }
        seq++;
        return Outcome.OK;
    }

    /**
     * 送來自己那台的新位置。還沒開出時只有 input=true 才等同開出（可能 FULL）；
     * 已收起後才抵達的滑行位置回 CONFLICT，不會偷偷重新開出。input=true 才重置閒置計時。
     */
    public synchronized Outcome pose(String clientId, double nx, double u, double vx, double vy, int dir, boolean input) {
        long now = clock.getAsLong();
        expireLocked(now);
        Boat b = boats.get(clientId);
        if (b == null) {
            if (!input) {
                return Outcome.CONFLICT;
            }
            b = launchLocked(clientId);
            if (b == null) {
                return Outcome.FULL;
            }
        }
        if (input) {
            b.lastInputAt = now;
        }
        setPose(b, nx, u, vx, vy, dir, now);
        seq++;
        return Outcome.OK;
    }

    /** #1516 更新自己那台的深度 z（0..1）；沒開回 false。舊版 App／網頁不送 z 時不會呼叫，維持原值。 */
    public synchronized boolean setDepth(String clientId, double z) {
        Boat b = clientId == null ? null : boats.get(clientId);
        if (b == null || Double.isNaN(z) || Double.isInfinite(z)) {
            return false;
        }
        b.z = clamp(z, 0, 1);
        return true;
    }

    /** #1468 發射魚雷等操作：自己那台的閒置計時重來；沒開回 false。 */
    public synchronized boolean touch(String clientId) {
        Boat b = clientId == null ? null : boats.get(clientId);
        if (b == null) {
            return false;
        }
        b.lastInputAt = clock.getAsLong();
        return true;
    }

    /** 收起自己的潛水艇；沒有開回 false。 */
    public synchronized boolean release(String clientId) {
        if (clientId == null || !boats.containsKey(clientId)) {
            return false;
        }
        removeLocked(clientId, clock.getAsLong());
        return true;
    }

    /** 這個 client 的連線都斷了。 */
    public synchronized boolean disconnected(String clientId) {
        return release(clientId);
    }

    /** 定期呼叫：閒置逾時的艇收起來；有狀態變動回 true。 */
    public synchronized boolean expire() {
        return expireLocked(clock.getAsLong());
    }

    private boolean expireLocked(long now) {
        List<String> idle = new ArrayList<>();
        for (Boat b : boats.values()) {
            if (now - b.lastInputAt >= IDLE_MS) {
                idle.add(b.clientId);
            }
        }
        for (String id : idle) {
            removeLocked(id, now);
        }
        return !idle.isEmpty();
    }

    private Boat launchLocked(String clientId) {
        if (boats.size() >= MAX_SUBS) {
            return null;
        }
        boolean[] used = new boolean[MAX_SUBS];
        for (Boat o : boats.values()) {
            used[o.slot] = true;
        }
        int slot = 0;
        while (slot < MAX_SUBS && used[slot]) {
            slot++;
        }
        Boat b = new Boat(clientId, newKey(), slot);
        boats.put(clientId, b);
        if (boats.size() == 1) {
            releasedAt = 0;
        }
        return b;
    }

    private String newKey() {
        String hex = "0123456789abcdef";
        while (true) {
            StringBuilder sb = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                sb.append(hex.charAt(random.nextInt(16)));
            }
            String k = sb.toString();
            boolean taken = false;
            for (Boat o : boats.values()) {
                taken |= o.key.equals(k);
            }
            if (!taken) {
                return k;
            }
        }
    }

    private void removeLocked(String clientId, long now) {
        Boat b = boats.remove(clientId);
        if (b != null && b.hasPose) {
            lastHasPose = true;
            lastNx = b.nx;
            lastU = b.u;
            lastDir = b.dir;
        }
        if (boats.isEmpty()) {
            releasedAt = now;
        }
        seq++;
    }

    private static void setPose(Boat b, double nx, double u, double vx, double vy, int dir, long now) {
        b.hasPose = true;
        b.nx = clamp(nx, 0, 1);
        b.u = clamp(u, 0, 1);
        b.vx = clamp(vx, -MAX_SPEED, MAX_SPEED);
        b.vy = clamp(vy, -MAX_SPEED, MAX_SPEED);
        b.dir = dir < 0 ? -1 : 1;
        b.poseAt = now;
    }

    private static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) {
            return lo <= 0 && hi >= 0 ? 0 : lo;
        }
        double c = Math.max(lo, Math.min(hi, v));
        return Math.round(c * 10000.0) / 10000.0;
    }

    /** 此訂閱者的角色：me（自己有開）／other（有別人在開）／free（沒人開）。舊版 App 用。 */
    public synchronized String roleFor(String clientId) {
        if (boats.isEmpty()) {
            return "free";
        }
        return clientId != null && boats.containsKey(clientId) ? "me" : "other";
    }

    /**
     * 給某個訂閱者的快照。舊欄位 role／hasPose／nx／u／vx／vy／dir／at 對應自己那台（有開時）或最早那台；
     * {@code subs} 列出每一台：id（短代號）、slot（色號 0..3）、label、mine 與位置。不含任何 clientId。
     */
    public synchronized Map<String, Object> snapshotFor(String clientId) {
        String role = roleFor(clientId);
        Boat legacy = null;
        if ("me".equals(role)) {
            legacy = boats.get(clientId);
        } else if (!boats.isEmpty()) {
            legacy = boats.values().iterator().next();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("seq", seq);
        m.put("hasPose", legacy == null ? lastHasPose : legacy.hasPose);
        m.put("nx", legacy == null ? lastNx : legacy.nx);
        m.put("u", legacy == null ? lastU : legacy.u);
        m.put("vx", legacy == null ? 0.0 : legacy.vx);
        m.put("vy", legacy == null ? 0.0 : legacy.vy);
        m.put("dir", legacy == null ? lastDir : legacy.dir);
        m.put("z", legacy == null ? 0.0 : legacy.z);
        m.put("at", legacy == null ? 0L : legacy.poseAt);
        m.put("releasedAt", boats.isEmpty() ? releasedAt : 0L);
        m.put("now", clock.getAsLong());
        m.put("idleMs", IDLE_MS);
        m.put("max", MAX_SUBS);
        List<Map<String, Object>> subs = new ArrayList<>();
        for (Boat b : boats.values()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", b.key);
            s.put("slot", b.slot);
            s.put("label", (b.slot + 1) + " 號艇");
            s.put("mine", b.clientId.equals(clientId));
            s.put("hasPose", b.hasPose);
            s.put("nx", b.nx);
            s.put("u", b.u);
            s.put("vx", b.vx);
            s.put("vy", b.vy);
            s.put("dir", b.dir);
            s.put("z", b.z);
            s.put("at", b.poseAt);
            subs.add(s);
        }
        m.put("subs", subs);
        return m;
    }

    // 最後收起那台的位置：給舊版 App 在 free 時從這裡開回停泊點。
    private boolean lastHasPose;
    private double lastNx;
    private double lastU;
    private int lastDir = 1;
}
