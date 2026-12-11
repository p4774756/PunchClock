package com.example.plugin.classicgames;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * #1724 真正的 {@link Net#SYSTEM} 下載（本機 HTTP 伺服器，不連外網）：正常下載完整、中途取消能立刻中斷卡住的讀取並刪掉暫存檔、
 * 等回應時取消也不會卡住。
 */
public class NetTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private HttpServer server;
    private ExecutorService pool;
    /** 慢速端點送完前半段後就卡住，直到測試放行。 */
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch halfSent = new CountDownLatch(1);
    private final byte[] payload = new byte[1024 * 1024];

    @Before
    public void startServer() throws Exception {
        new java.util.Random(7).nextBytes(payload);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/fast", ex -> {
            ex.sendResponseHeaders(200, payload.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(payload);
            }
        });
        server.createContext("/slow", ex -> {
            ex.sendResponseHeaders(200, payload.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(payload, 0, payload.length / 2);
                out.flush();
                halfSent.countDown();
                release.await(20, TimeUnit.SECONDS);
                out.write(payload, payload.length / 2, payload.length - payload.length / 2);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.io.IOException ignored) {
                // 用戶端已斷線
            }
        });
        server.createContext("/hang", ex -> {
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        pool = Executors.newCachedThreadPool();
        server.setExecutor(pool);
        server.start();
    }

    @After
    public void stopServer() {
        release.countDown();
        server.stop(0);
        pool.shutdownNow();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    @Test
    public void downloadsWholeFile() throws Exception {
        Path target = tmp.getRoot().toPath().resolve("dl/engine.7z");
        long[] last = new long[2];
        Net.SYSTEM.download(url("/fast"), target, (d, t) -> {
            last[0] = d;
            last[1] = t;
        }, new CancelToken());
        assertArrayEquals(payload, Files.readAllBytes(target));
        assertEquals(payload.length, last[0]);
        assertEquals(payload.length, last[1]);
        assertFalse(Files.exists(target.resolveSibling("engine.7z.part")));
    }

    @Test(timeout = 15000)
    public void cancelMidStreamStopsImmediatelyAndDeletesPartFile() throws Exception {
        Path target = tmp.getRoot().toPath().resolve("dl/engine.7z");
        Path part = target.resolveSibling("engine.7z.part");
        CancelToken token = new CancelToken();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> f = worker.submit(() -> {
                Net.SYSTEM.download(url("/slow"), target, Net.NO_PROGRESS, token);
                return null;
            });
            assertTrue(halfSent.await(10, TimeUnit.SECONDS));
            for (int i = 0; i < 200 && !Files.exists(part); i++) {
                Thread.sleep(10);
            }
            assertTrue("下載中有暫存檔", Files.exists(part));
            long t0 = System.nanoTime();
            token.cancel(); // 伺服器還卡著：取消要能把卡在 read() 的執行緒叫醒
            try {
                f.get(5, TimeUnit.SECONDS);
                fail("取消後要丟例外");
            } catch (java.util.concurrent.ExecutionException e) {
                assertTrue(String.valueOf(e.getCause()), e.getCause() instanceof CancelToken.Cancelled);
            }
            assertTrue("立刻中斷", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(5));
            assertFalse("暫存檔已刪", Files.exists(part));
            assertFalse("沒有半個檔案", Files.exists(target));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test(timeout = 15000)
    public void cancelWhileWaitingForResponse() throws Exception {
        CancelToken token = new CancelToken();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> f = worker.submit(() -> Net.SYSTEM.text(url("/hang"), token));
            Thread.sleep(300);
            token.cancel();
            try {
                f.get(5, TimeUnit.SECONDS);
                fail();
            } catch (java.util.concurrent.ExecutionException e) {
                assertTrue(String.valueOf(e.getCause()), e.getCause() instanceof CancelToken.Cancelled);
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void copyChecksCancelBetweenChunks() throws Exception {
        CancelToken token = new CancelToken();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            Net.copy(new java.io.ByteArrayInputStream(payload), out, payload.length, (d, t) -> token.cancel(), token);
            fail();
        } catch (CancelToken.Cancelled expected) {
            assertTrue("讀到第一段就停", out.size() < payload.length);
        }
    }
}
