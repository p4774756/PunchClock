package com.example.plugin.aquarium;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 魚缸的游動模擬（與繪圖、Swing 無關，可直接單元測試）。座標是 {@link #W}×{@link #H} 的像素格。 */
public final class AquariumSim {

    public static final int W = 160;
    public static final int H = 90;
    /** 沙地頂端；底棲生物貼這條線走。 */
    public static final int FLOOR = 80;
    static final double FOOD_LIFETIME = 25.0;
    static final int MAX_FOOD = 24;
    static final int MAX_BUBBLES = 40;

    /** 一隻會動的生物。 */
    public static final class Swimmer {
        public final AquariumState.Creature creature;
        public double x;
        public double y;
        public double vx;
        public double vy;
        /** 1 朝右、-1 朝左。 */
        public int dir = 1;
        double tx;
        double ty;
        double retarget;
        public final double phase;

        Swimmer(AquariumState.Creature c, double x, double y, double phase) {
            this.creature = c;
            this.x = x;
            this.y = y;
            this.phase = phase;
            this.tx = x;
            this.ty = y;
        }
    }

    public static final class Food {
        public double x;
        public double y;
        public double age;
        public boolean settled;
    }

    public static final class Bubble {
        public double x;
        public double y;
        public double wobble;
        public final int size;

        Bubble(double x, double y, double wobble, int size) {
            this.x = x;
            this.y = y;
            this.wobble = wobble;
            this.size = size;
        }
    }

    private final Random rnd;
    private final Map<String, Swimmer> swimmers = new HashMap<>();
    private final List<Swimmer> order = new ArrayList<>();
    private final List<Food> food = new ArrayList<>();
    private final List<Bubble> bubbles = new ArrayList<>();
    private int eaten;
    private double clock;

    public AquariumSim(long seed) {
        this.rnd = new Random(seed);
    }

    /** 依最新快照增減生物；既有的保留位置，避免每次同步魚都瞬移。 */
    public void sync(AquariumState state) {
        Map<String, AquariumState.Creature> incoming = new HashMap<>();
        for (AquariumState.Creature c : state.creatures) {
            incoming.put(c.id, c);
        }
        order.removeIf(s -> !incoming.containsKey(s.creature.id));
        swimmers.keySet().retainAll(incoming.keySet());
        for (AquariumState.Creature c : state.creatures) {
            Swimmer old = swimmers.get(c.id);
            if (old != null && old.creature.species.equals(c.species) && old.creature.stage.equals(c.stage)
                    && old.creature.shiny == c.shiny) {
                continue;
            }
            Swimmer s = spawn(c);
            if (old != null) {
                s.x = old.x;
                s.y = old.y;
                order.remove(old);
            }
            swimmers.put(c.id, s);
            order.add(s);
        }
    }

    private Swimmer spawn(AquariumState.Creature c) {
        double x = 12 + rnd.nextDouble() * (W - 24);
        double y = c.bottomDweller() ? FLOOR : 14 + rnd.nextDouble() * (FLOOR - 30);
        Swimmer s = new Swimmer(c, x, y, rnd.nextDouble() * Math.PI * 2);
        s.dir = rnd.nextBoolean() ? 1 : -1;
        pickTarget(s);
        return s;
    }

    public List<Swimmer> swimmers() {
        return order;
    }

    public List<Food> food() {
        return food;
    }

    public List<Bubble> bubbles() {
        return bubbles;
    }

    public int eaten() {
        return eaten;
    }

    public void dropFood(double x, double y) {
        if (food.size() >= MAX_FOOD) {
            food.remove(0);
        }
        Food f = new Food();
        f.x = clamp(x, 2, W - 3);
        f.y = clamp(y, 2, FLOOR);
        food.add(f);
    }

    public void bubble(double x, double y) {
        for (int i = 0; i < 4 && bubbles.size() < MAX_BUBBLES; i++) {
            bubbles.add(new Bubble(clamp(x, 2, W - 3) + rnd.nextInt(5) - 2, clamp(y, 2, FLOOR) + i * 3,
                    rnd.nextDouble() * 6.28, 1 + rnd.nextInt(2)));
        }
    }

    /** 往前推 dt 秒（建議 ≤ 0.2）。 */
    public void step(double dt) {
        clock += dt;
        stepFood(dt);
        for (Swimmer s : order) {
            stepSwimmer(s, dt);
        }
        for (Iterator<Bubble> it = bubbles.iterator(); it.hasNext(); ) {
            Bubble b = it.next();
            b.y -= 14 * dt;
            b.wobble += dt * 3;
            b.x += Math.sin(b.wobble) * 4 * dt;
            if (b.y < 3) {
                it.remove();
            }
        }
    }

    private void stepFood(double dt) {
        for (Iterator<Food> it = food.iterator(); it.hasNext(); ) {
            Food f = it.next();
            f.age += dt;
            if (!f.settled) {
                f.y += 9 * dt;
                if (f.y >= FLOOR + 1) {
                    f.y = FLOOR + 1;
                    f.settled = true;
                }
            }
            if (f.age > FOOD_LIFETIME) {
                it.remove();
            }
        }
    }

    private void stepSwimmer(Swimmer s, double dt) {
        AquariumState.Creature c = s.creature;
        Food target = c.drifter() ? null : nearestFood(s);
        if (target != null) {
            s.tx = target.x;
            s.ty = c.bottomDweller() ? FLOOR : target.y;
            if (Math.abs(s.x - target.x) < 3 && Math.abs(s.y - target.y) < 4) {
                food.remove(target);
                eaten++;
                s.retarget = 0;
            }
        } else {
            s.retarget -= dt;
            if (s.retarget <= 0 || (Math.abs(s.x - s.tx) < 2 && Math.abs(s.y - s.ty) < 2)) {
                pickTarget(s);
            }
        }
        double speed = speedOf(c) * (target != null ? 1.9 : 1.0);
        double dx = s.tx - s.x;
        double dy = s.ty - s.y;
        double dist = Math.max(0.001, Math.hypot(dx, dy));
        double wantVx = dx / dist * speed;
        double wantVy = dy / dist * speed;
        if (c.drifter()) {
            wantVy += Math.sin(s.phase + clock * 1.3) * 2;
        }
        s.vx += (wantVx - s.vx) * Math.min(1, dt * 2.5);
        s.vy += (wantVy - s.vy) * Math.min(1, dt * 2.5);
        s.x = clamp(s.x + s.vx * dt, 3, W - 4);
        s.y = clamp(s.y + s.vy * dt, 6, c.bottomDweller() ? FLOOR : FLOOR - 4);
        if (c.bottomDweller()) {
            s.y = FLOOR;
        }
        if (Math.abs(s.vx) > 0.6) {
            s.dir = s.vx > 0 ? 1 : -1;
        }
    }

    private Food nearestFood(Swimmer s) {
        Food best = null;
        double bd = 70;
        boolean bottom = s.creature.bottomDweller();
        for (Food f : food) {
            if (bottom && !f.settled) {
                continue;
            }
            double d = Math.hypot(f.x - s.x, f.y - s.y);
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    private void pickTarget(Swimmer s) {
        AquariumState.Creature c = s.creature;
        s.tx = 8 + rnd.nextDouble() * (W - 16);
        s.ty = c.bottomDweller() ? FLOOR : 10 + rnd.nextDouble() * (FLOOR - 22);
        if (c.drifter()) {
            s.tx = clamp(s.x + rnd.nextDouble() * 40 - 20, 8, W - 8);
        }
        s.retarget = 2 + rnd.nextDouble() * 4;
    }

    static double speedOf(AquariumState.Creature c) {
        switch (c.species) {
            case "jelly":
                return 3;
            case "turtle":
                return 5;
            case "crab":
            case "shrimp":
                return 6;
            case "seahorse":
                return 6;
            case "puffer":
                return 10;
            default:
                return "fry".equals(c.stage) ? 14 : 12;
        }
    }

    static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** 離某點最近、在 radius 內的生物（滑鼠提示用）。 */
    public Swimmer swimmerAt(double x, double y, double radius) {
        Swimmer best = null;
        double bd = radius;
        for (Swimmer s : order) {
            double d = Math.hypot(s.x - x, s.y - y);
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }
}
