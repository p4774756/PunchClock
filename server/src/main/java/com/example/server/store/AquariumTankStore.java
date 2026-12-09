package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 首頁像素水族箱「全站共養」狀態（#1235）。
 * <p>
 * 全站只有一缸：每隻生物有物種、世代、出生時間、自然壽命、餵食次數與花色種子；另有水質清澈度。
 * 沒有經驗條、商店、飢餓：只會隨時間自然老去。#1440 起不再自動補魚，缸會隨魚老去而變空，要人工放魚；
 * 老去的魚由伺服器記下死亡時間，依序翻白肚、浮到水面、變骨頭沉到沙上，躺幾個小時後才消失。
 * 狀態寫在儲存目錄的 {@code state.json}（先寫暫存檔再搬移），伺服器重啟不遺失。
 * 所有方法同步化；時間與亂數可注入，方便單元測試。
 */
public final class AquariumTankStore {

    private static final Logger LOG = Logger.getLogger(AquariumTankStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern ID = Pattern.compile("^c[0-9a-z]{1,12}$");
    static final String FILE_NAME = "state.json";

    /** 缸內常駐生物上限（稀客不算）。 */
    public static final int CAPACITY = 14;
    public static final int MAX_VISITORS = 1;
    /** 缸內同時最多留幾具骨頭／遺體（避免狀態無限長）。 */
    static final int MAX_DEAD = 14;

    /** #1440 死亡時間軸（從死亡時間起算）：翻白肚往上浮 → 在水面停一會兒 → 變骨頭沉底並躺在沙上 → 消失。 */
    public static final long DYING_MS = 8L * 60L * 1000L;
    public static final long SURFACE_MS = 4L * 60L * 1000L;
    public static final long BONES_MS = 3L * 60L * 60L * 1000L;
    public static final long REMOVE_AFTER_MS = DYING_MS + SURFACE_MS + BONES_MS;
    public static final String PHASE_DYING = "dying";
    public static final String PHASE_SURFACE = "surface";
    public static final String PHASE_BONES = "bones";

    /** 放魚頻率：同一 IP／分頁兩次至少隔 15 秒，10 分鐘內最多 4 隻。 */
    public static final long RELEASE_MIN_GAP_MS = 15_000L;
    public static final long RELEASE_WINDOW_MS = 10L * 60L * 1000L;
    public static final int RELEASE_PER_WINDOW = 4;
    private static final int RELEASE_LIMITER_PRUNE = 2000;

    /** 同一隻生物兩次「算進成長」的餵食至少隔 20 秒（狂點也不會一下長大）。 */
    public static final long FEED_COOLDOWN_MS = 20_000L;

    /** 生命進度（0..1）低於此值為幼魚；豐年蝦與餵食會讓幼魚稍早長大。 */
    public static final double FRY_UNTIL = 0.12;
    public static final double MAX_GROWTH_BOOST = 0.06;
    /** 生命進度超過此值為長老魚。 */
    public static final double ELDER_FROM = 0.72;
    /** 長老魚「吃得多」（一般餐 + 2×最愛餐）達此值會帶淡雅閃亮微光。 */
    public static final int SHINY_MEALS = 10;

    public static final double DEFAULT_CLARITY = 72.0;
    public static final double CLEAR_AT = 80.0;
    public static final double CLARITY_FLOOR = 15.0;
    /** #1572 水質變差速度調成原本（每小時 2）的一半。 */
    public static final double CLARITY_DECAY_PER_HOUR = 1.0;
    /** #1572 清潔生物（清道夫、斑馬螺、大和米蝦、鼠魚）另外計數，不佔 {@link #CAPACITY}。 */
    public static final int CLEANER_CAP = 6;
    /** 清潔生物讓水質回升的速度上限（每小時），數量越多越接近、但遞減。 */
    public static final double CLEANER_GAIN_MAX_PER_HOUR = 2.4;
    /** 每多一隻，剩下可增加的回升量乘上這個比例（遞減）。 */
    public static final double CLEANER_GAIN_FALLOFF = 0.7;
    /** 清潔生物最多只能把水質拉到這裡；再往上要靠餵藻類。 */
    public static final double CLEANER_CEILING = 88.0;
    public static final double ALGAE_CLARITY_GAIN = 2.5;
    public static final long ALGAE_CLARITY_GAP_MS = 4_000L;

    /** 水清澈時每 10 分鐘有一次機會吸引稀客。 */
    public static final long VISITOR_CHECK_MS = 10L * 60L * 1000L;
    public static final double VISITOR_CHANCE = 0.18;
    public static final long VISITOR_MIN_STAY_MS = 30L * 60L * 1000L;
    public static final long VISITOR_MAX_STAY_MS = 90L * 60L * 1000L;

    public static final List<String> FOOD_TYPES = List.of("flake", "shrimp", "algae");

    /** 物種：顯示名、壽命範圍（小時，#1291 縮短到 1.5～10 天，每天打開都看得到新魚苗與世代交替）、是否底棲／是否「魚類」（豐年蝦最愛）。 */
    public enum Species {
        TETRA("tetra", "燈魚", 36, 48, false, true),
        SHRIMP("shrimp", "小蝦", 48, 72, true, false),
        CRAB("crab", "小蟹", 48, 72, true, false),
        CLOWN("clown", "小丑魚", 72, 96, false, true),
        ANGELFISH("angelfish", "神仙魚", 72, 96, false, true),
        TANG("tang", "黃倒吊", 72, 96, false, true),
        SEAHORSE("seahorse", "海馬", 72, 96, false, true),
        PUFFER("puffer", "河豚", 96, 120, false, true),
        JELLY("jelly", "水母", 96, 120, false, false),
        TURTLE("turtle", "海龜", 168, 240, true, false),
        // #1572 清潔生物：另計數量，持續讓水質慢慢回升
        PLECO("pleco", "清道夫", 120, 168, true, true, true),
        NERITE("nerite", "斑馬螺", 96, 144, true, false, true),
        AMANO("amano", "大和米蝦", 72, 120, true, false, true),
        CORY("cory", "鼠魚", 96, 144, true, true, true);

        public final String id;
        public final String label;
        public final double minLifespanHours;
        public final double maxLifespanHours;
        public final boolean bottomFeeder;
        public final boolean fish;
        /** #1572 清潔生物（不佔一般魚的名額）。 */
        public final boolean cleaner;

        Species(String id, String label, double minH, double maxH, boolean bottomFeeder, boolean fish) {
            this(id, label, minH, maxH, bottomFeeder, fish, false);
        }

        Species(String id, String label, double minH, double maxH, boolean bottomFeeder, boolean fish,
                boolean cleaner) {
            this.cleaner = cleaner;
            this.id = id;
            this.label = label;
            this.minLifespanHours = minH;
            this.maxLifespanHours = maxH;
            this.bottomFeeder = bottomFeeder;
            this.fish = fish;
        }

        public static Species of(String id) {
            if (id == null) {
                return null;
            }
            String k = id.trim().toLowerCase(Locale.ROOT);
            for (Species s : values()) {
                if (s.id.equals(k)) {
                    return s;
                }
            }
            return null;
        }
    }

    /** 一隻生物（Gson 直接序列化）。 */
    public static final class Creature {
        public String id;
        public String species;
        public int generation;
        public long bornAt;
        public double lifespanHours;
        public int mealsFed;
        public int favoriteMealsFed;
        public int variantSeed;
        public long lastFedAt;
        public boolean visitor;
        public long leavesAt;
        /** #1440 死亡時間（毫秒）；0 代表還活著。 */
        public long diedAt;
        /** 放魚點位（0..1），舊版沒有就 null。 */
        public Double spawnX;
        public Double spawnY;

        Creature copy() {
            Creature c = new Creature();
            c.id = id;
            c.species = species;
            c.generation = generation;
            c.bornAt = bornAt;
            c.lifespanHours = lifespanHours;
            c.mealsFed = mealsFed;
            c.favoriteMealsFed = favoriteMealsFed;
            c.variantSeed = variantSeed;
            c.lastFedAt = lastFedAt;
            c.visitor = visitor;
            c.leavesAt = leavesAt;
            c.diedAt = diedAt;
            c.spawnX = spawnX;
            c.spawnY = spawnY;
            return c;
        }
    }

    /** 持久化格式。 */
    static final class Saved {
        int version = 1;
        List<Creature> creatures = new ArrayList<>();
        double clarity = DEFAULT_CLARITY;
        long clarityAt;
        Map<String, Integer> passed = new LinkedHashMap<>();
        long nextId = 1;
        long lastVisitorCheck;
    }

    /** 給前端的一行輕量提示。 */
    public static final class Notice {
        public final String kind;
        public final String species;
        public final String id;
        public final String text;

        Notice(String kind, String species, String id, String text) {
            this.kind = kind;
            this.species = species;
            this.id = id;
            this.text = text;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("species", species);
            m.put("id", id);
            m.put("text", text);
            return m;
        }
    }

    public static final class TickResult {
        public final boolean changed;
        public final List<Notice> notices;

        TickResult(boolean changed, List<Notice> notices) {
            this.changed = changed;
            this.notices = Collections.unmodifiableList(notices);
        }
    }

    /** #1489 起只擋整缸總數，不再有單一物種上限。 */
    public enum ReleaseOutcome { OK, BAD_REQUEST, TANK_FULL, RATE_LIMITED }

    public static final class ReleaseResult {
        public final ReleaseOutcome outcome;
        public final String message;
        public final Creature creature;
        public final Notice notice;
        public final long retryAfterMs;

        ReleaseResult(ReleaseOutcome outcome, String message, Creature creature, Notice notice, long retryAfterMs) {
            this.outcome = outcome;
            this.message = message;
            this.creature = creature;
            this.notice = notice;
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final Path directory;
    private final LongSupplier clock;
    private final Random rng;
    private Saved state;
    private boolean dirty;
    private final Map<String, Deque<Long>> releasesByKey = new HashMap<>();
    private long lastAlgaeClarityAt;

    public AquariumTankStore() {
        this(logDirectory(defaultDirectory()), System::currentTimeMillis, new Random());
    }

    public AquariumTankStore(Path directory) {
        this(directory, System::currentTimeMillis, new Random());
    }

    /** directory 為 null 時純記憶體（不寫檔）。 */
    public AquariumTankStore(Path directory, LongSupplier clock, Random rng) {
        this.directory = directory;
        this.clock = clock;
        this.rng = rng;
        load();
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        return StorageLocation.resolve(
                System.getProperty("punchclock.aquarium.dir"),
                System.getenv("AQUARIUM_STORAGE_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("aquarium"),
                Paths.get(home, ".punchclock", "aquarium"));
    }

    private static Path logDirectory(Path directory) {
        LOG.info("共養水族箱目錄：" + directory);
        return directory;
    }

    public long now() {
        return clock.getAsLong();
    }

    public static boolean isFoodType(String foodType) {
        return foodType != null && FOOD_TYPES.contains(foodType);
    }

    // ---------------------------------------------------------------- 壽命與階段

    /** 0..1 的生命進度（可超過 1 代表已到期）。 */
    public static double ageFraction(Creature c, long now) {
        double lifeMs = Math.max(1.0, c.lifespanHours * 3_600_000.0);
        return Math.max(0.0, (now - c.bornAt) / lifeMs);
    }

    static double growthBoost(Creature c) {
        return Math.min(MAX_GROWTH_BOOST, c.mealsFed * 0.004 + c.favoriteMealsFed * 0.006);
    }

    /** fry（幼魚）、adult（成魚）、elder（長老魚）；稀客一律 adult。 */
    public static String stage(Creature c, long now) {
        if (c.visitor) {
            return "adult";
        }
        double a = ageFraction(c, now);
        if (a >= ELDER_FROM) {
            return "elder";
        }
        if (a + growthBoost(c) < FRY_UNTIL) {
            return "fry";
        }
        return "adult";
    }

    public static boolean isShiny(Creature c, long now) {
        return !c.visitor && "elder".equals(stage(c, now)) && c.mealsFed + 2 * c.favoriteMealsFed >= SHINY_MEALS;
    }

    public static boolean isExpired(Creature c, long now) {
        if (c.visitor) {
            return now >= c.leavesAt;
        }
        return ageFraction(c, now) >= 1.0;
    }

    public static boolean isAlive(Creature c) {
        return c.diedAt <= 0;
    }

    /** 死亡階段：dying（翻白肚上浮）、surface（水面停留）、bones（骨頭沉底並躺著）；還活著回 null。 */
    public static String deathPhase(Creature c, long now) {
        if (isAlive(c)) {
            return null;
        }
        long since = Math.max(0, now - c.diedAt);
        if (since < DYING_MS) {
            return PHASE_DYING;
        }
        if (since < DYING_MS + SURFACE_MS) {
            return PHASE_SURFACE;
        }
        return PHASE_BONES;
    }

    /** 到期（自然壽命用完）的時間點。 */
    static long expiryAt(Creature c) {
        return c.bornAt + (long) (c.lifespanHours * 3_600_000.0);
    }

    double rollLifespan(Species s) {
        return s.minLifespanHours + (s.maxLifespanHours - s.minLifespanHours) * rng.nextDouble();
    }

    // ---------------------------------------------------------------- 讀取

    public synchronized int residentCount() {
        int n = 0;
        for (Creature c : state.creatures) {
            if (!c.visitor && isAlive(c) && !isCleaner(c)) {
                n++;
            }
        }
        return n;
    }

    /** #1572 活著的清潔生物數。 */
    public synchronized int cleanerCount() {
        int n = 0;
        for (Creature c : state.creatures) {
            if (!c.visitor && isAlive(c) && isCleaner(c)) {
                n++;
            }
        }
        return n;
    }

    public static boolean isCleaner(Creature c) {
        Species s = c == null ? null : Species.of(c.species);
        return s != null && s.cleaner;
    }

    /** #1572 n 隻清潔生物每小時讓水質回升多少（遞減，有上限）。 */
    public static double cleanerGainPerHour(int n) {
        if (n <= 0) {
            return 0;
        }
        int k = Math.min(n, CLEANER_CAP);
        return CLEANER_GAIN_MAX_PER_HOUR * (1 - Math.pow(CLEANER_GAIN_FALLOFF, k));
    }

    /**
     * #1572 從 v0 經過 hours 小時後的水質：一律每小時掉 {@link #CLARITY_DECAY_PER_HOUR}；
     * 有清潔生物時，在 {@link #CLEANER_CEILING} 以下另外加上回升量（最多回到天花板），天花板以上只會往下掉。
     */
    public static double projectClarity(double v0, double hours, int cleaners) {
        double h = Math.max(0, hours);
        double decay = CLARITY_DECAY_PER_HOUR;
        double net = cleanerGainPerHour(cleaners) - decay;
        double v = v0;
        if (v > CLEANER_CEILING) {
            double toCeil = (v - CLEANER_CEILING) / decay;
            if (h <= toCeil) {
                return clampClarity(v - decay * h);
            }
            v = CLEANER_CEILING;
            h -= toCeil;
        }
        if (net >= 0) {
            v = Math.min(CLEANER_CEILING, v + net * h);
        } else {
            v = v + net * h;
        }
        return clampClarity(v);
    }

    private static double clampClarity(double v) {
        return Math.max(CLARITY_FLOOR, Math.min(100.0, v));
    }

    /** 清潔生物數量要變之前，先把目前水質定錨（之後用新數量往下算）。 */
    private void anchorClarity(long now) {
        setClarity(clarity(now), now);
    }

    public synchronized int countSpecies(String species) {
        int n = 0;
        for (Creature c : state.creatures) {
            if (!c.visitor && isAlive(c) && c.species.equals(species)) {
                n++;
            }
        }
        return n;
    }

    public synchronized List<Creature> creatures() {
        List<Creature> out = new ArrayList<>();
        for (Creature c : state.creatures) {
            out.add(c.copy());
        }
        return out;
    }

    public synchronized double clarity(long now) {
        double hours = Math.max(0, now - state.clarityAt) / 3_600_000.0;
        return projectClarity(state.clarity, hours, cleanerCount());
    }

    public synchronized int generationFor(String species) {
        Integer passed = state.passed.get(species);
        return (passed == null ? 0 : passed) + 1;
    }

    /** 給 GET /api/aquarium/state 與 SSE tank 事件的公開視圖（無個資）。 */
    public synchronized Map<String, Object> view(long now) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("now", now);
        out.put("cap", CAPACITY);
        out.put("count", residentCount());
        double clarity = clarity(now);
        Map<String, Object> water = new LinkedHashMap<>();
        water.put("clarity", Math.round(clarity * 10.0) / 10.0);
        water.put("clear", clarity >= CLEAR_AT);
        out.put("water", water);
        Map<String, Object> cleaners = new LinkedHashMap<>();
        cleaners.put("count", cleanerCount());
        cleaners.put("cap", CLEANER_CAP);
        out.put("cleaners", cleaners);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Creature c : state.creatures) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("species", c.species);
            m.put("generation", c.generation);
            m.put("bornAt", c.bornAt);
            m.put("lifespanHours", Math.round(c.lifespanHours * 100.0) / 100.0);
            m.put("mealsFed", c.mealsFed);
            m.put("favoriteMealsFed", c.favoriteMealsFed);
            m.put("variantSeed", c.variantSeed);
            m.put("stage", stage(c, now));
            m.put("age", Math.round(Math.min(1.0, ageFraction(c, now)) * 1000.0) / 1000.0);
            m.put("shiny", isShiny(c, now));
            m.put("visitor", c.visitor);
            if (c.visitor) {
                m.put("leavesAt", c.leavesAt);
            }
            if (!isAlive(c)) {
                m.put("diedAt", c.diedAt);
                m.put("phase", deathPhase(c, now));
                m.put("removeAt", c.diedAt + REMOVE_AFTER_MS);
            }
            if (c.spawnX != null && c.spawnY != null) {
                m.put("spawnX", c.spawnX);
                m.put("spawnY", c.spawnY);
            }
            list.add(m);
        }
        out.put("creatures", list);
        List<Map<String, Object>> species = new ArrayList<>();
        for (Species s : Species.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.id);
            m.put("label", s.label);
            // #1489 不再有單一物種上限；cap 欄沿用整缸上限，舊版 App（會拿它反灰）只在整缸滿時才停用。
            m.put("cap", CAPACITY);
            m.put("count", countSpecies(s.id));
            if (s.cleaner) {
                // #1572 清潔生物另有上限（cleaners.cap）；cap 仍給整缸上限，舊版 App 不會誤反灰
                m.put("cleaner", true);
            }
            m.put("generation", generationFor(s.id));
            species.add(m);
        }
        out.put("species", species);
        return out;
    }

