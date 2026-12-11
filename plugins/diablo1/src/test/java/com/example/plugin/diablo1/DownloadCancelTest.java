package com.example.plugin.diablo1;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1736 取消下載：串流中斷、真的 HTTP 下載中途取消、備援網址不再嘗試、暫存檔清乾淨。 */
public class DownloadCancelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private HttpServer server;

    @After
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void copyStopsAsSoonAsCancelled() throws Exception {
        DownloadCancel cancel = new DownloadCancel();
        byte[] data = new byte[1024 * 1024];
        List<Long> reported = new ArrayList<>();
        InputStream in = new ByteArrayInputStream(data) {
            @Override
            public synchronized int read(byte[] b) throws IOException {
                int n = super.read(b);
                if (pos > 200 * 1024) {
                    cancel.cancel();
                }
                return n;
            }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Net.copy(in, out, data.length, (d, t) -> reported.add(d), cancel);
            fail("應該被取消");
        } catch (DownloadCancel.Cancelled expected) {
            assertEquals("已取消下載", expected.getMessage());
        }
        assertTrue("沒有讀完整個檔案", out.size() < data.length);
    }

    @Test
    public void copyWithoutCancelChecksLength() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(10, Net.copy(new ByteArrayInputStream(new byte[10]), out, 10, Net.NO_PROGRESS,
                DownloadCancel.NONE));
        try {
            Net.copy(new ByteArrayInputStream(new byte[5]), new ByteArrayOutputStream(), 10, Net.NO_PROGRESS,
                    DownloadCancel.NONE);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不完整"));
            assertFalse(e instanceof DownloadCancel.Cancelled);
        }
    }

    @Test
    public void noneCanNeverBeCancelled() throws Exception {
        DownloadCancel.NONE.cancel();
        assertFalse(DownloadCancel.NONE.isCancelled());
        DownloadCancel.NONE.check();
    }

    @Test
    public void onCancelRunsImmediatelyAndWhenAlreadyCancelled() {
        DownloadCancel c = new DownloadCancel();
        List<String> calls = new ArrayList<>();
        c.onCancel(() -> calls.add("a"));
        c.cancel();
        c.onCancel(() -> calls.add("b"));
        c.cancel();
        assertEquals(List.of("a", "b", "b"), calls);
    }

    @Test
    public void recognisesWrappedCancellation() {
        assertTrue(DownloadCancel.isCancel(new DownloadCancel.Cancelled()));
        assertTrue(DownloadCancel.isCancel(new ExecutionException(new DownloadCancel.Cancelled())));
        assertTrue(DownloadCancel.isCancel(new RuntimeException(new CancellationException())));
        assertFalse(DownloadCancel.isCancel(new IOException("HTTP 404")));
        assertFalse(DownloadCancel.isCancel(null));
    }

    /** 本機 HTTP 伺服器：先送一小段，然後卡住（像很慢的網路），直到測試結束。 */
    private String slowServer(int total, CountDownLatch firstChunkSent, CountDownLatch release) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/slow.zip", ex -> {
            ex.sendResponseHeaders(200, total);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(new byte[64 * 1024]);
                os.flush();
                firstChunkSent.countDown();
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException | IOException ignored) {
                // 用戶端中斷連線
            }
        });
        server.createContext("/ok.bin", ex -> {
            byte[] b = "hello".getBytes();
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(b);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    public void systemDownloadCanBeCancelledWhileStuckOnTheNetwork() throws Exception {
        CountDownLatch sent = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        String base = slowServer(10 * 1024 * 1024, sent, release);
        Path target = tmp.getRoot().toPath().resolve("dl/engine.zip");
        DownloadCancel cancel = new DownloadCancel();
        AtomicReference<Throwable> result = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                Net.SYSTEM.download(base + "/slow.zip", target, Net.NO_PROGRESS, cancel);
            } catch (Throwable t) {
                result.set(t);
            }
        });
        worker.start();
        assertTrue("伺服器開始傳", sent.await(10, TimeUnit.SECONDS));
        Thread.sleep(200); // 讓下載卡在等資料
        long t0 = System.nanoTime();
        cancel.cancel();
        worker.join(5000);
        release.countDown();
        assertFalse("取消後很快結束，不用等逾時", worker.isAlive());
        assertTrue("取消在 5 秒內生效", System.nanoTime() - t0 < TimeUnit.SECONDS.toNanos(5));
        assertTrue(String.valueOf(result.get()), result.get() instanceof DownloadCancel.Cancelled);
        assertFalse("沒有半個檔案", Files.exists(target));
        assertFalse("暫存 .part 已刪", Files.exists(target.resolveSibling("engine.zip.part")));

        // 同一個 Net 照常能下載
        Path ok = tmp.getRoot().toPath().resolve("dl/ok.bin");
        Net.SYSTEM.download(base + "/ok.bin", ok, Net.NO_PROGRESS);
        assertArrayEquals("hello".getBytes(), Files.readAllBytes(ok));
    }

    @Test
    public void freeDataCancelStopsFallbackUrlsAndDeletesTempFile() throws Exception {
        FreeData d = new FreeData("測試資料", "spawn.mpq", List.of("https://a/spawn.mpq", "https://b/spawn.mpq"), 3,
                "00");
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        net.files.put("https://a/spawn.mpq", new byte[] {1, 2, 3});
        net.files.put("https://b/spawn.mpq", new byte[] {1, 2, 3});
        DownloadCancel cancel = new DownloadCancel();
        Path home = tmp.newFolder("home").toPath();
        net.hooks.put("https://a/spawn.mpq", (target, c) -> {
            Files.createDirectories(target.getParent());
            Files.write(target, new byte[] {1});
            c.cancel();
            c.check();
        });
        try {
            FreeDataDownloader.download(home, d, net, Net.NO_PROGRESS, cancel);
            fail();
        } catch (DownloadCancel.Cancelled expected) {
            // ok
        }
        assertEquals("第二個網址沒有試", List.of("https://a/spawn.mpq"), net.requested);
        assertFalse(Files.exists(home.resolve("data/spawn.mpq.download")));
        assertFalse(Files.exists(home.resolve("data/spawn.mpq")));
    }

    @Test
    public void freeDataCancelledBeforeStartDoesNotConnect() throws Exception {
        FreeData d = new FreeData("測試資料", "spawn.mpq", List.of("https://a/spawn.mpq"), 3, "00");
        TestSupport.FakeNet net = new TestSupport.FakeNet();
        DownloadCancel cancel = new DownloadCancel();
        cancel.cancel();
        try {
            FreeDataDownloader.download(tmp.newFolder("h").toPath(), d, net, Net.NO_PROGRESS, cancel);
            fail();
        } catch (DownloadCancel.Cancelled expected) {
            assertTrue(net.requested.isEmpty());
        }
    }

    @Test
    public void freeDataRealFailureStillTriesNextUrl() throws Exception {
        FreeData d = new FreeData("測試資料", "spawn.mpq", List.of("https://a/spawn.mpq", "https://b/spawn.mpq"), 3,
                "00");
        TestSupport.FakeNet net = new TestSupport.FakeNet(); // 兩個都 404
        try {
            FreeDataDownloader.download(tmp.newFolder("h").toPath(), d, net, Net.NO_PROGRESS, new DownloadCancel());
            fail();
        } catch (IOException e) {
            assertFalse(e instanceof DownloadCancel.Cancelled);
        }
        assertEquals(2, net.requested.size());
    }
}
