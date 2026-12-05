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

            HttpResponse<String> blocked = post(body(BOB, "claim", 0.9, true));
            assertEquals(409, blocked.statusCode());
            JsonObject b = new Gson().fromJson(blocked.body(), JsonObject.class);
            assertEquals("other", b.getAsJsonObject("sub").get("role").getAsString());

            assertEquals(200, post(body(ALICE, "release", 0, false)).statusCode());
            JsonObject freed = new Gson().fromJson(viewer.await("sub", 3000).data, JsonObject.class);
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
}
