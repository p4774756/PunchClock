package com.example.server.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #1513 潛水艇輕鬆對戰（純邏輯、伺服器為準，由 {@link AquariumSubControl} 在同一把鎖裡呼叫）。
 * <ul>
 *   <li>血量以「半格」計：{@link #MAX_HP} = 6（顯示成 3 顆心），泡泡魚雷扣 {@link #TORPEDO_DAMAGE}（1 顆心）。</li>
 *   <li>被打中後 {@link #INVULN_MS} 無敵；歸零就沉沒，{@link #RESPAWN_MS} 後在缸邊重生並補滿。</li>
 *   <li>魚雷在伺服器上以相對座標直線飛行並判定命中（客戶端畫面只是演出），不看魚：打到魚永遠只嚇散。</li>
 *   <li>和平模式：打不到別人也不會被打。</li>
 *   <li>計分只記「今天」（Asia/Taipei）每個人擊沉幾次，隔天歸零。</li>
 * </ul>
 */
final class AquariumBattle {

    static final int MAX_HP = 6;
    static final int TORPEDO_DAMAGE = 2;
    static final long INVULN_MS = 1_000L;
    static final long RESPAWN_MS = 5_000L;
    /** 魚雷速度（缸寬／秒）、射程與發射後多久才會打中人。 */
    static final double TORPEDO_SPEED = 0.18;
    static final long TORPEDO_LIFE_MS = 2_400L;
    static final long TORPEDO_ARM_MS = 180L;
    /** 魚雷從艇鼻射出的位移（缸寬）。 */
    static final double NOSE = 0.03;
    /** 命中判定框（相對座標）。 */
    static final double HIT_DX = 0.035;
    static final double HIT_DU = 0.09;
    /** #1516 景深：前後深度差超過這個就擦身而過（缸分前中後三層，約一層的寬度）。 */
    static final double HIT_DZ = 0.2;
    /** 位置外插最多用多久（毫秒），避免舊位置被推太遠。 */
    static final long EXTRAPOLATE_MS = 400L;
    /** 場上最多幾顆伺服器魚雷（每人另受發射限速）。 */
    static final int MAX_TORPEDOES = 32;
    static final ZoneId ZONE = ZoneId.of("Asia/Taipei");

    /** 一台艇的對戰狀態（掛在 AquariumSubControl.Boat 上）。 */
    static final class Fighter {
        int hp = MAX_HP;
        long invulUntil;
        long sunkAt;
        boolean peace;

        boolean sunk() {
            return sunkAt > 0;
        }
    }

    /** 命中判定要知道的艇位置（相對座標）。 */
    interface Target {
        String clientId();

        String key();

        Fighter fighter();

        /** 外插到 now 的位置：[nx, u]；還沒有位置回 null。 */
        double[] positionAt(long now);

        /** #1516 深度 z（0 前、1 深）。 */
        default double z() {
            return 0;
        }
    }

    /** #1516 兩個深度是否夠近、算同一層（任一方不知道深度時當作同層）。 */
    static boolean sameDepth(double a, double b) {
        return Double.isNaN(a) || Double.isNaN(b) || Math.abs(a - b) <= HIT_DZ;
    }

    static final class Torpedo {
        final String shooter;
        final String shooterKey;
        final double nx0;
        final double u;
        final int dir;
        final long firedAt;
        /** #1516 發射時的深度。 */
        double z = Double.NaN;

        Torpedo(String shooter, String shooterKey, double nx0, double u, int dir, long firedAt) {
            this.shooter = shooter;
            this.shooterKey = shooterKey;
            this.nx0 = nx0;
            this.u = u;
            this.dir = dir;
            this.firedAt = firedAt;
        }

        double nxAt(long now) {
            return nx0 + dir * TORPEDO_SPEED * (now - firedAt) / 1000.0;
        }
    }

    private final List<Torpedo> torpedoes = new ArrayList<>();
    private final Map<String, Integer> sinks = new LinkedHashMap<>();
    private LocalDate scoreDay;

    /** 發射一顆伺服器魚雷（和平模式或沉沒中不算，回 false；畫面演出照常由呼叫端廣播）。 */
    boolean fire(String clientId, String key, Fighter f, double nx, double u, int dir, long now) {
        return fire(clientId, key, f, nx, u, dir, Double.NaN, now);
    }

    /** 同上，帶發射那台的深度 z（#1516：只打得到前後差不多深的艇）。 */
    boolean fire(String clientId, String key, Fighter f, double nx, double u, int dir, double z, long now) {
        if (f == null || f.peace || f.sunk()) {
            return false;
        }
        if (torpedoes.size() >= MAX_TORPEDOES) {
            torpedoes.remove(0);
        }
        int d = dir < 0 ? -1 : 1;
        Torpedo t = new Torpedo(clientId, key, nx + d * NOSE, u, d, now);
        t.z = z;
        torpedoes.add(t);
        return true;
    }

    int liveTorpedoes() {
        return torpedoes.size();
    }

    boolean idle(Iterable<? extends Target> boats) {
        if (!torpedoes.isEmpty()) {
            return false;
        }
        for (Target t : boats) {
            if (t.fighter().sunk()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 推進魚雷、判定命中、處理重生。回傳要廣播的事件（type=hit／respawn），沒事回空清單。
     */
    List<Map<String, Object>> tick(Iterable<? extends Target> boats, long now) {
        rollDay(now);
        List<Map<String, Object>> events = new ArrayList<>();
        for (Iterator<Torpedo> it = torpedoes.iterator(); it.hasNext(); ) {
            Torpedo t = it.next();
            long age = now - t.firedAt;
            double tnx = t.nxAt(now);
            if (age >= TORPEDO_LIFE_MS || tnx < 0 || tnx > 1) {
                it.remove();
                continue;
            }
            if (age < TORPEDO_ARM_MS) {
                continue;
            }
            for (Target b : boats) {
                if (b.clientId().equals(t.shooter)) {
                    continue;
                }
                Fighter f = b.fighter();
                if (f.peace || f.sunk()) {
                    continue;
                }
                double[] p = b.positionAt(now);
                if (p == null || Math.abs(p[0] - tnx) > HIT_DX || Math.abs(p[1] - t.u) > HIT_DU
                        || !sameDepth(t.z, b.z())) {
                    continue;
                }
                // 打中了：無敵中只演出震開，不扣血
                it.remove();
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("type", "hit");
                e.put("id", b.key());
                e.put("by", t.shooterKey);
                e.put("dir", t.dir);
                e.put("nx", round(tnx));
                e.put("u", round(t.u));
                boolean damaged = now >= f.invulUntil;
                if (damaged) {
                    f.hp = Math.max(0, f.hp - TORPEDO_DAMAGE);
                    f.invulUntil = now + INVULN_MS;
                    if (f.hp == 0) {
                        f.sunkAt = now;
                        sinks.merge(t.shooter, 1, Integer::sum);
                    }
                }
                e.put("damaged", damaged);
                e.put("hp", f.hp);
                e.put("sunk", f.sunk());
                events.add(e);
                break;
            }
        }
        for (Target b : boats) {
            Fighter f = b.fighter();
            if (f.sunk() && now - f.sunkAt >= RESPAWN_MS) {
                f.sunkAt = 0;
                f.hp = MAX_HP;
                f.invulUntil = now + INVULN_MS;
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("type", "respawn");
                e.put("id", b.key());
                e.put("hp", f.hp);
                events.add(e);
            }
        }
        return events;
    }

    /** 某人切換和平模式：打開時也把自己射出的魚雷收掉。 */
    void setPeace(String clientId, Fighter f, boolean on) {
        f.peace = on;
        if (on) {
            torpedoes.removeIf(t -> t.shooter.equals(clientId));
        }
    }

    /** 艇收起時清掉它的魚雷（計分保留到今天結束）。 */
    void removed(String clientId) {
        torpedoes.removeIf(t -> t.shooter.equals(clientId));
    }

    int sinksOf(String clientId, long now) {
        rollDay(now);
        Integer n = sinks.get(clientId);
        return n == null ? 0 : n;
    }

    private void rollDay(long now) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate();
        if (!today.equals(scoreDay)) {
            scoreDay = today;
            sinks.clear();
        }
    }

    /** 快照裡每台艇要帶的對戰欄位。 */
    static void putFighter(Map<String, Object> s, Fighter f, long now) {
        s.put("hp", f.hp);
        s.put("maxHp", MAX_HP);
        s.put("peace", f.peace);
        s.put("sunk", f.sunk());
        s.put("invul", !f.sunk() && now < f.invulUntil);
        s.put("respawnMs", f.sunk() ? Math.max(0, RESPAWN_MS - (now - f.sunkAt)) : 0L);
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
