package com.example.server.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import java.util.logging.Logger;

/**
 * 像素水族箱佛系養成進度（#1214）。
 * 存成資料目錄裡的 {@code aquarium.json}，公開訪客可互動；寫入先落暫存檔再搬移。
 */
public final class AquariumStore {

    private static final Logger LOG = Logger.getLogger(AquariumStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public static final int VERSION = 1;
    public static final int XP_PER_FEED = 4;
    public static final int XP_PER_SCRUB = 6;
    public static final int PEARLS_PER_SCRUB = 1;
    public static final double PEARL_CHANCE_ON_FEED = 0.28;
    public static final int MAX_UNCOLLECTED_PEARLS = 6;
    public static final int MAX_ALGAE = 6;
    public static final long DEFAULT_ALGAE_INTERVAL_MS = 8L * 60L * 1000L;
    public static final int RATE_MAX = 40;
    public static final long RATE_WINDOW_MS = 60L * 1000L;

    public static final String RATE_MESSAGE = "互動稍作休息，一分鐘後再來玩";
    public static final String UNKNOWN_ACTION = "未知的動作";
    public static final String UNKNOWN_PEARL = "找不到這顆珍珠";
    public static final String UNKNOWN_ALGAE = "這裡沒有青苔";
    public static final String UNKNOWN_DECOR = "沒有這個擺飾";
    public static final String ALREADY_UNLOCKED = "這個擺飾已經解鎖了";
    public static final String NOT_UNLOCKED = "還沒解鎖這個擺飾";
    public static final String NOT_ENOUGH_PEARLS = "珍珠還不夠";

    public static final String ACTION_FEED = "feed";
    public static final String ACTION_COLLECT_PEARL = "collect_pearl";
    public static final String ACTION_SCRUB_ALGAE = "scrub_algae";
    public static final String ACTION_UNLOCK_DECOR = "unlock_decor";
    public static final String ACTION_TOGGLE_DECOR = "toggle_decor";

    public static final String[] STARTER_SPECIES = {"clown", "tang", "tetra", "shrimp", "jelly"};

    public static final class SpeciesDef {
        public final String id;
        public final String name;
        public final int xp;

        SpeciesDef(String id, String name, int xp) {
            this.id = id;
            this.name = name;
            this.xp = xp;
        }
    }

    public static final class DecorDef {
        public final String id;
        public final String name;
        public final int cost;

        DecorDef(String id, String name, int cost) {
            this.id = id;
            this.name = name;
            this.cost = cost;
        }
    }

    public static final SpeciesDef[] UNLOCK_SPECIES = {
            new SpeciesDef("puffer", "像素河豚", 24),
            new SpeciesDef("angelfish", "神仙魚", 60),
            new SpeciesDef("turtle", "小海龜", 120)
    };

    public static final DecorDef[] DECOR_CATALOG = {
            new DecorDef("treasure_chest", "像素寶箱", 6),
            new DecorDef("glowing_coral", "發光珊瑚", 8),
            new DecorDef("shell_lamp", "貝殼夜燈", 10),
            new DecorDef("mini_shipwreck", "迷你沉船", 14)
    };

    public static int levelForXp(long xp) {
        if (xp >= 120) {
            return 4;
        }
        if (xp >= 60) {
            return 3;
        }
        if (xp >= 24) {
            return 2;
        }
        return 1;
    }

    public static String growthStageForXp(long xp) {
        if (xp >= 60) {
            return "mature";
        }
        if (xp >= 24) {
            return "growing";
        }
        return "fry";
    }

    public static String growthStageName(String stage) {
        if ("mature".equals(stage)) {
            return "成熟";
        }
        if ("growing".equals(stage)) {
            return "成長";
        }
        return "幼魚";
    }

    public static double growthScaleForXp(long xp) {
        if (xp >= 60) {
            return 1.08;
        }
        if (xp >= 24) {
            return 0.94;
        }
        return 0.82;
    }

    public static List<String> unlockedSpeciesForXp(long xp) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < UNLOCK_SPECIES.length; i++) {
            if (xp >= UNLOCK_SPECIES[i].xp) {
                ids.add(UNLOCK_SPECIES[i].id);
            }
        }
        return ids;
    }

    public static DecorDef decorById(String id) {
        if (id == null) {
            return null;
        }
        for (int i = 0; i < DECOR_CATALOG.length; i++) {
            if (DECOR_CATALOG[i].id.equals(id)) {
                return DECOR_CATALOG[i];
            }
        }
        return null;
    }

    public static SpeciesDef speciesById(String id) {
        if (id == null) {
            return null;
        }
        for (int i = 0; i < UNLOCK_SPECIES.length; i++) {
            if (UNLOCK_SPECIES[i].id.equals(id)) {
                return UNLOCK_SPECIES[i];
            }
        }
        return null;
    }

    public static final class Token {
        public String id;
        public double x;
        public double y;
    }

    public static final class Result {
        public final boolean success;
        public final int status;
        public final String message;
        public final Map<String, Object> body;

        private Result(boolean success, int status, String message, Map<String, Object> body) {
            this.success = success;
            this.status = status;
            this.message = message;
            this.body = body;
        }

        public static Result ok(Map<String, Object> body) {
            return new Result(true, 200, null, body);
        }

        public static Result fail(int status, String message) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("message", message);
            return new Result(false, status, message, body);
        }
    }

    static final class Saved {
        int version;
        long xp;
        long feedCount;
        int pearls;
        List<String> unlockedSpecies;
        List<String> unlockedDecor;
        List<String> activeDecor;
        List<Token> pearlsOnSand;
        List<Token> algae;
        long lastAlgaeAt;
        long updatedAt;
        long seq;
    }

    private final Path directory;
    private final LongSupplier clock;
    private final long algaeIntervalMs;
    private final DoubleSupplier rng;
    private final Saved state = new Saved();
    private final Map<String, Deque<Long>> recentByIp = new LinkedHashMap<>();
    private long seq;

    public AquariumStore() {
        this(logDirectory(defaultDirectory()));
    }

    public AquariumStore(Path directory) {
        this(directory, System::currentTimeMillis, defaultAlgaeIntervalMs(), Math::random);
    }

    public AquariumStore(Path directory, LongSupplier clock, long algaeIntervalMs, DoubleSupplier rng) {
        this.directory = directory;
        this.clock = clock != null ? clock : System::currentTimeMillis;
        this.algaeIntervalMs = algaeIntervalMs > 0 ? algaeIntervalMs : DEFAULT_ALGAE_INTERVAL_MS;
        this.rng = rng != null ? rng : Math::random;
        load();
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        return resolveDirectory(
                System.getProperty("punchclock.aquarium.dir"),
                System.getenv("AQUARIUM_STORAGE_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("aquarium"),
                Paths.get(home, ".punchclock", "aquarium"));
    }

    /** 覆寫值 > 環境變數 > 永久磁碟 > 家目錄。空白覆寫與環境變數視為沒有。 */
    public static Path resolveDirectory(String override, String env, boolean persistentAvailable, Path persistent, Path home) {
        return StorageLocation.resolve(override, env, persistentAvailable, persistent, home);
    }

    public static long defaultAlgaeIntervalMs() {
        String raw = System.getProperty("punchclock.aquarium.algaeMs");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_ALGAE_INTERVAL_MS;
        }
        try {
            long value = Long.parseLong(raw.trim());
            return value > 0 ? value : DEFAULT_ALGAE_INTERVAL_MS;
        } catch (NumberFormatException ex) {
            return DEFAULT_ALGAE_INTERVAL_MS;
        }
    }

    private static Path logDirectory(Path directory) {
        LOG.info("水族箱養成目錄：" + directory);
        return directory;
    }

    public Path directory() {
        return directory;
    }

    public synchronized Map<String, Object> snapshot() {
        tickAlgae(clock.getAsLong(), true);
        return toPublicJson(null);
    }

    public synchronized Result apply(String action, Map<String, Object> payload, String ip) {
        return apply(action, payload, ip, clock.getAsLong());
    }

    public synchronized Result apply(String action, Map<String, Object> payload, String ip, long now) {
        if (!allow(ip, now)) {
            return Result.fail(429, RATE_MESSAGE);
        }
        tickAlgae(now, false);
        String kind = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> events = new ArrayList<>();
        if (ACTION_FEED.equals(kind)) {
            applyFeed(payload, now, events);
        } else if (ACTION_COLLECT_PEARL.equals(kind)) {
            Result fail = applyCollectPearl(payload);
            if (fail != null) {
                return fail;
            }
            events.add(event("plusOne", null, null, null, null));
        } else if (ACTION_SCRUB_ALGAE.equals(kind)) {
            Result fail = applyScrubAlgae(payload, now, events);
            if (fail != null) {
                return fail;
            }
        } else if (ACTION_UNLOCK_DECOR.equals(kind)) {
            Result fail = applyUnlockDecor(payload);
            if (fail != null) {
                return fail;
            }
            DecorDef decor = decorById(tokenId(payload));
            if (decor != null) {
                events.add(event("unlock_decor", decor.id, decor.name, null, null));
            }
        } else if (ACTION_TOGGLE_DECOR.equals(kind)) {
            Result fail = applyToggleDecor(payload);
            if (fail != null) {
                return fail;
            }
        } else {
            return Result.fail(400, UNKNOWN_ACTION);
        }
        remember(ip, now);
        state.updatedAt = now;
        saveQuiet();
        return Result.ok(toPublicJson(events));
    }

    private void applyFeed(Map<String, Object> payload, long now, List<Map<String, Object>> events) {
        state.feedCount += 1;
        long before = state.xp;
        state.xp += XP_PER_FEED;
        syncUnlockedSpecies(before, events);
        maybeDropPearl(payload, now, events);
    }

    private void syncUnlockedSpecies(long xpBefore, List<Map<String, Object>> events) {
        Set<String> have = new LinkedHashSet<>(safeList(state.unlockedSpecies));
        List<String> next = unlockedSpeciesForXp(state.xp);
        for (int i = 0; i < next.size(); i++) {
            String id = next.get(i);
            if (have.add(id) && events != null) {
                SpeciesDef def = speciesById(id);
                events.add(event("unlock", id, def != null ? def.name : id, null, null));
            }
        }
        state.unlockedSpecies = new ArrayList<>(have);
        // 若存檔舊或手動改過 XP，仍以門檻為準把已達標的魚種補上。
        for (int i = 0; i < next.size(); i++) {
            if (!state.unlockedSpecies.contains(next.get(i))) {
                state.unlockedSpecies.add(next.get(i));
            }
        }
    }

    private void maybeDropPearl(Map<String, Object> payload, long now, List<Map<String, Object>> events) {
        if (state.pearlsOnSand != null && state.pearlsOnSand.size() >= MAX_UNCOLLECTED_PEARLS) {
            return;
        }
        if (rng.getAsDouble() >= PEARL_CHANCE_ON_FEED) {
            return;
        }
        Token pearl = new Token();
        pearl.id = nextId("p", now);
        pearl.x = clamp01(number(payload, "x", 0.2 + rng.getAsDouble() * 0.6));
        pearl.y = clamp01(0.86 + rng.getAsDouble() * 0.08);
        if (state.pearlsOnSand == null) {
            state.pearlsOnSand = new ArrayList<>();
        }
        state.pearlsOnSand.add(pearl);
        events.add(event("pearl", pearl.id, null, pearl.x, pearl.y));
    }

    private Result applyCollectPearl(Map<String, Object> payload) {
        String id = tokenId(payload);
        Token found = takeToken(state.pearlsOnSand, id);
        if (found == null) {
            return Result.fail(400, UNKNOWN_PEARL);
        }
        state.pearls += 1;
        return null;
    }

    private Result applyScrubAlgae(Map<String, Object> payload, long now, List<Map<String, Object>> events) {
        String id = tokenId(payload);
        Token found = takeToken(state.algae, id);
        if (found == null) {
            return Result.fail(400, UNKNOWN_ALGAE);
        }
        long before = state.xp;
        state.xp += XP_PER_SCRUB;
        state.pearls += PEARLS_PER_SCRUB;
        syncUnlockedSpecies(before, events);
        events.add(event("hearts", found.id, null, found.x, found.y));
        events.add(event("plusOne", found.id, null, found.x, found.y));
        return null;
    }

    private Result applyUnlockDecor(Map<String, Object> payload) {
        String id = tokenId(payload);
        DecorDef decor = decorById(id);
        if (decor == null) {
            return Result.fail(400, UNKNOWN_DECOR);
        }
        List<String> unlocked = mutable(state.unlockedDecor);
        if (unlocked.contains(decor.id)) {
            return Result.fail(400, ALREADY_UNLOCKED);
        }
        if (state.pearls < decor.cost) {
            return Result.fail(400, NOT_ENOUGH_PEARLS);
        }
        state.pearls -= decor.cost;
        unlocked.add(decor.id);
        state.unlockedDecor = unlocked;
        List<String> active = mutable(state.activeDecor);
        if (!active.contains(decor.id)) {
            active.add(decor.id);
        }
        state.activeDecor = active;
        return null;
    }

    private Result applyToggleDecor(Map<String, Object> payload) {
        String id = tokenId(payload);
        DecorDef decor = decorById(id);
        if (decor == null) {
            return Result.fail(400, UNKNOWN_DECOR);
        }
        if (!safeList(state.unlockedDecor).contains(decor.id)) {
            return Result.fail(400, NOT_UNLOCKED);
        }
        List<String> active = mutable(state.activeDecor);
        if (active.contains(decor.id)) {
            active.remove(decor.id);
        } else {
            active.add(decor.id);
        }
        state.activeDecor = active;
        return null;
    }

    private void tickAlgae(long now, boolean persist) {
        if (state.lastAlgaeAt <= 0) {
            state.lastAlgaeAt = now;
            return;
        }
        boolean changed = false;
        if (state.algae == null) {
            state.algae = new ArrayList<>();
        }
        while (state.algae.size() < MAX_ALGAE && now - state.lastAlgaeAt >= algaeIntervalMs) {
            state.lastAlgaeAt += algaeIntervalMs;
            Token patch = new Token();
            patch.id = nextId("a", now);
            int edge = (int) Math.floor(clamp01(rng.getAsDouble()) * 3.999);
            if (edge <= 0) {
                patch.x = 0.02 + rng.getAsDouble() * 0.06;
                patch.y = 0.18 + rng.getAsDouble() * 0.62;
            } else if (edge == 1) {
                patch.x = 0.92 + rng.getAsDouble() * 0.06;
                patch.y = 0.18 + rng.getAsDouble() * 0.62;
            } else if (edge == 2) {
                patch.x = 0.12 + rng.getAsDouble() * 0.76;
                patch.y = 0.08 + rng.getAsDouble() * 0.12;
            } else {
                patch.x = 0.12 + rng.getAsDouble() * 0.76;
                patch.y = 0.72 + rng.getAsDouble() * 0.12;
            }
            patch.x = clamp01(patch.x);
            patch.y = clamp01(patch.y);
            state.algae.add(patch);
            changed = true;
        }
        if (now - state.lastAlgaeAt > algaeIntervalMs) {
            // 避免一次補太久的缺口時 lastAlgaeAt 永遠追不上。
            state.lastAlgaeAt = now;
            changed = true;
        }
        if (changed && persist) {
            state.updatedAt = now;
            saveQuiet();
        }
    }

    private Map<String, Object> toPublicJson(List<Map<String, Object>> events) {
        syncUnlockedSpecies(state.xp, null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("xp", state.xp);
        body.put("level", levelForXp(state.xp));
        body.put("feedCount", state.feedCount);
        body.put("pearls", state.pearls);
        String stage = growthStageForXp(state.xp);
        body.put("growthStage", stage);
        body.put("growthStageName", growthStageName(stage));
        body.put("growthScale", growthScaleForXp(state.xp));
        body.put("unlockedSpecies", new ArrayList<>(safeList(state.unlockedSpecies)));
        body.put("unlockedDecor", new ArrayList<>(safeList(state.unlockedDecor)));
        body.put("activeDecor", new ArrayList<>(safeList(state.activeDecor)));
        body.put("pearlsOnSand", tokensJson(state.pearlsOnSand));
        body.put("algae", tokensJson(state.algae));
        body.put("catalog", catalogJson());
        body.put("updatedAt", state.updatedAt);
        if (events != null) {
            body.put("events", events);
        }
        return body;
    }

    private static List<Map<String, Object>> tokensJson(List<Token> tokens) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (tokens == null) {
            return out;
        }
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t == null || t.id == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.id);
            row.put("x", clamp01(t.x));
            row.put("y", clamp01(t.y));
            out.add(row);
        }
        return out;
    }

    private static Map<String, Object> catalogJson() {
        Map<String, Object> catalog = new LinkedHashMap<>();
        List<Map<String, Object>> species = new ArrayList<>();
        for (int i = 0; i < UNLOCK_SPECIES.length; i++) {
            SpeciesDef d = UNLOCK_SPECIES[i];
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", d.id);
            row.put("name", d.name);
            row.put("xp", d.xp);
            species.add(row);
        }
        List<Map<String, Object>> decor = new ArrayList<>();
        for (int i = 0; i < DECOR_CATALOG.length; i++) {
            DecorDef d = DECOR_CATALOG[i];
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", d.id);
            row.put("name", d.name);
            row.put("cost", d.cost);
            decor.add(row);
        }
        catalog.put("species", species);
        catalog.put("decor", decor);
        catalog.put("starters", List.of(STARTER_SPECIES));
        return catalog;
    }

    private static Map<String, Object> event(String type, String id, String name, Double x, Double y) {
        Map<String, Object> ev = new LinkedHashMap<>();
        ev.put("type", type);
        if (id != null) {
            ev.put("id", id);
        }
        if (name != null) {
            ev.put("name", name);
        }
        if (x != null) {
            ev.put("x", x);
        }
        if (y != null) {
            ev.put("y", y);
        }
        return ev;
    }

    private boolean allow(String ip, long now) {
        String key = ip == null || ip.isBlank() ? "unknown" : ip.trim();
        Deque<Long> stamps = recentByIp.get(key);
        if (stamps == null) {
            return true;
        }
        while (!stamps.isEmpty() && now - stamps.peekFirst() >= RATE_WINDOW_MS) {
            stamps.removeFirst();
        }
        return stamps.size() < RATE_MAX;
    }

    private void remember(String ip, long now) {
        String key = ip == null || ip.isBlank() ? "unknown" : ip.trim();
        Deque<Long> stamps = recentByIp.get(key);
        if (stamps == null) {
            stamps = new ArrayDeque<>();
            recentByIp.put(key, stamps);
        }
        stamps.addLast(now);
        while (!stamps.isEmpty() && now - stamps.peekFirst() >= RATE_WINDOW_MS) {
            stamps.removeFirst();
        }
        if (recentByIp.size() > 500) {
            Iterator<Map.Entry<String, Deque<Long>>> it = recentByIp.entrySet().iterator();
            while (it.hasNext() && recentByIp.size() > 400) {
                it.next();
                it.remove();
            }
        }
    }

    private void load() {
        resetEmpty(0L);
        if (directory == null) {
            return;
        }
        Path file = directory.resolve("aquarium.json");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            Saved saved = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Saved.class);
            if (saved == null) {
                return;
            }
            copyInto(saved);
        } catch (Exception ignored) {
            resetEmpty(0L);
        }
    }

    private void copyInto(Saved saved) {
        state.version = VERSION;
        state.xp = Math.max(0L, saved.xp);
        state.feedCount = Math.max(0L, saved.feedCount);
        state.pearls = Math.max(0, saved.pearls);
        state.unlockedSpecies = sanitizeIds(saved.unlockedSpecies, knownSpeciesIds());
        // 以 XP 門檻補齊已達標魚種，避免舊存檔缺欄。
        List<String> byXp = unlockedSpeciesForXp(state.xp);
        for (int i = 0; i < byXp.size(); i++) {
            if (!state.unlockedSpecies.contains(byXp.get(i))) {
                state.unlockedSpecies.add(byXp.get(i));
            }
        }
        state.unlockedDecor = sanitizeIds(saved.unlockedDecor, knownDecorIds());
        state.activeDecor = sanitizeIds(saved.activeDecor, new LinkedHashSet<>(state.unlockedDecor));
        state.pearlsOnSand = sanitizeTokens(saved.pearlsOnSand, MAX_UNCOLLECTED_PEARLS);
        state.algae = sanitizeTokens(saved.algae, MAX_ALGAE);
        state.lastAlgaeAt = Math.max(0L, saved.lastAlgaeAt);
        state.updatedAt = Math.max(0L, saved.updatedAt);
        seq = Math.max(0L, saved.seq);
    }

    private void resetEmpty(long now) {
        state.version = VERSION;
        state.xp = 0;
        state.feedCount = 0;
        state.pearls = 0;
        state.unlockedSpecies = new ArrayList<>();
        state.unlockedDecor = new ArrayList<>();
        state.activeDecor = new ArrayList<>();
        state.pearlsOnSand = new ArrayList<>();
        state.algae = new ArrayList<>();
        state.lastAlgaeAt = now;
        state.updatedAt = now;
        seq = 0;
    }

    private void saveQuiet() {
        try {
            save();
        } catch (IOException ex) {
            LOG.warning("寫入水族箱養成進度失敗：" + ex.getMessage());
        }
    }

    private void save() throws IOException {
        if (directory == null) {
            return;
        }
        Files.createDirectories(directory);
        state.version = VERSION;
        state.seq = seq;
        Path dest = directory.resolve("aquarium.json");
        Path tmp = directory.resolve("aquarium.json.tmp");
        Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String nextId(String prefix, long now) {
        seq += 1;
        return prefix + Long.toString(now, 36) + "-" + Long.toString(seq, 36);
    }

    private static Token takeToken(List<Token> tokens, String id) {
        if (tokens == null || id == null || id.isBlank()) {
            return null;
        }
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t != null && id.equals(t.id)) {
                tokens.remove(i);
                return t;
            }
        }
        return null;
    }

    private static List<Token> sanitizeTokens(List<Token> raw, int max) {
        List<Token> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < raw.size() && out.size() < max; i++) {
            Token t = raw.get(i);
            if (t == null || t.id == null || !t.id.matches("[a-zA-Z0-9_-]{1,40}") || !seen.add(t.id)) {
                continue;
            }
            Token copy = new Token();
            copy.id = t.id;
            copy.x = clamp01(t.x);
            copy.y = clamp01(t.y);
            out.add(copy);
        }
        return out;
    }

    private static List<String> sanitizeIds(List<String> raw, Set<String> allowed) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        for (int i = 0; i < raw.size(); i++) {
            String id = raw.get(i);
            if (id != null && allowed.contains(id) && !out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    private static Set<String> knownSpeciesIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (int i = 0; i < UNLOCK_SPECIES.length; i++) {
            ids.add(UNLOCK_SPECIES[i].id);
        }
        return ids;
    }

    private static Set<String> knownDecorIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (int i = 0; i < DECOR_CATALOG.length; i++) {
            ids.add(DECOR_CATALOG[i].id);
        }
        return ids;
    }

    private static List<String> safeList(List<String> list) {
        return list == null ? Collections.emptyList() : list;
    }

    private static List<String> mutable(List<String> list) {
        return list == null ? new ArrayList<>() : new ArrayList<>(list);
    }

    private static String tokenId(Map<String, Object> payload) {
        if (payload == null) {
            return "";
        }
        Object id = payload.get("id");
        return id == null ? "" : String.valueOf(id).trim();
    }

    private static double number(Map<String, Object> payload, String key, double fallback) {
        if (payload == null || !payload.containsKey(key) || payload.get(key) == null) {
            return fallback;
        }
        Object raw = payload.get(key);
        if (raw instanceof Number) {
            return ((Number) raw).doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(raw));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0;
        }
        if (v < 0) {
            return 0;
        }
        if (v > 1) {
            return 1;
        }
        return Math.round(v * 1000.0) / 1000.0;
    }
}
