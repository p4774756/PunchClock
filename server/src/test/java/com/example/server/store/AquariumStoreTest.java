package com.example.server.store;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1214：養成進度持久化、解鎖門檻、擺飾兌換與切換。 */
public class AquariumStoreTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private AtomicLong clock;
    private Path dir;

    @Before
    public void setUp() {
        clock = new AtomicLong(1_000_000L);
        dir = folder.getRoot().toPath();
    }

    private AquariumStore store(java.util.function.DoubleSupplier rng) {
        return new AquariumStore(dir, clock::get, 60_000L, rng);
    }

    private AquariumStore storeAlwaysPearl() {
        return store(() -> 0.0);
    }

    private Map<String, Object> payload(String action) {
        Map<String, Object> body = new HashMap<>();
        body.put("action", action);
        return body;
    }

    @Test
    public void resolveDirectoryPrefersOverrideThenEnvThenDiskThenHome() {
        Path disk = Paths.get("/var/data/aquarium");
        Path home = Paths.get("/tmp/home/.punchclock/aquarium");
        assertEquals(Paths.get("/custom/aquarium"),
                AquariumStore.resolveDirectory("/custom/aquarium", "/from-env", true, disk, home));
        assertEquals(Paths.get("/from-env"),
                AquariumStore.resolveDirectory("  ", " /from-env ", true, disk, home));
        assertEquals(Paths.get("/from-env"),
                AquariumStore.resolveDirectory(null, "/from-env", true, disk, home));
        assertEquals(disk, AquariumStore.resolveDirectory(null, " ", true, disk, home));
        assertEquals(disk, AquariumStore.resolveDirectory(null, null, true, disk, home));
        assertEquals(home, AquariumStore.resolveDirectory(null, null, false, disk, home));
        assertEquals(home, AquariumStore.resolveDirectory(null, null, true, null, home));
    }

    @Test
    public void constructorDoesNotCreateHomeDirectory() {
        Path isolatedHome = folder.getRoot().toPath().resolve("isolated-home");
        Path storeDir = isolatedHome.resolve(".punchclock").resolve("aquarium");
        assertFalse(Files.exists(storeDir));
        AquariumStore local = new AquariumStore(storeDir, clock::get, 60_000L, () -> 0.99);
        Map<String, Object> snap = local.snapshot();
        assertEquals(0L, ((Number) snap.get("xp")).longValue());
        assertFalse("讀取空缸不該建立目錄", Files.exists(storeDir));
    }

    @Test
    public void feedingAddsXpAndFeedCountAndPersistsAcrossReload() {
        AquariumStore first = storeAlwaysPearl();
        AquariumStore.Result r = first.apply(AquariumStore.ACTION_FEED, payload("feed"), "1.1.1.1");
        assertTrue(r.success);
        assertEquals(200, r.status);
        assertEquals((long) AquariumStore.XP_PER_FEED, ((Number) r.body.get("xp")).longValue());
        assertEquals(1L, ((Number) r.body.get("feedCount")).longValue());
        assertTrue(Files.isRegularFile(dir.resolve("aquarium.json")));

        AquariumStore second = storeAlwaysPearl();
        Map<String, Object> snap = second.snapshot();
        assertEquals((long) AquariumStore.XP_PER_FEED, ((Number) snap.get("xp")).longValue());
        assertEquals(1L, ((Number) snap.get("feedCount")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pearls = (List<Map<String, Object>>) snap.get("pearlsOnSand");
        assertEquals(1, pearls.size());
        assertNotNull(pearls.get(0).get("id"));
    }

    @Test
    public void milestoneXpUnlocksPufferAngelfishAndTurtle() {
        AquariumStore store = store(() -> 0.99);
        int feeds = 0;
        String lastUnlock = null;
        while (feeds < 40) {
            AquariumStore.Result r = store.apply(AquariumStore.ACTION_FEED, payload("feed"), "2.2.2.2");
            feeds++;
            long xp = ((Number) r.body.get("xp")).longValue();
            @SuppressWarnings("unchecked")
            List<String> species = (List<String>) r.body.get("unlockedSpecies");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> events = (List<Map<String, Object>>) r.body.get("events");
            if (xp == 24) {
                assertTrue(species.contains("puffer"));
                assertEquals("growing", r.body.get("growthStage"));
                assertEquals("成長", r.body.get("growthStageName"));
                assertEquals(2, r.body.get("level"));
                assertTrue(containsEvent(events, "unlock", "puffer"));
                lastUnlock = "puffer";
            }
            if (xp == 60) {
                assertTrue(species.contains("angelfish"));
                assertEquals("mature", r.body.get("growthStage"));
                assertEquals("成熟", r.body.get("growthStageName"));
                assertEquals(3, r.body.get("level"));
                assertTrue(containsEvent(events, "unlock", "angelfish"));
                lastUnlock = "angelfish";
            }
            if (xp == 120) {
                assertTrue(species.contains("turtle"));
                assertEquals(4, r.body.get("level"));
                assertTrue(containsEvent(events, "unlock", "turtle"));
                lastUnlock = "turtle";
                break;
            }
        }
        assertEquals("turtle", lastUnlock);
        assertEquals(3, ((List<?>) store.snapshot().get("unlockedSpecies")).size());
    }

    @Test
    public void collectPearlIncrementsWalletAndRemovesToken() {
        AquariumStore store = storeAlwaysPearl();
        AquariumStore.Result fed = store.apply(AquariumStore.ACTION_FEED, payload("feed"), "3.3.3.3");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> pearls = (List<Map<String, Object>>) fed.body.get("pearlsOnSand");
        String id = String.valueOf(pearls.get(0).get("id"));
        Map<String, Object> collect = payload("collect_pearl");
        collect.put("id", id);
        AquariumStore.Result got = store.apply(AquariumStore.ACTION_COLLECT_PEARL, collect, "3.3.3.3");
        assertTrue(got.success);
        assertEquals(1, got.body.get("pearls"));
        assertTrue(((List<?>) got.body.get("pearlsOnSand")).isEmpty());

        AquariumStore.Result missing = store.apply(AquariumStore.ACTION_COLLECT_PEARL, collect, "3.3.3.3");
        assertFalse(missing.success);
        assertEquals(400, missing.status);
        assertEquals(AquariumStore.UNKNOWN_PEARL, missing.message);
    }

    @Test
    public void scrubAlgaeAwardsXpAndPearlAndGrowsOverTime() {
        AquariumStore store = store(() -> 0.2);
        Map<String, Object> empty = store.snapshot();
        assertTrue(((List<?>) empty.get("algae")).isEmpty());

        clock.addAndGet(60_000L * 3);
        Map<String, Object> grown = store.snapshot();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> algae = (List<Map<String, Object>>) grown.get("algae");
        assertEquals(3, algae.size());
        String id = String.valueOf(algae.get(0).get("id"));

        Map<String, Object> scrub = payload("scrub_algae");
        scrub.put("id", id);
        AquariumStore.Result r = store.apply(AquariumStore.ACTION_SCRUB_ALGAE, scrub, "4.4.4.4");
        assertTrue(r.success);
        assertEquals((long) AquariumStore.XP_PER_SCRUB, ((Number) r.body.get("xp")).longValue());
        assertEquals(AquariumStore.PEARLS_PER_SCRUB, ((Number) r.body.get("pearls")).intValue());
        assertEquals(2, ((List<?>) r.body.get("algae")).size());
        assertTrue(containsEvent((List<Map<String, Object>>) r.body.get("events"), "hearts", id));

        AquariumStore.Result again = store.apply(AquariumStore.ACTION_SCRUB_ALGAE, scrub, "4.4.4.4");
        assertEquals(400, again.status);
        assertEquals(AquariumStore.UNKNOWN_ALGAE, again.message);
    }

    @Test
    public void unlockAndToggleDecorRequirePearlsAndPersist() {
        AquariumStore store = storeAlwaysPearl();
        // 餵到足夠珍珠：每次必掉一顆，再撿起來。
        for (int i = 0; i < 8; i++) {
            AquariumStore.Result fed = store.apply(AquariumStore.ACTION_FEED, payload("feed"), "5.5.5.5");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> pearls = (List<Map<String, Object>>) fed.body.get("pearlsOnSand");
            if (!pearls.isEmpty()) {
                Map<String, Object> collect = payload("collect_pearl");
                collect.put("id", pearls.get(0).get("id"));
                store.apply(AquariumStore.ACTION_COLLECT_PEARL, collect, "5.5.5.5");
            }
        }
        int before = ((Number) store.snapshot().get("pearls")).intValue();
        assertTrue(before >= 6);

        Map<String, Object> buy = payload("unlock_decor");
        buy.put("id", "treasure_chest");
        AquariumStore.Result unlocked = store.apply(AquariumStore.ACTION_UNLOCK_DECOR, buy, "5.5.5.5");
        assertTrue(unlocked.success);
        assertEquals(before - 6, ((Number) unlocked.body.get("pearls")).intValue());
        assertTrue(((List<?>) unlocked.body.get("unlockedDecor")).contains("treasure_chest"));
        assertTrue(((List<?>) unlocked.body.get("activeDecor")).contains("treasure_chest"));

        AquariumStore.Result again = store.apply(AquariumStore.ACTION_UNLOCK_DECOR, buy, "5.5.5.5");
        assertEquals(400, again.status);
        assertEquals(AquariumStore.ALREADY_UNLOCKED, again.message);

        Map<String, Object> toggle = payload("toggle_decor");
        toggle.put("id", "treasure_chest");
        AquariumStore.Result off = store.apply(AquariumStore.ACTION_TOGGLE_DECOR, toggle, "5.5.5.5");
        assertFalse(((List<?>) off.body.get("activeDecor")).contains("treasure_chest"));
        AquariumStore.Result on = store.apply(AquariumStore.ACTION_TOGGLE_DECOR, toggle, "5.5.5.5");
        assertTrue(((List<?>) on.body.get("activeDecor")).contains("treasure_chest"));

        Map<String, Object> coral = payload("toggle_decor");
        coral.put("id", "glowing_coral");
        AquariumStore.Result locked = store.apply(AquariumStore.ACTION_TOGGLE_DECOR, coral, "5.5.5.5");
        assertEquals(AquariumStore.NOT_UNLOCKED, locked.message);

        Map<String, Object> ship = payload("unlock_decor");
        ship.put("id", "mini_shipwreck");
        int pearlsNow = ((Number) store.snapshot().get("pearls")).intValue();
        if (pearlsNow < 14) {
            AquariumStore.Result poor = store.apply(AquariumStore.ACTION_UNLOCK_DECOR, ship, "5.5.5.5");
            assertEquals(AquariumStore.NOT_ENOUGH_PEARLS, poor.message);
        }

        AquariumStore reloaded = storeAlwaysPearl();
        assertTrue(((List<?>) reloaded.snapshot().get("unlockedDecor")).contains("treasure_chest"));
        assertTrue(((List<?>) reloaded.snapshot().get("activeDecor")).contains("treasure_chest"));
    }

    @Test
    public void unknownActionAndBrokenFileAreSafe() throws Exception {
        AquariumStore store = store(() -> 0.99);
        AquariumStore.Result bad = store.apply("explode", Collections.emptyMap(), "6.6.6.6");
        assertEquals(400, bad.status);
        assertEquals(AquariumStore.UNKNOWN_ACTION, bad.message);

        Files.writeString(dir.resolve("aquarium.json"), "{not-json", StandardCharsets.UTF_8);
        AquariumStore recovered = store(() -> 0.99);
        assertEquals(0L, ((Number) recovered.snapshot().get("xp")).longValue());
    }

    @Test
    public void lightRateLimitRejectsBurstsFromSameIp() {
        AquariumStore store = store(() -> 0.99);
        int ok = 0;
        int blocked = 0;
        for (int i = 0; i < AquariumStore.RATE_MAX + 5; i++) {
            AquariumStore.Result r = store.apply(AquariumStore.ACTION_FEED, payload("feed"), "7.7.7.7", clock.get());
            if (r.success) {
                ok++;
            } else {
                blocked++;
                assertEquals(429, r.status);
                assertEquals(AquariumStore.RATE_MESSAGE, r.message);
            }
        }
        assertEquals(AquariumStore.RATE_MAX, ok);
        assertEquals(5, blocked);
        AquariumStore.Result other = store.apply(AquariumStore.ACTION_FEED, payload("feed"), "8.8.8.8", clock.get());
        assertTrue("不同 IP 不該被連坐", other.success);
    }

    private static boolean containsEvent(List<Map<String, Object>> events, String type, String id) {
        if (events == null) {
            return false;
        }
        for (int i = 0; i < events.size(); i++) {
            Map<String, Object> ev = events.get(i);
            if (type.equals(ev.get("type")) && (id == null || id.equals(ev.get("id")))) {
                return true;
            }
        }
        return false;
    }
}
