package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.AquariumTankStore;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1235 全站共養：狀態讀取、放魚、飼料事件、SSE tank／notice 同步，且不影響其他路由的登入規則。 */
public class AquariumTankRoutesTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String PROP = "punchclock.aquarium.dir";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private Path dir;
    private String savedProp;
    private final List<SseReader> readers = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        dir = tmp.newFolder("aquarium").toPath();
        savedProp = System.getProperty(PROP);
        System.setProperty(PROP, dir.toString());
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fakeDevStatus).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        for (SseReader r : readers) {
            r.close();
        }
        if (app != null) {
            app.stop();
        }
        if (savedProp == null) {
            System.clearProperty(PROP);
        } else {
            System.setProperty(PROP, savedProp);
        }
    }

    private final class SseReader {
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        final HttpResponse<InputStream> response;

        SseReader(String path) throws Exception {
            response = http.send(HttpRequest.newBuilder(URI.create(base + path)).GET()
                    .header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofInputStream());
            Thread thread = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        lines.add(line);
                    }
                } catch (IOException ignored) {
                    // closed
                }
            }, "sse-tank-reader");
            thread.setDaemon(true);
            thread.start();
            readers.add(this);
        }

        String await(String needle, long ms) throws InterruptedException {
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                String line = lines.poll(100, TimeUnit.MILLISECONDS);
                if (line != null && line.contains(needle)) {
                    return line;
                }
            }
            return null;
        }

        void close() {
            try {
                response.body().close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void stateIsAnonymousSharedAndPersisted() throws Exception {
        HttpResponse<String> r = get("/api/aquarium/state");
        assertEquals(200, r.statusCode());
        assertEquals("no-store", r.headers().firstValue("cache-control").orElse(""));
        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
        assertTrue(o.get("success").getAsBoolean());
        assertEquals(14, o.get("cap").getAsInt());
        assertEquals(10, o.get("count").getAsInt());
        assertEquals(10, o.getAsJsonArray("creatures").size());
        JsonObject first = o.getAsJsonArray("creatures").get(0).getAsJsonObject();
        for (String key : new String[] {"id", "species", "generation", "bornAt", "lifespanHours", "mealsFed",
                "favoriteMealsFed", "variantSeed", "stage", "shiny"}) {
            assertTrue(key, first.has(key));
        }
        assertTrue(o.getAsJsonObject("water").has("clarity"));
        assertEquals(14, o.getAsJsonArray("species").size());
        // 再讀一次是同一缸（同樣的 id）
        JsonObject again = JsonParser.parseString(get("/api/aquarium/state").body()).getAsJsonObject();
        assertEquals(o.getAsJsonArray("creatures").get(0).getAsJsonObject().get("id"),
                again.getAsJsonArray("creatures").get(0).getAsJsonObject().get("id"));
        // 背景節拍會把新缸寫進設定的目錄（不是家目錄）
        long end = System.currentTimeMillis() + 5000;
        while (!Files.isRegularFile(dir.resolve("state.json")) && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertTrue(Files.isRegularFile(dir.resolve("state.json")));
    }

    @Test
    public void releaseFishBroadcastsTankAndNoticeToEveryTab() throws Exception {
        SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
        SseReader b = new SseReader("/api/aquarium/stream?clientId=" + BOB);
        assertNotNull(b.await("\"count\":2", 3000));
        assertNotNull(a.await("\"count\":2", 3000));

        HttpResponse<String> r = post("/api/aquarium/fish", "{\"species\":\"seahorse\",\"clientId\":\"" + ALICE + "\"}");
        assertEquals(r.body(), 201, r.statusCode());
        JsonObject o = JsonParser.parseString(r.body()).getAsJsonObject();
        assertTrue(o.get("success").getAsBoolean());
        String id = o.get("id").getAsString();
        assertEquals("第 1 代海馬幼魚游進魚缸了", o.get("message").getAsString());
        assertEquals(11, o.getAsJsonObject("state").get("count").getAsInt());

        assertNotNull("另一分頁收到提示", b.await("幼魚游進魚缸了", 3000));
        String tankLine = b.await("\"id\":\"" + id + "\"", 3000);
        assertNotNull("另一分頁收到整缸狀態（含新幼魚）", tankLine);
        assertTrue(tankLine.contains("\"stage\":\"fry\""));
        assertNotNull("放魚的人也收到 tank", a.await("\"id\":\"" + id + "\"", 3000));

        // 重整後讀到的也是同一缸（含新幼魚）
        assertTrue(get("/api/aquarium/state").body().contains("\"id\":\"" + id + "\""));
        // 頻率限制
        HttpResponse<String> fast = post("/api/aquarium/fish", "{\"species\":\"crab\"}");
        assertEquals(429, fast.statusCode());
        assertTrue(fast.headers().firstValue("retry-after").isPresent());
        // 已立即寫檔
        assertTrue(Files.readString(dir.resolve("state.json")).contains(id));
    }

    @Test
    public void releaseValidation() throws Exception {
        assertEquals(400, post("/api/aquarium/fish", "{\"species\":\"dragon\"}").statusCode());
        assertEquals(400, post("/api/aquarium/fish", "{}").statusCode());
        assertEquals(400, post("/api/aquarium/fish", "not json").statusCode());
        assertEquals(400, post("/api/aquarium/fish", "[1]").statusCode());
        assertEquals(400, post("/api/aquarium/fish", "{\"species\":\"clown\",\"clientId\":\"bad id\"}").statusCode());
        assertEquals(413, post("/api/aquarium/fish", "{\"species\":\"" + "x".repeat(2000) + "\"}").statusCode());
    }

    @Test
    public void feedEventCarriesFoodTypeAndRejectsUnknownFood() throws Exception {
        SseReader b = new SseReader("/api/aquarium/stream?clientId=" + BOB);
        assertNotNull(b.await("\"count\":1", 3000));
        String feed = "{\"clientId\":\"" + ALICE + "\",\"type\":\"feed\",\"x\":0.3,\"y\":0.4,\"foodType\":\"shrimp\"}";
        assertEquals(204, post("/api/aquarium/events", feed).statusCode());
        String line = b.await("\"type\":\"feed\"", 3000);
        assertNotNull(line);
        assertTrue(line, line.contains("\"foodType\":\"shrimp\""));
        // 餵食記進成長後會合併推一次 tank
        assertNotNull("餵食後同步成長", b.await("event: tank", 5000));
        String bad = "{\"clientId\":\"" + ALICE + "\",\"type\":\"feed\",\"x\":0.3,\"y\":0.4,\"foodType\":\"gold\"}";
        assertEquals(400, post("/api/aquarium/events", bad).statusCode());
        String plain = "{\"clientId\":\"" + ALICE + "\",\"type\":\"feed\",\"x\":0.5,\"y\":0.5}";
        assertEquals("沒帶 foodType 視為薄片（#1234 相容）", 204, post("/api/aquarium/events", plain).statusCode());
        assertNotNull(b.await("\"foodType\":\"flake\"", 3000));
        String poke = "{\"clientId\":\"" + ALICE + "\",\"type\":\"poke\",\"x\":0.5,\"y\":0.5,\"foodType\":\"algae\"}";
        assertEquals(204, post("/api/aquarium/events", poke).statusCode());
        String pokeLine = b.await("\"type\":\"poke\"", 3000);
        assertFalse("非 feed 不帶 foodType", pokeLine.contains("foodType"));
    }

    @Test
    public void sameSpeciesBeyondOldCapIsAcceptedOverHttp() throws Exception {
        AtomicLong clock = new AtomicLong(1_800_000_000_000L);
        AquariumTankStore store = new AquariumTankStore(null, clock::get, new Random(11));
        int before = store.countSpecies("clown");
        AquariumSyncRoutes routes = new AquariumSyncRoutes(new AquariumSyncHub(), store);
        Javalin mini = Javalin.create(c -> c.showJavalinBanner = false).start(0);
        routes.register(mini);
        String saved = base;
        base = "http://127.0.0.1:" + mini.port();
        try {
            for (int i = 0; i < 4 && store.residentCount() < AquariumTankStore.CAPACITY; i++) {
                clock.addAndGet(AquariumTankStore.RELEASE_WINDOW_MS);
                HttpResponse<String> r = post("/api/aquarium/fish", "{\"species\":\"clown\"}");
                assertEquals("#1489 第 " + (i + 1) + " 隻小丑魚：" + r.body(), 201, r.statusCode());
                assertFalse(r.body().contains("species_full"));
            }
            assertTrue("小丑魚超過舊的 3 隻上限", store.countSpecies("clown") >= Math.min(4 + before, 4));
        } finally {
            base = saved;
            mini.stop();
        }
    }

    @Test
    public void fullTankReturns409AndAgingBroadcastsDeathPhase() throws Exception {
        AtomicLong clock = new AtomicLong(1_800_000_000_000L);
        AquariumTankStore store = new AquariumTankStore(null, clock::get, new Random(7));
        String[] kinds = {"tang", "angelfish", "shrimp", "crab"};
        for (int i = 0; i < kinds.length; i++) {
            assertEquals(AquariumTankStore.ReleaseOutcome.OK, store.release(kinds[i], "seed" + i, null).outcome);
        }
        assertEquals(14, store.residentCount());
        AquariumSyncHub hub = new AquariumSyncHub();
        AquariumSyncRoutes routes = new AquariumSyncRoutes(hub, store);
        Javalin mini = Javalin.create(c -> c.showJavalinBanner = false).start(0);
        routes.register(mini);
        String saved = base;
        base = "http://127.0.0.1:" + mini.port();
        try {
            HttpResponse<String> full = post("/api/aquarium/fish", "{\"species\":\"tetra\"}");
            assertEquals(409, full.statusCode());
            assertTrue(full.body().contains("tank_full"));
            SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
            assertNotNull(a.await("\"count\":1", 3000));
            long firstExpiry = Long.MAX_VALUE;
            for (AquariumTankStore.Creature c : store.creatures()) {
                firstExpiry = Math.min(firstExpiry, c.bornAt + (long) (c.lifespanHours * 3_600_000.0));
            }
            clock.set(firstExpiry + 60_000L);
            routes.lifeTick(true);
            assertNotNull(a.await("event: tank", 3000));
            assertNotNull("#1440 老去的魚帶死亡階段推給所有裝置", a.await("\"phase\":\"dying\"", 3000));
            assertTrue(store.residentCount() < 14);
        } finally {
            base = saved;
            for (SseReader r : readers) {
                r.close();
            }
            mini.stop();
            routes.shutdown();
        }
    }

    @Test
    public void authRulesUntouchedAndLegacyTankFrontEndGone() throws Exception {
        HttpResponse<String> status = get("/api/status");
        assertTrue("/api/status 仍須登入，code=" + status.statusCode(),
                status.statusCode() == 401 || status.statusCode() == 403);
        assertEquals(404, get("/js/pixel-aquarium-tank.js").statusCode());
        assertEquals(404, get("/api/aquarium").statusCode());
        String home = get("/").body();
        assertFalse(home.contains("data-aquarium-raise-toggle"));
        assertFalse(home.contains("pixel-aquarium"));
        assertEquals(200, get("/api/aquarium/state").statusCode());
    }
}
