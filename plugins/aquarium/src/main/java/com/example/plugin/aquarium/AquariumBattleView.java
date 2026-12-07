package com.example.plugin.aquarium;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * #1513 潛水艇對戰的客戶端演出（純邏輯，不碰 Swing 與網路）。命中、扣血、擊沉、重生、計分都以伺服器為準：
 * 這裡只把快照裡的血量／和平／沉沒狀態套到畫面上的艇，並把伺服器的 battle 事件演成震開、爆泡、翻覆下沉。
 * 打到魚一律只嚇散（魚雷穿過魚繼續飛，見 {@link AquariumSim#setBattle}）。
 */
final class AquariumBattleView {

    /** 伺服器魚雷速度（缸寬／秒），本機畫面同速，看到的命中位置才對得上。 */
    static final double TORPEDO_SPEED_NORM = 0.18;
    /** 沉沒時往下沉的速度（缸格／秒）與冒泡間隔。 */
    static final double SINK_SPEED = 9;
    static final double SINK_BUBBLE_S = 0.25;
    /** 命中時找最近魚雷的距離（缸格）。 */
    static final double POP_RADIUS = 40;

    private double sinkBubbleClock;

    // ---------------------------------------------------------------- #1517 道具演出
    /** 伺服器追蹤泡泡速度（缸寬／秒）與 u 軸比例，本機同速內插。 */
    static final double HOMING_SPEED_NORM = 0.10;
    static final double U_SCALE = 0.45;
    static final double LASER_FLASH_S = 0.35;
    static final double SONAR_S = 0.6;
    static final double STUN_S = 0.5;

    /** 畫面上的一個場上物件（缸格座標）。 */
    static final class Thing {
        final String id;
        final String kind;
        final String by;
        double x;
        double y;
        double dx;
        double du;
        double age;

        Thing(String id, String kind, String by, double x, double y) {
            this.id = id;
            this.kind = kind;
            this.by = by;
            this.x = x;
            this.y = y;
        }
    }

    /** 雷射光束／聲納波紋等短暫特效。 */
    static final class Fx {
        final String type;
        final double x;
        final double y;
        final int dir;
        double t;
        final double life;

        Fx(String type, double x, double y, int dir, double life) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.dir = dir;
            this.life = life;
        }
    }

    final java.util.Map<String, Thing> items = new java.util.LinkedHashMap<>();
    final java.util.Map<String, Thing> mines = new java.util.LinkedHashMap<>();
    final java.util.Map<String, Thing> homing = new java.util.LinkedHashMap<>();
    final List<Fx> fx = new ArrayList<>();
    /** 自己的艇被聲納震到、暫時失控的剩餘秒數。 */
    double stunLeft;
    private boolean reduced;

    void setReduced(boolean on) {
        reduced = on;
    }

    static double px(AquariumSim sim, double nx) {
        return nx * sim.width();
    }

    static double py(AquariumSim sim, double u) {
        return AquariumBackdrop.SURFACE + u * Math.max(1, sim.floor() - AquariumBackdrop.SURFACE);
    }

    /** 用快照更新場上物件（新的出現、不見的移除、追蹤泡泡位置拉回伺服器）。 */
    void syncObjects(AquariumSim sim, AquariumSubSync sync) {
        AquariumSubSync.Snap snap = sync.snapForBattle();
        if (snap == null) {
            items.clear();
            mines.clear();
            homing.clear();
            return;
        }
        mergeThings(sim, items, snap.items, false);
        mergeThings(sim, mines, snap.mines, false);
        mergeThings(sim, homing, snap.homing, true);
    }

    private static void mergeThings(AquariumSim sim, java.util.Map<String, Thing> map, List<AquariumSubSync.Obj> list,
                                    boolean moving) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (AquariumSubSync.Obj o : list) {
            keep.add(o.id);
            double x = px(sim, o.nx);
            double y = py(sim, o.u);
            Thing t = map.get(o.id);
            if (t == null) {
                t = new Thing(o.id, o.kind, o.by, x, y);
                map.put(o.id, t);
            } else if (moving) {
                // 差太多就直接對齊，差一點就慢慢拉回
                if (Math.hypot(t.x - x, t.y - y) > 14) {
                    t.x = x;
                    t.y = y;
                } else {
                    t.x += (x - t.x) * 0.5;
                    t.y += (y - t.y) * 0.5;
                }
            } else {
                t.x = x;
                t.y = y;
            }
            t.dx = o.dx;
            t.du = o.du;
        }
        map.keySet().retainAll(keep);
    }

    /** 每格推進：追蹤泡泡內插、特效時間、自己被震到的失控。 */
    void step(AquariumSim sim, double dt) {
        for (Thing h : homing.values()) {
            h.age += dt;
            h.x += h.dx * HOMING_SPEED_NORM * sim.width() * dt;
            h.y += h.du * HOMING_SPEED_NORM / U_SCALE * Math.max(1, sim.floor() - AquariumBackdrop.SURFACE) * dt;
        }
        for (Thing t : items.values()) {
            t.age += dt;
        }
        for (Thing t : mines.values()) {
            t.age += dt;
        }
        for (Iterator<Fx> it = fx.iterator(); it.hasNext(); ) {
            Fx f = it.next();
            f.t += dt;
            if (f.t >= f.life) {
                it.remove();
            }
        }
        if (stunLeft > 0) {
            stunLeft = Math.max(0, stunLeft - dt);
            sim.subInput().clear();
        }
    }

    boolean stunned() {
        return stunLeft > 0;
    }

    /** 一列計分板。 */
    static final class Row {
        final int slot;
        final String label;
        final int sinks;
        final boolean mine;
        final boolean peace;

        Row(int slot, String label, int sinks, boolean mine, boolean peace) {
            this.slot = slot;
            this.label = label;
            this.sinks = sinks;
            this.mine = mine;
            this.peace = peace;
        }

        String text() {
            return label + (mine ? "（我）" : "") + "  " + sinks + (peace ? "  和平" : "");
        }
    }

    /** 把快照裡的對戰狀態套到自己與別人的艇上；伺服器不支援對戰時全部清掉。 */
    static void apply(AquariumSim sim, AquariumSubSync sync, boolean driving) {
        boolean on = sync.battle();
        sim.setBattle(on);
        AquariumSubSync.Boat mine = driving ? sync.mine() : null;
        copy(sim.sub(), on ? mine : null, sync.maxHp());
        for (AquariumSubmarine m : sim.remoteSubs()) {
            AquariumSubSync.Boat b = null;
            if (on) {
                for (AquariumSubSync.Boat x : sync.boats()) {
                    if (!x.mine && x.id.equals(m.remoteId)) {
                        b = x;
                        break;
                    }
                }
            }
            copy(m, b, sync.maxHp());
        }
    }

    private static void copy(AquariumSubmarine m, AquariumSubSync.Boat b, int maxHp) {
        if (b == null || b.hp < 0) {
            m.hp = -1;
            m.peace = false;
            m.sunk = false;
            m.invul = false;
            m.item = null;
            m.charges = 0;
            m.charging = false;
            m.shield = false;
            return;
        }
        m.hp = b.hp;
        m.maxHp = maxHp;
        m.peace = b.peace;
        m.sunk = b.sunk;
        m.invul = b.invul;
        m.item = b.item;
        m.charges = b.charges;
        m.charging = b.charging;
        m.shield = b.shield;
    }

    /** 自己的艇沉沒中：不收按鍵、慢慢沉到沙地並冒泡（位置照常同步，別人看到它沉下去）。 */
    void stepOwnSinking(AquariumSim sim, double dt) {
        AquariumSubmarine own = sim.sub();
        if (!own.sunk) {
            sinkBubbleClock = 0;
            return;
        }
        sim.subInput().clear();
        own.vx *= Math.exp(-3 * dt);
        own.vy = SINK_SPEED;
        double bottom = sim.floor() - AquariumSubmarine.H / 2.0 - 1;
        if (own.y >= bottom) {
            own.y = bottom;
            own.vy = 0;
        }
        sinkBubbleClock += dt;
        if (sinkBubbleClock >= SINK_BUBBLE_S) {
            sinkBubbleClock = 0;
            sim.blowBubbles(own.x, own.y - 3, 1);
        }
    }

    /**
     * 套用一個伺服器 battle 事件。hit：被打的艇震開、最近的魚雷爆泡（沉了就冒一大團）；
     * respawn：自己的艇重生到缸邊。回傳事件種類，不認得回 null。
     */
    static String applyEvent(AquariumSim sim, AquariumSubSync sync, JsonObject o, boolean driving) {
        if (o == null) {
            return null;
        }
        String type = str(o, "type");
        String id = str(o, "id");
        if (type == null || id == null) {
            return null;
        }
        AquariumSubSync.Boat mine = driving ? sync.mine() : null;
        boolean isMine = mine != null && id.equals(mine.id);
        AquariumSubmarine target = isMine ? sim.sub() : null;
        if (target == null) {
            for (AquariumSubmarine m : sim.remoteSubs()) {
                if (id.equals(m.remoteId)) {
                    target = m;
                }
            }
        }
        if ("hit".equals(type)) {
            if (target == null) {
                return "hit";
            }
            int dir = num(o, "dir", 1) < 0 ? -1 : 1;
            popNearest(sim, target.x, target.y);
            target.knock(dir, 0, AquariumTorpedo.SUB_KNOCK, AquariumTorpedo.SUB_WOBBLE_S);
            boolean sunk = bool(o, "sunk");
            sim.blowBubbles(target.x, target.y, sunk ? 10 : 3);
            if (o.has("hp")) {
                target.hp = Math.max(0, (int) num(o, "hp", target.hp));
            }
            target.sunk = sunk;
            return "hit";
        }
        if ("respawn".equals(type)) {
            if (target != null) {
                target.sunk = false;
                target.hp = Math.max(0, (int) num(o, "hp", target.maxHp));
                if (isMine) {
                    // 在缸邊重生：靠近哪邊就回哪邊，面向缸中間
                    boolean left = target.x < sim.width() / 2.0;
                    double x = left ? 16 : sim.width() - 16;
                    double y = AquariumBackdrop.SURFACE + (sim.floor() - AquariumBackdrop.SURFACE) * 0.45;
                    target.placeAt(x, y, left ? 1 : -1);
                    target.vx = 0;
                    target.vy = 0;
                    sim.blowBubbles(x, y, 4);
                }
            }
            return "respawn";
        }
        return null;
    }

    /**
     * #1517 道具事件（charge、laser、homing、mine、sonar、shield、item_spawn／pick／pop…）與命中時移除對應物件；
     * hit／respawn 交給 {@link #applyEvent}。回傳事件種類，不認得回 null。
     */
    String applyItemEvent(AquariumSim sim, AquariumSubSync sync, JsonObject o, boolean driving) {
        String type = o == null ? null : str(o, "type");
        if (type == null) {
            return null;
        }
        String id = str(o, "id");
        double x = px(sim, Math.max(0, Math.min(1, num(o, "nx", 0.5))));
        double y = py(sim, Math.max(0, Math.min(1, num(o, "u", 0.5))));
        int dir = num(o, "dir", 1) < 0 ? -1 : 1;
        switch (type) {
            case "hit": {
                String obj = str(o, "obj");
                if (obj != null) {
                    Thing t = homing.remove(obj);
                    if (t == null) {
                        t = mines.remove(obj);
                        if (t != null) {
                            sim.blowBubbles(t.x, t.y, reduced ? 4 : 8);
                        }
                    }
                }
                if ("laser".equals(str(o, "weapon")) || obj != null) {
                    // 雷射／追蹤泡泡／水雷不是魚雷：不要爆掉別的魚雷
                    return applyHitNoTorpedo(sim, sync, o, driving);
                }
                return applyEvent(sim, sync, o, driving);
            }
            case "respawn":
                return applyEvent(sim, sync, o, driving);
            case "item_spawn":
                if (id != null) {
                    items.put(id, new Thing(id, str(o, "kind"), null, x, y));
                }
                return type;
            case "item_pick":
            case "item_pop":
                if (id != null && items.remove(id) != null) {
                    sim.blowBubbles(x, y, reduced ? 2 : 5);
                }
                return type;
            case "mine":
                if (id != null) {
                    mines.put(id, new Thing(id, "mine", str(o, "by"), x, y));
                }
                return type;
            case "mine_pop": {
                Thing t = id == null ? null : mines.remove(id);
                if (t != null) {
                    sim.blowBubbles(t.x, t.y, reduced ? 3 : 7);
                }
                return type;
            }
            case "homing": {
                if (id != null) {
                    Thing h = new Thing(id, "homing", str(o, "by"), x, y);
                    h.dx = dir;
                    homing.put(id, h);
                }
                return type;
            }
            case "homing_pop": {
                Thing t = id == null ? null : homing.remove(id);
                if (t != null) {
                    sim.bubble(t.x, t.y);
                }
                return type;
            }
            case "laser": {
                AquariumSubmarine shooter = subById(sim, sync, id, driving);
                AquariumSubSync.Boat sb = boatById(sync, id);
                if (sb != null) {
                    sb.charging = false;
                }
                if (shooter != null) {
                    // 光束從畫面上那台的艇頭射出（自己那台本機位置可能比伺服器新一點）
                    shooter.charging = false;
                    x = shooter.x + dir * AquariumSubmarine.W / 2;
                    y = shooter.y;
                }
                fx.add(new Fx("laser", x, y, dir, LASER_FLASH_S));
                return type;
            }
            case "sonar": {
                fx.add(new Fx("sonar", x, y, 1, SONAR_S));
                AquariumSubSync.Boat mine = driving ? sync.mine() : null;
                JsonElement pushed = o.get("pushed");
                if (mine != null && pushed != null && pushed.isJsonArray()) {
                    for (JsonElement e : pushed.getAsJsonArray()) {
                        if (e.isJsonPrimitive() && mine.id.equals(e.getAsString())) {
                            AquariumSubmarine own = sim.sub();
                            double ddx = own.x - x;
                            own.knock(ddx == 0 ? 1 : ddx, own.y - y, AquariumTorpedo.SUB_KNOCK * 1.4, STUN_S);
                            stunLeft = STUN_S;
                        }
                    }
                }
                // 別人的艇也演一下震開（位置仍以同步為準）
                if (pushed != null && pushed.isJsonArray()) {
                    for (AquariumSubmarine m : sim.remoteSubs()) {
                        for (JsonElement e : pushed.getAsJsonArray()) {
                            if (e.isJsonPrimitive() && e.getAsString().equals(m.remoteId)) {
                                m.knock(m.x - x == 0 ? 1 : m.x - x, m.y - y, AquariumTorpedo.SUB_KNOCK, STUN_S);
                            }
                        }
                    }
                }
                return type;
            }
            case "shield":
            case "charge":
            case "charge_cancel":
                // 狀態跟著快照（shield／charging）；這裡只冒一點泡
                if ("shield".equals(type)) {
                    sim.blowBubbles(x, y, reduced ? 2 : 4);
                }
                AquariumSubSync.Boat sb = boatById(sync, id);
                if (sb != null) {
                    if ("charge".equals(type)) {
                        sb.charging = true;
                    } else if ("charge_cancel".equals(type)) {
                        sb.charging = false;
                    } else {
                        sb.shield = true;
                    }
                }
                AquariumSubmarine who = subById(sim, sync, id, driving);
                if (who != null) {
                    if ("charge".equals(type)) {
                        who.charging = true;
                    } else if ("charge_cancel".equals(type)) {
                        who.charging = false;
                    } else {
                        who.shield = true;
                    }
                }
                return type;
            default:
                return null;
        }
    }

    static AquariumSubSync.Boat boatById(AquariumSubSync sync, String id) {
        if (sync == null || id == null) {
            return null;
        }
        for (AquariumSubSync.Boat b : sync.boats()) {
            if (id.equals(b.id)) {
                return b;
            }
        }
        return null;
    }

    /** 依同步 id 找畫面上的艇（自己的要正在駕駛才算）。 */
    static AquariumSubmarine subById(AquariumSim sim, AquariumSubSync sync, String id, boolean driving) {
        if (id == null) {
            return null;
        }
        AquariumSubSync.Boat mine = driving && sync != null ? sync.mine() : null;
        if (mine != null && id.equals(mine.id)) {
            return sim.sub();
        }
        for (AquariumSubmarine m : sim.remoteSubs()) {
            if (id.equals(m.remoteId)) {
                return m;
            }
        }
        return null;
    }

    /** 雷射／追蹤泡泡／水雷命中：跟魚雷一樣震開扣血，但不爆掉附近的魚雷。 */
    private static String applyHitNoTorpedo(AquariumSim sim, AquariumSubSync sync, JsonObject o, boolean driving) {
        String id = str(o, "id");
        AquariumSubSync.Boat mine = driving ? sync.mine() : null;
        AquariumSubmarine target = mine != null && mine.id.equals(id) ? sim.sub() : null;
        for (AquariumSubmarine m : sim.remoteSubs()) {
            if (target == null && id != null && id.equals(m.remoteId)) {
                target = m;
            }
        }
        if (target == null) {
            return "hit";
        }
        int dir = num(o, "dir", 1) < 0 ? -1 : 1;
        target.knock(dir, 0, AquariumTorpedo.SUB_KNOCK, AquariumTorpedo.SUB_WOBBLE_S);
        boolean sunk = bool(o, "sunk");
        sim.blowBubbles(target.x, target.y, sunk ? 10 : 3);
        if (o.has("hp")) {
            target.hp = Math.max(0, (int) num(o, "hp", target.hp));
        }
        target.sunk = sunk;
        if (bool(o, "blocked")) {
            target.shield = false;
        }
        return "hit";
    }

    /** 命中時把最接近被打艇的那顆魚雷爆掉（畫面跟伺服器判定對齊）。 */
    static boolean popNearest(AquariumSim sim, double x, double y) {
        AquariumTorpedo best = null;
        double bd = POP_RADIUS;
        for (AquariumTorpedo t : sim.torpedoes()) {
            double d = Math.hypot(t.x - x, t.y - y);
            if (d < bd) {
                bd = d;
                best = t;
            }
        }
        if (best == null) {
            return false;
        }
        for (Iterator<AquariumTorpedo> it = sim.torpedoes().iterator(); it.hasNext(); ) {
            if (it.next() == best) {
                it.remove();
            }
        }
        best.done = true;
        sim.bubble(best.x, best.y);
        return true;
    }

    /** 計分板：今天每台的擊沉數（照色號排）；沒有對戰或缸裡少於兩台、也沒人得分時回空清單。 */
    static List<Row> scoreboard(AquariumSubSync sync, boolean driving) {
        List<Row> rows = new ArrayList<>();
        if (!sync.battle()) {
            return rows;
        }
        int total = 0;
        for (AquariumSubSync.Boat b : sync.boats()) {
            total += b.sinks;
        }
        List<AquariumSubSync.Boat> boats = new ArrayList<>(sync.boats());
        if (boats.size() < 2 && total == 0) {
            return rows;
        }
        boats.sort((p, q) -> Integer.compare(p.slot, q.slot));
        for (AquariumSubSync.Boat b : boats) {
            rows.add(new Row(b.slot, b.label, b.sinks, driving && b.mine, b.peace));
        }
        return rows;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    private static double num(JsonObject o, String k, double d) {
        JsonElement e = o.get(k);
        try {
            double v = e != null && e.isJsonPrimitive() ? e.getAsDouble() : d;
            return Double.isNaN(v) || Double.isInfinite(v) ? d : v;
        } catch (RuntimeException ex) {
            return d;
        }
    }
}
