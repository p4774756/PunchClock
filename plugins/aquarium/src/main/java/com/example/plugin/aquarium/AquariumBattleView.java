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
            return;
        }
        m.hp = b.hp;
        m.maxHp = maxHp;
        m.peace = b.peace;
        m.sunk = b.sunk;
        m.invul = b.invul;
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
