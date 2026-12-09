package com.example.server.store;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1235 全站共養魚缸：壽命、階段、老去替換、放魚上限與頻率、餵食、稀客、持久化。 */
public class AquariumTankStoreTest {

    private static final long HOUR = 3_600_000L;
    private static final long T0 = 1_800_000_000_000L;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final AtomicLong clock = new AtomicLong(T0);

    private AquariumTankStore store(Path dir) {
        return new AquariumTankStore(dir, clock::get, new Random(1235));
    }

    private static AquariumTankStore.Creature c(String species, long bornAt, double lifespanHours) {
        AquariumTankStore.Creature c = new AquariumTankStore.Creature();
        c.id = "c1";
        c.species = species;
        c.generation = 1;
        c.bornAt = bornAt;
        c.lifespanHours = lifespanHours;
        return c;
    }

    @Test
    public void lifespanPerSpeciesIsShortEnoughToSeeGenerationsDaily() {
        Object[][] expect = {
            {"tetra", 36.0, 48.0},
            {"shrimp", 48.0, 72.0}, {"crab", 48.0, 72.0},
            {"clown", 72.0, 96.0}, {"angelfish", 72.0, 96.0},
            {"tang", 72.0, 96.0}, {"seahorse", 72.0, 96.0},
            {"puffer", 96.0, 120.0}, {"jelly", 96.0, 120.0},
            {"turtle", 168.0, 240.0}
        };
        AquariumTankStore s = store(null);
        for (Object[] e : expect) {
            AquariumTankStore.Species sp = AquariumTankStore.Species.of((String) e[0]);
            assertNotNull((String) e[0], sp);
            assertTrue(sp.id, sp.minLifespanHours >= (Double) e[1] - 1e-9);
            assertTrue(sp.id, sp.maxLifespanHours <= (Double) e[2] + 1e-9);
            for (int i = 0; i < 200; i++) {
                double h = s.rollLifespan(sp);
                assertTrue(sp.id + " " + h, h >= sp.minLifespanHours && h <= sp.maxLifespanHours);
            }
        }
        assertEquals(14, AquariumTankStore.Species.values().length);
        assertNull(AquariumTankStore.Species.of("dragon"));
        assertEquals(AquariumTankStore.Species.CLOWN, AquariumTankStore.Species.of(" Clown "));
    }

    @Test
    public void stageGoesFryAdultElderAndFeedingHelpsFryGrowAndShine() {
        AquariumTankStore.Creature fish = c("clown", T0, 200);
        assertEquals("fry", AquariumTankStore.stage(fish, T0 + (long) (0.05 * 200 * HOUR)));
        assertEquals("adult", AquariumTankStore.stage(fish, T0 + (long) (0.2 * 200 * HOUR)));
        assertEquals("elder", AquariumTankStore.stage(fish, T0 + (long) (0.8 * 200 * HOUR)));
        assertFalse(AquariumTankStore.isExpired(fish, T0 + (long) (0.99 * 200 * HOUR)));
        assertTrue(AquariumTankStore.isExpired(fish, T0 + 200 * HOUR));

        long early = T0 + (long) (0.08 * 200 * HOUR);
        assertEquals("fry", AquariumTankStore.stage(fish, early));
        fish.favoriteMealsFed = 10;
        assertEquals("吃豐年蝦長得快一點", "adult", AquariumTankStore.stage(fish, early));

        long old = T0 + (long) (0.9 * 200 * HOUR);
        fish.favoriteMealsFed = 0;
        fish.mealsFed = 3;
        assertFalse(AquariumTankStore.isShiny(fish, old));
        fish.mealsFed = 4;
        fish.favoriteMealsFed = 3;
        assertTrue("吃得多的長老魚閃亮", AquariumTankStore.isShiny(fish, old));
        assertFalse("成魚還不閃亮", AquariumTankStore.isShiny(fish, T0 + (long) (0.3 * 200 * HOUR)));
    }