    // ---------------------------------------------------------------- 寫入

    /** 放一隻想養的新幼魚；key 是 IP 與分頁 clientId（可為 null），兩者都受頻率限制。 */
    public synchronized ReleaseResult release(String speciesId, String ipKey, String clientKey) {
        return release(speciesId, ipKey, clientKey, null, null);
    }

    /** 可選放魚座標 spawnX/spawnY（0..1）；無效就忽略，與舊版隨機出生相容。 */
    public synchronized ReleaseResult release(String speciesId, String ipKey, String clientKey,
                                              Double spawnX, Double spawnY) {
        long now = now();
        Species s = Species.of(speciesId);
        if (s == null) {
            return new ReleaseResult(ReleaseOutcome.BAD_REQUEST, "沒有這種魚", null, null, 0);
        }
        if (s.cleaner && cleanerCount() >= CLEANER_CAP) {
            return new ReleaseResult(ReleaseOutcome.TANK_FULL, "清潔生物滿了（最多 " + CLEANER_CAP + " 隻），等等再放", null, null, 0);
        }
        if (!s.cleaner && residentCount() >= CAPACITY) {
            return new ReleaseResult(ReleaseOutcome.TANK_FULL, "魚缸滿了（最多 " + CAPACITY + " 隻），等等再放", null, null, 0);
        }
        String ip = "ip:" + (ipKey == null || ipKey.isBlank() ? "unknown" : ipKey);
        long wait = releaseWait(ip, now);
        if (clientKey != null && !clientKey.isBlank()) {
            wait = Math.max(wait, releaseWait("c:" + clientKey, now));
        }
        if (wait > 0) {
            return new ReleaseResult(ReleaseOutcome.RATE_LIMITED, "放魚太快了，讓牠們先適應一下", null, null, wait);
        }
        markRelease(ip, now);
        if (clientKey != null && !clientKey.isBlank()) {
            markRelease("c:" + clientKey, now);
        }
        if (s.cleaner) {
            anchorClarity(now);
        }
        Creature c = newCreature(s, now, generationFor(s.id));
        if (validSpawn(spawnX) && validSpawn(spawnY)) {
            c.spawnX = spawnX;
            c.spawnY = spawnY;
        }
        state.creatures.add(c);
        dirty = true;
        saveQuietly();
        Notice n = new Notice("released", s.id, c.id, "第 " + c.generation + " 代" + s.label + (s.fish ? "幼魚" : "幼體") + "游進魚缸了");
        return new ReleaseResult(ReleaseOutcome.OK, "ok", c.copy(), n, 0);
    }

