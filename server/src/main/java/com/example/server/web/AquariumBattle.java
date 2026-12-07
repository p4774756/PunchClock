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
 *   <li>#1517 撿道具：缸裡每 25–40 秒冒一顆發光道具泡泡（同時最多 2 顆、20 秒沒人撿就破），
 *       艇碰到就撿起（一次一種），按 F 使用：雷射、追蹤泡泡、水雷、聲納、護盾。</li>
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
    /** #1516 景深：前後深度差超過這個就擦身而過（與 App 的 AquariumZ.HIT_GATE 一致）。 */
    static final double HIT_DZ = 0.3;
    /** 位置外插最多用多久（毫秒），避免舊位置被推太遠。 */
    static final long EXTRAPOLATE_MS = 400L;
    /** 場上最多幾顆伺服器魚雷（每人另受發射限速）。 */
    static final int MAX_TORPEDOES = 32;
    static final ZoneId ZONE = ZoneId.of("Asia/Taipei");

    // ---------------------------------------------------------------- #1517 道具
    static final String LASER = "laser";
    static final String HOMING = "homing";
    static final String MINE = "mine";
    static final String SONAR = "sonar";
    static final String SHIELD = "shield";
    static final List<String> KINDS = java.util.Collections.unmodifiableList(
            java.util.Arrays.asList(LASER, HOMING, MINE, SONAR, SHIELD));
    static final long SPAWN_MIN_MS = 25_000L;
    static final long SPAWN_MAX_MS = 40_000L;
    static final long ITEM_LIFE_MS = 20_000L;
    static final int MAX_ITEMS = 2;
    static final double PICK_DX = 0.05;
    /** #1516 追蹤泡泡每秒最多調整的深度。 */
    static final double HOMING_DEPTH_RATE = 0.5;
    /** #1516 聲納前後範圍比魚雷寬一點。 */
    static final double SONAR_DZ = 0.35;
    static final double PICK_DU = 0.12;
    /** 道具泡泡上下漂的幅度（u）與頻率（每秒弧度）。 */
    static final double ITEM_BOB = 0.03;
    static final double ITEM_BOB_RATE = 1.5;
    /** 雷射：蓄力多久才射得出去、扣血。 */
    static final long LASER_CHARGE_MS = 900L;
    static final long LASER_CHARGE_MAX_MS = 6_000L;
    static final int LASER_DAMAGE = 2;
    /** 追蹤泡泡：速度（缸寬／秒）、轉向率、射程、扣血（半格）、每發間隔。 */
    static final double HOMING_SPEED = 0.10;
    static final double HOMING_TURN = 2.2;
    static final long HOMING_LIFE_MS = 5_000L;
    static final int HOMING_DAMAGE = 1;
    static final long HOMING_GAP_MS = 500L;
    /** u 軸換成跟 nx 同尺度的比例（缸大約寬 2.2 倍於可游高度）。 */
    static final double U_SCALE = 0.45;
    /** 水雷：每人場上最多幾顆、多久自爆、扣血。 */
    static final int MINES_PER_OWNER = 2;
    static final long MINE_LIFE_MS = 30_000L;
    static final int MINE_DAMAGE = 2;
    static final double MINE_BOB = 0.02;
    /** 聲納：影響範圍（nx／u）與失控時間。 */
    static final double SONAR_DX = 0.16;
    static final double SONAR_DU = 0.30;
    static final long SONAR_STUN_MS = 500L;
    /** 護盾持續多久（擋下一次傷害就破）。 */
    static final long SHIELD_MS = 8_000L;
    /** 用道具的最短間隔（防洗版；伺服器另有每秒限速）。 */
    static final long USE_GAP_MS = 300L;

    static int chargesOf(String kind) {
        if (HOMING.equals(kind)) {
            return 3;
        }
        if (MINE.equals(kind)) {
            return 2;
        }
        return 1;
    }

    /** 一台艇的對戰狀態（掛在 AquariumSubControl.Boat 上）。 */
    static final class Fighter {
        int hp = MAX_HP;
        long invulUntil;
        long sunkAt;
        boolean peace;
        /** #1517 手上的道具（null＝沒有）與剩餘次數。 */
        String item;
        int charges;
        /** 雷射蓄力開始時間（0＝沒在蓄力）。 */
        long chargeAt;
        long shieldUntil;
        long stunUntil;
        long lastUseAt = Long.MIN_VALUE / 2;

        void dropItem() {
            item = null;
            charges = 0;
            chargeAt = 0;
        }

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

        /** 艇頭方向（-1／1）。 */
        int dir();

        /** #1516 深度 z（0 前、1 深）。 */
        default double z() {
            return 0;
        }
    }

    /** #1516 兩個深度是否夠近、算同一層（任一方不知道深度時當作同層）。 */
    static boolean sameDepth(double a, double b) {
        return !Double.isFinite(a) || !Double.isFinite(b) || Math.abs(a - b) <= HIT_DZ;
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

    /** #1517 缸裡漂的道具泡泡。 */
    static final class Item {
        final String id;
        final String kind;
        final double nx;
        final double u;
        final long at;

        Item(String id, String kind, double nx, double u, long at) {
            this.id = id;
            this.kind = kind;
            this.nx = nx;
            this.u = u;
            this.at = at;
        }

        double uAt(long now) {
            return u + ITEM_BOB * Math.sin((now - at) / 1000.0 * ITEM_BOB_RATE);
        }
    }

    static final class Homing {
        final String id;
        final String shooter;
        final String shooterKey;
        double nx;
        double u;
        double dx;
        double du;
        final long firedAt;
        long lastStep;
        /** #1516 深度，會慢慢對準目標的深度。 */
        double z = Double.NaN;

        Homing(String id, String shooter, String shooterKey, double nx, double u, int dir, long now) {
            this.id = id;
            this.shooter = shooter;
            this.shooterKey = shooterKey;
            this.nx = nx;
            this.u = u;
            this.dx = dir;
            this.du = 0;
            this.firedAt = now;
            this.lastStep = now;
        }
    }

    static final class Mine {
        final String id;
        final String owner;
        final String ownerKey;
        final double nx;
        final double u;
        final long at;
        /** #1516 放下時的深度。 */
        double z = Double.NaN;

        Mine(String id, String owner, String ownerKey, double nx, double u, long at) {
            this.id = id;
            this.owner = owner;
            this.ownerKey = ownerKey;
            this.nx = nx;
            this.u = u;
            this.at = at;
        }

        double uAt(long now) {
            return u + MINE_BOB * Math.sin((now - at) / 1000.0 * 1.1);
        }
    }

    private final List<Torpedo> torpedoes = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final List<Homing> homings = new ArrayList<>();
    private final List<Mine> mines = new ArrayList<>();
    private final java.util.Random random;
    private long nextSpawnAt;
    private long objectSeq;

    AquariumBattle() {
        this(new java.security.SecureRandom());
    }

    AquariumBattle(java.util.Random random) {
        this.random = random;
    }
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
        if (!torpedoes.isEmpty() || !items.isEmpty() || !homings.isEmpty() || !mines.isEmpty()) {
            return false;
        }
        boolean any = false;
        for (Target t : boats) {
            any = true;
            if (t.fighter().sunk()) {
                return false;
            }
        }
        // 有艇在缸裡就要排道具生成
        return !any && nextSpawnAt == 0;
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
                events.add(damage(b, TORPEDO_DAMAGE, t.shooter, t.shooterKey, "torpedo", t.dir, tnx, t.u, now));
                break;
            }
        }
        stepItems(boats, now, events);
        stepHoming(boats, now, events);
        stepMines(boats, now, events);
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

    /** 某人切換和平模式：打開時也把自己射出的魚雷、追蹤泡泡、水雷與手上道具收掉（和平模式撿不到道具）。 */
    void setPeace(String clientId, Fighter f, boolean on) {
        f.peace = on;
        if (on) {
            removed(clientId);
            f.dropItem();
            f.shieldUntil = 0;
        }
    }

    /** 艇收起時清掉它的魚雷、追蹤泡泡與水雷（計分保留到今天結束）。 */
    void removed(String clientId) {
        torpedoes.removeIf(t -> t.shooter.equals(clientId));
        homings.removeIf(h -> h.shooter.equals(clientId));
        mines.removeIf(m -> m.owner.equals(clientId));
    }

    // ---------------------------------------------------------------- #1517 傷害、道具

    /**
     * 對一台艇造成傷害（半格）並回傳 hit 事件：護盾先擋一次、無敵中只震開；歸零就沉沒並幫攻擊者記一分。
     */
    private Map<String, Object> damage(Target b, int amount, String byClient, String byKey, String weapon, int dir,
                                       double nx, double u, long now) {
        Fighter f = b.fighter();
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "hit");
        e.put("id", b.key());
        e.put("by", byKey);
        e.put("weapon", weapon);
        e.put("dir", dir < 0 ? -1 : 1);
        e.put("nx", round(nx));
        e.put("u", round(u));
        boolean blocked = now < f.shieldUntil;
        boolean damaged = !blocked && now >= f.invulUntil;
        if (blocked) {
            f.shieldUntil = 0;
        } else if (damaged) {
            f.hp = Math.max(0, f.hp - amount);
            f.invulUntil = now + INVULN_MS;
            if (f.hp == 0) {
                f.sunkAt = now;
                f.dropItem();
                f.shieldUntil = 0;
                sinks.merge(byClient, 1, Integer::sum);
            }
        }
        e.put("blocked", blocked);
        e.put("damaged", damaged);
        e.put("hp", f.hp);
        e.put("sunk", f.sunk());
        return e;
    }

    private static boolean hittable(Target b, String exceptClient) {
        Fighter f = b.fighter();
        return !b.clientId().equals(exceptClient) && !f.peace && !f.sunk();
    }

    private String nextId(String prefix) {
        objectSeq++;
        return prefix + Long.toString(objectSeq, 36);
    }

    private void scheduleSpawn(long now) {
        nextSpawnAt = now + SPAWN_MIN_MS + (long) (random.nextDouble() * (SPAWN_MAX_MS - SPAWN_MIN_MS));
    }

    private void stepItems(Iterable<? extends Target> boats, long now, List<Map<String, Object>> events) {
        boolean anyBoat = boats.iterator().hasNext();
        for (Iterator<Item> it = items.iterator(); it.hasNext(); ) {
            Item item = it.next();
            if (now - item.at >= ITEM_LIFE_MS) {
                it.remove();
                events.add(objectEvent("item_pop", item.id, item.nx, item.uAt(now)));
            }
        }
        if (!anyBoat) {
            nextSpawnAt = 0;
            return;
        }
        if (nextSpawnAt == 0) {
            scheduleSpawn(now);
        } else if (now >= nextSpawnAt) {
            if (items.size() < MAX_ITEMS) {
                String kind = KINDS.get(random.nextInt(KINDS.size()));
                Item item = new Item(nextId("i"), kind, round(0.15 + random.nextDouble() * 0.7),
                        round(0.15 + random.nextDouble() * 0.6), now);
                items.add(item);
                Map<String, Object> e = objectEvent("item_spawn", item.id, item.nx, item.u);
                e.put("kind", kind);
                events.add(e);
            }
            scheduleSpawn(now);
        }
        // 撿起：碰到就撿（一次一種；和平、沉沒、手上有道具的撿不到）
        for (Iterator<Item> it = items.iterator(); it.hasNext(); ) {
            Item item = it.next();
            double iu = item.uAt(now);
            for (Target b : boats) {
                Fighter f = b.fighter();
                if (f.peace || f.sunk() || f.item != null) {
                    continue;
                }
                double[] p = b.positionAt(now);
                if (p == null || Math.abs(p[0] - item.nx) > PICK_DX || Math.abs(p[1] - iu) > PICK_DU) {
                    continue;
                }
                f.item = item.kind;
                f.charges = chargesOf(item.kind);
                f.chargeAt = 0;
                it.remove();
                Map<String, Object> e = objectEvent("item_pick", item.id, item.nx, iu);
                e.put("by", b.key());
                e.put("kind", item.kind);
                e.put("charges", f.charges);
                events.add(e);
                break;
            }
        }
    }

    private void stepHoming(Iterable<? extends Target> boats, long now, List<Map<String, Object>> events) {
        for (Iterator<Homing> it = homings.iterator(); it.hasNext(); ) {
            Homing h = it.next();
            double dt = Math.max(0, now - h.lastStep) / 1000.0;
            h.lastStep = now;
            if (now - h.firedAt >= HOMING_LIFE_MS) {
                it.remove();
                events.add(objectEvent("homing_pop", h.id, h.nx, h.u));
                continue;
            }
            // 轉向最近的非和平艇（u 換成同尺度距離）
            Target best = null;
            double bd = Double.MAX_VALUE;
            double[] bp = null;
            for (Target b : boats) {
                if (!hittable(b, h.shooter)) {
                    continue;
                }
                double[] p = b.positionAt(now);
                if (p == null) {
                    continue;
                }
                double d = Math.hypot(p[0] - h.nx, (p[1] - h.u) * U_SCALE);
                if (d < bd) {
                    bd = d;
                    best = b;
                    bp = p;
                }
            }
            if (best != null) {
                double bz = best.z();
                if (!Double.isNaN(h.z) && !Double.isNaN(bz)) {
                    double step = HOMING_DEPTH_RATE * dt;
                    h.z += Math.max(-step, Math.min(step, bz - h.z));
                }
                double tx = bp[0] - h.nx;
                double tu = (bp[1] - h.u) * U_SCALE;
                double tl = Math.max(1e-6, Math.hypot(tx, tu));
                double k = Math.min(1, HOMING_TURN * dt);
                h.dx += (tx / tl - h.dx) * k;
                h.du += (tu / tl - h.du) * k;
                double l = Math.max(1e-6, Math.hypot(h.dx, h.du));
                h.dx /= l;
                h.du /= l;
            }
            h.nx += h.dx * HOMING_SPEED * dt;
            h.u += h.du * HOMING_SPEED * dt / U_SCALE;
            if (h.nx < 0 || h.nx > 1 || h.u < 0 || h.u > 1) {
                it.remove();
                events.add(objectEvent("homing_pop", h.id, clamp01(h.nx), clamp01(h.u)));
                continue;
            }
            if (now - h.firedAt < TORPEDO_ARM_MS) {
                continue;
            }
            for (Target b : boats) {
                if (!hittable(b, h.shooter)) {
                    continue;
                }
                double[] p = b.positionAt(now);
                if (p != null && Math.abs(p[0] - h.nx) <= HIT_DX && Math.abs(p[1] - h.u) <= HIT_DU
                        && sameDepth(h.z, b.z())) {
                    it.remove();
                    Map<String, Object> e = damage(b, HOMING_DAMAGE, h.shooter, h.shooterKey, HOMING,
                            h.dx < 0 ? -1 : 1, h.nx, h.u, now);
                    e.put("obj", h.id);
                    events.add(e);
                    break;
                }
            }
        }
    }

    private void stepMines(Iterable<? extends Target> boats, long now, List<Map<String, Object>> events) {
        for (Iterator<Mine> it = mines.iterator(); it.hasNext(); ) {
            Mine m = it.next();
            double mu = m.uAt(now);
            if (now - m.at >= MINE_LIFE_MS) {
                it.remove();
                events.add(objectEvent("mine_pop", m.id, m.nx, mu));
                continue;
            }
            for (Target b : boats) {
                if (!hittable(b, m.owner)) {
                    continue;
                }
                double[] p = b.positionAt(now);
                if (p != null && Math.abs(p[0] - m.nx) <= HIT_DX && Math.abs(p[1] - mu) <= HIT_DU
                        && sameDepth(m.z, b.z())) {
                    it.remove();
                    Map<String, Object> e = damage(b, MINE_DAMAGE, m.owner, m.ownerKey, MINE, p[0] >= m.nx ? 1 : -1,
                            m.nx, mu, now);
                    e.put("obj", m.id);
                    events.add(e);
                    break;
                }
            }
        }
    }

    /** 用道具的結果。 */
    enum Use { OK, NO_ITEM, TOO_SOON, PEACE, SUNK, NOT_CHARGED }

    /**
     * 按下（press）或放開（release）F。雷射：按下開始蓄力（廣播 charge），放開時蓄滿 0.9 秒才射，沒蓄滿就取消；
     * 其他道具按下就用。事件加進 events。
     */
    Use use(Target self, Iterable<? extends Target> boats, boolean press, long now, List<Map<String, Object>> events) {
        Fighter f = self.fighter();
        if (f.sunk()) {
            return Use.SUNK;
        }
        if (f.peace) {
            return Use.PEACE;
        }
        if (f.item == null) {
            return Use.NO_ITEM;
        }
        double[] p = self.positionAt(now);
        if (p == null) {
            return Use.NO_ITEM;
        }
        int dir = self.dir() < 0 ? -1 : 1;
        if (LASER.equals(f.item)) {
            if (press) {
                if (f.chargeAt != 0 && now - f.chargeAt < LASER_CHARGE_MAX_MS) {
                    return Use.OK;
                }
                f.chargeAt = now;
                Map<String, Object> e = objectEvent("charge", self.key(), p[0], p[1]);
                e.put("dir", dir);
                events.add(e);
                return Use.OK;
            }
            if (f.chargeAt == 0) {
                return Use.NOT_CHARGED;
            }
            long held = now - f.chargeAt;
            f.chargeAt = 0;
            if (held < LASER_CHARGE_MS || held > LASER_CHARGE_MAX_MS) {
                events.add(objectEvent("charge_cancel", self.key(), p[0], p[1]));
                return Use.NOT_CHARGED;
            }
            Map<String, Object> beam = objectEvent("laser", self.key(), p[0], p[1]);
            beam.put("dir", dir);
            putZ(beam, self.z());
            events.add(beam);
            for (Target b : boats) {
                if (!hittable(b, self.clientId())) {
                    continue;
                }
                double[] q = b.positionAt(now);
                if (q != null && Math.abs(q[1] - p[1]) <= HIT_DU && (q[0] - p[0]) * dir > 0
                        && sameDepth(self.z(), b.z())) {
                    events.add(damage(b, LASER_DAMAGE, self.clientId(), self.key(), LASER, dir, q[0], p[1], now));
                }
            }
            consume(f);
            f.lastUseAt = now;
            return Use.OK;
        }
        if (!press) {
            return Use.OK;
        }
        long gap = HOMING.equals(f.item) ? HOMING_GAP_MS : USE_GAP_MS;
        if (now - f.lastUseAt < gap) {
            return Use.TOO_SOON;
        }
        f.lastUseAt = now;
        String kind = f.item;
        switch (kind) {
            case HOMING: {
                Homing h = new Homing(nextId("h"), self.clientId(), self.key(), clamp01(p[0] + dir * NOSE), p[1], dir, now);
                h.z = self.z();
                homings.add(h);
                Map<String, Object> e = objectEvent("homing", h.id, h.nx, h.u);
                e.put("by", self.key());
                putZ(e, h.z);
                e.put("dir", dir);
                events.add(e);
                break;
            }
            case MINE: {
                int mine = 0;
                for (Mine m : mines) {
                    if (m.owner.equals(self.clientId())) {
                        mine++;
                    }
                }
                if (mine >= MINES_PER_OWNER) {
                    // 場上已經 2 顆：最舊的那顆先自爆
                    for (Iterator<Mine> it = mines.iterator(); it.hasNext(); ) {
                        Mine m = it.next();
                        if (m.owner.equals(self.clientId())) {
                            it.remove();
                            events.add(objectEvent("mine_pop", m.id, m.nx, m.uAt(now)));
                            break;
                        }
                    }
                }
                Mine m = new Mine(nextId("m"), self.clientId(), self.key(), round(p[0]), round(p[1]), now);
                m.z = self.z();
                mines.add(m);
                Map<String, Object> e = objectEvent("mine", m.id, m.nx, m.u);
                e.put("by", self.key());
                putZ(e, m.z);
                events.add(e);
                break;
            }
            case SONAR: {
                Map<String, Object> e = objectEvent("sonar", self.key(), p[0], p[1]);
                List<String> pushed = new ArrayList<>();
                for (Target b : boats) {
                    if (!hittable(b, self.clientId())) {
                        continue;
                    }
                    double[] q = b.positionAt(now);
                    if (q != null && Math.abs(q[0] - p[0]) <= SONAR_DX && Math.abs(q[1] - p[1]) <= SONAR_DU
                        && Math.abs(self.z() - b.z()) <= SONAR_DZ) {
                        b.fighter().stunUntil = now + SONAR_STUN_MS;
                        pushed.add(b.key());
                    }
                }
                e.put("pushed", pushed);
                events.add(e);
                break;
            }
            case SHIELD: {
                f.shieldUntil = now + SHIELD_MS;
                events.add(objectEvent("shield", self.key(), p[0], p[1]));
                break;
            }
            default:
                break;
        }
        consume(f);
        return Use.OK;
    }

    private static void consume(Fighter f) {
        f.charges--;
        if (f.charges <= 0) {
            f.dropItem();
        }
    }

    /** #1516 事件附上發射那台的深度（App 用來畫在對的景深層）。 */
    static void putZ(Map<String, Object> e, double z) {
        if (Double.isFinite(z)) {
            e.put("z", round(clamp01(z)));
        }
    }

    private static Map<String, Object> objectEvent(String type, String id, double nx, double u) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", type);
        e.put("id", id);
        e.put("nx", round(clamp01(nx)));
        e.put("u", round(clamp01(u)));
        return e;
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** 快照頂層的場上物件：道具泡泡、水雷、追蹤泡泡（目前位置）。 */
    Map<String, Object> objects(long now) {
        Map<String, Object> o = new LinkedHashMap<>();
        List<Map<String, Object>> it = new ArrayList<>();
        for (Item i : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", i.id);
            m.put("kind", i.kind);
            m.put("nx", i.nx);
            m.put("u", round(i.uAt(now)));
            m.put("ageMs", now - i.at);
            it.add(m);
        }
        o.put("items", it);
        List<Map<String, Object>> ms = new ArrayList<>();
        for (Mine mine : mines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", mine.id);
            m.put("by", mine.ownerKey);
            m.put("nx", mine.nx);
            m.put("u", round(mine.uAt(now)));
            m.put("ageMs", now - mine.at);
            ms.add(m);
        }
        o.put("mines", ms);
        List<Map<String, Object>> hs = new ArrayList<>();
        for (Homing h : homings) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", h.id);
            m.put("by", h.shooterKey);
            m.put("nx", round(h.nx));
            m.put("u", round(h.u));
            m.put("dx", round(h.dx));
            m.put("du", round(h.du));
            hs.add(m);
        }
        o.put("homing", hs);
        return o;
    }

    /** 測試用。 */
    List<Item> itemsForTests() {
        return items;
    }

    void spawnForTests(String kind, double nx, double u, long now) {
        items.add(new Item(nextId("i"), kind, nx, u, now));
    }

    int minesForTests() {
        return mines.size();
    }

    int homingForTests() {
        return homings.size();
    }

    long nextSpawnAtForTests() {
        return nextSpawnAt;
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
        s.put("item", f.item);
        s.put("charges", f.charges);
        s.put("charging", f.chargeAt != 0);
        s.put("shield", now < f.shieldUntil);
        s.put("stunned", now < f.stunUntil);
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
