package com.example.server;

import com.example.GithubReleaseNotes;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ServerAppClientUpdateTest {

    private static final String TOKEN = "punchclock-dev-secret";
    private static final String SHA =
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String DOWNLOAD =
            "https://github.com/p4774756/PunchClock/releases/download/v1.8.0/SysHelper.jar";

    private Javalin app;
    private HttpClient http;
    private String base;
    private ClientRelease release;

    @Before
    public void setUp() throws Exception {
        release = new ClientRelease("1.8.0", "2026-10-20T07:58:00Z", SHA, 12_345L, DOWNLOAD,
                List.of("聊天視窗只晃一下", "比較舊的修改"));
        app = new ServerApp(release).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    @Test
    public void heartbeatOffersUpdateOnlyWhenVersionIsNewer() throws Exception {
        JsonObject newer = heartbeat("1.7.0");
        assertTrue(newer.has("update"));
        JsonObject update = newer.getAsJsonObject("update");
        assertEquals("1.8.0", update.get("version").getAsString());
        assertEquals("2026-10-20T07:58:00Z", update.get("releaseTime").getAsString());
        assertEquals(SHA, update.get("sha256").getAsString());
        assertEquals(release.size(), update.get("size").getAsLong());
        assertEquals(DOWNLOAD, update.get("path").getAsString());

        JsonObject same = heartbeat("1.8.0");
        assertFalse(same.has("update"));

        JsonObject newerClient = heartbeat("1.9.0");
        assertFalse(newerClient.has("update"));

        JsonObject dev = heartbeat("dev");
        assertFalse(dev.has("update"));
    }

    @Test
    public void heartbeatOffersCoreJarToPluginAwareClientsAndFullJarToOlderOnes() throws Exception {
        app.stop();
        String core = "https://github.com/p4774756/PunchClock/releases/download/v4.4.29/SysHelper-core.jar";
        String coreSha = "c".repeat(64);
        release = new ClientRelease("4.4.29", "2026-12-07T09:00:00Z", SHA, 12_345L, DOWNLOAD, List.of("修正"))
                .withCore(core, 1_593_992L, coreSha);
        app = new ServerApp(release).start(0);
        base = "http://127.0.0.1:" + app.port();
        // 4.4.21 起的更新器會自己補外掛：只給主程式
        JsonObject update = heartbeat("4.4.27").getAsJsonObject("update");
        assertEquals(core, update.get("path").getAsString());
        assertEquals(1_593_992L, update.get("size").getAsLong());
        assertEquals(coreSha, update.get("sha256").getAsString());
        // 更舊的版本外掛內建在主程式裡，只拿主程式會失去全部外掛：改給含外掛的完整包
        for (String old : new String[] {"4.4.20", "4.4.12", "4.3.2"}) {
            JsonObject full = heartbeat(old).getAsJsonObject("update");
            assertEquals(old, DOWNLOAD, full.get("path").getAsString());
            assertEquals(old, SHA, full.get("sha256").getAsString());
            assertEquals(old, 12_345L, full.get("size").getAsLong());
        }
    }

    @Test
    public void heartbeatListsReleaseBodyLines() throws Exception {
        JsonObject hb = heartbeat("1.7.0");
        JsonObject update = hb.getAsJsonObject("update");
        JsonArray changes = update.getAsJsonArray("changes");
        assertEquals(2, changes.size());
        assertEquals("聊天視窗只晃一下", changes.get(0).getAsString());
        assertEquals("・聊天視窗只晃一下\n・比較舊的修改", update.get("releaseNotes").getAsString());
    }

    @Test
    public void heartbeatAggregatesReleaseNotesAcrossVersions() throws Exception {
        app.stop();
        ClientRelease multi = new ClientRelease("4.4.16", "2026-12-03T00:00:00Z", SHA, 12_345L,
                "https://github.com/p4774756/PunchClock/releases/download/v4.4.16/SysHelper.jar",
                List.of("SysHelper.jar（需先安裝 Java 11 或以上）。", "相對 v4.4.15 的變更：", "好友訊息改走 SSE（#1267）"),
                List.of(
                        GithubReleaseNotes.Release.published("4.4.16",
                                "SysHelper.jar（需先安裝 Java 11 或以上）。\n\n相對 v4.4.15 的變更：\n- 好友訊息改走 SSE（#1267）"),
                        GithubReleaseNotes.Release.published("4.4.15",
                                "SysHelper.jar（需先安裝 Java 11 或以上）。\n\n相對 v4.4.14 的變更：\n- 新增身分證產生器（#1266）"),
                        GithubReleaseNotes.Release.published("4.4.14", "- 舊版")));
        app = new ServerApp(multi).start(0);
        base = "http://127.0.0.1:" + app.port();

        JsonObject hb = heartbeat("4.4.14");
        String notes = hb.getAsJsonObject("update").get("releaseNotes").getAsString();
        assertEquals("v4.4.16\n・好友訊息改走 SSE（#1267）\n\nv4.4.15\n・新增身分證產生器（#1266）", notes);
        assertFalse(notes.contains("舊版"));

        JsonObject oneBehind = heartbeat("4.4.15");
        assertEquals("・好友訊息改走 SSE（#1267）",
                oneBehind.getAsJsonObject("update").get("releaseNotes").getAsString());
    }

    @Test
    public void clientReleaseJarRouteRemoved() throws Exception {
        HttpResponse<String> resp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/client-release/jar"))
                        .header("Authorization", "Bearer " + TOKEN)
                        .GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(404, resp.statusCode());
    }

    private JsonObject heartbeat(String version) throws Exception {
        String json = "{\"clientId\":\"worker-update\",\"status\":\"ONLINE\",\"tasks\":[],\"heartbeatSeq\":1,"
                + "\"appVersion\":\"" + version + "\",\"appReleaseTime\":\"\",\"appSourceDigest\":\"\"}";
        HttpResponse<String> hb = http.send(
                HttpRequest.newBuilder(URI.create(base + "/api/heartbeat"))
                        .header("Authorization", "Bearer " + TOKEN)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                        .timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, hb.statusCode());
        return JsonParser.parseString(hb.body()).getAsJsonObject();
    }
}