    private static boolean validSpawn(Double v) {
        return v != null && Double.isFinite(v) && v >= 0 && v <= 1;
    }

    private long releaseWait(String key, long now) {
        Deque<Long> q = releasesByKey.get(key);
        if (q == null) {
            return 0;
        }
        while (!q.isEmpty() && now - q.peekFirst() >= RELEASE_WINDOW_MS) {
            q.pollFirst();
        }
        if (q.isEmpty()) {
            return 0;
        }
        long wait = 0;
        Long last = q.peekLast();
        if (last != null && now - last < RELEASE_MIN_GAP_MS) {
            wait = RELEASE_MIN_GAP_MS - (now - last);
        }
        if (q.size() >= RELEASE_PER_WINDOW) {
            wait = Math.max(wait, RELEASE_WINDOW_MS - (now - q.peekFirst()));
        }
        return wait;
    }

    private void markRelease(String key, long now) {
        if (releasesByKey.size() > RELEASE_LIMITER_PRUNE) {
            Iterator<Map.Entry<String, Deque<Long>>> it = releasesByKey.entrySet().iterator();
            while (it.hasNext()) {
                Long last = it.next().getValue().peekLast();
                if (last == null || now - last >= RELEASE_WINDOW_MS) {
                    it.remove();
                }
            }
        }
        releasesByKey.computeIfAbsent(key, k -> new ArrayDeque<>()).addLast(now);
    }

