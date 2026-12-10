package com.example.service;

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
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1661 存檔槽：不同槽送不同 X-Cloud-Save-Account、互不影響；同名在兩台電腦得到同一個槽；中文名轉成安全代號。 */
public class CloudSaveProfilesTest {

    private HttpServer server;
    private String url;
    /** 帳號 → 槽位 → 內容（模擬伺服器依帳號分資料夾）。 */
    private final Map<String, Map<String, byte[]>> accounts = new ConcurrentHashMap<>();
    private final List<String> seenAccounts = new CopyOnWriteArrayList<>();

    @Before
    public void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/cloud-saves/", ex -> {
            String account = ex.getRequestHeaders().getFirst(CloudSaveClient.ACCOUNT_HEADER);
            seenAccounts.add(account);
            Map<String, byte[]> slots = accounts.computeIfAbsent(account == null ? "default" : account,
                    k -> new ConcurrentHashMap<>());
            String slot = ex.getRequestURI().getPath().substring("/api/cloud-saves/".length());
            byte[] out;
            int code = 200;
            if ("PUT".equals(ex.getRequestMethod())) {
                byte[] body = ex.getRequestBody().readAllBytes();
                slots.put(slot, body);
                out = ("{\"slot\":\"" + slot + "\",\"sizeBytes\":" + body.length + ",\"updatedAt\":1,\"sha256\":\"x\"}")
                        .getBytes(StandardCharsets.UTF_8);
            } else if (slots.containsKey(slot)) {
                out = slots.get(slot);
            } else {
                code = 404;
                out = "{}".getBytes(StandardCharsets.UTF_8);
            }
            ex.sendResponseHeaders(code, out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private CloudSaves pc() {
        HttpClient http = HttpClient.newHttpClient();
        return new CloudSaveClient(() -> url, () -> "t", () -> http);
    }

    @Test
    public void accountKeyIsDeterministicAndSafe() {
        assertEquals("default", CloudSaves.accountKey(null));
        assertEquals("default", CloudSaves.accountKey("   "));
        assertEquals("ming", CloudSaves.accountKey(" Ming "));
        assertEquals("tina.pal-2", CloudSaves.accountKey("tina.pal-2"));
        String zh = CloudSaves.accountKey("小明");
        assertTrue(zh, zh.matches("u-[0-9a-f]{16}"));
        assertEquals("兩台電腦同名得到同一個槽", zh, CloudSaves.accountKey(" 小明 "));
        assertNotEquals(zh, CloudSaves.accountKey("小華"));
        for (String bad : new String[] {"..", ".", "a/b", "..\\x", "x".repeat(33), "a b"}) {
            String k = CloudSaves.accountKey(bad);
            assertTrue(bad + " → " + k, k.matches("u-[0-9a-f]{16}"));
        }
    }

    @Test
    public void differentSlotsSendDistinctAccountsAndStayIsolated() throws Exception {
        CloudSaves ming = pc().forAccount("小明");
        CloudSaves hua = pc().forAccount("hua");
        ming.upload("dos-pal", new byte[] {1});
        hua.upload("dos-pal", new byte[] {2});
        assertArrayEquals(new byte[] {1}, ming.download("dos-pal"));
        assertArrayEquals(new byte[] {2}, hua.download("dos-pal"));
        assertNull("預設槽看不到別人的進度", pc().download("dos-pal"));
        assertEquals(3, accounts.size());
        assertTrue(seenAccounts.contains(CloudSaves.accountKey("小明")));
        assertTrue(seenAccounts.contains("hua"));
        assertTrue(seenAccounts.contains("default"));

        // 另一台電腦輸入同一個存檔槽 → 接著玩
        assertArrayEquals(new byte[] {1}, pc().forAccount("小明").download("dos-pal"));
    }
}
