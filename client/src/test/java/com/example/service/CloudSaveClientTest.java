package com.example.service;

import com.example.plugin.CloudSaveInfo;
import com.example.plugin.CloudSaves;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1661 核心雲端存檔橋接：帶 Bearer、GET/PUT/DELETE、沒開雲端時靜默不可用。 */
public class CloudSaveClientTest {

    private HttpServer server;
    private String url;
    private final Map<String, byte[]> slots = new ConcurrentHashMap<>();
    private volatile String lastAuth;

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/cloud-saves", ex -> {
            lastAuth = ex.getRequestHeaders().getFirst("Authorization");
            if (!"Bearer s3cret".equals(lastAuth)) {
                reply(ex, 401, "{\"success\":false}");
                return;
            }
            String path = ex.getRequestURI().getPath();
            String slot = path.length() > "/api/cloud-saves/".length() ? path.substring("/api/cloud-saves/".length()) : "";
            switch (ex.getRequestMethod()) {
                case "GET":
                    if (slot.isEmpty()) {
                        StringBuilder sb = new StringBuilder("{\"success\":true,\"slots\":[");
                        boolean first = true;
                        for (Map.Entry<String, byte[]> e : slots.entrySet()) {
                            sb.append(first ? "" : ",").append("{\"slot\":\"").append(e.getKey())
                                    .append("\",\"sizeBytes\":").append(e.getValue().length)
                                    .append(",\"updatedAt\":123,\"sha256\":\"ab\"}");
                            first = false;
                        }
                        reply(ex, 200, sb.append("]}").toString());
                    } else if (slots.containsKey(slot)) {
                        byte[] b = slots.get(slot);
                        ex.sendResponseHeaders(200, b.length);
                        try (OutputStream os = ex.getResponseBody()) {
                            os.write(b);
                        }
                    } else {
                        reply(ex, 404, "{\"success\":false}");
                    }
                    break;
                case "PUT":
                    byte[] body = ex.getRequestBody().readAllBytes();
                    if (body.length > 10) {
                        reply(ex, 413, "{\"success\":false,\"message\":\"存檔超過單一槽位上限 5 MB\"}");
                        return;
                    }
                    slots.put(slot, body);
                    reply(ex, 200, "{\"success\":true,\"slot\":\"" + slot + "\",\"sizeBytes\":" + body.length
                            + ",\"updatedAt\":456,\"sha256\":\"cd\"}");
                    break;
                case "DELETE":
                    reply(ex, slots.remove(slot) != null ? 200 : 404, "{}");
                    break;
                default:
                    reply(ex, 405, "{}");
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private CloudSaveClient client(String serverUrl, String token) {
        HttpClient http = HttpClient.newHttpClient();
        return new CloudSaveClient(() -> serverUrl, () -> token, () -> http);
    }

    @Test
    public void roundTripWithBearerToken() throws Exception {
        CloudSaves c = client(url, "s3cret");
        assertTrue(c.isAvailable());
        assertTrue(c.list().isEmpty());
        assertNull(c.download("doom-freedoom1"));
        CloudSaveInfo info = c.upload("doom-freedoom1", new byte[] {'P', 'K', 3, 4});
        assertEquals("doom-freedoom1", info.slot());
        assertEquals(4, info.sizeBytes());
        assertEquals(456, info.updatedAt());
        assertEquals("Bearer s3cret", lastAuth);
        assertArrayEquals(new byte[] {'P', 'K', 3, 4}, c.download("doom-freedoom1"));
        List<CloudSaveInfo> list = c.list();
        assertEquals(1, list.size());
        assertTrue(c.info("doom-freedoom1").isPresent());
        assertTrue(c.delete("doom-freedoom1"));
        assertFalse(c.delete("doom-freedoom1"));
    }

    @Test
    public void unavailableWhenCloudOffOrNoToken() {
        assertFalse(client(null, "s3cret").isAvailable());
        assertFalse(client("  ", "s3cret").isAvailable());
        assertFalse(client(url, "").isAvailable());
        assertFalse(new CloudSaveClient(() -> url, () -> "s3cret", () -> null).isAvailable());
        assertFalse(new CloudSaveClient(() -> { throw new IllegalStateException("x"); }, () -> "t", HttpClient::newHttpClient)
                .isAvailable());
        try {
            client(null, "s3cret").list();
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("未啟用"));
        }
    }

    @Test
    public void errorsBecomeQuietIOExceptions() throws Exception {
        try {
            client(url, "wrong").list();
            fail();
        } catch (IOException e) {
            assertEquals("雲端密鑰不正確", e.getMessage());
        }
        try {
            client(url, "s3cret").upload("big", new byte[64]);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("5 MB"));
        }
        try {
            client(url, "s3cret").download("../etc");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("槽位"));
        }
        try {
            client("http://127.0.0.1:1", "s3cret").list();
            fail();
        } catch (IOException expected) {
            // 離線：只丟 IOException
        }
    }

    @Test
    public void pluginContextDefaultIsUnavailable() {
        com.example.plugin.PluginContext ctx = new com.example.plugin.PluginContext() {
            @Override
            public java.awt.Window owner() {
                return null;
            }

            @Override
            public void log(String message) {
            }

            @Override
            public void showTab(String tabId) {
            }

            @Override
            public void showCloudSettings() {
            }
        };
        assertFalse(ctx.cloudSaves().isAvailable());
    }
}