    /**
     * 有人灑了某種飼料：挑幾隻吃得到的生物記一餐（每隻有冷卻），海藻錠另外提升水質。
     * 回傳狀態是否有改變（呼叫端再合併廣播）。
     */
    public synchronized boolean feed(String foodType) {
        long now = now();
        String food = isFoodType(foodType) ? foodType : "flake";
        List<Creature> eligible = new ArrayList<>();
        for (Creature c : state.creatures) {
            Species s = Species.of(c.species);
            if (s == null || !isAlive(c) || now - c.lastFedAt < FEED_COOLDOWN_MS) {
                continue;
            }
            boolean ok;
            if ("shrimp".equals(food)) {
                ok = s.fish;
            } else if ("algae".equals(food)) {
                ok = s.bottomFeeder;
            } else {
                ok = true;
            }
            if (ok) {
                eligible.add(c);
            }
        }
        Collections.shuffle(eligible, rng);
        int take = "flake".equals(food) ? 3 : 2;
        boolean changed = false;
        for (int i = 0; i < Math.min(take, eligible.size()); i++) {
            Creature c = eligible.get(i);
            c.mealsFed = Math.min(9999, c.mealsFed + 1);
            if ("shrimp".equals(food)) {
                c.favoriteMealsFed = Math.min(9999, c.favoriteMealsFed + 1);
            }
            c.lastFedAt = now;
            changed = true;
        }
        if ("algae".equals(food) && now - lastAlgaeClarityAt >= ALGAE_CLARITY_GAP_MS) {
            setClarity(clarity(now) + ALGAE_CLARITY_GAIN, now);
            lastAlgaeClarityAt = now;
            changed = true;
        }
        if (changed) {
            dirty = true;
        }
        return changed;
    }

