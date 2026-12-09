package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * #1573 兩個客戶端在同一缸對戰的端到端（本機起一台真的伺服器）：
 * 泡泡槍命中、扣心、擊中後不能射、今日擊沉排行、約 5 秒重生；文案改叫潛水員。
 */
public class Issue1573TwoDiversE2ETest {

    private static final String ALICE = "alice-tab-1573";
    private static final String BOB = "bob-tab-001573";
    private final Gson gson = new Gson();

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fakeDevStatus).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sub(String id, String action, double nx, int dir) throws Exception {
        return post("/api/aquarium/sub", "{\"clientId\":\"" + id + "\",\"action\":\"" + action + "\",\"nx\":" + nx
                + ",\"u\":0.5,\"vx\":0,\"vy\":0,\"dir\":" + dir + ",\"z\":0.2,\"input\":true}");
    }

    private HttpResponse<String> fire(String id, double nx, int dir) throws Exception {
        return post("/api/aquarium/events", "{\"clientId\":\"" + id + "\",\"type\":\"torpedo\",\"x\":" + nx
                + ",\"y\":0.5,\"dir\":" + dir + "}");
    }

    private JsonObject boat(JsonObject snap, boolean mine) {
        JsonArray subs = snap.getAsJsonArray("subs");
        for (JsonElement e : subs) {
            JsonObject b = e.getAsJsonObject();
            if (b.get("mine").getAsBoolean() == mine) {
                return b;
            }
        }
        return null;
    }

    @Test
    public void twoDiversHitHeartsScoreboardAndRespawn() throws Exception {
        try (SseTestStream bobStream = SseTestStream.open(http, base + "/api/aquarium/stream?clientId=" + BOB, null)) {
            assertNotNull(bobStream.await("sub", 3000));
            assertEquals(200, sub(ALICE, "claim", 0.30, 1).statusCode());
            JsonObject b0 = gson.fromJson(sub(BOB, "claim", 0.36, -1).body(), JsonObject.class).getAsJsonObject("sub");
            JsonObject bobBoat = boat(b0, true);
            assertEquals("新的標籤不再寫「號艇」", "2 號", bobBoat.get("label").getAsString());
            assertEquals(6, bobBoat.get("hp").getAsInt());

            List<JsonObject> hits = new ArrayList<>();
            long start = System.currentTimeMillis();
            long lastFire = 0;
            boolean sunk = false;
            while (System.currentTimeMillis() - start < 15_000 && !sunk) {
                long now = System.currentTimeMillis();
                sub(ALICE, "pose", 0.30, 1);
                sub(BOB, "pose", 0.36, -1);
                if (now - lastFire >= 1_300) {
                    lastFire = now;
                    int code = fire(ALICE, 0.30, 1).statusCode();
                    assertTrue("發射成功：" + code, code == 200 || code == 204);
                }
                SseTestStream.Item it = bobStream.await("battle", 150);
                if (it != null) {
                    JsonObject ev = gson.fromJson(it.data, JsonObject.class);
                    if ("hit".equals(ev.get("type").getAsString())) {
                        hits.add(ev);
                        sunk = ev.get("sunk").getAsBoolean();
                    }
                }
            }
            assertTrue("三發把 Bob 打到沒心：" + hits, sunk);
            int damaged = 0;
            int lastHp = 6;
            for (JsonObject h : hits) {
                if (h.get("damaged").getAsBoolean()) {
                    damaged++;
                    assertTrue("心只會越來越少", h.get("hp").getAsInt() < lastHp);
                    lastHp = h.get("hp").getAsInt();
                }
            }
            assertEquals(3, damaged);
            assertEquals(0, lastHp);

            // 被擊中的人不能射，訊息講潛水員
            HttpResponse<String> blocked = fire(BOB, 0.36, -1);
            assertEquals(409, blocked.statusCode());
            String msg = gson.fromJson(blocked.body(), JsonObject.class).get("message").getAsString();
            assertTrue(msg, msg.contains("潛水員"));
            assertFalse(msg.contains("潛水艇"));

            // 今日擊沉排行：Alice 記 1
            JsonObject a = gson.fromJson(sub(ALICE, "pose", 0.30, 1).body(), JsonObject.class).getAsJsonObject("sub");
            assertEquals(1, boat(a, true).get("sinks").getAsInt());
            assertTrue(boat(a, false).get("sunk").getAsBoolean());

            // 約 5 秒後在缸邊重生並補滿
            JsonObject respawned = null;
            long t0 = System.currentTimeMillis();
            while (System.currentTimeMillis() - t0 < 8_000 && respawned == null) {
                sub(ALICE, "pose", 0.30, 1);
                JsonObject me = gson.fromJson(sub(BOB, "pose", 0.36, -1).body(), JsonObject.class).getAsJsonObject("sub");
                JsonObject mine = boat(me, true);
                if (mine != null && !mine.get("sunk").getAsBoolean() && mine.get("hp").getAsInt() == 6) {
                    respawned = mine;
                }
                Thread.sleep(200);
            }
            assertNotNull("重生", respawned);
        }
    }
}
