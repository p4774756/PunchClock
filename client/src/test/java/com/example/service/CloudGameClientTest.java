package com.example.service;

import com.example.plugin.CloudGameInfo;
import com.example.plugin.CloudGames;
import com.example.plugin.PluginContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1665 核心雲端遊戲庫橋接：Bearer、串流上傳下載與進度、sha256 校驗、平台／代號檢查、沒開雲端時靜默不可用。 */
public class CloudGameClientTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private HttpServer server;
    private String url;
    private final Map<String, byte[]> games = new ConcurrentHashMap<>();
    private final Map<String, String> names = new ConcurrentHashMap<>();
    private volatile String lastContentLength;
    private volatile boolean corrupt;

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/cloud-games", this::handle);
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        if (!"Bearer s3cret".equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            reply(ex, 401, "{\"success\":false}");
            return;
        }
        String[] parts = ex.getRequestURI().getPath().substring("/api/cloud-games/".length()).split("/");
        String platform = parts[0];
        String id = parts.length > 1 ? parts[1] : "";
        String key = platform + "/" + id;
        switch (ex.getRequestMethod()) {
            case "GET":
                if (id.isEmpty()) {
                    StringBuilder sb = new StringBuilder("{\"success\":true,\"games\":[");
                    boolean first = true;
                    for (Map.Entry<String, byte[]> e : games.entrySet()) {
                        if (!e.getKey().startsWith(platform + "/")) {
                            continue;
                        }
                        String gid = e.getKey().substring(platform.length() + 1);
                        sb.append(first ? "" : ",").append("{\"id\":\"").append(gid)
                                .append("\",\"name\":\"").append(names.getOrDefault(e.getKey(), gid))
                                .append("\",\"ext\":\"zip\",\"sizeBytes\":").append(e.getValue().length)
                                .append(",\"sha256\":\"").append(sha(e.getValue())).append("\",\"updatedAt\":7}");
                        first = false;
                    }
                    reply(ex, 200, sb.append("],\"usedBytes\":0}").toString());
                } else if (games.containsKey(key)) {
                    byte[] b = games.get(key);
                    ex.getResponseHeaders().add("X-Game-Sha256", corrupt ? "00" : sha(b));
                    ex.getResponseHeaders().add("X-Game-Name", "%E9%87%91%E5%BA%B8");
                    ex.getResponseHeaders().add("X-Game-Ext", "zip");
                    ex.sendResponseHeaders(200, b.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(b);
                    }
                } else {
                    reply(ex, 404, "{\"success\":false}");
                }
                break;
            case "PUT":
                lastContentLength = ex.getRequestHeaders().getFirst("Content-Length");
                byte[] body = ex.getRequestBody().readAllBytes();
                if (body.length > 400_000) {
                    reply(ex, 413, "{\"success\":false,\"message\":\"雲端遊戲庫總容量超過上限 500 MB\"}");
                    return;
                }
                games.put(key, body);
                String n = ex.getRequestHeaders().getFirst("X-Game-Name");
                String name = n == null ? id : URLDecoder.decode(n, StandardCharsets.UTF_8);
                names.put(key, name);
                reply(ex, 200, "{\"success\":true,\"id\":\"" + id + "\",\"name\":\"" + name
                        + "\",\"ext\":\"zip\",\"sizeBytes\":" + body.length + ",\"sha256\":\"" + sha(body)
                        + "\",\"updatedAt\":9}");
                break;
            case "DELETE":
                reply(ex, games.remove(key) != null ? 200 : 404, "{}");
                break;
            default:
                reply(ex, 405, "{}");
        }
    }

    private static void reply(HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    static String sha(byte[] b) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : h) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private CloudGameClient client(String token) {
        HttpClient http = HttpClient.newHttpClient();
        return new CloudGameClient(() -> url, () -> token, () -> http);
    }

    @Test
    public void streamingRoundTripWithProgress() throws Exception {
        CloudGameClient c = client("s3cret");
        assertTrue(c.isAvailable());
        byte[] data = new byte[300_000];
        new Random(1).nextBytes(data);
        Path src = folder.newFile("pal.zip").toPath();
        Files.write(src, data);
        AtomicLong lastUp = new AtomicLong(-1);
        CloudGameInfo up = c.upload(CloudGames.PLATFORM_DOS, "pal", "仙劍", src, (d, t) -> {
            assertEquals(Long.valueOf(data.length), t);
            lastUp.set(d);
        });
        assertEquals("pal", up.id());
        assertEquals("仙劍", up.name());
        assertEquals(sha(data), up.sha256());
        assertEquals(data.length, lastUp.get());
        assertEquals(Integer.toString(data.length), lastContentLength);

        List<CloudGameInfo> list = c.list(CloudGames.PLATFORM_DOS);
        assertEquals(1, list.size());
        assertEquals(sha(data), list.get(0).sha256());
        assertTrue(c.list(CloudGames.PLATFORM_GB).isEmpty());

        Path target = folder.getRoot().toPath().resolve("cache/pal.zip");
        AtomicLong lastDown = new AtomicLong(-1);
        CloudGameInfo got = c.download(CloudGames.PLATFORM_DOS, "pal", target, (d, t) -> lastDown.set(d));
        assertArrayEquals(data, Files.readAllBytes(target));
        assertEquals(sha(data), got.sha256());
        assertEquals("金庸", got.name());
        assertEquals(data.length, lastDown.get());

        assertNull(c.download(CloudGames.PLATFORM_DOS, "missing", folder.getRoot().toPath().resolve("x.zip"), null));
        assertTrue(c.delete(CloudGames.PLATFORM_DOS, "pal"));
        assertFalse(c.delete(CloudGames.PLATFORM_DOS, "pal"));
    }

    @Test
    public void corruptDownloadLeavesNoFile() throws Exception {
        CloudGameClient c = client("s3cret");
        games.put("gb/link", new byte[] {1, 2, 3});
        corrupt = true;
        Path target = folder.getRoot().toPath().resolve("cache/link.gb");
        try {
            c.download(CloudGames.PLATFORM_GB, "link", target, null);
            fail("應該校驗失敗");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("校驗"));
        }
        assertFalse(Files.exists(target));
        try (Stream<Path> s = Files.list(target.getParent())) {
            assertEquals(0, s.count()); // 沒有殘留暫存檔
        }
    }

    @Test
    public void serverErrorsBecomeQuietIOExceptions() throws Exception {
        Path big = folder.newFile("big.zip").toPath();
        Files.write(big, new byte[500_000]);
        try {
            client("s3cret").upload("dos", "big", null, big, null);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("總容量"));
        }
        try {
            client("wrong").list("dos");
            fail();
        } catch (IOException e) {
            assertEquals("雲端密鑰不正確", e.getMessage());
        }
    }

    @Test
    public void rejectsBadPlatformAndIdBeforeNetwork() throws Exception {
        CloudGameClient c = client("s3cret");
        for (String[] bad : new String[][] {{"nes", "a"}, {"dos", ".."}, {"dos", "a/b"}, {"gb", "中文"}}) {
            try {
                c.delete(bad[0], bad[1]);
                fail(bad[0] + "/" + bad[1]);
            } catch (IOException expected) {
                // ok
            }
        }
    }

    @Test
    public void unavailableWithoutServerOrToken() {
        HttpClient http = HttpClient.newHttpClient();
        assertFalse(new CloudGameClient(() -> null, () -> "s3cret", () -> http).isAvailable());
        assertFalse(new CloudGameClient(() -> url, () -> " ", () -> http).isAvailable());
        assertFalse(new CloudGameClient(() -> url, () -> "s3cret", () -> null).isAvailable());
        try {
            new CloudGameClient(() -> null, () -> "s3cret", () -> http).list("dos");
            fail();
        } catch (IOException e) {
            assertEquals("未啟用雲端連線", e.getMessage());
        }
    }

    @Test
    public void defaultContextIsUnavailable() throws Exception {
        PluginContext ctx = new PluginContext() {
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
        assertFalse(ctx.cloudGames().isAvailable());
        try {
            ctx.cloudGames().list("dos");
            fail();
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void suggestIdIsDeterministicAndSafe() {
        assertEquals("pal", CloudGames.suggestId("PAL.zip"));
        assertEquals("pokemon_crystal", CloudGames.suggestId("C:\\roms\\Pokemon Crystal.gbc"));
        String zh = CloudGames.suggestId("仙劍奇俠傳.zip");
        assertTrue(zh, zh.startsWith("g-"));
        assertEquals(zh, CloudGames.suggestId("仙劍奇俠傳.zip"));
        assertTrue(CloudGames.isValidId(zh));
        assertTrue(CloudGames.isValidId(CloudGames.suggestId("..zip")));
        assertTrue(CloudGames.suggestId("x".repeat(200) + ".zip").length() <= 64);
    }
}
