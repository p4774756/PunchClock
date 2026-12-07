package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1516 潛水艇深度 z：claim／pose 帶 z 會記住並出現在快照，沒帶 z 時維持原值（舊版 App／網頁相容）。 */
public class Issue1516SubDepthTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final AtomicLong ms = new AtomicLong(50_000_000L);
    private final AquariumSubControl control = new AquariumSubControl(ms::get);
    private final AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, control);
    private Javalin app;

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> boat(Map<String, Object> snap, boolean mine) {
        for (Map<String, Object> b : (List<Map<String, Object>>) snap.get("subs")) {
            if ((Boolean) b.get("mine") == mine) {
                return b;
            }
        }
        return null;
    }

    @Test
    public void controlStoresDepthAndDefaultsToZero() {
        control.claim(ALICE, true, 0.5, 0.5, 0, 0, 1);
        Map<String, Object> s = control.snapshotFor(ALICE);
        assertEquals(0.0, (double) s.get("z"), 1e-9);
        assertEquals(0.0, (double) boat(s, true).get("z"), 1e-9);
        assertTrue(control.setDepth(ALICE, 0.73));
        assertEquals(0.73, (double) control.snapshotFor(ALICE).get("z"), 1e-9);
        assertEquals("別人看得到我的深度", 0.73, (double) boat(control.snapshotFor(BOB), false).get("z"), 1e-9);
        assertTrue(control.setDepth(ALICE, 7));
        assertEquals("夾在 0..1", 1.0, (double) boat(control.snapshotFor(BOB), false).get("z"), 1e-9);
        assertFalse("NaN 不收", control.setDepth(ALICE, Double.NaN));
        assertFalse("沒開艇不收", control.setDepth(BOB, 0.5));
    }

    @Test
    public void hubPassesDepthAndKeepsItWhenMissing() {
        assertEquals(AquariumSyncHub.Outcome.OK,
                hub.subAction(ALICE, "claim", 0.3, 0.5, 0.0, 0.0, 1, true, "9.9.9.9", 0.4).outcome);
        assertEquals(0.4, (double) boat(control.snapshotFor(BOB), false).get("z"), 1e-9);
        // 舊版（沒有 z 參數）的 pose：深度維持
        nanos.addAndGet(1_000_000_000L);
        assertEquals(AquariumSyncHub.Outcome.OK,
                hub.subAction(ALICE, "pose", 0.35, 0.5, 0.0, 0.0, 1, true, "9.9.9.9").outcome);
        assertEquals(0.4, (double) boat(control.snapshotFor(BOB), false).get("z"), 1e-9);
        nanos.addAndGet(1_000_000_000L);
        AquariumSyncHub.Result r = hub.subAction(ALICE, "pose", 0.4, 0.5, 0.0, 0.0, 1, true, "9.9.9.9", 0.9);
        assertEquals(AquariumSyncHub.Outcome.OK, r.outcome);
        assertEquals("回應的快照帶新深度", 0.9, (double) r.sub.get("z"), 1e-9);
        nanos.addAndGet(1_000_000_000L);
        hub.subAction(ALICE, "pose", 0.4, 0.5, 0.0, 0.0, 1, true, "9.9.9.9", Double.POSITIVE_INFINITY);
        assertEquals("非有限數字不改", 0.9, (double) boat(control.snapshotFor(BOB), false).get("z"), 1e-9);
    }

    @Test
    public void postSubAcceptsOptionalDepth() throws Exception {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fakeDevStatus).start(0);
        String base = "http://127.0.0.1:" + app.port();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        String withZ = "{\"clientId\":\"" + ALICE + "\",\"action\":\"claim\",\"nx\":0.2,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"z\":0.6,\"input\":true}";
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(withZ)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode());
        JsonObject sub = new Gson().fromJson(res.body(), JsonObject.class).getAsJsonObject("sub");
        assertEquals(0.6, sub.get("z").getAsDouble(), 1e-9);
        boolean found = false;
        for (JsonElement e : sub.getAsJsonArray("subs")) {
            JsonObject b = e.getAsJsonObject();
            assertTrue("既有欄位都還在", b.has("nx") && b.has("u") && b.has("vx") && b.has("vy") && b.has("dir") && b.has("at"));
            if (b.get("mine").getAsBoolean()) {
                assertEquals(0.6, b.get("z").getAsDouble(), 1e-9);
                found = true;
            }
        }
        assertTrue(found);
        String legacy = "{\"clientId\":\"" + BOB + "\",\"action\":\"claim\",\"nx\":0.7,\"u\":0.5,\"vx\":0,\"vy\":0,"
                + "\"dir\":1,\"input\":true}";
        HttpResponse<String> old = http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(legacy)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals("沒帶 z 的舊版照樣可以開", 200, old.statusCode());
        assertEquals(0.0, new Gson().fromJson(old.body(), JsonObject.class).getAsJsonObject("sub").get("z").getAsDouble(), 1e-9);
        http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"clientId\":\"" + ALICE + "\",\"action\":\"release\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"clientId\":\"" + BOB + "\",\"action\":\"release\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
