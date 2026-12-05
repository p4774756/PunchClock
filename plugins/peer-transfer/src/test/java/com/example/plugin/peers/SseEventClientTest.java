package com.example.plugin.peers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.http.HttpClient;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SseEventClientTest {

    private FakeSseServer server;
    private HttpClient http;
    private SseEventClient client;
    private final BlockingQueue<List<SseEventClient.Event>> batches = new LinkedBlockingQueue<>();
    private final List<SseEventClient.State> states = new CopyOnWriteArrayList<>();

    @Before
    public void setUp() throws Exception {
        server = new FakeSseServer();
        http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    }

    @After
    public void tearDown() {
        if (client != null) {
            client.stop();
        }
        server.close();
    }

    private HeartbeatEndpoint endpoint(String deviceId) {
        return new HeartbeatEndpoint() {
            @Override
            public HttpClient client() {
                return http;
            }

            @Override
            public String url() {
                return server.url();
            }

            @Override
            public String workerId() {
                return deviceId;
            }

            @Override
            public String token() {
                return "secret-token";
            }

            @Override
            public boolean active() {
                return true;
            }

            @Override
            public String avatar() {
                return "";
            }

            @Override
            public void log(java.util.function.Consumer<String> logger, String message) {
            }
        };
    }

    private SseEventClient.Timing fastTiming() {
        SseEventClient.Timing t = new SseEventClient.Timing();
        t.backoffUnitMs = 20;
        t.debounceMs = 50;
        t.helloTimeoutMs = 400;
        t.idleTimeoutMs = 600;
        t.watchdogPeriodMs = 50;
        t.unsupportedRetryMs = 60_000;
        t.blockedRetryMs = 60_000;
        return t;
    }

    private SseEventClient newClient(SseEventClient.Timing timing) {
        client = new SseEventClient(endpoint("工作機 A"), new SseEventClient.Listener() {
            @Override
            public void onEvents(List<SseEventClient.Event> events) {
                batches.add(events);
            }

            @Override
            public void onStateChanged(SseEventClient.State state, String detail) {
                states.add(state);
            }
        }, timing);
        return client;
    }

    private static boolean waitFor(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(20);
        }
        return condition.getAsBoolean();
    }

    @Test
    public void parsesEventsCommentsMultilineDataAndCrlf() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            java.io.OutputStream os = ex.getResponseBody();
            FakeSseServer.write(os, ": hi\r\n\r\n");
            FakeSseServer.write(os, "event: hello\r\ndata: {\"a\":1}\r\n\r\n");
            FakeSseServer.write(os, ": ping\n\n");
            FakeSseServer.write(os, "event: peer-message\ndata: line1\ndata: line2\nid: 7\nretry: 5\n\n");
            Thread.sleep(60_000);
        };
        newClient(fastTiming()).start();
        List<SseEventClient.Event> batch = batches.poll(5, TimeUnit.SECONDS);
        assertNotNull(batch);
        assertEquals(1, batch.size());
        assertEquals("peer-message", batch.get(0).name);
        assertEquals("line1\nline2", batch.get(0).data);
        assertTrue(client.isHealthy());
    }

    @Test
    public void sendsBearerTokenAndEncodedDeviceId() throws Exception {
        newClient(fastTiming()).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        assertEquals("Bearer secret-token", server.authHeaders.get(0));
        assertEquals("deviceId=%E5%B7%A5%E4%BD%9C%E6%A9%9F+A", server.queries.get(0));
    }

    @Test
    public void pushedEventTriggersImmediateCallbackAndBurstsAreDebounced() throws Exception {
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            java.io.OutputStream os = ex.getResponseBody();
            FakeSseServer.write(os, "event: hello\ndata: {}\n\n");
            release.await();
            for (int i = 0; i < 5; i++) {
                FakeSseServer.write(os, "event: peer-message\ndata: {\"i\":" + i + "}\n\n");
            }
            FakeSseServer.write(os, "event: friend-presence\ndata: {}\n\n");
            Thread.sleep(60_000);
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        long start = System.nanoTime();
        release.countDown();
        List<SseEventClient.Event> batch = batches.poll(5, TimeUnit.SECONDS);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertNotNull(batch);
        assertTrue("callback should be near-immediate, was " + elapsedMs + "ms", elapsedMs < 2000);
        // 6 則事件、兩種名稱 → 同一批合併為兩筆（每種留最後一則）
        assertEquals(2, batch.size());
        assertEquals("peer-message", batch.get(0).name);
        assertEquals("{\"i\":4}", batch.get(0).data);
        assertEquals("friend-presence", batch.get(1).name);
        assertNull(batches.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test
    public void dataBeforeHelloIsIgnored() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: peer-message\ndata: x\n\n");
            Thread.sleep(60_000);
        };
        newClient(fastTiming()).start();
        assertNull(batches.poll(500, TimeUnit.MILLISECONDS));
        assertFalse(client.isHealthy());
    }

    @Test
    public void reconnectsAfterServerClosesStream() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
            if (n == 1) {
                return; // 立刻關閉，模擬 Proxy 斷線
            }
            FakeSseServer.write(ex.getResponseBody(), "event: device-action\ndata: {}\n\n");
            Thread.sleep(60_000);
        };
        newClient(fastTiming()).start();
        List<SseEventClient.Event> batch = batches.poll(5, TimeUnit.SECONDS);
        assertNotNull("event from the second connection", batch);
        assertEquals("device-action", batch.get(0).name);
        assertEquals(2, server.sseConnections.get());
        assertTrue(states.contains(SseEventClient.State.RETRYING));
        assertTrue(client.isHealthy());
    }

    @Test
    public void unsupportedEndpointFallsBackWithoutHammeringServer() throws Exception {
        server.handler = (ex, n) -> {
            byte[] body = "not found".getBytes();
            ex.sendResponseHeaders(404, body.length);
            ex.getResponseBody().write(body);
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(() -> client.state() == SseEventClient.State.UNSUPPORTED, 5000));
        assertFalse(client.isHealthy());
        Thread.sleep(400);
        assertEquals("404 means retry only after the long unsupported interval", 1, server.sseConnections.get());
    }

    @Test
    public void nonEventStreamContentTypeIsTreatedAsUnsupported() throws Exception {
        server.handler = (ex, n) -> {
            byte[] body = "<html>captive portal</html>".getBytes();
            ex.getResponseHeaders().set("Content-Type", "text/html");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(() -> client.state() == SseEventClient.State.UNSUPPORTED, 5000));
        assertFalse(client.isHealthy());
    }

    @Test
    public void unauthorizedIsNotHealthyAndRetriesSlowly() throws Exception {
        server.handler = (ex, n) -> {
            ex.sendResponseHeaders(401, -1L);
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(() -> client.state() == SseEventClient.State.UNSUPPORTED, 5000));
        assertFalse(client.isHealthy());
    }

    @Test
    public void bufferedStreamWithoutHelloTimesOutAndStaysUnhealthy() throws Exception {
        // 模擬把串流緩衝住的 Proxy：標頭到了，資料永遠不來。
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            Thread.sleep(60_000);
        };
        newClient(fastTiming()).start();
        assertTrue("reconnect attempts after hello timeout",
                waitFor(() -> server.sseConnections.get() >= 2, 5000));
        assertFalse(client.isHealthy());
    }

    @Test
    public void repeatedNoHelloFailuresSlowDownRetries() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            Thread.sleep(60_000);
        };
        SseEventClient.Timing timing = fastTiming();
        timing.helloTimeoutMs = 100;
        timing.blockedAfterFailures = 3;
        newClient(timing).start();
        assertTrue(waitFor(() -> server.sseConnections.get() >= 3, 8000));
        int seen = server.sseConnections.get();
        Thread.sleep(600);
        assertTrue("after repeated failures retries back off to the long interval",
                server.sseConnections.get() <= seen + 1);
        assertFalse(client.isHealthy());
    }

    @Test
    public void silentConnectionIsDroppedByIdleWatchdog() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
            Thread.sleep(60_000); // 之後完全沒有資料（也沒有 ping）
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        assertTrue("idle connection should be dropped and re-established",
                waitFor(() -> server.sseConnections.get() >= 2, 5000));
    }

    @Test
    public void keepAliveCommentsKeepConnectionHealthy() throws Exception {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
            for (int i = 0; i < 40; i++) {
                Thread.sleep(100);
                FakeSseServer.write(ex.getResponseBody(), ": ping\n\n");
            }
        };
        newClient(fastTiming()).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        Thread.sleep(1500); // 超過 idleTimeout（600ms），但一直有 ping
        assertEquals(1, server.sseConnections.get());
        assertTrue(client.isHealthy());
    }

    @Test
    public void restartReconnectsImmediately() throws Exception {
        SseEventClient.Timing timing = fastTiming();
        timing.backoffUnitMs = 5_000; // 若不是 restart，重連至少要等 5 秒
        newClient(timing).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        client.restart();
        assertTrue(waitFor(() -> server.sseConnections.get() >= 2, 3000));
        assertTrue(waitFor(client::isHealthy, 3000));
    }

    @Test
    public void stopClosesStreamAndEndsThreads() throws Exception {
        newClient(fastTiming()).start();
        assertTrue(waitFor(client::isHealthy, 5000));
        long before = sseThreadCount();
        assertTrue(before >= 2);
        client.stop();
        assertEquals(SseEventClient.State.STOPPED, client.state());
        assertFalse(client.isHealthy());
        assertTrue("sse threads should exit", waitFor(() -> sseThreadCount() == 0, 3000));
        int connections = server.sseConnections.get();
        Thread.sleep(300);
        assertEquals("no reconnect after stop", connections, server.sseConnections.get());
    }

    private static long sseThreadCount() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && (t.getName().equals("sse-events") || t.getName().equals("sse-events-timer")))
                .count();
    }
}
