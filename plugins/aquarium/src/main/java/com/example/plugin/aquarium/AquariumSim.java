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
    static final int MAX_BUBBLES = 60;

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
        /** #1470 連吃計數、近期幾口的時間、暫時吃飽剩幾秒、吃飽時下次吐泡倒數、開心剩幾秒。 */
        int bites;
        final List<Double> meals = new ArrayList<>();
        public double full;
        double fullBubble;
        public double happy;
        /** #1469 被潛水艇碰到後的冒泡冷卻。 */
        double bumpCd;
        /** #1474 河豚鼓氣、海龜加速剩幾秒；燈魚群隊形位置（-1 = 不在群裡）；從陶罐游出的進場剩幾秒。 */
        public double puff;
        public double boost;
        int slot = -1;
        public double enter;
        /** 被逗後離群短衝的秒數。 */
        double solo;
        /** #1516 連續深度 z（0 最前、1 最深）、想去的深度、下次重新決定的倒數、每秒變化量。 */
        public double z;
        double zTarget;
        double zRethink;
        public double vz;
        /** #1572 清道夫貼在玻璃上往上爬的高度（離沙地幾格，0 = 在沙地上）、在哪一側玻璃、正在啃的青苔與啃了幾秒。 */
        public double lift;
        public int wallSide;
        Algae chewing;
        double chew;
        double liftTarget;
        /** #1572 鼠魚翻沙的倒數。 */
        double sift = 2;

        public boolean isFull() {
            return full > 0;
        }

        Swimmer(AquariumState.Creature c, double x, double y, double phase) {
            this.creature = c;
            this.x = x;
            this.y = y;
            this.phase = phase;
            this.tx = x;
            this.ty = y;
            boolean floorKind = c.bottomDweller() || "snail".equals(c.species);
            this.z = floorKind ? 0 : AquariumZ.initialZ(c.variantSeed);
            this.zTarget = z;
            this.zRethink = 2 + Math.floorMod(c.variantSeed, 9);
        }

        /** #1516 依深度的縮放倍率（繪製與點擊判定共用）。 */
        public double depthScale() {
            return AquariumZ.scale(z);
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
        /** #1473 寄居蟹已經夾定這顆，魚和蝦就不搶。 */
        public boolean hermitClaim;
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
        /** #1470 金色泡泡（寶箱、吃到最愛）。 */
        public boolean gold;

        Bubble(double x, double y, double wobble, int size) {
            this.x = x;
            this.y = y;
            this.wobble = wobble;
            this.size = size;
        }
    }

    // ---------------------------------------------------------------- #1470 愛心、吃飽、擺飾互動（對齊網頁 pixel-aquarium-sim.js）
    static final int FULL_BITES = 2;
    static final int FULL_MEALS = 3;
    static final double FULL_WINDOW = 30;
    static final double FULL_TIME_MIN = 25;
    static final double FULL_TIME_MAX = 40;
    static final double FULL_SPEED_MUL = 0.72;
    static final double FULL_BOB = 2.4;
    static final double FULL_BUBBLE_MIN = 3.6;
    static final double FULL_BUBBLE_SPAN = 3.2;
    static final double HEART_LIFE = 1.15;
    static final double HAPPY_TIME = 3.2;
    static final int MAX_HEARTS = 40;
    static final double CHEST_OPEN_TIME = 2.6;
    static final double CHEST_COOLDOWN = 8;
    static final double CORAL_PULSE_TIME = 1.4;
    static final double PEARL_CHANCE = 0.3;
    static final double PEARL_LIFE = 2.4;
    public static final String CHEST = "treasure_chest";
    public static final String CORAL = "glowing_coral";
    public static final String LAMP = "shell_lamp";

    /** 往上飄、慢慢淡出的小愛心。 */
    public static final class Heart {
        public double x;
        public double y;
        double vx;
        double vy;
        public double age;
        public final double life;

        Heart(double x, double y, double vx, double vy, double life) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.life = life;
        }
    }

    /** 寶箱冒出的珍珠。 */
    public static final class Pearl {
        public double x;
        public double y;
        public double age;
        public final double life = PEARL_LIFE;

        Pearl(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    /** 擺飾的本機效果：只影響自己的畫面，不同步。 */
    public static final class DecorFx {
        public double chestOpen;
        public double chestCooldown;
        public double coralPulse;
        public boolean night;
        public final List<Pearl> pearls = new ArrayList<>();
    }

    // ---------------------------------------------------------------- #1473 缸壁青苔（對齊網頁 spawnAlgae／scrubAlgae）
    static final int MAX_ALGAE = 4;
    static final double ALGAE_INTERVAL = 28;
    static final double ALGAE_HIT_RADIUS = 10;

    /** 一塊青苔（缸壁、水面下、沙地上方）。 */
    public static final class Algae {
        public double x;
        public double y;
        public double age;

        Algae(double x, double y) {
            this.x = x;
            this.y = y;
        }
    }

    // ---------------------------------------------------------------- #1474 燈魚群、逗魚、進出場
    static final double PUFF_TIME = 1.35;
    static final double PUFF_SCALE = 1.45;
    static final double TURTLE_BOOST_TIME = 2.2;
    static final double TURTLE_BOOST_MUL = 2.2;
    static final double POKE_DASH_MUL = 2.4;
    static final double ENTER_TIME = 1.2;
    /** 點魚的命中半徑（小畫布像素）。 */
    static final double POKE_HIT_RADIUS = 9;
    static final double[][] TETRA_SLOTS = {{0, 0}, {-10, -5}, {-10, 5}, {-20, -1}, {8, -7}, {6, 7}};

    /** 燈魚群的中心：慢慢游向一個目標點，燈魚依 slot 錯開跟著。 */
    public static final class School {
        public double x;
        public double y;
        double tx;
        double ty;
        double wander;
        public double vx;
        double vy;
        /** #1516 魚群一起換深度。 */
        public double z = 0.3;
        double zTarget = 0.3;
        double zRethink = 7;
    }

    /** #1516 換深度用自己的亂數，不影響主模擬的亂數序列。 */
    private final Random depthRnd = new Random(1516);

    private final School school = new School();
    private boolean schoolReady;
    /** 第一次同步不播進出場（避免一打開整缸大爆炸）。 */
    private boolean synced;

    private final List<Algae> algae = new ArrayList<>();
    /** #1473 寄居蟹與蘋果螺（各自的亂數）。 */
    private final AquariumCritters critters = new AquariumCritters();
    private double algaeTimer;
    /** 青苔用自己的亂數，不影響魚的決定性。 */
    private final Random algaeRnd = new Random(1473);

    private final List<Heart> hearts = new ArrayList<>();
    private AquariumBackdrop.Scene scene;
    private int sceneW;
    private int sceneH;
    private final DecorFx decorFx = new DecorFx();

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
    /** #1468 飛行中的泡泡魚雷。 */
    private final List<AquariumTorpedo> torpedoes = new ArrayList<>();
    /** #1468 命中統計（測試、截圖用）：魚、潛水艇、牆／沙地。 */
    int torpedoFishHits;
    int torpedoSubHits;
    int torpedoWallPops;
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
        for (Heart ht : hearts) {
            ht.x *= sx;
            ht.y *= sy;
        }
        for (Algae a : algae) {
            a.x *= sx;
            a.y *= sy;
        }
        for (Pearl p : decorFx.pearls) {
            p.x *= sx;
            p.y *= sy;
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
        // #1474 只有「一般更新」才播進出場：第一次同步、或一次換掉一大批（示範缸 → 連線缸）都不播
        int gone = 0;
        int fresh = 0;
        for (Swimmer s : order) {
            if (!incoming.containsKey(s.creature.id)) {
                gone++;
            }
        }
        for (AquariumState.Creature c : state.creatures) {
            if (!swimmers.containsKey(c.id)) {
                fresh++;
            }
        }
        boolean fx = synced && !order.isEmpty() && gone <= MAX_SYNC_FX && fresh <= MAX_SYNC_FX;
        for (Swimmer s : order) {
            if (fx && !incoming.containsKey(s.creature.id) && !s.creature.dead()) {
                exitFx(s);
            }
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
            if (old == null && fx && !c.dead()
                    && !(Double.isFinite(c.spawnNx) && Double.isFinite(c.spawnNy))) {
                enterFromPot(s);
            }
            swimmers.put(c.id, s);
            order.add(s);
        }
        assignTetraSlots();
        synced = true;
    }

    /** 一次同步最多幾隻進出場才播特效。 */
    static final int MAX_SYNC_FX = 3;

    /** 陶罐口（新魚從這裡游出來）。 */
    double[] potMouth() {
        double[] h = AquariumCritters.home(this);
        return new double[] {h[0], h[1]};
    }

    /** 新來的魚：從陶罐口游出來，冒泡泡和愛心。 */
    private void enterFromPot(Swimmer s) {
        double[] m = potMouth();
        boolean bottom = s.creature.bottomDweller() || "snail".equals(s.creature.species);
        s.x = m[0];
        s.y = bottom ? floor : clamp(m[1], 10, floor - 4);
        s.enter = ENTER_TIME;
        s.dir = m[0] > w / 2.0 ? -1 : 1;
        s.tx = clamp(m[0] + s.dir * 40, 8, w - 8);
        s.ty = bottom ? floor : clamp(m[1] - 18, 10, floor - 6);
        s.retarget = ENTER_TIME + 0.5;
        for (int k = 0; k < 5; k++) {
            addBubble(s.x + (k - 2) * 1.5, s.y - 1, k % 3, false);
        }
        spawnHearts(s.x, s.y - 3, 2);
    }

    /** 離開的魚：一般魚化成一串金泡；稀客回家只冒普通泡泡。 */
    private void exitFx(Swimmer s) {
        double y = s.creature.bottomDweller() || "snail".equals(s.creature.species) ? floor - 3 : s.y;
        if (s.creature.visitor) {
            for (int k = 0; k < 4; k++) {
                addBubble(s.x + (k - 1.5) * 2, y - 1, k % 2, false);
            }
        } else {
            spawnGoldBubbles(s.x, y, 7);
        }
    }

    /** 燈魚依出現順序排隊形位置。 */
    private void assignTetraSlots() {
        int slot = 0;
        for (Swimmer s : order) {
            s.slot = "tetra".equals(s.creature.species) && !s.creature.dead() ? slot++ : -1;
        }
    }

    School school() {
        return school;
    }

    private void pickSchoolTarget() {
        double mx = Math.min(30, w * 0.25);
        double top = 10;
        double bottom = floor - 8;
        school.tx = mx + (w - 2 * mx) * rnd.nextDouble();
        school.ty = top + Math.max(0, bottom - top) * (0.15 + 0.7 * rnd.nextDouble());
        school.wander = 5 + rnd.nextDouble() * 6;
    }

    private void stepSchool(double dt) {
        if (!schoolReady) {
            school.x = w * 0.62;
            school.y = floor * 0.5;
            pickSchoolTarget();
            schoolReady = true;
        }
        school.wander -= dt;
        double dx = school.tx - school.x;
        double dy = school.ty - school.y;
        double dist = Math.hypot(dx, dy);
        if (dist < 4 || school.wander <= 0) {
            pickSchoolTarget();
        }
        double speed = 12 * 0.8;
        double dvx = dist > 0 ? dx / dist * speed : 0;
        double dvy = dist > 0 ? dy / dist * speed * 0.6 : 0;
        double k = Math.min(1, dt * 1.2);
        school.vx += (dvx - school.vx) * k;
        school.vy += (dvy - school.vy) * k;
        school.x = clamp(school.x + school.vx * dt, 12, w - 12);
        school.y = clamp(school.y + school.vy * dt, 18, Math.max(18, floor - 8));
        school.zRethink -= dt;
        if (school.zRethink <= 0) {
            school.zTarget = pickDepth();
            school.zRethink = AquariumZ.RETHINK_MIN_S + depthRnd.nextDouble() * AquariumZ.RETHINK_SPAN_S;
        }
        school.z = AquariumZ.approach(school.z, school.zTarget, AquariumZ.FISH_RATE, dt);
    }

    /** #1516 下一個想去的深度：四成游向深處、四成游回前面、兩成在中間。 */
    private double pickDepth() {
        double r = depthRnd.nextDouble();
        if (r < 0.4) {
            return 0.65 + depthRnd.nextDouble() * 0.35;
        }
        if (r < 0.8) {
            return depthRnd.nextDouble() * 0.22;
        }
        return 0.3 + depthRnd.nextDouble() * 0.3;
    }

    /** #1516 每隻魚的深度：追飼料時游到最前面、在魚群裡跟著魚群，其餘偶爾換一個深度；底棲生物固定在最前。 */
    private void stepDepth(Swimmer s, Food target, boolean inSchool, double dt) {
        AquariumState.Creature c = s.creature;
        if (c.bottomDweller() || "snail".equals(c.species)) {
            s.z = 0;
            s.zTarget = 0;
            s.vz = 0;
            return;
        }
        double rate = AquariumZ.FISH_RATE;
        if (target != null) {
            s.zTarget = 0;
            rate = AquariumZ.FOOD_RATE;
        } else if (inSchool) {
            s.zTarget = school.z;
        } else {
            s.zRethink -= dt;
            if (s.zRethink <= 0) {
                s.zTarget = pickDepth();
                s.zRethink = AquariumZ.RETHINK_MIN_S + depthRnd.nextDouble() * AquariumZ.RETHINK_SPAN_S;
            }
        }
        double before = s.z;
        s.z = AquariumZ.approach(s.z, s.zTarget, rate, dt);
        s.vz = dt > 0 ? (s.z - before) / dt : 0;
    }

    /** #1516 深度 z 時，游動的魚最低能到哪一列（越深越往上收）。 */
    double swimBottom(double z) {
        return floor - 4 - AquariumZ.lift(z, AquariumBackdrop.SURFACE, floor);
    }

    /**
     * #1474 逗魚（對齊網頁 pokeFish）：河豚鼓氣、海龜加速並冒愛心，其他魚轉身往遠離點的方向短衝、冒泡。
     * fromX 是點下去的位置（別人逗魚時也一樣）。
     */
    public void poke(Swimmer fish, double fromX) {
        if (fish == null || fish.creature.dead()) {
            return;
        }
        fish.happy = Math.max(fish.happy, HAPPY_TIME * 0.7);
        String kind = fish.creature.species;
        if ("puffer".equals(kind)) {
            fish.puff = PUFF_TIME;
            addBubble(fish.x, fish.y - 4, 0, false);
        } else if ("turtle".equals(kind)) {
            fish.boost = TURTLE_BOOST_TIME;
            spawnHearts(fish.x, fish.y - 4, 2);
        } else {
            int away = fish.x >= fromX ? 1 : -1;
            fish.dir = away;
            fish.vx = away * speedOf(fish.creature) * POKE_DASH_MUL;
            fish.vy = (rnd.nextDouble() - 0.5) * 10;
            boolean bottom = fish.creature.bottomDweller() || "snail".equals(kind);
            fish.tx = clamp(fish.x + away * 30, 8, w - 8);
            fish.ty = bottom ? floor : clamp(fish.y + (rnd.nextDouble() - 0.5) * 16, 10, floor - 6);
            fish.retarget = 1.2;
            fish.solo = 1.2;
            addBubble(fish.x, fish.y - 3, 1, false);
            if (rnd.nextDouble() < 0.55) {
                spawnHearts(fish.x, fish.y - 2, 1);
            }
        }
    }

    /** 點得到的魚（活的、最近的）。 */
    public Swimmer pokeTarget(double x, double y) {
        Swimmer best = null;
        double bd = Double.MAX_VALUE;
        for (Swimmer s : order) {
            if (s.creature.dead()) {
                continue;
            }
            // #1516 深處的魚比較小：距離依縮放換算；重疊時前面的魚優先
            double d = Math.hypot(s.x - x, s.y - y) / s.depthScale();
            if (d >= POKE_HIT_RADIUS) {
                continue;
            }
            double score = d + s.z * 6;
            if (score < bd) {
                bd = score;
                best = s;
            }
        }
        return best;
    }

    private Swimmer spawn(AquariumState.Creature c) {
        double[] slot = slotFor(c);
        double x = slot[0];
        double y = slot[1];
        boolean placed = !c.dead() && Double.isFinite(c.spawnNx) && Double.isFinite(c.spawnNy);
        if (placed) {
            double[] p = AquariumReleaseCoords.worldFromNorm(c.spawnNx, c.spawnNy, w, h, floor,
                    AquariumBackdrop.SURFACE, c.species);
            x = p[0];
            y = p[1];
        }
        if (c.dead()) {
            // 第一次看到就已經死了（剛開啟或重新連線）：直接擺在對應階段的位置
            y = AquariumState.PHASE_BONES.equals(c.phase) ? restY(c)
                    : AquariumState.PHASE_SURFACE.equals(c.phase) ? surfaceY()
                    : clamp(slot[1], surfaceY(), floor - 10);
        }
        Swimmer s = new Swimmer(c, x, y, rnd.nextDouble() * Math.PI * 2);
        if (placed && !c.dead()) {
            s.z = 0;
            s.zTarget = 0;
            s.zRethink = 4;
            if (c.bottomDweller() || "snail".equals(c.species)) {
                s.enter = ENTER_TIME;
                s.ty = floor;
            } else if (c.drifter()) {
                s.enter = ENTER_TIME;
                s.ty = Math.max(AquariumBackdrop.SURFACE + 8, s.y - 22);
            } else {
                pickTarget(s);
            }
        }
        s.dir = rnd.nextBoolean() ? 1 : -1;
        s.flip = c.dead() ? 1 : 0;
        if (!c.dead() && !placed) {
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
        if (f.hermitClaim) {
            return false;
        }
        if (ALGAE.equals(f.type)) {
            return "turtle".equals(c.species) || "shrimp".equals(c.species) || "crab".equals(c.species)
                    || c.cleaner();
        }
        return true;
    }

    /** 魚類偏愛豐年蝦，海龜／蝦／蟹偏愛海藻錠。 */
    static boolean isFavoriteFood(AquariumState.Creature c, String type) {
        if (c == null || type == null || "jelly".equals(c.species)) {
            return false;
        }
        if ("turtle".equals(c.species) || "shrimp".equals(c.species) || "crab".equals(c.species)
                || c.cleaner()) {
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

    // ---------------------------------------------------------------- 泡泡魚雷（#1468）

    List<AquariumTorpedo> torpedoes() {
        return torpedoes;
    }

    /**
     * #1513 對戰模式（伺服器支援時由面板打開）：潛水艇的命中交給伺服器判定（本機不再自己撞艇），
     * 魚雷穿過魚只嚇散不爆開，速度跟伺服器一樣用缸寬比例，畫面上的命中位置才對得上。
     */
    private boolean battle;

    void setBattle(boolean on) {
        battle = on;
    }

    boolean battle() {
        return battle;
    }

    /** 從某台潛水艇的艇鼻發射一顆；同時太多顆時不發。 */
    AquariumTorpedo fireFrom(AquariumSubmarine m) {
        int dir = m.dir < 0 ? -1 : 1;
        double k = AquariumZ.scale(m.z);
        AquariumTorpedo t = launchTorpedo(m.x + dir * (AquariumSubmarine.W / 2 * k + 2), m.y + k, dir, m);
        if (t != null) {
            t.z = m.z;
        }
        return t;
    }

    /** 在 (x, y) 放一顆往 dir 飛的魚雷（遠端的 owner 為 null）。 */
    AquariumTorpedo launchTorpedo(double x, double y, int dir, AquariumSubmarine owner) {
        if (torpedoes.size() >= AquariumTorpedo.MAX_LIVE) {
            return null;
        }
        AquariumTorpedo t = new AquariumTorpedo(clamp(x, 3, w - 4), clamp(y, AquariumBackdrop.SURFACE + 3, floor - 2),
                dir, owner);
        torpedoes.add(t);
        return t;
    }

    private void stepTorpedoes(double dt) {
        for (Iterator<AquariumTorpedo> it = torpedoes.iterator(); it.hasNext(); ) {
            AquariumTorpedo t = it.next();
            t.age += dt;
            double speed = battle ? AquariumBattleView.TORPEDO_SPEED_NORM * w : AquariumTorpedo.SPEED;
            t.x += t.dir * speed * dt;
            t.y += Math.sin(t.age * 9) * 3 * dt;
            t.trailClock += dt;
            if (t.trailClock >= 0.06 && bubbles.size() < MAX_BUBBLES) {
                t.trailClock = 0;
                bubbles.add(new Bubble(t.x - t.dir * 4, t.y + rnd.nextInt(3) - 1, rnd.nextDouble() * 6.28, 1));
            }
            if (t.x <= 2 || t.x >= w - 3 || t.y <= AquariumBackdrop.SURFACE + 2 || t.y >= floor - 1
                    || t.age >= AquariumTorpedo.LIFE_S) {
                popTorpedo(t, 5);
                torpedoWallPops++;
                it.remove();
                continue;
            }
            if (!t.armed()) {
                continue;
            }
            AquariumSubmarine hitSub = null;
            for (AquariumSubmarine m : battle ? java.util.Collections.<AquariumSubmarine>emptyList() : allSubs()) {
                // #1516 前後深度差太多就擦身而過（對戰時交給伺服器判定，同一個門檻）
                if (m != t.owner && AquariumZ.sameLane(m.z, t.z) && m.hit(t.x, t.y, 1)) {
                    hitSub = m;
                    break;
                }
            }
            if (hitSub != null) {
                hitSub.knock(t.dir, (hitSub.y - t.y) * 0.3, AquariumTorpedo.SUB_KNOCK, AquariumTorpedo.SUB_WOBBLE_S);
                popTorpedo(t, 10);
                torpedoSubHits++;
                it.remove();
                continue;
            }
            Swimmer fish = null;
            for (Swimmer s : order) {
                if (!s.creature.dead() && AquariumZ.sameLane(s.z, t.z)
                        && Math.hypot(s.x - t.x, s.y - t.y) < AquariumTorpedo.FISH_HIT * s.depthScale()) {
                    fish = s;
                    break;
                }
            }
            if (fish != null && battle) {
                // #1513 對戰中魚雷穿過魚：只嚇散（每顆一次），繼續飛
                if (!t.scared) {
                    t.scared = true;
                    scareFish(t.x, t.y, AquariumTorpedo.SCATTER_RADIUS, 1.0);
                    torpedoFishHits++;
                }
            } else if (fish != null) {
                scareFish(t.x, t.y, AquariumTorpedo.SCATTER_RADIUS, 1.0);
                popTorpedo(t, 7);
                torpedoFishHits++;
                it.remove();
            }
        }
    }

    /** 魚雷爆成一團泡泡。 */
    private void popTorpedo(AquariumTorpedo t, int n) {
        t.done = true;
        for (int i = 0; i < n && bubbles.size() < MAX_BUBBLES; i++) {
            bubbles.add(new Bubble(clamp(t.x + rnd.nextInt(7) - 3, 2, w - 3), clamp(t.y + rnd.nextInt(5) - 2, 2, floor),
                    rnd.nextDouble() * 6.28, 1 + rnd.nextInt(2)));
        }
    }

    /**
     * 嚇散 (x, y) 附近的魚：往外竄開、換個遠一點的目的地（不傷魚、不動任何數值）。
     * strength 1 為魚雷命中；回傳嚇到幾隻。
     */
    public int scareFish(double x, double y, double radius, double strength) {
        int n = 0;
        for (Swimmer s : order) {
            AquariumState.Creature c = s.creature;
            if (c.dead()) {
                continue;
            }
            double dx = s.x - x;
            double dy = s.y - y;
            double d = Math.hypot(dx, dy);
            if (d >= radius) {
                continue;
            }
            double ux = d < 0.01 ? (rnd.nextBoolean() ? 1 : -1) : dx / d;
            double uy = d < 0.01 ? -0.5 : dy / d;
            boolean bottom = c.bottomDweller() || "snail".equals(c.species);
            s.vx += ux * 45 * strength;
            if (!bottom) {
                s.vy += uy * 25 * strength;
            }
            s.tx = clamp(s.x + ux * 45, 8, w - 8);
            s.ty = bottom ? floor : clamp(s.y + uy * 25, 10, floor - 6);
            s.retarget = 1.6;
            if (Math.abs(ux) > 0.2) {
                s.dir = ux > 0 ? 1 : -1;
            }
            n++;
        }
        return n;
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
            // #1474 燈魚好奇時先離群去看泡泡
            s.solo = Math.max(s.solo, BUBBLE_CURIOUS_S);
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
        // #1474 和本機點魚同一套反應（河豚鼓氣、海龜加速、其他魚轉身短衝）
        poke(fish, x);
        return fish;
    }

    /** 套用別人的刷青苔：本機青苔位置不同，先冒一串泡泡並讓附近的魚靠過來看。 */
    public void remoteScrub(double x, double y) {
        // #1473 每台青苔位置不同：附近有就刷掉最近那塊（冒泡、愛心、魚開心），沒有才只冒泡引魚
        Algae near = nearestAlgae(x, y, REMOTE_SCRUB_RADIUS);
        if (near != null) {
            scrubAlgae(near);
            return;
        }
        for (int k = 0; k < 4 && bubbles.size() < MAX_BUBBLES; k++) {
            bubbles.add(new Bubble(clamp(x + (k - 1.5), 2, w - 3), clamp(y - 1, 2, floor),
                    rnd.nextDouble() * 6.28, k % 2 + 1));
        }
        attractFishTo(x, y);
    }

    // ---------------------------------------------------------------- #1572 清潔生物

    /** 啃完一塊青苔要幾秒。 */
    static final double CLEANER_CHEW_S = 3.0;
    /** 清道夫在玻璃上爬的速度（格／秒）。 */
    static final double PLECO_CLIMB_SPEED = 4.0;
    /** 底棲清潔生物搆得到「沙地上方」青苔的高度。 */
    static final double CLEANER_FLOOR_REACH = 20;
    /** 鼠魚多久翻一次沙（秒）。 */
    static final double CORY_SIFT_MIN = 3.5;
    static final double CORY_SIFT_SPAN = 4.0;
    int cleanerAlgaeEaten;
    int corySifts;

    /** 左右玻璃上清道夫貼著的 x。 */
    double wallX(int side) {
        return side < 0 ? 4 : w - 5;
    }

    /** 青苔在哪一側玻璃（-1 左、1 右、0 不在玻璃上）。 */
    int wallSideOf(Algae a) {
        if (a.x <= 14) {
            return -1;
        }
        if (a.x >= w - 15) {
            return 1;
        }
        return 0;
    }

    /** 清潔生物能去啃的青苔：清道夫可以爬玻璃，其他只吃沙地上方那一圈。 */
    Algae cleanerAlgaeFor(Swimmer s) {
        Algae best = null;
        double bd = Double.MAX_VALUE;
        boolean pleco = "pleco".equals(s.creature.species);
        for (Algae a : algae) {
            boolean low = floor - a.y <= CLEANER_FLOOR_REACH;
            boolean wall = wallSideOf(a) != 0;
            if (!low && !(pleco && wall)) {
                continue;
            }
            if ("nerite".equals(s.creature.species) || pleco) {
                double tx = pleco && wall ? wallX(wallSideOf(a)) : a.x;
                double d = Math.abs(tx - s.x);
                if (d < bd) {
                    bd = d;
                    best = a;
                }
            }
        }
        return best;
    }

    /**
     * 清潔生物的行為；回傳 true 代表這一格已經處理完移動（清道夫正貼在玻璃上）。
     * 清道夫和斑馬螺去啃青苔、清道夫會爬上左右玻璃；鼠魚隔一陣子在沙底翻找冒小泡；大和米蝦撿沉底的飼料（一般底棲覓食）。
     */
    boolean stepCleaner(Swimmer s, double dt) {
        AquariumState.Creature c = s.creature;
        if ("cory".equals(c.species)) {
            s.sift -= dt;
            if (s.sift <= 0) {
                s.sift = CORY_SIFT_MIN + rnd.nextDouble() * CORY_SIFT_SPAN;
                corySifts++;
                for (int i = 0; i < 2 && bubbles.size() < MAX_BUBBLES; i++) {
                    bubbles.add(new Bubble(clamp(s.x + s.dir * 5 + i, 2, w - 3), floor - 1 - i, rnd.nextDouble() * 6.28, 0));
                }
            }
            return false;
        }
        boolean pleco = "pleco".equals(c.species);
        if (!pleco && !"nerite".equals(c.species)) {
            return false;
        }
        if (s.chewing != null && !algae.contains(s.chewing)) {
            // 被別人刷掉了
            s.chewing = null;
            s.chew = 0;
            s.liftTarget = 0;
        }
        if (pleco && (s.lift > 0 || s.liftTarget > 0)) {
            s.x = wallX(s.wallSide);
            s.vx = 0;
            s.vy = 0;
            s.dir = s.wallSide < 0 ? -1 : 1;
            double d = s.liftTarget - s.lift;
            if (Math.abs(d) > 0.5) {
                s.lift = clamp(s.lift + Math.signum(d) * Math.min(Math.abs(d), PLECO_CLIMB_SPEED * dt), 0, floor - 8);
            } else {
                s.lift = s.liftTarget;
                if (s.chewing != null) {
                    s.chew += dt;
                    if (s.chew >= CLEANER_CHEW_S) {
                        eatAlgae(s.chewing);
                        cleanerAlgaeEaten++;
                        s.chewing = null;
                        s.chew = 0;
                        s.liftTarget = 0;
                    }
                }
            }
            if (s.lift <= 0 && s.liftTarget <= 0) {
                s.lift = 0;
                s.x = clamp(s.wallSide < 0 ? s.x + 3 : s.x - 3, 3, w - 4);
                pickTarget(s);
                return false;
            }
            s.y = floor - s.lift;
            return true;
        }
        Algae a = s.chewing != null ? s.chewing : cleanerAlgaeFor(s);
        if (a == null) {
            return false;
        }
        int side = wallSideOf(a);
        boolean climb = pleco && side != 0 && floor - a.y > CLEANER_FLOOR_REACH;
        double tx = climb ? wallX(side) : a.x;
        s.tx = clamp(tx, 3, w - 4);
        s.ty = floor;
        s.retarget = Math.max(s.retarget, 1.0);
        if (Math.abs(s.x - tx) < 2.5) {
            s.chewing = a;
            if (climb) {
                s.wallSide = side;
                s.liftTarget = clamp(floor - a.y, 1, floor - 8);
                return true;
            }
            s.vx *= 0.5;
            s.chew += dt;
            if (s.chew >= CLEANER_CHEW_S) {
                eatAlgae(a);
                cleanerAlgaeEaten++;
                s.chewing = null;
                s.chew = 0;
                pickTarget(s);
            }
        }
        return false;
    }

    /** 往前推 dt 秒（建議 ≤ 0.2）。 */
    public void step(double dt) {
        clock += dt;
        sub.step(dt, clock, w, AquariumBackdrop.SURFACE, floor, subInput, subOther);
        for (AquariumSubmarine m : remoteSubs.values()) {
            m.step(dt, clock, w, AquariumBackdrop.SURFACE, floor, null, m.target);
        }
        for (AquariumSubmarine m : allSubs()) {
            m.stepKick(dt);
            m.stepBeam(dt);
        }
        stepTorpedoes(dt);
        stepSubTail(dt);
        stepFood(dt);
        stepSchool(dt);
        for (Swimmer s : order) {
            stepSwimmer(s, dt);
        }
        stepSubInteractions(dt);
        separate(dt);
        stepHearts(dt);
        stepDecorFx(dt);
        stepAlgae(dt);
        if (critters.active) {
            critters.step(this, dt, !hasSnailCreature());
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

    // ---------------------------------------------------------------- #1469 魚閃避潛水艇＋頭燈

    /** 對齊網頁 pixel-aquarium-dodge.js。 */
    /** #1573 潛水員呼吸冒泡間隔（秒）：停著／游快時；被擊中時氧氣瓶噴泡的間隔。 */
    static final double DIVER_BREATH_S = 0.55;
    static final double DIVER_BREATH_FAST_S = 0.3;
    static final double DIVER_BURST_S = 0.1;
    static final double SUB_DODGE_RADIUS = 28;
    static final double SUB_DODGE_PUSH = 34;
    static final double SUB_BUMP_PUSH = 10;
    static final double SUB_BUMP_COOLDOWN = 1.2;
    static final double SUB_WOBBLE_TIME = 0.45;
    /** 魚身半寬／半高（橢圓碰撞近似）。 */
    static final double FISH_HALF_W = 4;
    static final double FISH_HALF_H = 2;
    /** 頭燈白天／夜間強度（網頁 beamStrength）。 */
    static final double BEAM_DAY = 0.42;
    static final double BEAM_NIGHT = 0.85;

    int subBumps;
    int subDodges;
    /** 本機日夜時段的夜間（面板依 #1471 日夜燈光設定）；貝殼夜燈也算夜間。 */
    private boolean clockNight;

    public void setClockNight(boolean night) {
        clockNight = night;
    }

    /** 本機時間 19:00–06:00 算夜間。 */
    static boolean isNightHour(int hour) {
        return hour >= 19 || hour < 6;
    }

    boolean headlightNight() {
        return clockNight || decorFx.night;
    }

    /** 這台艇現在頭燈的實際濃度（0 = 不畫）。 */
    double beamStrength(AquariumSubmarine m) {
        if (m == null || m.beam <= 0.02) {
            return 0;
        }
        return m.beam * (headlightNight() ? BEAM_NIGHT : BEAM_DAY);
    }

    /** 頭燈光錐長度：一般 54 格，畫布縮小時跟著縮短（減料）。 */
    int beamLength() {
        return (int) Math.max(18, Math.min(54, Math.round(w * 0.24)));
    }

    /** 每一台看得到的艇：附近的魚躲開；真的碰到就輕推到艇身外、冒一串泡泡、艇身小晃（有冷卻，不傷魚）。 */
    private void stepSubInteractions(double dt) {
        List<AquariumSubmarine> subs = allSubs();
        for (Swimmer s : order) {
            if (s.creature.dead()) {
                continue;
            }
            s.bumpCd = Math.max(0, s.bumpCd - dt);
            for (AquariumSubmarine m : subs) {
                dodgeFish(s, m, dt);
            }
        }
    }

    /** 回傳 2 = 碰到、1 = 閃避、0 = 太遠。 */
    int dodgeFish(Swimmer s, AquariumSubmarine m, double dt) {
        // #1573 深度差太多：魚從潛水員前面或後面游過去，不閃、不碰、不冒泡、不晃（同魚雷／對戰的判定門檻）
        if (!AquariumZ.sameLane(s.z, m.z)) {
            return 0;
        }
        double dx = s.x - m.x;
        double dy = s.y - m.y;
        double d = Math.hypot(dx, dy);
        double zone = SUB_DODGE_RADIUS + Math.max(AquariumSubmarine.W, AquariumSubmarine.H) / 2;
        if (d > zone) {
            return 0;
        }
        double nx = d > 0.001 ? dx / d : s.dir;
        double ny = d > 0.001 ? dy / d : 0;
        double near = 1 - Math.min(1, d / zone);
        boolean bottom = s.creature.bottomDweller() || "snail".equals(s.creature.species);
        s.vx += nx * SUB_DODGE_PUSH * near * dt * 3;
        if (!bottom) {
            s.vy += ny * SUB_DODGE_PUSH * near * dt * 2;
        }
        // 換個遠離潛水艇的目的地，像被嚇到一樣游開
        s.tx = clamp(s.x + nx * 30, 8, w - 8);
        if (!bottom) {
            s.ty = clamp(s.y + ny * 12, 10, floor - 4);
        }
        s.retarget = Math.max(s.retarget, 2);
        double rx = AquariumSubmarine.W / 2 + FISH_HALF_W;
        double ry = AquariumSubmarine.H / 2 + FISH_HALF_H;
        if (dx * dx / (rx * rx) + dy * dy / (ry * ry) >= 1) {
            subDodges++;
            return 1;
        }
        // 輕碰：沿著「艇中心 → 魚」推到橢圓外緣再多一點
        double reach = 1 / Math.sqrt(nx * nx / (rx * rx) + ny * ny / (ry * ry));
        s.x = clamp(m.x + nx * reach * 1.05, 3, w - 4);
        if (!bottom) {
            s.y = clamp(m.y + ny * reach * 1.05, 6, floor - 4);
        }
        s.vx += nx * SUB_BUMP_PUSH;
        if (!bottom) {
            s.vy += ny * SUB_BUMP_PUSH * 0.6;
        }
        if (s.bumpCd <= 0) {
            s.bumpCd = SUB_BUMP_COOLDOWN;
            m.wobble = Math.max(m.wobble, SUB_WOBBLE_TIME);
            subBumps++;
            for (int i = 0; i < 4 && bubbles.size() < MAX_BUBBLES; i++) {
                bubbles.add(new Bubble(s.x + (i - 1.5), s.y - 1 - i, rnd.nextDouble() * 6.28, i % 2));
            }
        }
        return 2;
    }

    /**
     * #1573 潛水員的呼吸氣泡：呼吸器一直冒小泡泡（游快時冒得勤一點）；
     * 被擊中時改成氧氣瓶噴出一大串泡泡。
     */
    private void stepSubTail(double dt) {
        for (AquariumSubmarine m : allSubs()) {
            m.tailClock += dt;
            if (m.sunk) {
                if (m.tailClock >= DIVER_BURST_S) {
                    m.tailClock = 0;
                    for (int i = 0; i < 2 && bubbles.size() < MAX_BUBBLES; i++) {
                        bubbles.add(new Bubble(m.x - m.dir * 3 + (rnd.nextDouble() - 0.5) * 4, m.y - 4 - i * 2,
                                rnd.nextDouble() * 6.28, i == 0 ? 0 : 1));
                    }
                }
                continue;
            }
            double every = m.speed() > 14 ? DIVER_BREATH_FAST_S : DIVER_BREATH_S;
            if (m.tailClock >= every && bubbles.size() < MAX_BUBBLES) {
                m.tailClock = 0;
                // 從面鏡上方的呼吸器冒出來
                bubbles.add(new Bubble(m.x + m.dir * (AquariumSubmarine.W / 2 - 2), m.y - AquariumSubmarine.H / 2.0 + 2,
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
        // #1516 遺體慢慢漂回最前面那層（骨頭躺在前面的沙上，不會被岩石擋住）
        s.z = AquariumZ.approach(s.z, 0, AquariumZ.FISH_RATE, dt);
        s.vz = 0;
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
        if (c.cleaner() && stepCleaner(s, dt)) {
            return;
        }
        stepFullness(s, dt);
        s.puff = Math.max(0, s.puff - dt);
        s.boost = Math.max(0, s.boost - dt);
        s.enter = Math.max(0, s.enter - dt);
        // #1470 吃飽了就不搶食，慢慢游、上下輕晃
        Food target = c.drifter() || s.isFull() || s.enter > 0 || s.chewing != null ? null : nearestFood(s);
        s.solo = Math.max(0, s.solo - dt);
        boolean inSchool = target == null && s.slot >= 0 && s.enter <= 0 && s.solo <= 0;
        if (target != null) {
            s.tx = target.x;
            s.ty = c.bottomDweller() ? floor : target.y;
            // #1516 飼料在最前面那層：要游到前面才吃得到
            if (Math.abs(s.x - target.x) < 3 && Math.abs(s.y - target.y) < 4 && s.z <= AquariumZ.EAT_Z) {
                food.remove(target);
                eaten++;
                s.retarget = 0;
                onEat(s, target);
            }
        } else if (inSchool) {
            // #1474 燈魚群：跟著魚群中心、依 slot 錯開
            double[] o = TETRA_SLOTS[s.slot % TETRA_SLOTS.length];
            s.tx = clamp(school.x + o[0], 4, w - 5);
            s.ty = clamp(school.y + o[1], 8, floor - 4);
        } else {
            s.retarget -= dt;
            if (s.retarget <= 0 || (Math.abs(s.x - s.tx) < 2 && Math.abs(s.y - s.ty) < 2)) {
                pickTarget(s);
            }
        }
        stepDepth(s, target, inSchool, dt);
        boolean floorKind = c.bottomDweller() || "snail".equals(c.species);
        double bottom = floorKind ? floor : swimBottom(s.z);
        if (!floorKind && s.ty > bottom - 1) {
            s.ty = bottom - 1;
        }
        double speed = speedOf(c) * c.speedMul() * (target != null ? 1.9 : 1.0);
        if (inSchool) {
            speed *= Math.hypot(s.tx - s.x, s.ty - s.y) > 12 ? 1.7 : 0.9;
        }
        if (s.boost > 0) {
            speed *= TURTLE_BOOST_MUL;
        }
        if (s.isFull()) {
            speed *= FULL_SPEED_MUL;
        }
        double dx = s.tx - s.x;
        double dy = s.ty - s.y;
        if (s.isFull() && !c.bottomDweller() && !"snail".equals(c.species)) {
            dy += Math.sin(clock * 1.4 + s.phase) * FULL_BOB;
        }
        double dist = Math.max(0.001, Math.hypot(dx, dy));
        // #1516 遠處的魚看起來游得慢：水平速度跟縮放一起變小
        double wantVx = dx / dist * speed * s.depthScale();
        double wantVy = dy / dist * speed;
        if (c.drifter()) {
            wantVy += Math.sin(s.phase + clock * 1.3) * 2;
        }
        s.vx += (wantVx - s.vx) * Math.min(1, dt * 2.5);
        s.vy += (wantVy - s.vy) * Math.min(1, dt * 2.5);
        s.x = clamp(s.x + s.vx * dt, 3, w - 4);
        s.y = clamp(s.y + s.vy * dt, 6, bottom);
        if (c.bottomDweller() || "snail".equals(c.species)) {
            if (s.enter > 0 && s.y < floor - 0.5) {
                s.y = Math.min(floor, s.y + 32 * dt);
            } else {
                s.y = floor;
            }
        }
        if (inSchool && Math.abs(school.vx) > 1.4) {
            // 小魚群一起轉彎
            s.dir = school.vx > 0 ? 1 : -1;
        } else if (Math.abs(s.vx) > 0.6) {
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
            case "amano":
                return 6;
            case "nerite":
                return 2;
            case "pleco":
                return 4;
            case "cory":
                return 7;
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


    // ---------------------------------------------------------------- #1470 吃東西的回饋與擺飾

    /** 吃到一口：豐年蝦每口一顆愛心；連吃兩口冒一串愛心並開心一下；短時間連吃三口就暫時吃飽。 */
    private void onEat(Swimmer s, Food f) {
        if (SHRIMP.equals(f.type) || isFavoriteFood(s.creature, f.type)) {
            spawnHearts(f.x, f.y - 2, 1);
        }
        s.bites++;
        if (s.bites >= FULL_BITES) {
            s.bites = 0;
            s.happy = Math.max(s.happy, HAPPY_TIME);
            spawnHearts(f.x, f.y - 2, 3);
            addBubble(f.x + 1, f.y - 4, 1, false);
        }
        noteMeal(s, f.type);
    }

    /** 記一口；30 秒內第三口就進入吃飽（25–40 秒），回傳是否剛吃飽。 */
    boolean noteMeal(Swimmer s, String type) {
        if (s == null || s.isFull()) {
            return false;
        }
        s.meals.add(clock);
        s.meals.removeIf(t -> clock - t > FULL_WINDOW);
        if (s.meals.size() < FULL_MEALS) {
            return false;
        }
        double r = rnd.nextDouble();
        s.full = FULL_TIME_MIN + r * (FULL_TIME_MAX - FULL_TIME_MIN);
        s.fullBubble = 1.1 + r * 1.4;
        s.meals.clear();
        boolean fav = isFavoriteFood(s.creature, type);
        spawnHearts(s.x, s.y - 5, fav ? 6 : 3);
        addBubble(s.x, s.y - 6, fav ? 1 : 0, false);
        if (fav) {
            spawnGoldBubbles(s.x, s.y - 5, 2);
        }
        return true;
    }

    /** 測試用：讓這隻立刻吃下一口（不必游過去）。 */
    void feedSwimmerForTests(Swimmer s, String type) {
        Food f = new Food();
        f.x = s.x;
        f.y = s.y;
        f.type = normalizeFoodType(type);
        eaten++;
        onEat(s, f);
    }

    private void stepFullness(Swimmer s, double dt) {
        s.happy = Math.max(0, s.happy - dt);
        if (!s.isFull()) {
            s.full = 0;
            return;
        }
        s.full = Math.max(0, s.full - dt);
        if (s.full <= 0) {
            s.fullBubble = 0;
            return;
        }
        s.fullBubble -= dt;
        if (s.fullBubble <= 0) {
            addBubble(s.x + s.dir * 3, s.y - 3, 0, false);
            s.fullBubble = FULL_BUBBLE_MIN + rnd.nextDouble() * FULL_BUBBLE_SPAN;
        }
    }

    public List<Heart> hearts() {
        return hearts;
    }

    public DecorFx decorFx() {
        return decorFx;
    }

    void spawnHearts(double x, double y, int count) {
        for (int i = 0; i < count; i++) {
            if (hearts.size() >= MAX_HEARTS) {
                hearts.remove(0);
            }
            hearts.add(new Heart(x + (rnd.nextDouble() - 0.5) * 10, y + (rnd.nextDouble() - 0.5) * 6,
                    (rnd.nextDouble() - 0.5) * 6, -8 - rnd.nextDouble() * 8, HEART_LIFE + rnd.nextDouble() * 0.25));
        }
    }

    /** 一串金色泡泡往水面飄。 */
    void spawnGoldBubbles(double x, double y, int count) {
        for (int i = 0; i < count; i++) {
            addBubble(x + (rnd.nextDouble() - 0.5) * 6, y + (rnd.nextDouble() - 0.5) * 4, i % 3 == 0 ? 2 : 1, true);
        }
    }

    private void addBubble(double x, double y, int size, boolean gold) {
        if (bubbles.size() >= MAX_BUBBLES) {
            bubbles.remove(0);
        }
        Bubble b = new Bubble(clamp(x, 2, w - 3), clamp(y, 4, floor), rnd.nextDouble() * 6.28, Math.max(1, size));
        b.gold = gold;
        bubbles.add(b);
    }

    private void stepHearts(double dt) {
        for (Iterator<Heart> it = hearts.iterator(); it.hasNext(); ) {
            Heart ht = it.next();
            ht.age += dt;
            ht.x += ht.vx * dt;
            ht.y += ht.vy * dt;
            ht.vy *= Math.max(0, 1 - dt * 0.8);
            if (ht.age >= ht.life) {
                it.remove();
            }
        }
    }

    private void stepDecorFx(double dt) {
        DecorFx fx = decorFx;
        fx.chestOpen = Math.max(0, fx.chestOpen - dt);
        fx.chestCooldown = Math.max(0, fx.chestCooldown - dt);
        fx.coralPulse = Math.max(0, fx.coralPulse - dt);
        for (Iterator<Pearl> it = fx.pearls.iterator(); it.hasNext(); ) {
            Pearl p = it.next();
            p.age += dt;
            p.y -= dt * 6;
            if (p.age >= p.life) {
                it.remove();
            }
        }
    }

    /** 擺飾的腳底中心與精靈大小（與繪製同一組位置）：{cx, feetY, w, h}。 */
    /** 目前缸大小的造景位置（罐子、擺飾），與繪製同一套。 */
    AquariumBackdrop.Scene scene() {
        if (scene == null || sceneW != w || sceneH != h) {
            scene = new AquariumBackdrop.Scene(new AquariumBackdrop.Layout(w, h));
            sceneW = w;
            sceneH = h;
        }
        return scene;
    }

    int[] decorBox(String id) {
        AquariumBackdrop.Scene scene = scene();
        switch (id) {
            case CHEST:
                return new int[] {scene.chestX, scene.chestY, 14, 11};
            case CORAL:
                return new int[] {scene.coralX, scene.coralY, 8, 8};
            case LAMP:
                return new int[] {scene.lampX, scene.lampY, 12, 9};
            default:
                return null;
        }
    }

    /** 點到哪個擺飾（邊緣放寬 2 格，好點一點）；沒有回 null。 */
    public String decorAt(double x, double y) {
        for (String id : new String[] {CHEST, CORAL, LAMP}) {
            int[] b = decorBox(id);
            if (b == null) {
                continue;
            }
            if (Math.abs(x - b[0]) <= b[2] / 2.0 + 2 && y <= b[1] + 2 && y >= b[1] - b[3] - 2) {
                return id;
            }
        }
        return null;
    }

    /**
     * 點擺飾（只影響自己的畫面）：寶箱打開冒金泡、偶爾一顆珍珠（有冷卻）；珊瑚脈動發光；貝殼燈切換夜燈。
     * 回傳 open／cooldown／pulse／night／day，沒點到擺飾回 null。
     */
    public String clickDecor(String id) {
        int[] b = id == null ? null : decorBox(id);
        if (b == null) {
            return null;
        }
        DecorFx fx = decorFx;
        switch (id) {
            case CHEST:
                if (fx.chestCooldown > 0) {
                    return "cooldown";
                }
                fx.chestOpen = CHEST_OPEN_TIME;
                fx.chestCooldown = CHEST_COOLDOWN;
                spawnGoldBubbles(b[0], b[1] - b[3] + 2, 6);
                if (rnd.nextDouble() < PEARL_CHANCE) {
                    fx.pearls.add(new Pearl(b[0], b[1] - b[3] + 1));
                }
                return "open";
            case CORAL:
                fx.coralPulse = CORAL_PULSE_TIME;
                return "pulse";
            case LAMP:
                fx.night = !fx.night;
                return fx.night ? "night" : "day";
            default:
                return null;
        }
    }

    AquariumCritters critters() {
        return critters;
    }

    /** 缸裡已經有一隻蘋果螺（示範缸或有人放的），就不再多養一隻環境螺。 */
    boolean hasSnailCreature() {
        for (Swimmer s : order) {
            if ("snail".equals(s.creature.species) && !s.creature.dead()) {
                return true;
            }
        }
        return false;
    }

    public List<Algae> algae() {
        return algae;
    }

    /** 缸壁慢慢長青苔：約每 28 秒一塊，最多 4 塊。 */
    private void stepAlgae(double dt) {
        algaeTimer += dt;
        while (algae.size() < MAX_ALGAE && algaeTimer >= ALGAE_INTERVAL) {
            algaeTimer -= ALGAE_INTERVAL;
            spawnAlgae();
        }
        if (algae.size() >= MAX_ALGAE) {
            algaeTimer = Math.min(algaeTimer, ALGAE_INTERVAL);
        }
        for (Algae a : algae) {
            a.age += dt;
        }
    }

    /** 長一塊青苔：左右玻璃、水面下或沙地上方。 */
    Algae spawnAlgae() {
        if (algae.size() >= MAX_ALGAE) {
            return null;
        }
        AquariumBackdrop.Layout L = new AquariumBackdrop.Layout(w, h);
        int edge = algaeRnd.nextInt(4);
        double x;
        double y;
        double span = Math.max(8, L.swimBottom - L.swimTop);
        if (edge == 0) {
            x = 3 + algaeRnd.nextDouble() * 8;
            y = L.swimTop + algaeRnd.nextDouble() * span;
        } else if (edge == 1) {
            x = L.width - 11 + algaeRnd.nextDouble() * 8;
            y = L.swimTop + algaeRnd.nextDouble() * span;
        } else if (edge == 2) {
            x = L.width * 0.12 + algaeRnd.nextDouble() * L.width * 0.76;
            y = L.surface + 4 + algaeRnd.nextDouble() * 10;
        } else {
            x = L.width * 0.12 + algaeRnd.nextDouble() * L.width * 0.76;
            y = L.sandTop - 6 - algaeRnd.nextDouble() * 10;
        }
        Algae a = new Algae(clamp(x, 2, L.width - 3), clamp(y, L.surface + 2, L.height - 3));
        algae.add(a);
        return a;
    }

    /** 別人刷青苔時，在這個半徑內找本機最近的一塊刷掉。 */
    static final double REMOTE_SCRUB_RADIUS = 40;

    /** 點到的青苔（10 格內最近的）；沒有回 null。 */
    public Algae algaeAt(double x, double y) {
        return nearestAlgae(x, y, ALGAE_HIT_RADIUS);
    }

    Algae nearestAlgae(double x, double y, double radius) {
        Algae best = null;
        double bd = radius;
        for (Algae a : algae) {
            double d = Math.hypot(a.x - x, a.y - y);
            if (d <= bd) {
                bd = d;
                best = a;
            }
        }
        return best;
    }

    /** 刷掉一塊青苔：冒泡、冒愛心，附近的魚開心一下。 */
    public boolean scrubAlgae(Algae patch) {
        if (patch == null || !algae.remove(patch)) {
            return false;
        }
        for (int k = 0; k < 6; k++) {
            addBubble(patch.x + (k - 2.5), patch.y - 1, k % 3, false);
        }
        spawnHearts(patch.x, patch.y, 6);
        for (Swimmer s : order) {
            if (!s.creature.dead() && Math.hypot(s.x - patch.x, s.y - patch.y) < 70) {
                s.happy = Math.max(s.happy, HAPPY_TIME);
            }
        }
        return true;
    }

    /** 蘋果螺啃完一塊（不冒愛心，只少一塊）。 */
    boolean eatAlgae(Algae patch) {
        return patch != null && algae.remove(patch);
    }

    /** 蘋果螺／寄居蟹吃掉一顆飼料（不算進魚的 eaten）。 */
    boolean removeFood(Food f) {
        return f != null && food.remove(f);
    }

    public void setNightLight(boolean on) {
        decorFx.night = on;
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
                if (b.creature.dead() || a.lift > 0 || b.lift > 0) {
                    continue;
                }
                if (a.creature.cleaner() || b.creature.cleaner()) {
                    // #1572 清潔生物小小的、貼著沙地慢慢走，可以從別的生物前後經過，不會卡住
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
        double bd = Double.MAX_VALUE;
        for (Swimmer s : order) {
            // #1516 依縮放後的實際大小判定；重疊時前面的魚優先
            double d = Math.hypot(s.x - x, s.y - y) / s.depthScale();
            if (d >= radius) {
                continue;
            }
            double score = d + s.z * 6;
            if (score < bd) {
                bd = score;
                best = s;
            }
        }
        return best;
    }
}
