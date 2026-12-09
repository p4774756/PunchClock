package com.example.plugin.aquarium;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 共養魚缸的快照（對應伺服器 {@code GET /api/aquarium/state}）；沒有網路時用 {@link #demo()}。 */
public final class AquariumState {

    /** 伺服器端的物種 id → 繁中名稱。 */
    static final Map<String, String> SPECIES_LABELS = Map.ofEntries(
            Map.entry("tetra", "燈魚"), Map.entry("shrimp", "小蝦"), Map.entry("crab", "小蟹"),
            Map.entry("clown", "小丑魚"), Map.entry("angelfish", "神仙魚"), Map.entry("tang", "黃倒吊"),
            Map.entry("seahorse", "海馬"), Map.entry("puffer", "河豚"), Map.entry("jelly", "水母"),
            Map.entry("turtle", "海龜"), Map.entry("snail", "蝸牛"),
            Map.entry("pleco", "清道夫"), Map.entry("nerite", "斑馬螺"), Map.entry("amano", "大和米蝦"),
            Map.entry("cory", "鼠魚"));

    /** #1572 清潔生物（不佔一般魚名額，另有上限）。 */
    static final java.util.Set<String> CLEANERS = java.util.Set.of("pleco", "nerite", "amano", "cory");
    /** 伺服器沒給 cleaners.cap 時的預設上限（與 AquariumTankStore.CLEANER_CAP 一致）。 */
    public static final int DEFAULT_CLEANER_CAP = 6;

    public static boolean isCleaner(String species) {
        return species != null && CLEANERS.contains(species);
    }

    static final Map<String, String> STAGE_LABELS = Map.of("fry", "幼魚", "adult", "成魚", "elder", "老魚");

    /** #1440 死亡階段（與伺服器 AquariumTankStore 一致）。 */
    public static final String PHASE_DYING = "dying";
    public static final String PHASE_SURFACE = "surface";
    public static final String PHASE_BONES = "bones";
    static final Map<String, String> PHASE_LABELS = Map.of(
            PHASE_DYING, "翻白肚了", PHASE_SURFACE, "安息在水面", PHASE_BONES, "只剩骨頭了");

    /** 一隻生物。 */
    public static final class Creature {
        public final String id;
        public final String species;
        public final String stage;
        public final double age;
        public final boolean shiny;
        public final boolean visitor;
        public final int variantSeed;
        /** 出生時間（伺服器毫秒）與自然壽命（小時）；舊伺服器沒給時是 0。 */
        public final long bornAt;
        public final double lifespanHours;
        /** 死亡階段（dying／surface／bones）；活著是 null。 */
        public final String phase;
        public final long diedAt;
        /** 放魚時的使用者點位（0..1）；沒有為 NaN。 */
        public final double spawnNx;
        public final double spawnNy;

        public Creature(String id, String species, String stage, double age,
                        boolean shiny, boolean visitor, int variantSeed) {
            this(id, species, stage, age, shiny, visitor, variantSeed, 0L, 0.0, null, 0L,
                    Double.NaN, Double.NaN);
        }

        public Creature(String id, String species, String stage, double age,
                        boolean shiny, boolean visitor, int variantSeed,
                        long bornAt, double lifespanHours, String phase, long diedAt) {
            this(id, species, stage, age, shiny, visitor, variantSeed, bornAt, lifespanHours, phase, diedAt,
                    Double.NaN, Double.NaN);
        }

        public Creature(String id, String species, String stage, double age,
                        boolean shiny, boolean visitor, int variantSeed,
                        long bornAt, double lifespanHours, String phase, long diedAt,
                        double spawnNx, double spawnNy) {
            this.id = id;
            this.species = species;
            this.stage = stage;
            this.age = age;
            this.shiny = shiny;
            this.visitor = visitor;
            this.variantSeed = variantSeed;
            this.bornAt = bornAt;
            this.lifespanHours = lifespanHours;
            this.phase = phase != null && PHASE_LABELS.containsKey(phase) ? phase : null;
            this.diedAt = diedAt;
            this.spawnNx = spawnNx;
            this.spawnNy = spawnNy;
        }

        public boolean dead() {
            return phase != null;
        }

        /** 懸停說明（不含剩餘壽命）：「小丑魚・成魚」。 */
        public String label() {
            return label(Long.MIN_VALUE);
        }

        /**
         * 懸停說明：「小丑魚・成魚・還能活約 2 天」；死去的顯示死亡階段。
         * nowMs 是伺服器時間（毫秒），Long.MIN_VALUE 代表不知道，不加剩餘壽命。
         */
        public String label(long nowMs) {
            String name = SPECIES_LABELS.getOrDefault(species, species);
            if (phase != null) {
                return name + "・" + PHASE_LABELS.get(phase);
            }
            String st = STAGE_LABELS.getOrDefault(stage, "");
            if (st.isEmpty()) {
                return name;
            }
            String left = "";
            if (!visitor && nowMs != Long.MIN_VALUE && bornAt > 0 && lifespanHours > 0) {
                left = "・還能活" + remainingLabel(bornAt + (long) (lifespanHours * 3_600_000.0) - nowMs);
            }
            return name + "・" + st + left + (visitor ? "（稀客）" : "") + (shiny ? " ✦" : "");
        }

        /** 階段外觀倍率（幼魚小、長老稍大），與網頁 STAGE_SCALE 一致。 */
        public double stageScale() {
            if ("fry".equals(stage)) {
                return 0.62;
            }
            return "elder".equals(stage) ? 1.08 : 1.0;
        }

        /** 階段外觀：pale 幼魚、dark 長老魚、null 成魚。 */
        public String look() {
            if (visitor) {
                return null;
            }
            if ("fry".equals(stage)) {
                return "pale";
            }
            return "elder".equals(stage) ? "dark" : null;
        }

        /** 游速倍率：長老魚慢、幼魚稍快。 */
        public double speedMul() {
            if (visitor) {
                return 1.0;
            }
            if ("fry".equals(stage)) {
                return 1.12;
            }
            return "elder".equals(stage) ? 0.7 : 1.0;
        }

        /** 底棲生物（蝦、蟹、龜、清潔生物）貼著缸底走。 */
        public boolean bottomDweller() {
            return "shrimp".equals(species) || "crab".equals(species) || "turtle".equals(species)
                    || "snail".equals(species) || isCleaner(species);
        }

        /** #1572 清潔生物。 */
        public boolean cleaner() {
            return isCleaner(species);
        }

        public boolean drifter() {
            return "jelly".equals(species);
        }
    }

    /** 剩餘壽命口語：「約 2 天」「約 5 小時」「不到 1 小時」「快走完一生了」，與網頁 remainingLabel 一致。 */
    public static String remainingLabel(long ms) {
        double h = ms / 3_600_000.0;
        if (h <= 0) {
            return "快走完一生了";
        }
        if (h >= 24) {
            return "約 " + Math.max(1, Math.round(h / 24.0)) + " 天";
        }
        if (h >= 1) {
            return "約 " + Math.max(1, Math.round(h)) + " 小時";
        }
        return "不到 1 小時";
    }

    public final List<Creature> creatures;
    public final boolean clear;
    public final int cap;
    /** 伺服器時間減本機時間（毫秒），用來估算「現在」的伺服器時間；沒給時是 0。 */
    public final long skewMs;
    /** 水質 0–100（伺服器 water.clarity）；舊伺服器沒給時是 NaN。 */
    public final double clarity;
    /** #1572 清潔生物上限（伺服器 cleaners.cap）。 */
    public final int cleanerCap;
    /** 伺服器判定「清澈」的門檻（與 AquariumTankStore.CLEAR_AT 一致）。 */
    public static final double CLEAR_AT = 80.0;

    public AquariumState(List<Creature> creatures, boolean clear, int cap) {
        this(creatures, clear, cap, Double.NaN);
    }

    public AquariumState(List<Creature> creatures, boolean clear, int cap, double clarity) {
        this(creatures, clear, cap, clarity, 0L);
    }

    public AquariumState(List<Creature> creatures, boolean clear, int cap, double clarity,
                         long skewMs) {
        this(creatures, clear, cap, clarity, skewMs, DEFAULT_CLEANER_CAP);
    }

    public AquariumState(List<Creature> creatures, boolean clear, int cap, double clarity,
                         long skewMs, int cleanerCap) {
        this.cleanerCap = Math.max(0, cleanerCap);
        this.creatures = Collections.unmodifiableList(new ArrayList<>(creatures));
        this.clear = clear;
        this.cap = cap;
        this.clarity = clarity;
        this.skewMs = skewMs;
    }

    /** 估算現在的伺服器時間（毫秒）。 */
    public long serverNowMs() {
        return System.currentTimeMillis() + skewMs;
    }

    /** 缸內活著的常駐生物數（不含稀客、遺體與清潔生物）。 */
    public int residentCount() {
        int n = 0;
        for (Creature c : creatures) {
            if (!c.visitor && !c.dead() && !c.cleaner()) {
                n++;
            }
        }
        return n;
    }

    /** #1572 活著的清潔生物數。 */
    public int cleanerCount() {
        int n = 0;
        for (Creature c : creatures) {
            if (!c.visitor && !c.dead() && c.cleaner()) {
                n++;
            }
        }
        return n;
    }

    /** #1572 清潔生物是否已到上限。 */
    public boolean cleanersFull() {
        return cleanerCount() >= cleanerCap;
    }

    /** 活著（含稀客，不含清潔生物）的生物數。 */
    public int aliveCount() {
        int n = 0;
        for (Creature c : creatures) {
            if (!c.dead() && !c.cleaner()) {
                n++;
            }
        }
        return n;
    }

    /** 這個物種目前活著的常駐數量（從生物清單數，不依賴伺服器的 species 欄）。 */
    public int countSpecies(String species) {
        int n = 0;
        for (Creature c : creatures) {
            if (!c.visitor && !c.dead() && c.species.equals(species)) {
                n++;
            }
        }
        return n;
    }

    public boolean hasClarity() {
        return !Double.isNaN(clarity);
    }

    /** 解析伺服器回應；缺欄位時用保守預設，格式錯誤丟 {@link JsonParseException}。 */
    public static AquariumState parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            throw new JsonParseException("not an object");
        }
        JsonObject o = root.getAsJsonObject();
        List<Creature> list = new ArrayList<>();
        JsonArray arr = o.has("creatures") && o.get("creatures").isJsonArray() ? o.getAsJsonArray("creatures") : new JsonArray();
        for (JsonElement e : arr) {
            if (!e.isJsonObject()) {
                continue;
            }
            JsonObject c = e.getAsJsonObject();
            String id = str(c, "id", "");
            String species = str(c, "species", "");
            if (id.isEmpty() || species.isEmpty()) {
                continue;
            }
            String phase = str(c, "phase", "");
            double spawnNx = optionalNorm(c, "spawnX");
            double spawnNy = optionalNorm(c, "spawnY");
            list.add(new Creature(id, species, str(c, "stage", "adult"), num(c, "age", 0.3),
                    bool(c, "shiny"), bool(c, "visitor"), (int) num(c, "variantSeed", 0),
                    (long) num(c, "bornAt", 0), num(c, "lifespanHours", 0),
                    phase.isEmpty() ? null : phase, (long) num(c, "diedAt", 0), spawnNx, spawnNy));
        }
        boolean clear = true;
        double clarity = Double.NaN;
        if (o.has("water") && o.get("water").isJsonObject()) {
            JsonObject water = o.getAsJsonObject("water");
            clear = !water.has("clear") || bool(water, "clear");
            if (water.has("clarity") && water.get("clarity").isJsonPrimitive()
                    && water.getAsJsonPrimitive("clarity").isNumber()) {
                clarity = Math.max(0, Math.min(100, water.get("clarity").getAsDouble()));
                if (!water.has("clear")) {
                    clear = clarity >= CLEAR_AT;
                }
            }
        }
        long skew = 0L;
        double serverNow = num(o, "now", 0);
        if (serverNow > 1e11) {
            skew = (long) serverNow - System.currentTimeMillis();
        }
        int cleanerCap = DEFAULT_CLEANER_CAP;
        if (o.has("cleaners") && o.get("cleaners").isJsonObject()) {
            cleanerCap = (int) num(o.getAsJsonObject("cleaners"), "cap", DEFAULT_CLEANER_CAP);
        }
        // #1489 不再有單一物種上限：伺服器的 species 欄（含舊的 cap）一律不看，放魚只看整缸總數。
        return new AquariumState(list, clear, (int) num(o, "cap", 14), clarity, skew, cleanerCap);
    }

    /** 離線展示缸：固定幾隻，讓畫面不空。 */
    public static AquariumState demo() {
        List<Creature> l = new ArrayList<>();
        l.add(new Creature("demo-1", "tetra", "adult", 0.4, false, false, 1));
        l.add(new Creature("demo-2", "tetra", "fry", 0.1, false, false, 2));
        l.add(new Creature("demo-3", "tetra", "adult", 0.4, false, false, 3));
        l.add(new Creature("demo-4", "tetra", "adult", 0.5, false, false, 4));
        l.add(new Creature("demo-5", "clown", "adult", 0.4, false, false, 5));
        l.add(new Creature("demo-6", "angelfish", "adult", 0.5, false, false, 6));
        l.add(new Creature("demo-7", "puffer", "adult", 0.4, false, false, 7));
        l.add(new Creature("demo-8", "tang", "adult", 0.4, false, false, 8));
        l.add(new Creature("demo-9", "seahorse", "adult", 0.3, false, false, 9));
        l.add(new Creature("demo-10", "jelly", "adult", 0.3, false, false, 10));
        l.add(new Creature("demo-11", "crab", "adult", 0.3, false, false, 11));
        l.add(new Creature("demo-12", "snail", "adult", 0.3, false, false, 12));
        l.add(new Creature("demo-13", "shrimp", "adult", 0.3, false, false, 13));
        return new AquariumState(l, true, 14);
    }

    private static String str(JsonObject o, String k, String def) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
    }

    private static double num(JsonObject o, String k, double def) {
        JsonElement e = o.get(k);
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : def;
        } catch (NumberFormatException ex) {
            return def;
        }
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    private static double optionalNorm(JsonObject o, String k) {
        if (!o.has(k) || !o.get(k).isJsonPrimitive()) {
            return Double.NaN;
        }
        try {
            double v = o.get(k).getAsDouble();
            return Double.isFinite(v) ? Math.max(0, Math.min(1, v)) : Double.NaN;
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }
}
