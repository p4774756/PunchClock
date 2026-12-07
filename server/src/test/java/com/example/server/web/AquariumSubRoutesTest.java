package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.google.gson.Gson;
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
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1360：POST /api/aquarium/sub 與 SSE sub 事件的端到端（匿名可用）。 */
public class AquariumSubRoutesTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";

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

    private HttpResponse<String> post(String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/sub"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String body(String id, String action, double nx, boolean input) {
        return "{\"clientId\":\"" + id + "\",\"action\":\"" + action + "\",\"nx\":" + nx
                + ",\"u\":0.5,\"vx\":0.1,\"vy\":0,\"dir\":1,\"input\":" + input + "}";
    }

    @Test
    public void claimConflictAndViewerReceivesPoseOverSse() throws Exception {
        try (SseTestStream viewer = SseTestStream.open(http, base + "/api/aquarium/stream?clientId=" + BOB, null)) {
            SseTestStream.Item first = viewer.await("sub", 3000);
            assertNotNull("連上就先收到目前狀態", first);
            assertEquals("free", new Gson().fromJson(first.data, JsonObject.class).get("role").getAsString());

            HttpResponse<String> claim = post(body(ALICE, "claim", 0.25, true));
            assertEquals(200, claim.statusCode());
            assertEquals("other", new Gson().fromJson(viewer.await("sub", 3000).data, JsonObject.class).get("role").getAsString());

            assertEquals(200, post(body(ALICE, "pose", 0.55, true)).statusCode());
            JsonObject pose = new Gson().fromJson(viewer.await("sub", 3000).data, JsonObject.class);
            assertEquals(0.55, pose.get("nx").getAsDouble(), 1e-9);

            // #1466 一人一台：Bob 也能開自己的艇，快照有 subs 而且舊欄位還在
            HttpResponse<String> second = post(body(BOB, "claim", 0.9, true));
            assertEquals(200, second.statusCode());
            JsonObject b = new Gson().fromJson(second.body(), JsonObject.class).getAsJsonObject("sub");
            assertEquals("me", b.get("role").getAsString());
            assertEquals(0.9, b.get("nx").getAsDouble(), 1e-9);
            assertEquals(2, b.getAsJsonArray("subs").size());
            assertTrue(b.has("seq") && b.has("releasedAt") && b.has("idleMs"));

            for (int i = 3; i <= 4; i++) {
                assertEquals(200, post(body("extra-tab-00" + i, "claim", 0.5, true)).statusCode());
            }
            HttpResponse<String> full = post(body("extra-tab-005", "claim", 0.5, true));
            assertEquals(409, full.statusCode());
            JsonObject fb = new Gson().fromJson(full.body(), JsonObject.class);
            assertEquals("full", fb.get("reason").getAsString());
            assertEquals(4, fb.getAsJsonObject("sub").getAsJsonArray("subs").size());

            assertEquals(200, post(body(BOB, "release", 0, false)).statusCode());
            for (int i = 3; i <= 4; i++) {
                assertEquals(200, post(body("extra-tab-00" + i, "release", 0, false)).statusCode());
            }
            assertEquals(200, post(body(ALICE, "release", 0, false)).statusCode());
            JsonObject freed = null;
            for (int i = 0; i < 20; i++) {
                SseTestStream.Item it = viewer.await("sub", 3000);
                if (it == null) {
                    break;
                }
                freed = new Gson().fromJson(it.data, JsonObject.class);
                if ("free".equals(freed.get("role").getAsString())) {
                    break;
                }
            }
            assertEquals("free", freed.get("role").getAsString());
            assertEquals(200, post(body(BOB, "claim", 0.9, true)).statusCode());
        }
    }

    @Test
    public void badRequestsAreRejected() throws Exception {
        assertEquals(400, post("not json").statusCode());
        assertEquals(400, post(body("x", "claim", 0.3, true)).statusCode());
        assertEquals(400, post(body(ALICE, "warp", 0.3, true)).statusCode());
    }

    @Test
    public void peaceActionNeedsOnAndYourOwnSub() throws Exception {
        // #1513 和平模式：沒開艇 409、缺 on 400、開了艇 200 且快照帶 peace
        assertEquals(409, post("{\"clientId\":\"" + ALICE + "\",\"action\":\"peace\",\"on\":true}").statusCode());
        assertEquals(200, post(body(ALICE, "claim", 0.3, true)).statusCode());
        assertEquals(400, post("{\"clientId\":\"" + ALICE + "\",\"action\":\"peace\"}").statusCode());
        HttpResponse<String> ok = post("{\"clientId\":\"" + ALICE + "\",\"action\":\"peace\",\"on\":true}");
        assertEquals(200, ok.statusCode());
        JsonObject sub = new Gson().fromJson(ok.body(), JsonObject.class).getAsJsonObject("sub");
        assertEquals(6, sub.get("maxHp").getAsInt());
        assertTrue(sub.getAsJsonArray("subs").get(0).getAsJsonObject().get("peace").getAsBoolean());
        assertEquals(200, post(body(ALICE, "release", 0, false)).statusCode());
    }
}