    private void setClarity(double value, long now) {
        state.clarity = Math.max(CLARITY_FLOOR, Math.min(100.0, value));
        state.clarityAt = now;
    }

    /** 設定水質（測試與維運用）。 */
    public synchronized void setClarityForTest(double value) {
        setClarity(value, now());
        dirty = true;
    }

    /**
     * 推進時間：老去離開、稀客回家、缸太空時孵化、水清澈時偶爾來稀客。
     * 階段（幼魚／成魚／長老／閃亮）有變化時 changed 也為 true，讓所有裝置更新外觀。
     */
    public synchronized TickResult tick() {
        long now = now();
        List<Notice> notices = new ArrayList<>();
        boolean changed = false;
        for (Creature c : state.creatures) {
            if (isAlive(c) && !c.visitor && isCleaner(c) && isExpired(c, now)) {
                // #1572 清潔生物要離開了：先用舊數量把水質算到現在
                anchorClarity(now);
                break;
            }
        }
        Iterator<Creature> it = state.creatures.iterator();
        while (it.hasNext()) {
            Creature c = it.next();
            if (!isAlive(c)) {
                // 遺體躺夠久就消失（沒有提示，安靜離開）
                if (now - c.diedAt >= REMOVE_AFTER_MS) {
                    it.remove();
                    changed = true;
                }
                continue;
            }
            if (!isExpired(c, now)) {
                continue;
            }
            changed = true;
            Species s = Species.of(c.species);
            String label = s == null ? c.species : s.label;
            if (c.visitor) {
                it.remove();
                notices.add(new Notice("visitorLeft", c.species, c.id, "稀客" + label + "回大海了"));
            } else {
                // #1440 常駐魚壽命用完：記下死亡時間，進入翻白肚→水面→骨頭的時間軸（伺服器不在時以到期時間點算）
                c.diedAt = Math.max(1, Math.min(now, expiryAt(c)));
                state.passed.merge(c.species, 1, Integer::sum);
                dirty = true;
                if (now - c.diedAt >= REMOVE_AFTER_MS) {
                    it.remove(); // 伺服器離線太久，醒來時遺體早該消失
                }
            }
        }
        trimDead();
        if (now - state.lastVisitorCheck >= VISITOR_CHECK_MS) {
            state.lastVisitorCheck = now;
            dirty = true;
            if (clarity(now) >= CLEAR_AT && visitorCount() < MAX_VISITORS && rng.nextDouble() < VISITOR_CHANCE) {
                Notice n = inviteVisitor(now);
                notices.add(n);
                changed = true;
            }
        }
        if (stagesChanged(now)) {
            changed = true;
        }
        if (changed) {
            dirty = true;
            saveQuietly();
        }
        return new TickResult(changed, notices);
    }

