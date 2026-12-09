package com.example.service;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** SSE 與心跳整合：推送即時觸發同步、健康時放慢輪詢、失敗時自動退回輪詢。 */
public class HeartbeatServiceSseTest {

    private FakeSseServer server;
    private HeartbeatService service;
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final BlockingQueue<String> outbox = new LinkedBlockingQueue<>();

    @Before
    public void setUp() throws Exception {
        server = new FakeSseServer();
        service = new HeartbeatService();
        service.setClientId("sse-test-device");
    }

    @After
    public void tearDown() {
        service.stopHeartbeat();
        server.close();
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

    /** hello 之後把 outbox 的內容寫出；outbox 收到 "CLOSE" 就結束串流。 */
    private void serveFromOutbox() {
        server.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
            while (true) {
                String next = outbox.poll(60, TimeUnit.SECONDS);
                if (next == null || "CLOSE".equals(next)) {
                    return;
                }
                FakeSseServer.write(ex.getResponseBody(), next);
            }
        };
    }

    @Test
    public void pushTriggersImmediateHeartbeatAndHealthySseSlowsPolling() throws Exception {
        serveFromOutbox();
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(service::isSseConnected, 5000));
        assertEquals("healthy SSE slows polling to the 3-minute safety-net interval",
                180, service.nextHeartbeatDelaySeconds());
        assertEquals(180, HeartbeatService.SSE_HEALTHY_HEARTBEAT_SECONDS);
        assertTrue(waitFor(() -> server.heartbeats.get() >= 1, 5000));
        Thread.sleep(500); // 讓連線後的補同步完成
        int before = server.heartbeats.get();

        long start = System.nanoTime();
        outbox.add("event: peer-message\ndata: {\"from\":\"b\"}\n\n");
        assertTrue("event should trigger a heartbeat right away (regular interval is 30s)",
                waitFor(() -> server.heartbeats.get() > before, 3000));
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 3000);
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("SSE 即時推送已連線")));
    }

    @Test
    public void fallsBackToNormalPollingWhenSseUnsupported() throws Exception {
        server.handler = (ex, n) -> {
            byte[] body = "nope".getBytes();
            ex.sendResponseHeaders(404, body.length);
            ex.getResponseBody().write(body);
        };
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(() -> server.heartbeats.get() >= 1, 5000));
        assertTrue(waitFor(() -> server.sseConnections.get() >= 1, 5000));
        Thread.sleep(300);
        assertFalse(service.isSseConnected());
        assertEquals("unsupported SSE keeps the original 30s polling cadence", 30, service.nextHeartbeatDelaySeconds());
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("[即時]") && l.contains("輪詢")));
    }

    @Test
    public void dropsBackToPollingCadenceWhenSseStreamEnds() throws Exception {
        serveFromOutbox();
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(service::isSseConnected, 5000));
        assertEquals(HeartbeatService.SSE_HEALTHY_HEARTBEAT_SECONDS, service.nextHeartbeatDelaySeconds());

        // 之後的重連一律被拒絕（模擬公司 Proxy 開始擋 SSE）
        server.handler = (ex, n) -> ex.sendResponseHeaders(404, -1L);
        outbox.add("CLOSE");
        assertTrue(waitFor(() -> !service.isSseConnected(), 5000));
        assertEquals(30, service.nextHeartbeatDelaySeconds());
        // #1603 isSseConnected() 看的是 SSE client 的健康狀態，可能比 onSseState 寫「已中斷」log 早一點，輪詢等這行。
        assertTrue(logs.toString(), waitFor(() -> logs.stream().anyMatch(l -> l.contains("SSE 已中斷，退回輪詢")), 5000));
    }

    @Test
    public void stopHeartbeatClosesSseAndDoesNotReconnect() throws Exception {
        serveFromOutbox();
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(service::isSseConnected, 5000));
        service.stopHeartbeat();
        assertFalse(service.isSseConnected());
        int connections = server.sseConnections.get();
        Thread.sleep(300);
        assertEquals(connections, server.sseConnections.get());
    }

    @Test
    public void sseCanBeDisabled() throws Exception {
        service.setSseEnabled(false);
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(() -> server.heartbeats.get() >= 1, 5000));
        Thread.sleep(300);
        assertEquals(0, server.sseConnections.get());
        assertFalse(service.isSseConnected());
        assertEquals(30, service.nextHeartbeatDelaySeconds());
    }

    @Test
    public void changingClientIdReconnectsSseWithNewDeviceId() throws Exception {
        serveFromOutbox();
        service.setClientId("alpha");
        service.startHeartbeat(server.url(), logs::add, ok -> { });
        assertTrue(waitFor(service::isSseConnected, 5000));
        assertTrue(server.queries.get(0).contains("deviceId=alpha"));
        service.setClientId("beta");
        assertTrue(waitFor(() -> server.queries.size() >= 2, 5000));
        assertTrue(server.queries.get(server.queries.size() - 1).contains("deviceId=beta"));
    }
}
