package com.example.service;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.After;
import org.junit.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LanHubServiceTest {

    private static final String TOKEN = "lan-hub-test-token";
    private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
    private final LanHubService hub = new LanHubService(now::get);
    private final HttpClient http = HttpClient.newHttpClient();
    private final Gson gson = new Gson();
    private final List<String> logs = new ArrayList<>();

    @After
    public void tearDown() {
        hub.stop();
    }

    private String base() {
        return "http://127.0.0.1:" + hub.getPort();
    }

    private HttpResponse<String> post(String path, Object body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, Object> beat(String id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clientId", id);
        m.put("status", "IDLE");
        m.put("appVersion", "4.4.16");
        m.put("statusText", "開會中");
        return m;
    }

    private void startLoopback() {
        assertTrue(hub.start("127.0.0.1", 0, TOKEN, logs::add, true));
    }

    @Test
    public void refusesEmptyOrShortToken() {
        assertFalse(hub.start("127.0.0.1", 0, "", logs::add, true));
        assertFalse(hub.start("127.0.0.1", 0, "short", logs::add, true));
        assertFalse(hub.start("127.0.0.1", 0, null, logs::add, true));
        assertFalse(hub.isRunning());
        assertTrue(logs.get(0).contains("Token"));
    }

    @Test
    public void refusesNonLanAddresses() throws Exception {
        // 正式啟動路徑不接受 loopback、0.0.0.0 或公網位址
        assertFalse(hub.start("127.0.0.1", 0, TOKEN, logs::add, false));
        assertFalse(hub.start("0.0.0.0", 0, TOKEN, logs::add, false));
        assertFalse(hub.start("8.8.8.8", 0, TOKEN, logs::add, false));
        assertFalse(hub.isRunning());
        assertTrue(LanHubService.isLanAddress(InetAddress.getByName("192.168.1.5")));
        assertTrue(LanHubService.isLanAddress(InetAddress.getByName("10.0.0.8")));
        assertTrue(LanHubService.isLanAddress(InetAddress.getByName("172.20.3.4")));
        assertFalse(LanHubService.isLanAddress(InetAddress.getByName("172.32.0.1")));
        assertFalse(LanHubService.isLanAddress(InetAddress.getByName("127.0.0.1")));
    }

    @Test
    public void rejectsWrongToken() throws Exception {
        startLoopback();
        assertEquals(401, post("/api/heartbeat", beat("小明"), null).statusCode());
        assertEquals(401, post("/api/heartbeat", beat("小明"), "wrong-token-123").statusCode());
        assertEquals(200, post("/api/heartbeat", beat("小明"), TOKEN).statusCode());
    }

    @Test
    public void heartbeatListsPeersWithoutSelf() throws Exception {
        startLoopback();
        post("/api/heartbeat", beat("小明"), TOKEN);
        HttpResponse<String> r = post("/api/heartbeat", beat("小華"), TOKEN);
        JsonObject json = JsonParser.parseString(r.body()).getAsJsonObject();
        assertTrue(json.get("success").getAsBoolean());
        JsonArray peers = json.getAsJsonArray("peers");
        assertEquals(1, peers.size());
        JsonObject p = peers.get(0).getAsJsonObject();
        assertEquals("小明", p.get("clientId").getAsString());
        assertEquals("IDLE", p.get("status").getAsString());
        assertEquals("開會中", p.get("statusText").getAsString());
        assertEquals(2, hub.onlineCount());
    }

    @Test
    public void relaysTextAndImageMessagesThroughNextHeartbeat() throws Exception {
        startLoopback();
        post("/api/heartbeat", beat("小明"), TOKEN);
        post("/api/heartbeat", beat("小華"), TOKEN);
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("fromClientId", "小明");
        msg.put("toClientId", "小華");
        msg.put("text", "午餐吃什麼 | 拉麵？");
        assertEquals(200, post("/api/peer/message", msg, TOKEN).statusCode());
        msg.put("text", "");
        msg.put("image", "data:image/png;base64,iVBORw0KGgo=");
        assertEquals(200, post("/api/peer/message", msg, TOKEN).statusCode());

        JsonObject json = JsonParser.parseString(post("/api/heartbeat", beat("小華"), TOKEN).body()).getAsJsonObject();
        JsonArray actions = json.getAsJsonArray("actions");
        assertEquals(2, actions.size());
        String first = actions.get(0).getAsString();
        assertTrue(first.startsWith("MSG|小明|"));
        String payload = first.split("\\|")[2];
        assertEquals("午餐吃什麼 | 拉麵？", new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8));
        assertTrue(actions.get(1).getAsString().startsWith("MSGI|小明|"));
        assertTrue(actions.get(1).getAsString().endsWith("|data:image/png;base64,iVBORw0KGgo="));
        // 取走就清空
        JsonObject again = JsonParser.parseString(post("/api/heartbeat", beat("小華"), TOKEN).body()).getAsJsonObject();
        assertEquals(0, again.getAsJsonArray("actions").size());
    }

    @Test
    public void messageToUnknownPeerIs404AndBadInputIs400() throws Exception {
        startLoopback();
        post("/api/heartbeat", beat("小明"), TOKEN);
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("fromClientId", "小明");
        msg.put("toClientId", "不存在");
        msg.put("text", "hi");
        assertEquals(404, post("/api/peer/message", msg, TOKEN).statusCode());
        msg.put("toClientId", "小明");
        msg.put("text", "");
        assertEquals(400, post("/api/peer/message", msg, TOKEN).statusCode());
        msg.put("fromClientId", "a|b");
        msg.put("text", "x");
        assertEquals(400, post("/api/peer/message", msg, TOKEN).statusCode());
    }

    @Test
    public void unsupportedFeaturesReturn404SoClientFallsBack() throws Exception {
        startLoopback();
        HttpRequest req = HttpRequest.newBuilder(URI.create(base() + "/api/client/events"))
                .header("Authorization", "Bearer " + TOKEN).GET().build();
        assertEquals(404, http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, post("/api/nope", new LinkedHashMap<>(), TOKEN).statusCode());
    }

    @Test
    public void pendingQueueIsCappedAndIdleClientsExpire() throws Exception {
        startLoopback();
        hub.heartbeat(JsonParser.parseString(gson.toJson(beat("小明"))).getAsJsonObject());
        hub.heartbeat(JsonParser.parseString(gson.toJson(beat("小華"))).getAsJsonObject());
        JsonObject msg = new JsonObject();
        msg.addProperty("fromClientId", "小明");
        msg.addProperty("toClientId", "小華");
        msg.addProperty("text", "嗨");
        for (int i = 0; i < LanHubService.MAX_PENDING_PER_CLIENT + 20; i++) {
            assertEquals(200, hub.message(msg));
        }
        assertEquals(LanHubService.MAX_PENDING_PER_CLIENT, hub.pendingCount("小華"));
        now.addAndGet(LanHubService.OFFLINE_AFTER_MS + 1);
        assertEquals(0, hub.onlineCount());
        now.addAndGet(LanHubService.CLIENT_EXPIRE_MS);
        hub.expireClients();
        assertEquals(0, hub.clientCount());
    }

    private Map<String, Object> beatWithRelay(String id) {
        Map<String, Object> m = beat(id);
        m.put("capabilities", java.util.Collections.singletonList("relay"));
        return m;
    }

    private HttpResponse<byte[]> raw(String method, String path, byte[] body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base() + path))
                .header("Authorization", "Bearer " + TOKEN)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    public void relaysFileInMemoryFromSenderToRecipient() throws Exception {
        startLoopback();
        post("/api/heartbeat", beatWithRelay("小明"), TOKEN);
        post("/api/heartbeat", beatWithRelay("小華"), TOKEN);
        Map<String, Object> begin = new LinkedHashMap<>();
        begin.put("fromClientId", "小明");
        begin.put("toClientId", "小華");
        begin.put("filename", "notes.txt");
        begin.put("kind", "file");
        begin.put("size", 10);
        HttpResponse<String> started = post("/api/peer/relay", begin, TOKEN);
        assertEquals(started.body(), 200, started.statusCode());
        String id = JsonParser.parseString(started.body()).getAsJsonObject().get("relayId").getAsString();

        // 收件人下一次心跳會拿到 RELAY 指令
        JsonObject hb = JsonParser.parseString(post("/api/heartbeat", beatWithRelay("小華"), TOKEN).body()).getAsJsonObject();
        String action = hb.getAsJsonArray("actions").get(0).getAsString();
        assertTrue(action, action.startsWith("RELAY|"));
        assertTrue(action.contains("|" + id + "|"));

        String who = "?clientId=" + java.net.URLEncoder.encode("小華", "UTF-8");
        String sender = "?clientId=" + java.net.URLEncoder.encode("小明", "UTF-8");
        assertEquals(200, raw("POST", "/api/peer/relay/" + id + "/accept" + who, null).statusCode());
        assertEquals(200, raw("PUT", "/api/peer/relay/" + id + "/chunk" + sender + "&offset=0",
                "0123456789".getBytes(StandardCharsets.UTF_8)).statusCode());
        HttpResponse<byte[]> chunk = raw("GET", "/api/peer/relay/" + id + "/chunk" + who + "&offset=0", null);
        assertEquals(200, chunk.statusCode());
        assertEquals("0123456789", new String(chunk.body(), StandardCharsets.UTF_8));
        assertEquals("0", chunk.headers().firstValue("X-Relay-Offset").orElse(""));
        assertEquals(200, raw("POST", "/api/peer/relay/" + id + "/complete" + who, null).statusCode());
        // 不是參與者不能碰
        HttpResponse<byte[]> stranger = raw("GET", "/api/peer/relay/" + id + "?clientId=" + java.net.URLEncoder.encode("路人", "UTF-8"), null);
        assertTrue(stranger.statusCode() == 403 || stranger.statusCode() == 404);
    }

    @Test
    public void relayRefusesOfflineOrUnsupportedRecipient() throws Exception {
        startLoopback();
        post("/api/heartbeat", beatWithRelay("小明"), TOKEN);
        post("/api/heartbeat", beat("舊版"), TOKEN);
        Map<String, Object> begin = new LinkedHashMap<>();
        begin.put("fromClientId", "小明");
        begin.put("toClientId", "舊版");
        begin.put("filename", "a.txt");
        begin.put("size", 1);
        HttpResponse<String> old = post("/api/peer/relay", begin, TOKEN);
        assertEquals(409, old.statusCode());
        assertTrue(old.body().contains("RECIPIENT_UNSUPPORTED"));
        begin.put("toClientId", "不存在");
        HttpResponse<String> gone = post("/api/peer/relay", begin, TOKEN);
        assertEquals(409, gone.statusCode());
        assertTrue(gone.body().contains("RECIPIENT_OFFLINE"));
        assertEquals(401, post("/api/peer/relay", begin, "wrong-token-123").statusCode());
    }

    @Test
    public void stopDropsBufferedRelayData() throws Exception {
        startLoopback();
        post("/api/heartbeat", beatWithRelay("小明"), TOKEN);
        post("/api/heartbeat", beatWithRelay("小華"), TOKEN);
        Map<String, Object> begin = new LinkedHashMap<>();
        begin.put("fromClientId", "小明");
        begin.put("toClientId", "小華");
        begin.put("filename", "a.bin");
        begin.put("size", 4);
        String id = JsonParser.parseString(post("/api/peer/relay", begin, TOKEN).body()).getAsJsonObject().get("relayId").getAsString();
        String who = "?clientId=" + java.net.URLEncoder.encode("小華", "UTF-8");
        String sender = "?clientId=" + java.net.URLEncoder.encode("小明", "UTF-8");
        raw("POST", "/api/peer/relay/" + id + "/accept" + who, null);
        raw("PUT", "/api/peer/relay/" + id + "/chunk" + sender + "&offset=0", new byte[]{1, 2, 3, 4});
        assertEquals(4L, hub.relayBufferedBytes());
        hub.stop();
        assertEquals(0L, hub.relayBufferedBytes());
    }

    @Test
    public void stopReleasesPortAndClearsMemory() throws Exception {
        startLoopback();
        post("/api/heartbeat", beat("小明"), TOKEN);
        int port = hub.getPort();
        hub.stop();
        assertFalse(hub.isRunning());
        assertEquals(0, hub.clientCount());
        // 埠已釋放：同一個埠可以馬上再開
        assertTrue(hub.start("127.0.0.1", port, TOKEN, logs::add, true) || port == 0);
    }

    @Test
    public void generatedTokensAreValid() {
        String t = LanHubService.generateToken();
        assertTrue(LanHubService.isValidToken(t));
        assertFalse(t.equals(LanHubService.generateToken()));
        assertEquals(LanHubService.DEFAULT_PORT, LanHubService.clampPort(80));
    }
}