    /** 最多留 MAX_DEAD 具遺體，超過就先移除躺最久的。 */
    private void trimDead() {
        List<Creature> dead = new ArrayList<>();
        for (Creature c : state.creatures) {
            if (!isAlive(c)) {
                dead.add(c);
            }
        }
        if (dead.size() <= MAX_DEAD) {
            return;
        }
        dead.sort((a, b) -> Long.compare(a.diedAt, b.diedAt));
        for (int i = 0; i < dead.size() - MAX_DEAD; i++) {
            state.creatures.remove(dead.get(i));
        }
        dirty = true;
    }

    private final Map<String, String> lastLook = new HashMap<>();

    private boolean stagesChanged(long now) {
        boolean changed = false;
        Map<String, String> next = new HashMap<>();
        for (Creature c : state.creatures) {
            String look = stage(c, now) + (isShiny(c, now) ? "*" : "") + ":" + deathPhase(c, now);
            next.put(c.id, look);
            String prev = lastLook.get(c.id);
            if (prev != null && !prev.equals(look)) {
                changed = true;
            }
        }
        lastLook.clear();
        lastLook.putAll(next);
        return changed;
    }

    private int visitorCount() {
        int n = 0;
        for (Creature c : state.creatures) {
            if (c.visitor) {
                n++;
            }
        }
        return n;
    }

