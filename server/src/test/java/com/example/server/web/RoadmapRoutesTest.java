package com.example.server.web;

import com.example.server.store.DevMachineStore;
import com.example.server.store.RoadmapModels;
import com.example.server.store.RoadmapService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RoadmapRoutesTest {

    private Javalin app;

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    public void apiMarksActiveAndQueuedOpenIssues() throws Exception {
        RoadmapService service = new RoadmapService(repo -> new RoadmapModels.Document(Arrays.asList(
                new RoadmapModels.Issue(1225, "施工進度狀態", "open",
                        "2026-12-02T00:00:00Z", "https://github.com/p4774756/PunchClock/issues/1225"),
                new RoadmapModels.Issue(1199, "還沒開始", "open",
                        "2026-12-01T00:00:00Z", "https://github.com/p4774756/PunchClock/issues/1199"),
                new RoadmapModels.Issue(1200, "已完成", "closed",
                        "2026-12-01T00:00:00Z", "https://github.com/p4774756/PunchClock/issues/1200")
        ), Set.of(1225)), "p4774756/PunchClock");
        DevMachineStore store = new DevMachineStore(System::currentTimeMillis);
        store.okiDirect().beat("#1225 施工進度狀態與手機分頁");

        app = Javalin.create(config -> config.showJavalinBanner = false);
        new RoadmapRoutes(service, store).register(app);
        app.start(0);
        String base = "http://127.0.0.1:" + app.port();
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        HttpResponse<String> res = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/roadmap"))
                        .timeout(Duration.ofSeconds(4))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(200, res.statusCode());
        JsonObject body = JsonParser.parseString(res.body()).getAsJsonObject();
        assertTrue(body.get("success").getAsBoolean());
        assertEquals(2, body.get("openCount").getAsInt());
        assertEquals(1, body.get("closedCount").getAsInt());
        assertEquals(1, body.get("inProgressCount").getAsInt());
        assertEquals(1, body.get("queuedCount").getAsInt());
        JsonArray issues = body.getAsJsonArray("issues");
        assertEquals(3, issues.size());
        JsonObject active = find(issues, 1225);
        assertEquals("open", active.get("state").getAsString());
        assertEquals("in_progress", active.get("status").getAsString());
        assertTrue(active.get("active").getAsBoolean());
        JsonObject queued = find(issues, 1199);
        assertEquals("open", queued.get("state").getAsString());
        assertEquals("queued", queued.get("status").getAsString());
        assertFalse(queued.get("active").getAsBoolean());
        JsonObject closed = find(issues, 1200);
        assertEquals("closed", closed.get("state").getAsString());
        assertEquals("closed", closed.get("status").getAsString());
        assertFalse(closed.get("active").getAsBoolean());
    }

    private static JsonObject find(JsonArray issues, int number) {
        for (int i = 0; i < issues.size(); i++) {
            JsonObject row = issues.get(i).getAsJsonObject();
            if (row.get("number").getAsInt() == number) {
                return row;
            }
        }
        throw new AssertionError("missing issue " + number);
    }
}