    @Test
    public void freshTankHasStaggeredFirstGenerationWithAllStages() {
        AquariumTankStore s = store(null);
        assertEquals(10, s.residentCount());
        Map<String, Object> v = s.view(clock.get());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) v.get("creatures");
        assertTrue(list.stream().anyMatch(m -> "fry".equals(m.get("stage"))));
        assertTrue(list.stream().anyMatch(m -> "adult".equals(m.get("stage"))));
        assertTrue(list.stream().anyMatch(m -> "elder".equals(m.get("stage"))));
        assertTrue(list.stream().anyMatch(m -> Boolean.TRUE.equals(m.get("shiny"))));
        assertEquals(14, v.get("cap"));
        assertEquals(10, v.get("count"));
        for (Map<String, Object> m : list) {
            for (String key : new String[] {"id", "species", "generation", "bornAt", "lifespanHours",
                    "mealsFed", "favoriteMealsFed", "variantSeed"}) {
                assertTrue(key, m.containsKey(key));
            }
            assertEquals(1, m.get("generation"));
        }
    }

    private static String cj(String id, String species, long bornAt, double lifeHours) {
        return "{\"id\":\"" + id + "\",\"species\":\"" + species + "\",\"generation\":1,\"bornAt\":" + bornAt
                + ",\"lifespanHours\":" + lifeHours + ",\"variantSeed\":7}";
    }

    private AquariumTankStore storeWith(String... creatures) throws Exception {
        Path dir = tmp.newFolder().toPath();
        String json = "{\"version\":1,\"creatures\":[" + String.join(",", creatures)
                + "],\"nextId\":100,\"clarity\":72,\"clarityAt\":" + T0 + "}";
        Files.write(dir.resolve("state.json"), json.getBytes(StandardCharsets.UTF_8));
        return store(dir);
    }

    private static Map<String, Object> viewOf(AquariumTankStore s, long now, String id) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) s.view(now).get("creatures");
        return list.stream().filter(m -> id.equals(m.get("id"))).findFirst().orElse(null);
    }

    @Test
    public void agingStartsDeathTimelineAndNextReleaseIsNextGeneration() throws Exception {
        // c1 半小時後到期，c2 還年輕
        AquariumTankStore s = storeWith(cj("c1", "clown", T0 - (long) (79.5 * HOUR), 80),
                cj("c2", "clown", T0 - 10 * HOUR, 80));
        assertEquals(2, s.countSpecies("clown"));
        clock.addAndGet(31L * 60L * 1000L);
        AquariumTankStore.TickResult r = s.tick();
        assertTrue(r.changed);
        assertFalse("死亡不發提示", r.notices.stream().anyMatch(n -> "passed".equals(n.kind)));
        assertEquals("死去的不算缸內居民", 1, s.countSpecies("clown"));
        assertEquals("c1 還在缸裡（遺體）", 2, s.creatures().size());
        assertEquals(2, s.generationFor("clown"));
        AquariumTankStore.ReleaseResult rel = s.release("clown", "1.2.3.4", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, rel.outcome);
        assertEquals(2, rel.creature.generation);
        assertEquals("第 2 代小丑魚幼魚游進魚缸了", rel.notice.text);
        assertEquals("fry", AquariumTankStore.stage(rel.creature, clock.get()));
        clock.addAndGet(AquariumTankStore.RELEASE_MIN_GAP_MS + 1);
        AquariumTankStore.ReleaseResult crab = s.release("crab", "1.2.3.4", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, crab.outcome);
        assertTrue("蝦蟹不是魚，提示寫幼體：" + crab.notice.text, crab.notice.text.endsWith("小蟹幼體游進魚缸了"));
    }

    @Test
    public void releaseWithOptionalSpawnCoordsStoresOnCreature() throws Exception {
        AquariumTankStore s = store(tmp.newFolder("spawn").toPath());
        AquariumTankStore.ReleaseResult r = s.release("tang", "1.1.1.1", null, 0.35, 0.55);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, r.outcome);
        assertEquals(Double.valueOf(0.35), r.creature.spawnX);
        assertEquals(Double.valueOf(0.55), r.creature.spawnY);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) s.view(clock.get()).get("creatures");
        Map<String, Object> last = list.get(list.size() - 1);
        assertEquals(0.35, (Double) last.get("spawnX"), 0.001);
        clock.addAndGet(AquariumTankStore.RELEASE_MIN_GAP_MS + 1);
        AquariumTankStore.ReleaseResult old = s.release("clown", "2.2.2.2", null, null, 0.5);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, old.outcome);
        assertNull(old.creature.spawnX);
    }

    @Test
    public void deathPhasesFollowTimestamps() {
        AquariumTankStore.Creature fish = c("clown", T0 - 100 * HOUR, 100);
        assertNull(AquariumTankStore.deathPhase(fish, T0));
        fish.diedAt = T0;
        assertFalse(AquariumTankStore.isAlive(fish));
        assertEquals("dying", AquariumTankStore.deathPhase(fish, T0));
        assertEquals("dying", AquariumTankStore.deathPhase(fish, T0 + AquariumTankStore.DYING_MS - 1));
        assertEquals("surface", AquariumTankStore.deathPhase(fish, T0 + AquariumTankStore.DYING_MS));
        assertEquals("surface", AquariumTankStore.deathPhase(fish,
                T0 + AquariumTankStore.DYING_MS + AquariumTankStore.SURFACE_MS - 1));
        assertEquals("bones", AquariumTankStore.deathPhase(fish,
                T0 + AquariumTankStore.DYING_MS + AquariumTankStore.SURFACE_MS));
        assertTrue("骨頭在沙上躺幾個小時", AquariumTankStore.BONES_MS >= 2 * HOUR);
        assertEquals(AquariumTankStore.DYING_MS + AquariumTankStore.SURFACE_MS + AquariumTankStore.BONES_MS,
                AquariumTankStore.REMOVE_AFTER_MS);
    }

    @Test
    public void deathTimelineGoesBellyUpSurfaceBonesThenDisappears() throws Exception {
        AquariumTankStore s = storeWith(cj("c1", "tetra", T0 - 47 * HOUR, 47), cj("c2", "clown", T0 - 10 * HOUR, 80));
        long died = T0; // c1 剛好在 T0 到期
        clock.set(T0 + 60_000L);
        assertTrue(s.tick().changed);
        Map<String, Object> dead = viewOf(s, clock.get(), "c1");
        assertEquals("dying", dead.get("phase"));
        assertEquals(died, ((Number) dead.get("diedAt")).longValue());
        assertEquals(died + AquariumTankStore.REMOVE_AFTER_MS, ((Number) dead.get("removeAt")).longValue());
        assertFalse("活的沒有 phase", viewOf(s, clock.get(), "c2").containsKey("phase"));
        assertEquals("缸內數量只算活的", 1, s.view(clock.get()).get("count"));

        clock.set(died + AquariumTankStore.DYING_MS + 1);
        assertTrue("階段改變要讓裝置更新", s.tick().changed);
        assertEquals("surface", viewOf(s, clock.get(), "c1").get("phase"));

        clock.set(died + AquariumTankStore.DYING_MS + AquariumTankStore.SURFACE_MS + 1);
        assertTrue(s.tick().changed);
        assertEquals("bones", viewOf(s, clock.get(), "c1").get("phase"));
        assertFalse("骨頭階段沒變就不用再推", s.tick().changed);

        clock.set(died + AquariumTankStore.REMOVE_AFTER_MS - 1);
        s.tick();
        assertNotNull("還躺在沙上", viewOf(s, clock.get(), "c1"));
        clock.set(died + AquariumTankStore.REMOVE_AFTER_MS);
        assertTrue(s.tick().changed);
        assertNull("躺夠久就消失", viewOf(s, clock.get(), "c1"));
        assertNotNull(viewOf(s, clock.get(), "c2"));
    }

    @Test
    public void deathTimeSurvivesRestartAndDeadAreNotFed() throws Exception {
        Path dir = tmp.newFolder("dead").toPath();
        Files.write(dir.resolve("state.json"), ("{\"version\":1,\"creatures\":[" + cj("c1", "tetra", T0 - 47 * HOUR, 47)
                + "],\"nextId\":10,\"clarity\":72,\"clarityAt\":" + T0 + "}").getBytes(StandardCharsets.UTF_8));
        AquariumTankStore a = store(dir);
        clock.set(T0 + 5L * 60L * 1000L);
        a.tick();
        a.saveIfDirty();
        assertFalse("沒有活的可餵", a.feed("flake"));
        AquariumTankStore b = store(dir);
        AquariumTankStore.Creature body = b.creatures().get(0);
        assertEquals(T0, body.diedAt);
        assertEquals("dying", AquariumTankStore.deathPhase(body, clock.get()));
        assertEquals(0, body.mealsFed);
        assertEquals(0, b.residentCount());
    }

    @Test
    public void tankNeverRefillsItselfAndEmptiesAsFishDie() {
        AquariumTankStore s = store(null);
        long maxAlive = s.creatures().stream().filter(AquariumTankStore::isAlive).count();
        // 20 天、每 30 分鐘一次檢查：不會自己孵化或繁殖，活的數量只會減少
        for (int i = 0; i < 960; i++) {
            clock.addAndGet(30L * 60L * 1000L);
            AquariumTankStore.TickResult r = s.tick();
            assertFalse("不再自動孵化／繁殖", r.notices.stream().anyMatch(n -> "hatched".equals(n.kind)));
            long alive = s.creatures().stream().filter(AquariumTankStore::isAlive).count();
            assertTrue("活的只會變少：" + alive, alive <= maxAlive);
            maxAlive = alive;
        }
        assertEquals("全部老去，缸是空的", 0, s.residentCount());
        assertEquals("遺體也躺夠久消失了", 0, s.creatures().size());
    }

    @Test
    public void longServerDowntimeSkipsStraightToGoneBodies() {
        AquariumTankStore s = store(null);
        clock.addAndGet(40L * 24 * HOUR);
        s.tick();
        assertEquals(0, s.creatures().size());
        assertEquals(0, s.residentCount());
    }

    @Test
    public void bodiesDoNotBlockReleaseAtFullTank() throws Exception {
        String[] fish = new String[14];
        String[] kinds = {"tetra", "tetra", "tetra", "tetra", "tetra", "tetra", "shrimp", "shrimp", "shrimp",
            "clown", "clown", "clown", "tang", "tang"};
        for (int i = 0; i < 14; i++) {
            fish[i] = cj("c" + (i + 1), kinds[i], T0 - 40 * HOUR, 40.5);
        }
        AquariumTankStore s = storeWith(fish);
        assertEquals(14, s.residentCount());
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, s.release("turtle", "a", null).outcome);
        clock.addAndGet(HOUR);
        s.tick();
        assertEquals(0, s.residentCount());
        assertEquals("遺體還躺著", 14, s.creatures().size());
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, s.release("tetra", "b", null).outcome);
        assertEquals(1, s.residentCount());
        assertEquals(15, s.creatures().size());
    }

    @Test
    public void releaseRespectsCapacitySpeciesCapAndRateLimit() {
        AquariumTankStore s = store(null);
        // 先讓初代都老去，缸清空（不會自動補魚）
        clock.addAndGet(40L * 24 * HOUR);
        s.tick();
        assertEquals(0, s.residentCount());
        assertEquals(AquariumTankStore.ReleaseOutcome.BAD_REQUEST, s.release("dragon", "ip", null).outcome);
        assertEquals(AquariumTankStore.ReleaseOutcome.BAD_REQUEST, s.release(null, "ip", null).outcome);

        // 頻率：同 IP 15 秒內第二次被擋，10 分鐘最多 4 次；同分頁換 IP 也擋
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, s.release("puffer", "9.9.9.9", "tab-aaaaaaaa").outcome);
        AquariumTankStore.ReleaseResult fast = s.release("seahorse", "9.9.9.9", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.RATE_LIMITED, fast.outcome);
        assertTrue(fast.retryAfterMs > 0 && fast.retryAfterMs <= AquariumTankStore.RELEASE_MIN_GAP_MS);
        assertEquals(AquariumTankStore.ReleaseOutcome.RATE_LIMITED,
                s.release("seahorse", "8.8.8.8", "tab-aaaaaaaa").outcome);
        for (String sp : new String[] {"seahorse", "crab", "jelly"}) {
            clock.addAndGet(AquariumTankStore.RELEASE_MIN_GAP_MS);
            assertEquals(sp, AquariumTankStore.ReleaseOutcome.OK, s.release(sp, "9.9.9.9", null).outcome);
        }
        clock.addAndGet(AquariumTankStore.RELEASE_MIN_GAP_MS);
        AquariumTankStore.ReleaseResult window = s.release("crab", "9.9.9.9", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.RATE_LIMITED, window.outcome);
        assertTrue(window.retryAfterMs > AquariumTankStore.RELEASE_MIN_GAP_MS);
        clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, s.release("crab", "9.9.9.9", null).outcome);

        // #1489 沒有單一物種上限：海龜放到 4 隻（舊上限 2）也照樣接受
        for (int i = 1; i <= 4; i++) {
            assertEquals("第 " + i + " 隻海龜", AquariumTankStore.ReleaseOutcome.OK,
                    s.release("turtle", "t" + i, null).outcome);
        }
        assertEquals(4, s.countSpecies("turtle"));

        // 缸上限 14
        String[] kinds = {"tang", "angelfish", "seahorse", "shrimp", "clown", "tetra", "tetra", "tetra"};
        int k = 0;
        while (s.residentCount() < AquariumTankStore.CAPACITY) {
            AquariumTankStore.ReleaseResult r = s.release(kinds[k % kinds.length], "fill" + k, null);
            k++;
            assertEquals(r.message, AquariumTankStore.ReleaseOutcome.OK, r.outcome);
            assertTrue("不會無限迴圈", k < 50);
        }
        assertEquals(14, s.residentCount());
        AquariumTankStore.ReleaseResult full = s.release("tetra", "fresh-ip", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, full.outcome);
        assertTrue(full.message, full.message.contains("14"));
        assertEquals(14, ((Number) s.view(clock.get()).get("count")).intValue());
    }

    @Test
    public void sameSpeciesCanFillTheWholeTankAndViewCapIsTankCap() {
        AquariumTankStore s = store(null);
        int k = 0;
        while (s.residentCount() < AquariumTankStore.CAPACITY) {
            clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
            AquariumTankStore.ReleaseResult r = s.release("clown", "ip" + k, null);
            k++;
            assertEquals(r.message, AquariumTankStore.ReleaseOutcome.OK, r.outcome);
            assertTrue("不會無限迴圈", k < 40);
        }
        assertTrue("小丑魚遠超過舊的 3 隻上限", s.countSpecies("clown") > 3);
        clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, s.release("clown", "late", null).outcome);
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, s.release("jelly", "late2", null).outcome);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> species = (List<Map<String, Object>>) s.view(clock.get()).get("species");
        for (Map<String, Object> m : species) {
            assertEquals("舊版 App 拿 cap 反灰，所以一律給整缸上限：" + m.get("id"), AquariumTankStore.CAPACITY, m.get("cap"));
        }
    }

    @Test
    public void feedingRecordsMealsByFoodTypeWithCooldownAndAlgaeClearsWater() {
        AquariumTankStore s = store(null);
        assertTrue(s.feed("shrimp"));
        for (AquariumTankStore.Creature c : s.creatures()) {
            AquariumTankStore.Species sp = AquariumTankStore.Species.of(c.species);
            if (c.favoriteMealsFed > 0) {
                assertTrue("豐年蝦只給魚類：" + c.species, sp.fish);
            }
        }
        long favorites = s.creatures().stream().filter(c -> c.lastFedAt == clock.get()).count();
        assertEquals(2, favorites);

        double clarity = s.clarity(clock.get());
        clock.addAndGet(AquariumTankStore.ALGAE_CLARITY_GAP_MS);
        assertTrue(s.feed("algae"));
        assertEquals(clarity + AquariumTankStore.ALGAE_CLARITY_GAIN, s.clarity(clock.get()), 0.05);
        for (AquariumTankStore.Creature c : s.creatures()) {
            if (c.lastFedAt == clock.get()) {
                assertTrue("海藻錠給底棲：" + c.species, AquariumTankStore.Species.of(c.species).bottomFeeder);
            }
        }
        // 冷卻：全部剛吃過時薄片不再算成長
        for (int i = 0; i < 6; i++) {
            s.feed("flake");
        }
        int meals = s.creatures().stream().mapToInt(c -> c.mealsFed).sum();
        s.feed("flake");
        assertEquals("冷卻中不加", meals, s.creatures().stream().mapToInt(c -> c.mealsFed).sum());
        clock.addAndGet(AquariumTankStore.FEED_COOLDOWN_MS);
        s.feed("bogus");
        assertEquals("未知飼料當薄片", meals + 3, s.creatures().stream().mapToInt(c -> c.mealsFed).sum());
        // 水質會慢慢變混
        double now = s.clarity(clock.get());
        clock.addAndGet(5 * HOUR);
        assertEquals(now - 5 * AquariumTankStore.CLARITY_DECAY_PER_HOUR, s.clarity(clock.get()), 0.05);
    }

    @Test
    public void clearWaterInvitesVisitorThatLeavesLater() {
        Random alwaysLucky = new Random(1) {
            @Override
            public double nextDouble() {
                return 0.01;
            }
        };
        AquariumTankStore s = new AquariumTankStore(null, clock::get, alwaysLucky);
        s.setClarityForTest(95);
        clock.addAndGet(AquariumTankStore.VISITOR_CHECK_MS);
        AquariumTankStore.TickResult r = s.tick();
        assertTrue(r.notices.stream().anyMatch(n -> "visitor".equals(n.kind) && n.text.startsWith("水好清澈，稀客")));
        long visitors = s.creatures().stream().filter(c -> c.visitor).count();
        assertEquals(1, visitors);
        int residents = s.residentCount();
        assertEquals("稀客不佔缸位", 10, residents);
        clock.addAndGet(AquariumTankStore.VISITOR_MAX_STAY_MS + 1);
        AquariumTankStore.TickResult bye = s.tick();
        assertTrue(bye.notices.stream().anyMatch(n -> "visitorLeft".equals(n.kind) && n.text.endsWith("回大海了")));

        AquariumTankStore murky = new AquariumTankStore(null, clock::get, alwaysLucky);
        murky.setClarityForTest(40);
        clock.addAndGet(AquariumTankStore.VISITOR_CHECK_MS);
        assertFalse(murky.tick().notices.stream().anyMatch(n -> "visitor".equals(n.kind)));
    }

    @Test
    public void stageChangeMarksTickChangedSoDevicesUpdate() {
        AquariumTankStore s = store(null);
        s.tick();
        assertFalse(s.tick().changed);
        // 往後一天：有幼魚會長成成魚
        clock.addAndGet(24 * HOUR);
        assertTrue(s.tick().changed);
    }

    @Test
    public void statePersistsAcrossRestartAndCorruptFileStartsFresh() throws Exception {
        Path dir = tmp.newFolder("aq").toPath();
        AquariumTankStore a = store(dir);
        assertTrue("新缸要存檔", a.saveIfDirty());
        assertFalse(a.saveIfDirty());
        AquariumTankStore.ReleaseResult r = a.release("seahorse", "ip", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, r.outcome);
        a.feed("algae");
        a.saveIfDirty();
        assertTrue(Files.isRegularFile(dir.resolve("state.json")));
        assertFalse(Files.exists(dir.resolve("state.json.tmp")));

        AquariumTankStore b = store(dir);
        assertEquals(a.residentCount(), b.residentCount());
        assertEquals(a.clarity(clock.get()), b.clarity(clock.get()), 0.001);
        AquariumTankStore.Creature back = b.creatures().stream().filter(c -> c.id.equals(r.creature.id)).findFirst().orElse(null);
        assertNotNull(back);
        assertEquals("seahorse", back.species);
        assertEquals(r.creature.bornAt, back.bornAt);
        assertEquals(r.creature.lifespanHours, back.lifespanHours, 1e-9);
        assertEquals(r.creature.variantSeed, back.variantSeed);
        // 重啟後 id 不重複
        AquariumTankStore.ReleaseResult r2 = b.release("crab", "ip2", null);
        assertFalse(r2.creature.id.equals(r.creature.id));

        Files.writeString(dir.resolve("state.json"), "{not json", StandardCharsets.UTF_8);
        AquariumTankStore c = store(dir);
        assertEquals(10, c.residentCount());
        assertTrue(Files.isRegularFile(dir.resolve("state.json.bad")));

        // 不認得的物種與超量資料會被丟掉
        Files.writeString(dir.resolve("state.json"),
                "{\"version\":1,\"creatures\":[{\"id\":\"c1\",\"species\":\"dragon\",\"lifespanHours\":10},"
                        + "{\"id\":\"c2\",\"species\":\"clown\",\"generation\":0,\"bornAt\":" + clock.get()
                        + ",\"lifespanHours\":200},{\"id\":\"../x\",\"species\":\"clown\",\"lifespanHours\":200}],"
                        + "\"clarity\":500,\"nextId\":9}",
                StandardCharsets.UTF_8);
        AquariumTankStore d = store(dir);
        assertEquals(1, d.residentCount());
        assertEquals(1, d.creatures().get(0).generation);
        assertEquals(100.0, d.clarity(clock.get()), 0.001);
    }

    @Test
    public void oldLongLivedCreaturesAreRescaledKeepingAgeProgress() throws Exception {
        java.nio.file.Path dir = tmp.newFolder().toPath();
        String json = "{\"version\":1,\"creatures\":[{\"id\":\"c1\",\"species\":\"turtle\",\"generation\":1,"
                + "\"bornAt\":" + (T0 - 300L * HOUR) + ",\"lifespanHours\":600},"
                + "{\"id\":\"c2\",\"species\":\"tetra\",\"generation\":1,\"bornAt\":" + (T0 - 60L * HOUR)
                + ",\"lifespanHours\":120},{\"id\":\"c3\",\"species\":\"tetra\",\"generation\":1,\"bornAt\":" + (T0 - 10L * HOUR)
                + ",\"lifespanHours\":120},{\"id\":\"c4\",\"species\":\"tetra\",\"generation\":1,\"bornAt\":" + (T0 - 5L * HOUR)
                + ",\"lifespanHours\":120}],\"nextId\":10,\"clarity\":72,\"clarityAt\":" + T0 + "}";
        Files.write(dir.resolve("state.json"), json.getBytes(StandardCharsets.UTF_8));
        AquariumTankStore s = store(dir);
        for (AquariumTankStore.Creature c : s.creatures()) {
            AquariumTankStore.Species sp = AquariumTankStore.Species.of(c.species);
            assertTrue(c.id + " 壽命換成新範圍：" + c.lifespanHours, c.lifespanHours <= sp.maxLifespanHours);
            assertFalse(c.id + " 沒有一次全部老去", AquariumTankStore.isExpired(c, clock.get()));
        }
        // 老魚（原本過半）換算後仍然過半，而不是被歸零成幼魚
        AquariumTankStore.Creature turtle = s.creatures().stream().filter(x -> "c1".equals(x.id)).findFirst().get();
        assertTrue(AquariumTankStore.ageFraction(turtle, clock.get()) > 0.45);
    }
}