    /** 立刻請一位稀客（水清澈時由 tick 隨機呼叫；測試也用）。 */
    public synchronized Notice inviteVisitor(long now) {
        Species s = rng.nextBoolean() ? Species.SEAHORSE : Species.JELLY;
        Creature c = newCreature(s, now, 1);
        c.visitor = true;
        c.leavesAt = now + VISITOR_MIN_STAY_MS
                + (long) ((VISITOR_MAX_STAY_MS - VISITOR_MIN_STAY_MS) * rng.nextDouble());
        state.creatures.add(c);
        dirty = true;
        return new Notice("visitor", s.id, c.id, "水好清澈，稀客" + s.label + "來串門子了");
    }

    private Creature newCreature(Species s, long bornAt, int generation) {
        Creature c = new Creature();
        c.id = "c" + Long.toString(state.nextId++, 36);
        c.species = s.id;
        c.generation = Math.max(1, generation);
        c.bornAt = bornAt;
        c.lifespanHours = rollLifespan(s);
        c.variantSeed = rng.nextInt(Integer.MAX_VALUE);
        return c;
    }

    /** 開缸第一次：放一缸初代、年齡錯開（有幼魚、成魚、長老），畫面一打開就熱鬧。 */
    private void seedInitial(long now) {
        Object[][] plan = {
            {Species.CLOWN, 0.05, 0}, {Species.CLOWN, 0.42, 3}, {Species.TETRA, 0.08, 0},
            {Species.TETRA, 0.33, 2}, {Species.TETRA, 0.56, 4}, {Species.TANG, 0.8, 12},
            {Species.ANGELFISH, 0.5, 3}, {Species.JELLY, 0.26, 1}, {Species.SHRIMP, 0.6, 2},
            {Species.TURTLE, 0.18, 1}
        };
        for (Object[] p : plan) {
            Species s = (Species) p[0];
            Creature c = newCreature(s, now, 1);
            c.bornAt = now - (long) (((Double) p[1]) * c.lifespanHours * 3_600_000.0);
            c.mealsFed = (Integer) p[2];
            state.creatures.add(c);
        }
        state.clarity = DEFAULT_CLARITY;
        state.clarityAt = now;
        state.lastVisitorCheck = now;
        dirty = true;
    }

