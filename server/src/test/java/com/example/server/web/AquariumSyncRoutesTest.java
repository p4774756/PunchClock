package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1234：SSE 串流與事件 POST 的整合測試（匿名可用，跑完整 ServerApp 才能驗證沒被 auth 擋）。 */
public class AquariumSyncRoutesTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";

    private Javalin app;
    private HttpClient http;
    private String base;
    private final List<SseReader> readers = new ArrayList<>();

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
        for (SseReader r : readers) {
            r.close();
        }
        if (app != null) {
            app.stop();
        }
    }

    /** 背景執行緒逐行讀 SSE，丟進 queue。 */
    private final class SseReader {
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        final HttpResponse<InputStream> response;
        private final Thread thread;

        SseReader(String path) throws Exception {
            response = http.send(HttpRequest.newBuilder(URI.create(base + path)).GET()
                    .header("Accept", "text/event-stream").build(), HttpResponse.BodyHandlers.ofInputStream());
            thread = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        lines.add(line);
                    }
                } catch (IOException ignored) {
                    // closed
                }
            }, "sse-test-reader");
            thread.setDaemon(true);
            thread.start();
            readers.add(this);
        }

        /** 等到出現含 needle 的行，回傳該行；逾時回 null。 */
        String await(String needle, long ms) throws InterruptedException {
            long end = System.currentTimeMillis() + ms;
            while (System.currentTimeMillis() < end) {
                String line = lines.poll(100, TimeUnit.MILLISECONDS);
                if (line != null && line.contains(needle)) {
                    return line;
                }
            }
            return null;
        }

        void close() {
            try {
                response.body().close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private HttpResponse<String> post(String json) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/events"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String ev(String clientId, String type, String x, String y) {
        return "{\"clientId\":\"" + clientId + "\",\"type\":\"" + type + "\",\"x\":" + x + ",\"y\":" + y + "}";
    }

    @Test
    public void streamIsAnonymousEventStreamWithInitialViewers() throws Exception {
        SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
        assertEquals(200, a.response.statusCode());
        assertTrue(a.response.headers().firstValue("content-type").orElse("").startsWith("text/event-stream"));
        assertNotNull(a.await("event: viewers", 3000));
        assertNotNull(a.await("\"count\":1", 3000));
    }

    @Test
    public void viewerCountUpdatesWhenSecondTabJoinsAndLeaves() throws Exception {
        // 另開一台心跳很快的 hub：伺服器只有寫入失敗才知道對方離開，心跳就是偵測手段
        AquariumSyncHub fastHub = new AquariumSyncHub();
        fastHub.startHeartbeat(150);
        Javalin mini = Javalin.create(c -> c.showJavalinBanner = false).start(0);
        new AquariumSyncRoutes(fastHub).register(mini);
        String saved = base;
        base = "http://127.0.0.1:" + mini.port();
        try {
            SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
            assertNotNull(a.await("\"count\":1", 3000));
            SseReader b = new SseReader("/api/aquarium/stream?clientId=" + BOB);
            assertNotNull(a.await("\"count\":2", 3000));
            assertNotNull(b.await("\"count\":2", 3000));
            assertNotNull("心跳 comment 應持續送出", a.await(": keepalive", 3000));
            b.close();
            assertNotNull("斷線後人數應回到 1", a.await("\"count\":1", 8000));
            assertEquals(1, fastHub.viewerCount());
        } finally {
            base = saved;
            for (SseReader r : readers) {
                r.close();
            }
            mini.stop();
        }
    }

    @Test
    public void streamRejectsWith503WhenFull() throws Exception {
        AquariumSyncHub tiny = new AquariumSyncHub(1, 8, 40, System::nanoTime);
        Javalin mini = Javalin.create(c -> c.showJavalinBanner = false).start(0);
        new AquariumSyncRoutes(tiny).register(mini);
        String saved = base;
        base = "http://127.0.0.1:" + mini.port();
        try {
            SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
            assertNotNull(a.await("\"count\":1", 3000));
            HttpResponse<String> full = http.send(HttpRequest.newBuilder(URI.create(base + "/api/aquarium/stream"))
                    .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(503, full.statusCode());
            assertEquals(1, tiny.viewerCount());
        } finally {
            base = saved;
            for (SseReader r : readers) {
                r.close();
            }
            mini.stop();
            tiny.shutdown();
        }
    }

    @Test
    public void postedEventIsBroadcastToOtherTabButNotBackToSender() throws Exception {
        SseReader a = new SseReader("/api/aquarium/stream?clientId=" + ALICE);
        SseReader b = new SseReader("/api/aquarium/stream?clientId=" + BOB);
        assertNotNull(b.await("\"count\":2", 3000));
        assertNotNull(a.await("\"count\":2", 3000));

        HttpResponse<String> r = post(ev(ALICE, "feed", "0.25", "0.5"));
        assertEquals(204, r.statusCode());

        String line = b.await("\"type\":\"feed\"", 3000);
        assertNotNull("另一分頁應收到 feed", line);
        assertTrue(line, line.contains("\"x\":0.25") && line.contains("\"y\":0.5"));
        assertTrue(line, line.contains("\"clientId\":\"" + ALICE + "\""));
        assertNull("不回送給發送者", a.await("\"type\":\"feed\"", 600));
    }

    @Test
    public void postValidationReturns400AndClampsOutOfRange() throws Exception {
        SseReader b = new SseReader("/api/aquarium/stream?clientId=" + BOB);
        assertNotNull(b.await("\"count\":1", 3000));
        assertEquals(400, post(ev(ALICE, "explode", "0.5", "0.5")).statusCode());
        assertEquals(400, post(ev("bad id", "feed", "0.5", "0.5")).statusCode());
        assertEquals(400, post("{\"clientId\":\"" + ALICE + "\",\"type\":\"feed\",\"x\":\"abc\",\"y\":0.5}").statusCode());
        assertEquals(400, post("{\"clientId\":\"" + ALICE + "\",\"type\":\"feed\"}").statusCode());
        assertEquals(400, post("not json").statusCode());
        assertEquals(400, post("[1,2]").statusCode());
        assertEquals(413, post("{\"clientId\":\"" + ALICE + "\",\"pad\":\"" + "x".repeat(2000) + "\"}").statusCode());
        assertEquals(204, post(ev(ALICE, "poke", "-2", "9")).statusCode());
        String line = b.await("\"type\":\"poke\"", 3000);
        assertNotNull(line);
        assertTrue(line, line.contains("\"x\":0.0") && line.contains("\"y\":1.0"));
    }

    @Test
    public void postOverRateLimitReturns429() throws Exception {
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 12; i++) {
            int code = post(ev(ALICE, "bubble", "0.5", "0.5")).statusCode();
            if (code == 204) {
                ok++;
            } else if (code == 429) {
                limited++;
            }
        }
        assertTrue("ok=" + ok, ok >= 1 && ok <= AquariumSyncHub.EVENTS_PER_SECOND + 1);
        assertTrue("limited=" + limited, limited >= 12 - AquariumSyncHub.EVENTS_PER_SECOND - 1);
    }

    @Test
    public void otherRoutesStillBehaveAndStreamDoesNotNeedLogin() throws Exception {
        HttpResponse<String> status = http.send(HttpRequest.newBuilder(URI.create(base + "/api/status")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue("/api/status 仍須登入，code=" + status.statusCode(), status.statusCode() == 401 || status.statusCode() == 403);
        HttpResponse<String> ping = http.send(HttpRequest.newBuilder(URI.create(base + "/ping")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, ping.statusCode());
    }
}
