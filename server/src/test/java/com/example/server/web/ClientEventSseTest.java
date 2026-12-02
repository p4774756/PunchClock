package com.example.server.web;

import com.example.server.AdminTestServer;
import com.example.server.auth.AuthConfig;
import com.example.server.auth.AuthService;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** SSE 即時推送：真實 ServerApp 經 HTTP 驗證驗證、各事件與清理。 */
public class ClientEventSseTest {

    private static final String TOKEN = "punchclock-dev-secret";

    private AdminTestServer server;
    private String base;
    private HttpClient http;

    @Before
    public void setUp() {
        server = AdminTestServer.builder().start();
        base = server.baseUrl();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        server.stop();
    }

    private String eventsUrl(String deviceId) {
        return base + "/api/client/events?deviceId=" + URLEncoder.encode(deviceId, StandardCharsets.UTF_8);
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private void heartbeat(String clientId, String statusText) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("clientId", clientId);
        body.addProperty("status", "ONLINE");
        body.addProperty("statusText", statusText);
        com.google.gson.JsonArray caps = new com.google.gson.JsonArray();
        caps.add(com.example.PeerFileRules.CAPABILITY_RELAY);
        body.add("capabilities", caps);
        assertEquals(200, post("/api/heartbeat", body.toString()).statusCode());
    }

    @Test
    public void rejectsMissingOrWrongTokenAndMissingDeviceId() throws Exception {
        HttpResponse<String> none = http.send(HttpRequest.newBuilder(URI.create(eventsUrl("dev-a")))
                .header("Accept", "text/event-stream").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, none.statusCode());
        HttpResponse<String> wrong = http.send(HttpRequest.newBuilder(URI.create(eventsUrl("dev-a")))
                .header("Accept", "text/event-stream").header("Authorization", "Bearer nope")
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, wrong.statusCode());
        HttpResponse<String> noDevice = http.send(HttpRequest.newBuilder(URI.create(base + "/api/client/events"))
                .header("Accept", "text/event-stream").header("Authorization", "Bearer " + TOKEN)
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, noDevice.statusCode());
    }

    @Test
    public void connectsWithHelloAndStreamHeaders() throws Exception {
        try (SseTestStream stream = SseTestStream.open(http, eventsUrl("dev-a"), TOKEN)) {
            assertEquals(200, stream.status);
            assertTrue(stream.contentType, stream.contentType.startsWith("text/event-stream"));
            SseTestStream.Item hello = stream.await("hello", 5000);
            assertNotNull(hello);
            JsonObject data = JsonParser.parseString(hello.data).getAsJsonObject();
            assertEquals("dev-a", data.get("deviceId").getAsString());
            assertEquals(ClientEventHub.KEEPALIVE_SECONDS, data.get("pingSeconds").getAsInt());
        }
    }

    @Test
    public void pushesPeerMessageToRecipientOnly() throws Exception {
        heartbeat("sender", "");
        try (SseTestStream recipient = SseTestStream.open(http, eventsUrl("receiver"), TOKEN);
             SseTestStream bystander = SseTestStream.open(http, eventsUrl("bystander"), TOKEN)) {
            assertNotNull(recipient.await("hello", 5000));
            assertNotNull(bystander.await("hello", 5000));
            JsonObject msg = new JsonObject();
            msg.addProperty("toClientId", "receiver");
            msg.addProperty("fromClientId", "sender");
            msg.addProperty("text", "你好");
            assertEquals(200, post("/api/peer/message", msg.toString()).statusCode());

            SseTestStream.Item item = recipient.await("peer-message", 5000);
            assertNotNull("recipient should receive peer-message", item);
            assertEquals("sender", JsonParser.parseString(item.data).getAsJsonObject().get("from").getAsString());
            assertFalse("hint must not leak message text", item.data.contains("你好"));
            assertNull(bystander.await("peer-message", 500));

            // 心跳仍會取走訊息（SSE 只是提示）
            JsonObject hb = new JsonObject();
            hb.addProperty("clientId", "receiver");
            HttpResponse<String> response = post("/api/heartbeat", hb.toString());
            assertTrue(response.body().contains("MSG|sender|"));
        }
    }

    @Test
    public void pushesPeerFileForRelayOffer() throws Exception {
        heartbeat("file-from", "");
        heartbeat("file-to", "");
        try (SseTestStream recipient = SseTestStream.open(http, eventsUrl("file-to"), TOKEN)) {
            assertNotNull(recipient.await("hello", 5000));
            JsonObject begin = new JsonObject();
            begin.addProperty("fromClientId", "file-from");
            begin.addProperty("toClientId", "file-to");
            begin.addProperty("filename", "a.txt");
            begin.addProperty("size", 3);
            HttpResponse<String> response = post("/api/peer/relay", begin.toString());
            assertEquals(response.body(), 200, response.statusCode());
            SseTestStream.Item item = recipient.await("peer-file", 5000);
            assertNotNull(item);
            JsonObject data = JsonParser.parseString(item.data).getAsJsonObject();
            assertEquals("file-from", data.get("from").getAsString());
            assertTrue(data.get("relayId").getAsString().length() > 0);
        }
    }

