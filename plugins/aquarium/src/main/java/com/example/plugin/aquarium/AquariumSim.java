package com.example.plugin.aquarium;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/** 魚缸的游動模擬（與繪圖、Swing 無關，可直接單元測試）。座標是 {@link #W}×{@link #H} 的像素格。 */
public final class AquariumSim {

    /** 預設測試／離線缸大小（與網頁常見 320×180 對齊）。實際繪製會隨視窗 {@link #resize}。 */
    public static final int W = 320;
    public static final int H = 180;
    /** 預設沙地頂端（{@code H - 23}）。實際值見 {@link #floor()}。 */
    public static final int FLOOR = 157;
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
        /** #1440 遺體翻身進度 0..1（1 = 肚皮朝上）。 */
        public double flip;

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
        /** 下沉時左右晃的錨點（#1435）。 */
        public double baseX;
        public double age;
        public double phase;
        public int variant;
        public boolean settled;
        /** flake 薄片、shrimp 豐年蝦、algae 海藻錠（與網頁共養缸同一組）。 */
        public String type = FLAKE;
    }

    public static final String FLAKE = "flake";
    public static final String SHRIMP = "shrimp";
    public static final String ALGAE = "algae";
    /** 薄片慢慢飄、豐年蝦中等、海藻錠很快沉（像素／秒）。 */
    public static final double SINK_FLAKE = 5.5;
    public static final double SINK_SHRIMP = 8.5;
    public static final double SINK_ALGAE = 18.0;
    /** 海藻錠沉底後多留一會兒。 */
    static final double ALGAE_LIFETIME = 32.0;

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
    private int w = W;
    private int h = H;
    private int floor = FLOOR;
    private final Map<String, Swimmer> swimmers = new HashMap<>();
    private final List<Swimmer> order = new ArrayList<>();
    private final List<Food> food = new ArrayList<>();
    private final List<Bubble> bubbles = new ArrayList<>();
    private int eaten;
    private double clock;
    private final AquariumSubmarine sub = new AquariumSubmarine();
    private final AquariumSubmarine.Input subInput = new AquariumSubmarine.Input();
    private AquariumSubSync.Norm subOther;
    /** #1466 同缸別人的潛水艇（一人一台），依伺服器代號。 */
    private final Map<String, AquariumSubmarine> remoteSubs = new java.util.LinkedHashMap<>();

    public AquariumSim(long seed) {
        this.rnd = new Random(seed);
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    public int floor() {
        return floor;
    }

    /** 依視窗像素格重設缸的大小，並按比例搬動既有生物。 */
    public void resize(int width, int height) {
        AquariumBackdrop.Layout layout = new AquariumBackdrop.Layout(width, height);
        if (layout.width == w && layout.height == h) {
            return;
        }
        double sx = layout.width / (double) w;
        double sy = layout.height / (double) h;
        for (Swimmer s : order) {
            s.x *= sx;
            s.y *= sy;
            s.tx *= sx;
            s.ty *= sy;
        }
        for (Food f : food) {
            f.x *= sx;
            f.y *= sy;
            f.baseX *= sx;
        }
        sub.scale(sx, sy);
        for (AquariumSubmarine m : remoteSubs.values()) {
            m.scale(sx, sy);
        }
        for (Bubble b : bubbles) {
            b.x *= sx;
            b.y *= sy;
        }
        this.w = layout.width;
        this.h = layout.height;
        this.floor = layout.sandTop;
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
                    && old.creature.shiny == c.shiny && Objects.equals(old.creature.phase, c.phase)) {
                continue;
            }
            Swimmer s = spawn(c);
            if (old != null) {
                s.x = old.x;
                s.y = old.y;
                s.flip = old.flip;
                if (c.dead() && !old.creature.dead()) {
                    // #1440 老死：從死去的位置開始翻白肚往上浮（底棲的先離開沙地一點）
                    s.flip = 0;
                    if (old.creature.bottomDweller() || "snail".equals(old.creature.species)) {
                        s.y = floor - 3;
                    }
                }
                order.remove(old);
            }
            swimmers.put(c.id, s);
            order.add(s);
        }
    }

    private Swimmer spawn(AquariumState.Creature c) {
        double[] slot = slotFor(c);
        double x = slot[0];
        double y = slot[1];
        if (c.dead()) {
            // 第一次看到就已經死了（剛開啟或重新連線）：直接擺在對應階段的位置
            y = AquariumState.PHASE_BONES.equals(c.phase) ? restY(c)
                    : AquariumState.PHASE_SURFACE.equals(c.phase) ? surfaceY()
                    : clamp(slot[1], surfaceY(), floor - 10);
        }
        Swimmer s = new Swimmer(c, x, y, rnd.nextDouble() * Math.PI * 2);
        s.dir = rnd.nextBoolean() ? 1 : -1;
        s.flip = c.dead() ? 1 : 0;
        if (!c.dead()) {
            pickTarget(s);
        }
        return s;
    }

    /** 遺體浮到的水面位置。 */
    double surfaceY() {
        return AquariumBackdrop.SURFACE + 3;
    }

    /** 骨頭躺在沙上的位置（依 id 錯開幾格）。 */
    double restY(AquariumState.Creature c) {
        return floor + 2 + Math.floorMod(c.id == null ? c.variantSeed : c.id.hashCode(), 4);
    }

    /** 翻身一秒多、上浮與下沉的速度（像素／秒），與網頁一致。 */
    static final double CORPSE_FLIP_S = 1.2;
    static final double CORPSE_RISE = 7;
    static final double CORPSE_SINK = 10;

    /** 依 id／物種把出生點攤開，避免一開始就疊在一起。 */
    private double[] slotFor(AquariumState.Creature c) {
        if (c.id != null && c.id.startsWith("demo-")) {
            double[] demo = demoSlot(c.id);
            if (demo != null) {
                return demo;
            }
        }
        int hash = Math.floorMod(c.id == null ? c.variantSeed : c.id.hashCode(), 97);
        if (c.bottomDweller() || "snail".equals(c.species)) {
            double x = 16 + (hash * 19 % Math.max(8, w - 32));
            return new double[] {x, floor};
        }
        if (c.drifter()) {
            double x = 24 + (hash * 13 % Math.max(8, w - 48));
            double y = 16 + (hash * 7 % 24);
            return new double[] {x, y};
        }
        double x = 18 + (hash * 17 % Math.max(8, w - 36));
        double y = 18 + (hash * 11 % Math.max(8, floor - 36));
        return new double[] {x, y};
    }

    private double[] demoSlot(String id) {
        // 對應 AquariumState.demo() 的固定出生點（以預設 320×180 比例縮放）
        double sx = w / (double) W;
        double sy = h / (double) H;
        int floorY = floor;
        switch (id) {
            case "demo-1": return new double[] {50 * sx, 55 * sy};
            case "demo-2": return new double[] {80 * sx, 70 * sy};
            case "demo-3": return new double[] {70 * sx, 40 * sy};
            case "demo-4": return new double[] {105 * sx, 60 * sy};
            case "demo-5": return new double[] {200 * sx, 80 * sy};
            case "demo-6": return new double[] {250 * sx, 48 * sy};
            case "demo-7": return new double[] {160 * sx, 100 * sy};
            case "demo-8": return new double[] {280 * sx, 90 * sy};
            case "demo-9": return new double[] {36 * sx, 120 * sy};
            case "demo-10": return new double[] {155 * sx, 28 * sy};
            case "demo-11": return new double[] {80 * sx, floorY};
            case "demo-12": return new double[] {200 * sx, floorY};
            case "demo-13": return new double[] {280 * sx, floorY};
            default: return null;
        }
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

    public double clock() {
        return clock;
    }

    public static String normalizeFoodType(String type) {
        return SHRIMP.equals(type) || ALGAE.equals(type) ? type : FLAKE;
    }

    public static double sinkSpeed(String type) {
        if (ALGAE.equals(type)) {
            return SINK_ALGAE;
        }
        if (SHRIMP.equals(type)) {
            return SINK_SHRIMP;
        }
        return SINK_FLAKE;
    }

    public void dropFood(double x, double y) {
        dropFood(x, y, FLAKE);
    }

    public void dropFood(double x, double y, String type) {
        if (food.size() >= MAX_FOOD) {
            food.remove(0);
        }
        Food f = new Food();
        f.x = clamp(x, 2, Math.max(3, w - 3));
        f.baseX = f.x;
        f.y = clamp(y, 2, floor);
        f.type = normalizeFoodType(type);
        f.phase = rnd.nextDouble() * Math.PI * 2;
        f.variant = rnd.nextInt(3);
        food.add(f);
    }

    /** 這隻生物吃不吃這種飼料：海藻錠只有海龜、蝦、蟹吃，其他飼料大家都吃（對齊網頁）。 */
    static boolean canEat(AquariumState.Creature c, Food f) {
        if (ALGAE.equals(f.type)) {
            return "turtle".equals(c.species) || "shrimp".equals(c.species) || "crab".equals(c.species);
        }
        return true;
    }

    /** 魚類偏愛豐年蝦，海龜／蝦／蟹偏愛海藻錠。 */
    static boolean isFavoriteFood(AquariumState.Creature c, String type) {
        if (c == null || type == null || "jelly".equals(c.species)) {
            return false;
        }
        if ("turtle".equals(c.species) || "shrimp".equals(c.species) || "crab".equals(c.species)) {
            return ALGAE.equals(type);
        }
        return SHRIMP.equals(type);
    }

    // ---------------------------------------------------------------- 潛水艇（#1405）

    public AquariumSubmarine sub() {
        return sub;
    }

    AquariumSubmarine.Input subInput() {
        return subInput;
    }

    /** 切換潛水艇狀態；other 只在 FOLLOW 時用（別人在開時的相對位置）。 */
    void setSubMode(AquariumSubmarine.Mode mode, AquariumSubSync.Norm other) {
        sub.mode = mode;
        subOther = other;
    }

    /** #1466 別人的潛水艇（唯讀用）。 */
    java.util.Collection<AquariumSubmarine> remoteSubs() {
        return remoteSubs.values();
    }

    /** 自己那台加上別人的每一台。 */
    List<AquariumSubmarine> allSubs() {
        List<AquariumSubmarine> out = new ArrayList<>(remoteSubs.size() + 1);
        out.add(sub);
        out.addAll(remoteSubs.values());
        return out;
    }

    /**
     * #1466 依同步結果增減別人的潛水艇：新來的直接出現在伺服器位置，已在的平順跟上，
     * 不見的（閒置收起、離開）原地冒一團泡泡後消失。
     */
    void syncRemoteSubs(List<AquariumSubSync.Remote> list) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        int range = Math.max(1, floor - AquariumBackdrop.SURFACE);
        for (AquariumSubSync.Remote r : list) {
            keep.add(r.id);
            AquariumSubmarine m = remoteSubs.get(r.id);
            if (m == null) {
                m = new AquariumSubmarine();
                m.remoteId = r.id;
                m.mode = AquariumSubmarine.Mode.FOLLOW;
                m.placeAt(r.pose.nx * w, AquariumBackdrop.SURFACE + r.pose.u * range, r.pose.dir);
                remoteSubs.put(r.id, m);
            }
            m.slot = r.slot;
            m.label = r.label;
            m.target = r.pose;
        }
        for (java.util.Iterator<AquariumSubmarine> it = remoteSubs.values().iterator(); it.hasNext(); ) {
            AquariumSubmarine m = it.next();
            if (!keep.contains(m.remoteId)) {
                it.remove();
                for (int i = 0; i < 6 && bubbles.size() < MAX_BUBBLES; i++) {
                    bubbles.add(new Bubble(clamp(m.x + rnd.nextInt(9) - 4, 2, w - 3), clamp(m.y + rnd.nextInt(5) - 2, 2, floor),
                            rnd.nextDouble() * 6.28, 1 + rnd.nextInt(2)));
                }
            }
        }
    }

    /** 某點上的潛水艇（自己那台優先），沒有回 null。 */
    AquariumSubmarine subAt(double x, double y, double pad) {
        for (AquariumSubmarine m : allSubs()) {
            if (m.hit(x, y, pad)) {
                return m;
            }
        }
        return null;
    }

    public void bubble(double x, double y) {
        for (int i = 0; i < 4 && bubbles.size() < MAX_BUBBLES; i++) {
            bubbles.add(new Bubble(clamp(x, 2, w - 3) + rnd.nextInt(5) - 2, clamp(y, 2, floor) + i * 3,
                    rnd.nextDouble() * 6.28, 1 + rnd.nextInt(2)));
        }
    }

    // ---------------------------------------------------------------- 共養互動（#1467）

    /** 吐泡泡會引來這個半徑內的魚（對齊網頁 BUBBLE_CHASE_RADIUS）。 */
    static final double BUBBLE_CHASE_RADIUS = 96;
    /** 被泡泡吸引後好奇多久（秒）才換新目標。 */
    static final double BUBBLE_CURIOUS_S = 1.8;
    /** 遠端逗魚找最近的魚的半徑。 */
    static final double POKE_RADIUS = 36;

    /** 在 (x, y) 吐幾顆會引魚的泡泡（長按／拖曳、別人吐泡）；回傳被引來的魚數。 */
    public int blowBubbles(double x, double y, int count) {
        double cx = clamp(x, 2, w - 3);
        double cy = clamp(y, AquariumBackdrop.SURFACE + 2, floor - 2);
        for (int i = 0; i < count && bubbles.size() < MAX_BUBBLES; i++) {
            bubbles.add(new Bubble(cx + (rnd.nextDouble() - 0.5) * 3, cy + (rnd.nextDouble() - 0.5) * 2,
                    rnd.nextDouble() * 6.28, 1 + rnd.nextInt(2)));
        }
        return attractFishTo(cx, cy);
    }

    /** 附近活著、會游的魚游向 (x, y)；底棲的只沿沙地靠過去。 */
    public int attractFishTo(double x, double y) {
        int n = 0;
        for (Swimmer s : order) {
            AquariumState.Creature c = s.creature;
            if (c.dead() || c.drifter()) {
                continue;
            }
            if (Math.hypot(s.x - x, s.y - y) >= BUBBLE_CHASE_RADIUS) {
                continue;
            }
            boolean bottom = c.bottomDweller() || "snail".equals(c.species);
            s.tx = clamp(x, 8, w - 8);
            s.ty = bottom ? floor : clamp(y, 10, floor - 6);
            s.retarget = BUBBLE_CURIOUS_S;
            n++;
        }
        return n;
    }

    /**
     * 套用別人的逗魚：找最近的魚，讓牠嚇一跳往旁邊竄一下並冒泡；附近沒魚就只冒泡。
     * 回傳被逗到的魚（可能為 null）。
     */
    public Swimmer remotePoke(double x, double y) {
        Swimmer fish = null;
        double bd = POKE_RADIUS;
        for (Swimmer s : order) {
            if (s.creature.dead()) {
                continue;
            }
            double d = Math.hypot(s.x - x, s.y - y);
            if (d < bd) {
                bd = d;
                fish = s;
            }
        }
        if (fish == null) {
            bubble(x, y);
            return null;
        }
        double away = fish.x >= x ? 1 : -1;
        fish.vx += away * 22;
        fish.vy -= 6;
        fish.dir = away > 0 ? 1 : -1;
        fish.tx = clamp(fish.x + away * 30, 8, w - 8);
        fish.retarget = 1.2;
        bubble(fish.x, fish.y - 3);
        return fish;
    }

    /** 套用別人的刷青苔：本機青苔位置不同，先冒一串泡泡並讓附近的魚靠過來看。 */
    public void remoteScrub(double x, double y) {
        for (int k = 0; k < 4 && bubbles.size() < MAX_BUBBLES; k++) {
            bubbles.add(new Bubble(clamp(x + (k - 1.5), 2, w - 3), clamp(y - 1, 2, floor),
                    rnd.nextDouble() * 6.28, k % 2 + 1));
        }
        attractFishTo(x, y);
    }

    /** 往前推 dt 秒（建議 ≤ 0.2）。 */
    public void step(double dt) {
        clock += dt;
        sub.step(dt, clock, w, AquariumBackdrop.SURFACE, floor, subInput, subOther);
        for (AquariumSubmarine m : remoteSubs.values()) {
            m.step(dt, clock, w, AquariumBackdrop.SURFACE, floor, null, m.target);
        }
        stepSubTail(dt);
        stepFood(dt);
        for (Swimmer s : order) {
            stepSwimmer(s, dt);
        }
        separate(dt);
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

    /** 潛水艇開得夠快時，尾巴吐一顆小氣泡。 */
    private void stepSubTail(double dt) {
        for (AquariumSubmarine m : allSubs()) {
            m.tailClock += dt;
            if (m.speed() > 14 && m.tailClock >= 0.32 && bubbles.size() < MAX_BUBBLES) {
                m.tailClock = 0;
                bubbles.add(new Bubble(m.x - m.dir * (AquariumSubmarine.W / 2 + 1), m.y + 1,
                        rnd.nextDouble() * 6.28, 1));
            }
        }
    }

    private void stepFood(double dt) {
        for (Iterator<Food> it = food.iterator(); it.hasNext(); ) {
            Food f = it.next();
            f.age += dt;
            if (!f.settled) {
                f.y += sinkSpeed(f.type) * dt;
                if (ALGAE.equals(f.type)) {
                    f.x = f.baseX;
                } else if (SHRIMP.equals(f.type)) {
                    // 豐年蝦小幅游動
                    f.x = f.baseX + Math.sin(f.phase + f.age * 6.5) * 1.6;
                } else {
                    // 薄片左右慢慢晃著飄
                    f.x = f.baseX + Math.sin(f.phase + f.age * 2.4) * 2.6;
                }
                f.x = clamp(f.x, 2, w - 3);
                if (f.y >= floor + 1) {
                    f.y = floor + 1;
                    f.settled = true;
                }
            } else if (SHRIMP.equals(f.type)) {
                f.x = clamp(f.baseX + Math.sin(f.phase + f.age * 5) * 0.6, 2, w - 3);
            }
            double life = ALGAE.equals(f.type) ? ALGAE_LIFETIME : FOOD_LIFETIME;
            if (f.age > life) {
                it.remove();
            }
        }
    }

    /** #1440 遺體：翻白肚上浮 → 水面微晃 → 骨頭下沉並躺在沙上；階段由伺服器決定。 */
    private void stepCorpse(Swimmer s, double dt) {
        AquariumState.Creature c = s.creature;
        double top = surfaceY();
        if (AquariumState.PHASE_DYING.equals(c.phase)) {
            s.flip = Math.min(1, s.flip + dt / CORPSE_FLIP_S);
            if (s.y > top) {
                s.y = Math.max(top, s.y - CORPSE_RISE * dt);
            }
            s.x += Math.sin(clock * 0.8 + s.phase) * 1.2 * dt;
        } else if (AquariumState.PHASE_SURFACE.equals(c.phase)) {
            s.flip = 1;
            if (s.y > top + 1) {
                s.y = Math.max(top, s.y - CORPSE_RISE * dt);
            }
        } else {
            s.flip = 1;
            double rest = restY(c);
            if (s.y < rest) {
                s.y = Math.min(rest, s.y + CORPSE_SINK * dt);
            }
        }
        s.x = clamp(s.x, 4, w - 5);
    }

    private void stepSwimmer(Swimmer s, double dt) {
        AquariumState.Creature c = s.creature;
        if (c.dead()) {
            stepCorpse(s, dt);
            return;
        }
        Food target = c.drifter() ? null : nearestFood(s);
        if (target != null) {
            s.tx = target.x;
            s.ty = c.bottomDweller() ? floor : target.y;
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
        double speed = speedOf(c) * c.speedMul() * (target != null ? 1.9 : 1.0);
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
        s.x = clamp(s.x + s.vx * dt, 3, w - 4);
        s.y = clamp(s.y + s.vy * dt, 6, c.bottomDweller() || "snail".equals(c.species) ? floor : floor - 4);
        if (c.bottomDweller() || "snail".equals(c.species)) {
            s.y = floor;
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
            if (!canEat(s.creature, f)) {
                continue;
            }
            double d = Math.hypot(f.x - s.x, f.y - s.y);
            if (isFavoriteFood(s.creature, f.type)) {
                d *= 0.7;
            }
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    private void pickTarget(Swimmer s) {
        AquariumState.Creature c = s.creature;
        s.tx = 8 + rnd.nextDouble() * (w - 16);
        s.ty = c.bottomDweller() || "snail".equals(c.species) ? floor : 10 + rnd.nextDouble() * (floor - 22);
        if (c.drifter()) {
            s.tx = clamp(s.x + rnd.nextDouble() * 40 - 20, 8, w - 8);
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


    /** 輕推太靠近的魚，避免擠成一坨。 */
    private void separate(double dt) {
        int n = order.size();
        for (int i = 0; i < n; i++) {
            Swimmer a = order.get(i);
            if (a.creature.dead()) {
                continue;
            }
            for (int j = i + 1; j < n; j++) {
                Swimmer b = order.get(j);
                if (b.creature.dead()) {
                    continue;
                }
                boolean aFloor = a.creature.bottomDweller() || "snail".equals(a.creature.species);
                boolean bFloor = b.creature.bottomDweller() || "snail".equals(b.creature.species);
                double min = aFloor && bFloor ? 14 : (aFloor || bFloor ? 10 : 18);
                if ("tetra".equals(a.creature.species) && "tetra".equals(b.creature.species)) {
                    min = 12;
                }
                double dx = b.x - a.x;
                double dy = aFloor || bFloor ? 0 : b.y - a.y;
                double dist = Math.hypot(dx, dy);
                if (dist < 0.01 || dist >= min) {
                    continue;
                }
                double push = (min - dist) * Math.min(1, dt * 8);
                double ux = dx / dist;
                double uy = dy / dist;
                a.x = clamp(a.x - ux * push * 0.5, 3, w - 4);
                b.x = clamp(b.x + ux * push * 0.5, 3, w - 4);
                if (!aFloor) {
                    a.y = clamp(a.y - uy * push * 0.5, 6, floor - 4);
                }
                if (!bFloor) {
                    b.y = clamp(b.y + uy * push * 0.5, 6, floor - 4);
                }
            }
        }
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
