package com.example.server.web;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * #1360 全站唯一一艘潛水艇的駕駛權與最後位置（純記憶體、伺服器為準）。
 * 座標都是相對值：nx＝x／缸寬，u＝(y－水面)／(沙地頂－水面)，速度為每秒的相對變化。
 * 同一時間只有一位駕駛；駕駛超過 {@link #IDLE_MS} 沒有「操作」（pose 的 input=true）就自動交還，
 * 交還後各視窗依 releasedAt 從最後位置開回停泊點。
 */
public final class AquariumSubControl {

    /** 駕駛閒置多久沒操作就交還。 */
    public static final long IDLE_MS = 25_000L;
    static final double MAX_SPEED = 3.0;

    public enum Outcome { OK, CONFLICT }

    private final LongSupplier clock;
    private String driver;
    private long lastInputAt;
    private boolean hasPose;
    private double nx;
    private double u;
    private double vx;
    private double vy;
    private int dir = 1;
    private long poseAt;
    private long releasedAt;
    private long seq;

    public AquariumSubControl() {
        this(System::currentTimeMillis);
    }

    public AquariumSubControl(LongSupplier clock) {
        this.clock = clock;
    }

    /** 目前駕駛 clientId（沒人開為 null）。 */
    public synchronized String driver() {
        return driver;
    }

    public synchronized long seq() {
        return seq;
    }

    /**
     * 領取駕駛權。沒人開（或對方已閒置逾時）才成功；本來就是自己開則續約。
     * 帶了 pose 就一併更新位置（接手時從目前位置開始）。
     */
    public synchronized Outcome claim(String clientId, boolean hasNewPose, double nx, double u,
                                      double vx, double vy, int dir) {
        long now = clock.getAsLong();
        expireLocked(now);
        if (driver != null && !driver.equals(clientId)) {
            return Outcome.CONFLICT;
        }
        driver = clientId;
        lastInputAt = now;
        releasedAt = 0;
        if (hasNewPose) {
            setPose(nx, u, vx, vy, dir, now);
        }
        seq++;
        return Outcome.OK;
    }

    /**
     * 駕駛送來新位置。沒人開時只有 input=true 才等同領取；別人在開（或已交還）則 CONFLICT。
     * input=true 才會重置閒置計時（滑行中的位置更新不算操作）。
     */
    public synchronized Outcome pose(String clientId, double nx, double u, double vx, double vy, int dir, boolean input) {
        long now = clock.getAsLong();
        expireLocked(now);
        if (driver != null && !driver.equals(clientId)) {
            return Outcome.CONFLICT;
        }
        if (driver == null) {
            if (!input) {
                // 已交還後才抵達的滑行位置不能偷偷重新領取
                return Outcome.CONFLICT;
            }
            driver = clientId;
            releasedAt = 0;
        }
        if (input) {
            lastInputAt = now;
        }
        setPose(nx, u, vx, vy, dir, now);
        seq++;
        return Outcome.OK;
    }

    /** 駕駛主動交還（離開、關分頁）；不是駕駛者回 false。 */
    public synchronized boolean release(String clientId) {
        if (driver == null || !driver.equals(clientId)) {
            return false;
        }
        releaseLocked(clock.getAsLong());
        return true;
    }

    /** 駕駛連線斷了（所有 SSE 都關閉）。 */
    public synchronized boolean disconnected(String clientId) {
        return release(clientId);
    }

    /** 定期呼叫：閒置逾時就交還；有狀態變動回 true。 */
    public synchronized boolean expire() {
        return expireLocked(clock.getAsLong());
    }

    private boolean expireLocked(long now) {
        if (driver != null && now - lastInputAt >= IDLE_MS) {
            releaseLocked(now);
            return true;
        }
        return false;
    }

    private void releaseLocked(long now) {
        driver = null;
        releasedAt = now;
        vx = 0;
        vy = 0;
        seq++;
    }

    private void setPose(double nx, double u, double vx, double vy, int dir, long now) {
        this.hasPose = true;
        this.nx = clamp(nx, 0, 1);
        this.u = clamp(u, 0, 1);
        this.vx = clamp(vx, -MAX_SPEED, MAX_SPEED);
        this.vy = clamp(vy, -MAX_SPEED, MAX_SPEED);
        this.dir = dir < 0 ? -1 : 1;
        this.poseAt = now;
    }

    private static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) {
            return lo <= 0 && hi >= 0 ? 0 : lo;
        }
        double c = Math.max(lo, Math.min(hi, v));
        return Math.round(c * 10000.0) / 10000.0;
    }

    /**
     * 給某個訂閱者的快照；role＝me（你是駕駛）／other（別人在開）／free（沒人開）。
     * 不含任何 clientId。
     */
    public synchronized Map<String, Object> snapshot(String role) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("seq", seq);
        m.put("hasPose", hasPose);
        m.put("nx", nx);
        m.put("u", u);
        m.put("vx", vx);
        m.put("vy", vy);
        m.put("dir", dir);
        m.put("at", poseAt);
        m.put("releasedAt", releasedAt);
        m.put("now", clock.getAsLong());
        m.put("idleMs", IDLE_MS);
        return m;
    }

    /** 此訂閱者相對於目前駕駛的角色。 */
    public synchronized String roleFor(String clientId) {
        if (driver == null) {
            return "free";
        }
        return driver.equals(clientId) ? "me" : "other";
    }
}