    @Test
    public void pushesDeviceActionWhenCancelQueued() throws Exception {
        String cookie = server.loginCookie(http);
        String csrf = server.csrfHeaderFromCookie(cookie);
        try (SseTestStream device = SseTestStream.open(http, eventsUrl("worker-x"), TOKEN)) {
            assertNotNull(device.await("hello", 5000));
            HttpResponse<String> cancel = http.send(HttpRequest.newBuilder(
                            URI.create(base + "/api/clients/worker-x/cancel-schedule"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Cookie", cookie)
                    .header(com.example.server.auth.CsrfTokens.HEADER, csrf)
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, cancel.statusCode());
            SseTestStream.Item item = device.await("device-action", 5000);
            assertNotNull(item);
            assertEquals("CANCEL_SCHEDULE",
                    JsonParser.parseString(item.data).getAsJsonObject().get("action").getAsString());

            HttpResponse<String> cancelTask = http.send(HttpRequest.newBuilder(
                            URI.create(base + "/api/clients/worker-x/cancel-task/t1"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Cookie", cookie)
                    .header(com.example.server.auth.CsrfTokens.HEADER, csrf)
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, cancelTask.statusCode());
            SseTestStream.Item second = device.await("device-action", 5000);
            assertNotNull(second);
            assertEquals("CANCEL_TASK",
                    JsonParser.parseString(second.data).getAsJsonObject().get("action").getAsString());
        }
    }

    @Test
    public void pushesFriendPresenceOnlyWhenPresenceChanges() throws Exception {
        heartbeat("watcher", "");
        try (SseTestStream watcher = SseTestStream.open(http, eventsUrl("watcher"), TOKEN)) {
            assertNotNull(watcher.await("hello", 5000));

            heartbeat("newcomer", "");
            SseTestStream.Item online = watcher.await("friend-presence", 5000);
            assertNotNull("new device coming online should notify friends", online);
            assertEquals("newcomer",
                    JsonParser.parseString(online.data).getAsJsonObject().get("clientId").getAsString());

            // 同樣的心跳（只更新 lastSeen）不應再推
            heartbeat("newcomer", "");
            assertNull(watcher.await("friend-presence", 600));

            // 換狀態文字要推
            heartbeat("newcomer", "開會中");
            assertNotNull(watcher.await("friend-presence", 5000));

            // 自己的心跳不會推給自己
            heartbeat("watcher", "午休");
            assertNull(watcher.await("friend-presence", 600));
        }
    }

    @Test
    public void clientDisconnectIsCleanedUp() throws Exception {
        Gson gson = new Gson();
        ClientEventHub hub = new ClientEventHub(gson, 1);
        AuthService auth = new AuthService(AuthConfig.from(Map.of("ADMIN_PASSWORD", "x-test-admin",
                "HEARTBEAT_SECRET", TOKEN)));
        Javalin app = Javalin.create(c -> c.showJavalinBanner = false);
        new ClientEventRoutes(auth, hub).register(app);
        app.start(0);
        try {
            String url = "http://127.0.0.1:" + app.port() + "/api/client/events?deviceId=dev-z";
            SseTestStream stream = SseTestStream.open(http, url, TOKEN);
            assertNotNull(stream.await("hello", 5000));
            assertTrue(hub.isConnected("dev-z"));
            assertEquals(1, hub.connectionCount());

            // keep-alive 以 SSE comment 送出
            assertNotNull("keep-alive comment", stream.await("(comment)", 5000));

            stream.close();
            long deadline = System.currentTimeMillis() + 8000;
            while (hub.connectionCount() > 0 && System.currentTimeMillis() < deadline) {
                // 關閉後下一次 keep-alive／推送寫入失敗時才會被清掉
                hub.publish("dev-z", "peer-update", Map.of());
                Thread.sleep(100);
            }
            assertEquals(0, hub.connectionCount());
            assertFalse(hub.isConnected("dev-z"));
        } finally {
            hub.shutdown();
            app.stop();
        }
    }

    @Test
    public void newerConnectionsBeyondPerDeviceLimitCloseOldest() throws Exception {
        Gson gson = new Gson();
        ClientEventHub hub = new ClientEventHub(gson, 30);
        AuthService auth = new AuthService(AuthConfig.from(Map.of("ADMIN_PASSWORD", "x-test-admin",
                "HEARTBEAT_SECRET", TOKEN)));
        Javalin app = Javalin.create(c -> c.showJavalinBanner = false);
        new ClientEventRoutes(auth, hub).register(app);
        app.start(0);
        try {
            String url = "http://127.0.0.1:" + app.port() + "/api/client/events?deviceId=dev-y";
            SseTestStream[] streams = new SseTestStream[4];
            for (int i = 0; i < streams.length; i++) {
                streams[i] = SseTestStream.open(http, url, TOKEN);
                assertNotNull(streams[i].await("hello", 5000));
            }
            long deadline = System.currentTimeMillis() + 5000;
            while (!streams[0].hasEnded() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }
            assertTrue("oldest connection should have been closed", streams[0].hasEnded());
            assertEquals(3, hub.connectionCount());
            for (SseTestStream s : streams) {
                s.close();
            }
        } finally {
            hub.shutdown();
            app.stop();
        }
    }
}
