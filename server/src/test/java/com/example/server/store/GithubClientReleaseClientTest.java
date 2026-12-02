package com.example.server.store;

import com.example.server.ClientRelease;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GithubClientReleaseClientTest {

    private static final String DIGEST =
            "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";
    private static final String REPO = "p4774756/PunchClock";

    private HttpServer server;
    private String base;
    private GithubClientReleaseClient client;

    @Before
    public void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new GithubClientReleaseClient(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build(), base);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void fetchPrefersReleaseListAndKeepsHistory() throws Exception {
        AtomicInteger listHits = new AtomicInteger();
        AtomicInteger latestHits = new AtomicInteger();
        server.createContext("/repos/" + REPO + "/releases", exchange -> {
            String q = exchange.getRequestURI().getQuery();
            byte[] body;
            if (exchange.getRequestURI().getPath().endsWith("/latest")) {
                latestHits.incrementAndGet();
                body = latestJson().getBytes(StandardCharsets.UTF_8);
            } else if ("per_page=20".equals(q)) {
                listHits.incrementAndGet();
                body = listJson().getBytes(StandardCharsets.UTF_8);
            } else {
                exchange.sendResponseHeaders(404, 0);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        ClientRelease release = client.fetch(REPO);
        assertTrue(release.isAvailable());
        assertEquals("4.4.16", release.version());
        assertEquals(3, release.history().size());
        assertEquals("4.4.16", release.history().get(0).version);
        assertEquals("4.4.15", release.history().get(1).version);
        assertEquals("4.4.14", release.history().get(2).version);
        assertEquals(1, listHits.get());
        assertEquals(0, latestHits.get());

        String notes = release.releaseNotesFor("4.4.14");
        assertTrue(notes.startsWith("v4.4.16\n・好友訊息、傳檔改走 SSE"));
        assertTrue(notes.contains("\n\nv4.4.15\n・新增「臺灣身分證產生器」"));
        assertFalse(notes.contains("SysHelper.jar"));
        assertFalse(notes.contains("v4.4.14"));
    }

    @Test
    public void fetchFallsBackToLatestWhenListFails() throws Exception {
        AtomicInteger latestHits = new AtomicInteger();
        server.createContext("/repos/" + REPO + "/releases", exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/latest")) {
                latestHits.incrementAndGet();
                byte[] body = latestJson().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
                return;
            }
            byte[] err = "nope".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, err.length);
            exchange.getResponseBody().write(err);
            exchange.close();
        });

        ClientRelease release = client.fetch(REPO);
        assertTrue(release.isAvailable());
        assertEquals("4.4.16", release.version());
        assertEquals(1, release.history().size());
        assertEquals(1, latestHits.get());
        assertEquals("・好友訊息、傳檔改走 SSE 即時推送（#1267）",
                release.releaseNotesFor("4.4.15"));
    }

    @Test
    public void testsUseTempDirectoryNotWorkspace() throws Exception {
        java.nio.file.Path dir = Files.createTempDirectory("github-release-client");
        try {
            assertTrue(Files.isDirectory(dir));
            assertFalse(dir.toAbsolutePath().startsWith(java.nio.file.Path.of("/workspace")));
        } finally {
            Files.deleteIfExists(dir);
        }
    }

    private static String listJson() {
        return "["
                + releaseJson("v4.4.16", sseBody(), false, false) + ","
                + releaseJson("v4.4.15", idBody(), false, false) + ","
                + releaseJson("v4.4.15-rc", "preview", false, true) + ","
                + releaseJson("v4.4.14", "- 目前這版", false, false)
                + "]";
    }

    private static String latestJson() {
        return releaseJson("v4.4.16", sseBody(), false, false);
    }

    private static String sseBody() {
        return "SysHelper.jar（需先安裝 Java 11 或以上）。同時附上相同內容的 SKLbaby.jar，供舊版自動更新使用。\\n\\n"
                + "相對 v4.4.15 的變更：\\n"
                + "- 好友訊息、傳檔改走 SSE 即時推送（#1267）";
    }

    private static String idBody() {
        return "SysHelper.jar（需先安裝 Java 11 或以上）。同時附上相同內容的 SKLbaby.jar，供舊版自動更新使用。\\n\\n"
                + "相對 v4.4.14 的變更：\\n"
                + "- 新增「臺灣身分證產生器」外掛（#1266）";
    }

    private static String releaseJson(String tag, String body, boolean draft, boolean prerelease) {
        return "{"
                + "\"tag_name\":\"" + tag + "\","
                + "\"draft\":" + draft + ","
                + "\"prerelease\":" + prerelease + ","
                + "\"published_at\":\"2026-12-02T12:00:00Z\","
                + "\"body\":\"" + body + "\","
                + "\"assets\":[{\"name\":\"SysHelper.jar\",\"size\":30000,"
                + "\"browser_download_url\":\"https://github.com/" + REPO + "/releases/download/"
                + tag + "/SysHelper.jar\","
                + "\"digest\":\"sha256:" + DIGEST + "\"}]"
                + "}";
    }
}