    // ---------------------------------------------------------------- 持久化

    private void load() {
        long now = now();
        state = null;
        if (directory != null) {
            Path file = directory.resolve(FILE_NAME);
            if (Files.isRegularFile(file)) {
                try {
                    Saved saved = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Saved.class);
                    state = sanitize(saved, now);
                } catch (IOException | JsonParseException | IllegalStateException ex) {
                    LOG.warning("共養水族箱狀態讀取失敗，改開新缸：" + ex.getMessage());
                    try {
                        Files.copy(file, directory.resolve(FILE_NAME + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException ignored) {
                        // ignore
                    }
                }
            }
        }
        if (state == null) {
            state = new Saved();
            seedInitial(now);
        }
    }

    private Saved sanitize(Saved saved, long now) {
        if (saved == null) {
            return null;
        }
        Saved out = new Saved();
        out.nextId = Math.max(1, saved.nextId);
        out.clarity = Double.isFinite(saved.clarity) ? Math.max(CLARITY_FLOOR, Math.min(100, saved.clarity)) : DEFAULT_CLARITY;
        out.clarityAt = saved.clarityAt > 0 ? Math.min(saved.clarityAt, now) : now;
        out.lastVisitorCheck = Math.min(Math.max(0, saved.lastVisitorCheck), now);
        if (saved.passed != null) {
            for (Map.Entry<String, Integer> e : saved.passed.entrySet()) {
                if (Species.of(e.getKey()) != null && e.getValue() != null && e.getValue() > 0) {
                    out.passed.put(e.getKey(), e.getValue());
                }
            }
        }
        if (saved.creatures != null) {
            int residents = 0;
            int cleanersSeen = 0;
            int visitors = 0;
            int deadSeen = 0;
            for (Creature c : saved.creatures) {
                if (c == null || c.id == null || !ID.matcher(c.id).matches()) {
                    continue;
                }
                Species s = Species.of(c.species);
                if (s == null || !Double.isFinite(c.lifespanHours) || c.lifespanHours <= 0) {
                    continue;
                }
                c.species = s.id;
                if (c.lifespanHours > s.maxLifespanHours * 1.5 && !c.visitor) {
                    // #1291 壽命縮短後，舊缸裡的老魚按比例換成新壽命，保留原本的年齡進度，不會一次全部老去
                    double frac = Math.min(0.95, ageFraction(c, now));
                    double life = rollLifespan(s);
                    c.lifespanHours = life;
                    c.bornAt = now - (long) (frac * life * 3_600_000.0);
                }
                c.lifespanHours = Math.max(1, Math.min(s.maxLifespanHours * 1.5, c.lifespanHours));
                c.generation = Math.max(1, c.generation);
                c.mealsFed = Math.max(0, c.mealsFed);
                c.favoriteMealsFed = Math.max(0, c.favoriteMealsFed);
                c.bornAt = Math.min(c.bornAt, now);
                if (c.visitor || c.diedAt < 0) {
                    c.diedAt = 0;
                }
                if (c.diedAt > 0) {
                    c.diedAt = Math.min(c.diedAt, now);
                    if (now - c.diedAt >= REMOVE_AFTER_MS || deadSeen >= MAX_DEAD) {
                        continue;
                    }
                    deadSeen++;
                    out.creatures.add(c);
                    continue;
                }
                if (c.visitor) {
                    if (visitors >= MAX_VISITORS) {
                        continue;
                    }
                    visitors++;
                } else if (s.cleaner) {
                    if (cleanersSeen >= CLEANER_CAP) {
                        continue;
                    }
                    cleanersSeen++;
                } else {
                    if (residents >= CAPACITY) {
                        continue;
                    }
                    residents++;
                }
                out.creatures.add(c);
            }
        }
        return out;
    }

    /** 有變動才寫檔；回傳是否寫入。 */
    public synchronized boolean saveIfDirty() {
        if (!dirty) {
            return false;
        }
        return saveQuietly();
    }

    private boolean saveQuietly() {
        if (directory == null) {
            dirty = false;
            return false;
        }
        try {
            Files.createDirectories(directory);
            Path dest = directory.resolve(FILE_NAME);
            Path tmp = directory.resolve(FILE_NAME + ".tmp");
            Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
            return true;
        } catch (IOException ex) {
            LOG.warning("共養水族箱狀態寫入失敗：" + ex.getMessage());
            return false;
        }
    }

    synchronized boolean isDirty() {
        return dirty;
    }
}
