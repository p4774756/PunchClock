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
        assertEquals(10, AquariumTankStore.Species.values().length);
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

    @Test
    public void agingRemovesCreatureWithNoticeAndNextReleaseIsNextGeneration() {
        AquariumTankStore s = store(null);
        int before = s.residentCount();
        int clowns = s.countSpecies("clown");
        // 小丑魚最長 10 天：11 天後兩隻初代都該去大海旅行了；燈魚 5 天也走了
        clock.addAndGet(11 * 24 * HOUR);
        AquariumTankStore.TickResult r = s.tick();
        assertTrue(r.changed);
        assertTrue(r.notices.stream().anyMatch(n -> "passed".equals(n.kind)
                && n.text.equals("第 1 代小丑魚去大海旅行了")));
        assertTrue(s.residentCount() < before + AquariumTankStore.AUTO_HATCH_COUNT);
        for (AquariumTankStore.Creature c : s.creatures()) {
            if ("clown".equals(c.species)) {
                assertEquals("初代走了，孵出的是下一代", 1 + clowns, c.generation);
            }
        }
        assertEquals(1 + clowns, s.generationFor("clown"));
        AquariumTankStore.ReleaseResult rel = s.release("clown", "1.2.3.4", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, rel.outcome);
        assertEquals(1 + clowns, rel.creature.generation);
        assertEquals("第 3 代小丑魚幼魚游進魚缸了", rel.notice.text);
        assertEquals("fry", AquariumTankStore.stage(rel.creature, clock.get()));
        clock.addAndGet(AquariumTankStore.RELEASE_MIN_GAP_MS + 1);
        AquariumTankStore.ReleaseResult crab = s.release("crab", "1.2.3.4", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, crab.outcome);
        assertTrue("蝦蟹不是魚，提示寫幼體：" + crab.notice.text, crab.notice.text.endsWith("小蟹幼體游進魚缸了"));
    }

    @Test
    public void emptyTankHatchesFryAutomatically() {
        AquariumTankStore s = store(null);
        clock.addAndGet(40L * 24 * HOUR);
        AquariumTankStore.TickResult r = s.tick();
        assertTrue(r.notices.stream().anyMatch(n -> "hatched".equals(n.kind) && n.text.contains("幼魚")));
        int n = s.residentCount();
        assertTrue("孵化後 >= 下限：" + n, n >= AquariumTankStore.MIN_RESIDENTS);
        for (AquariumTankStore.Creature c : s.creatures()) {
            if (!c.visitor) {
                assertEquals("fry", AquariumTankStore.stage(c, clock.get()));
                assertTrue(c.generation >= 2);
            }
        }
        AquariumTankStore.TickResult again = s.tick();
        assertFalse("不會一直孵", again.notices.stream().anyMatch(x -> "hatched".equals(x.kind)));
    }

    @Test
    public void releaseRespectsCapacitySpeciesCapAndRateLimit() {
        AquariumTankStore s = store(null);
        // 先讓初代都老去、自動孵出幾隻幼魚，缸裡留出空位
        clock.addAndGet(40L * 24 * HOUR);
        s.tick();
        assertTrue(s.residentCount() <= 6);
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

        // 物種上限：海龜最多 2 隻
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, s.release("turtle", "t1", null).outcome);
        assertEquals(AquariumTankStore.ReleaseOutcome.OK, s.release("turtle", "t2", null).outcome);
        AquariumTankStore.ReleaseResult turtle = s.release("turtle", "t3", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.SPECIES_FULL, turtle.outcome);
        assertTrue(turtle.message.contains("海龜"));

        // 缸上限 14
        String[] kinds = {"tang", "angelfish", "seahorse", "shrimp", "clown", "tetra", "tetra", "tetra"};
        int k = 0;
        while (s.residentCount() < AquariumTankStore.CAPACITY) {
            AquariumTankStore.ReleaseResult r = s.release(kinds[k % kinds.length], "fill" + k, null);
            k++;
            assertTrue(r.message, r.outcome == AquariumTankStore.ReleaseOutcome.OK
                    || r.outcome == AquariumTankStore.ReleaseOutcome.SPECIES_FULL);
            assertTrue("不會無限迴圈", k < 50);
        }
        assertEquals(14, s.residentCount());
        AquariumTankStore.ReleaseResult full = s.release("tetra", "fresh-ip", null);
        assertEquals(AquariumTankStore.ReleaseOutcome.TANK_FULL, full.outcome);
        assertEquals(14, ((Number) s.view(clock.get()).get("count")).intValue());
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

    /** #1291 自然繁殖：沒有放魚選單後，缸裡有 2 隻以上成魚的物種會自己生出幼魚。 */
    @Test
    public void adultsBreedNewFryNaturally() {
        AquariumTankStore s = store(null);
        int before = s.residentCount();
        // 初代年齡錯開；半小時後檢查，連續多次機率檢查一定會生出至少一隻
        int hatched = 0;
        for (int i = 0; i < 12 && s.residentCount() < AquariumTankStore.CAPACITY - 1; i++) {
            clock.addAndGet(AquariumTankStore.BREED_CHECK_MS + 1);
            AquariumTankStore.TickResult r = s.tick();
            for (AquariumTankStore.Notice n : r.notices) {
                if ("hatched".equals(n.kind) && n.id != null) {
                    hatched++;
                    assertTrue(n.text, n.text.contains("幼魚誕生了"));
                }
            }
        }
        assertTrue("至少生出一隻：" + hatched, hatched >= 1);
        assertTrue(s.residentCount() > before - 2);
        for (AquariumTankStore.Species sp : AquariumTankStore.Species.values()) {
            assertTrue(sp.id + " 不超過物種上限", s.countSpecies(sp.id) <= sp.cap);
        }
        assertTrue(s.residentCount() <= AquariumTankStore.CAPACITY);
    }

    @Test
    public void breedingNeedsTwoAdultsAndRoom() {
        AquariumTankStore s = store(null);
        // 缸只剩一隻成魚的物種不會繁殖：把時間往後推到所有初代老去，只會孵幼魚
        clock.addAndGet(40L * 24 * HOUR);
        s.tick();
        for (int i = 0; i < 6; i++) {
            clock.addAndGet(AquariumTankStore.BREED_CHECK_MS + 1);
            AquariumTankStore.TickResult r = s.tick();
            assertFalse("全是幼魚時不會繁殖", r.notices.stream().anyMatch(n -> "hatched".equals(n.kind)));
        }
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
