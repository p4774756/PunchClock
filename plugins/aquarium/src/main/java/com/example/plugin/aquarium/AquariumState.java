package com.example.plugin.aquarium;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 共養魚缸的快照（對應伺服器 {@code GET /api/aquarium/state}）；沒有網路時用 {@link #demo()}。 */
public final class AquariumState {

    /** 伺服器端的物種 id → 繁中名稱。 */
    static final Map<String, String> SPECIES_LABELS = Map.ofEntries(
            Map.entry("tetra", "燈魚"), Map.entry("shrimp", "小蝦"), Map.entry("crab", "小蟹"),
            Map.entry("clown", "小丑魚"), Map.entry("angelfish", "神仙魚"), Map.entry("tang", "黃倒吊"),
            Map.entry("seahorse", "海馬"), Map.entry("puffer", "河豚"), Map.entry("jelly", "水母"),
            Map.entry("turtle", "海龜"), Map.entry("snail", "蝸牛"));

    static final Map<String, String> STAGE_LABELS = Map.of("fry", "幼魚", "adult", "成魚", "elder", "老魚");

    /** 一隻生物。 */
    public static final class Creature {
        public final String id;
        public final String species;
        public final String stage;
        public final double age;
        public final boolean shiny;
        public final boolean visitor;
        public final int variantSeed;

        public Creature(String id, String species, String stage, double age,
                        boolean shiny, boolean visitor, int variantSeed) {
            this.id = id;
            this.species = species;
            this.stage = stage;
            this.age = age;
            this.shiny = shiny;
            this.visitor = visitor;
            this.variantSeed = variantSeed;
        }

        public String label() {
            String name = SPECIES_LABELS.getOrDefault(species, species);
            String st = STAGE_LABELS.getOrDefault(stage, "");
            return st.isEmpty() ? name : name + "・" + st + (visitor ? "（稀客）" : "") + (shiny ? " ✦" : "");
        }

        /** 底棲生物（蝦、蟹、龜）貼著缸底走。 */
        public boolean bottomDweller() {
            return "shrimp".equals(species) || "crab".equals(species) || "turtle".equals(species)
                    || "snail".equals(species);
        }

        public boolean drifter() {
            return "jelly".equals(species);
        }
    }

    public final List<Creature> creatures;
    public final boolean clear;
    public final int cap;
    /** 水質 0–100（伺服器 water.clarity）；舊伺服器沒給時是 NaN。 */
    public final double clarity;
    /** 伺服器判定「清澈」的門檻（與 AquariumTankStore.CLEAR_AT 一致）。 */
    public static final double CLEAR_AT = 80.0;

    public AquariumState(List<Creature> creatures, boolean clear, int cap) {
        this(creatures, clear, cap, Double.NaN);
    }

    public AquariumState(List<Creature> creatures, boolean clear, int cap, double clarity) {
        this.creatures = Collections.unmodifiableList(new ArrayList<>(creatures));
        this.clear = clear;
        this.cap = cap;
        this.clarity = clarity;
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
            list.add(new Creature(id, species, str(c, "stage", "adult"), num(c, "age", 0.3),
                    bool(c, "shiny"), bool(c, "visitor"), (int) num(c, "variantSeed", 0)));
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
        return new AquariumState(list, clear, (int) num(o, "cap", 14), clarity);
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
}
