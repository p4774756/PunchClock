package com.example.plugin.punch;

import com.example.service.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.After;
import org.junit.Test;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PlaywrightDriverDownloadProgressTest {

    private final List<HttpServer> servers = new ArrayList<>();
    private Path tempKeystore;

    @After
    public void tearDown() {
        PlaywrightNodeSupport.setTrustAllSsl(false);
        for (HttpServer server : servers) {
            try {
                server.stop(0);
            } catch (RuntimeException ignored) {
            }
        }
        servers.clear();
        if (tempKeystore != null) {
            try {
                Files.deleteIfExists(tempKeystore);
            } catch (IOException ignored) {
            }
        }
    }

    @Test
    public void resolvedContentLengthTreatsMissingOrInvalidAsUnknown() throws Exception {
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/none", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            exchange.close();
        });
        server.createContext("/sized", exchange -> {
            byte[] body = "hello-sized".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        HttpURLConnection missing = PlaywrightNodeSupport.openDownload(url(server, "127.0.0.1", "/none"));
        try {
            assertEquals(-1L, PlaywrightNodeSupport.resolvedContentLength(missing));
        } finally {
            missing.disconnect();
        }
        HttpURLConnection sized = PlaywrightNodeSupport.openDownload(url(server, "127.0.0.1", "/sized"));
        try {
            assertEquals(11L, PlaywrightNodeSupport.resolvedContentLength(sized));
        } finally {
            sized.disconnect();
        }
        assertEquals(-1L, PlaywrightNodeSupport.resolvedContentLength(null));
    }

    @Test
    public void isRedirectStatusCoversStandardAndKeepVerbCodes() {
        assertTrue(PlaywrightNodeSupport.isRedirectStatus(301));
        assertTrue(PlaywrightNodeSupport.isRedirectStatus(302));
        assertTrue(PlaywrightNodeSupport.isRedirectStatus(303));
        assertTrue(PlaywrightNodeSupport.isRedirectStatus(307));
        assertTrue(PlaywrightNodeSupport.isRedirectStatus(308));
        assertFalse(PlaywrightNodeSupport.isRedirectStatus(200));
        assertFalse(PlaywrightNodeSupport.isRedirectStatus(404));
    }

    @Test
    public void downloadReportsDeterminateProgressFromContentLength() throws Exception {
        byte[] body = bytes(80 * 1024, (byte) 7);
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/driver.bin", exchange -> writeBody(exchange, 200, body, true));
        Path dest = Files.createTempFile("pw-progress-", ".bin");
        List<long[]> updates = new CopyOnWriteArrayList<>();
        try {
            PlaywrightNodeSupport.downloadToFile(
                    url(server, "127.0.0.1", "/driver.bin"),
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(
                            null,
                            (transferred, total) -> updates.add(new long[] {transferred, total}),
                            null));
            assertArrayEquals(body, Files.readAllBytes(dest));
        } finally {
            Files.deleteIfExists(dest);
        }
        assertFalse(updates.isEmpty());
        assertEquals(0L, updates.get(0)[0]);
        assertEquals(body.length, updates.get(0)[1]);
        long[] last = updates.get(updates.size() - 1);
        assertEquals(body.length, last[0]);
        assertEquals(body.length, last[1]);
        assertTrue("應有中間進度回呼", updates.size() >= 2);
        for (long[] update : updates) {
            assertEquals(body.length, update[1]);
            assertTrue(update[0] >= 0);
            assertTrue(update[0] <= body.length);
        }
    }

    @Test
    public void downloadFallsBackToIndeterminateWhenContentLengthMissing() throws Exception {
        byte[] body = bytes(32 * 1024, (byte) 3);
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/chunked.bin", exchange -> writeBody(exchange, 200, body, false));
        Path dest = Files.createTempFile("pw-indet-", ".bin");
        List<long[]> updates = new CopyOnWriteArrayList<>();
        try {
            PlaywrightNodeSupport.downloadToFile(
                    url(server, "127.0.0.1", "/chunked.bin"),
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(
                            null,
                            (transferred, total) -> updates.add(new long[] {transferred, total}),
                            null));
            assertArrayEquals(body, Files.readAllBytes(dest));
        } finally {
            Files.deleteIfExists(dest);
        }
        assertFalse(updates.isEmpty());
        for (long[] update : updates) {
            assertTrue("無 Content-Length 時 total 應為 -1", update[1] <= 0L);
        }
        assertEquals(body.length, updates.get(updates.size() - 1)[0]);
    }

    @Test
    public void cancelAbortsDownloadAndDeletesPartialFile() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch hold = new CountDownLatch(1);
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/slow.bin", exchange -> {
            byte[] chunk = bytes(64 * 1024, (byte) 9);
            exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, chunk.length * 4L);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(chunk);
                out.flush();
                started.countDown();
                hold.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        Path dest = Files.createTempFile("pw-cancel-", ".bin");
        Files.writeString(dest, "stale");
        TransferCancel cancel = new TransferCancel();
        CountDownLatch sawProgress = new CountDownLatch(1);
        AtomicReference<Exception> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                PlaywrightNodeSupport.downloadToFile(
                        url(server, "127.0.0.1", "/slow.bin"),
                        dest,
                        PlaywrightNodeSupport.DownloadSession.of(
                                null,
                                (transferred, total) -> {
                                    if (transferred > 0) {
                                        sawProgress.countDown();
                                    }
                                },
                                cancel));
            } catch (Exception ex) {
                failure.set(ex);
            }
        }, "pw-cancel-download");
        worker.start();
        assertTrue("伺服器應開始傳送", started.await(5, TimeUnit.SECONDS));
        assertTrue("應先收到進度", sawProgress.await(5, TimeUnit.SECONDS));
        assertTrue(cancel.cancel());
        hold.countDown();
        worker.join(5_000);
        assertFalse("下載執行緒應已結束", worker.isAlive());
        assertTrue(
                "取消後應拋 CancelledException，實際：" + failure.get(),
                failure.get() instanceof TransferIo.CancelledException);
        assertFalse("取消後不應留下不完整檔", Files.exists(dest));
    }

    @Test
    public void preCancelledDownloadDoesNotWriteDestination() throws Exception {
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/ok.bin", exchange -> writeBody(exchange, 200, "payload".getBytes(), true));
        Path dest = Files.createTempFile("pw-precancel-", ".bin");
        Files.deleteIfExists(dest);
        TransferCancel cancel = new TransferCancel();
        cancel.cancel();
        try {
            PlaywrightNodeSupport.downloadToFile(
                    url(server, "127.0.0.1", "/ok.bin"),
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(null, null, cancel));
            fail("expected cancellation");
        } catch (TransferIo.CancelledException expected) {
            // ok
        }
        assertFalse(Files.exists(dest));
    }

    @Test
    public void usesFinalHopContentLengthAfterCrossHostRedirect() throws Exception {
        byte[] body = bytes(40 * 1024, (byte) 5);
        HttpServer origin = startHttp("127.0.0.1");
        HttpServer edge = startHttp("localhost");
        origin.createContext("/go", exchange -> {
            exchange.getResponseHeaders().add("Location", url(edge, "localhost", "/file.bin").toString());
            // 第一跳故意給錯的長度，確認進度以最終回應為準
            exchange.getResponseHeaders().add("Content-Length", "1");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        edge.createContext("/file.bin", exchange -> writeBody(exchange, 200, body, true));
        Path dest = Files.createTempFile("pw-redirect-", ".bin");
        List<long[]> updates = new CopyOnWriteArrayList<>();
        try {
            PlaywrightNodeSupport.downloadToFile(
                    url(origin, "127.0.0.1", "/go"),
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(
                            null,
                            (transferred, total) -> updates.add(new long[] {transferred, total}),
                            null));
            assertArrayEquals(body, Files.readAllBytes(dest));
        } finally {
            Files.deleteIfExists(dest);
        }
        assertFalse(updates.isEmpty());
        for (long[] update : updates) {
            assertEquals(body.length, update[1]);
        }
        assertEquals(200, PlaywrightNodeSupport.httpHeadStatusFollowingRedirects(url(origin, "127.0.0.1", "/go")));
    }

    @Test
    public void follows307And308Redirects() throws Exception {
        byte[] body = "redirected-body".getBytes(StandardCharsets.UTF_8);
        HttpServer origin = startHttp("127.0.0.1");
        HttpServer edge = startHttp("localhost");
        origin.createContext("/temp", exchange -> redirect(exchange, 307, url(edge, "localhost", "/ok.bin")));
        origin.createContext("/perm", exchange -> redirect(exchange, 308, url(edge, "localhost", "/ok.bin")));
        edge.createContext("/ok.bin", exchange -> writeBody(exchange, 200, body, true));
        for (String path : List.of("/temp", "/perm")) {
            Path dest = Files.createTempFile("pw-redir-code-", ".bin");
            try {
                PlaywrightNodeSupport.downloadToFile(
                        url(origin, "127.0.0.1", path),
                        dest,
                        PlaywrightNodeSupport.DownloadSession.of(null, null, null));
                assertArrayEquals(body, Files.readAllBytes(dest));
            } finally {
                Files.deleteIfExists(dest);
            }
        }
    }

    @Test
    public void crossHostHttpsRedirectAppliesTrustAllSslOnEachHop() throws Exception {
        byte[] body = "secure-driver".getBytes(StandardCharsets.UTF_8);
        HttpsServer https = startHttps("localhost");
        HttpServer http = startHttp("127.0.0.1");
        https.createContext("/secure.bin", exchange -> writeBody(exchange, 200, body, true));
        http.createContext("/jump", exchange ->
                redirect(exchange, 302, url(https, "localhost", "/secure.bin")));
        URI start = url(http, "127.0.0.1", "/jump");

        PlaywrightNodeSupport.setTrustAllSsl(false);
        Path rejected = Files.createTempFile("pw-ssl-reject-", ".bin");
        Files.deleteIfExists(rejected);
        try {
            PlaywrightNodeSupport.downloadToFile(
                    start, rejected, PlaywrightNodeSupport.DownloadSession.of(null, null, null));
            fail("未信任自簽憑證時應失敗");
        } catch (IOException expected) {
            assertTrue(
                    expected.toString(),
                    expected.toString().toLowerCase().contains("pkix")
                            || (expected.getCause() != null
                            && expected.getCause().toString().toLowerCase().contains("pkix"))
                            || expected.getMessage() != null);
        }
        assertFalse(Files.exists(rejected));

        PlaywrightNodeSupport.setTrustAllSsl(true);
        Path dest = Files.createTempFile("pw-ssl-ok-", ".bin");
        List<long[]> updates = new CopyOnWriteArrayList<>();
        try {
            PlaywrightNodeSupport.downloadToFile(
                    start,
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(
                            null,
                            (transferred, total) -> updates.add(new long[] {transferred, total}),
                            null));
            assertArrayEquals(body, Files.readAllBytes(dest));
        } finally {
            Files.deleteIfExists(dest);
        }
        assertFalse(updates.isEmpty());
        assertEquals(body.length, updates.get(updates.size() - 1)[0]);
        assertEquals(body.length, updates.get(updates.size() - 1)[1]);
    }

    @Test
    public void httpsToHttpsRedirectAlsoAppliesTrustAllSsl() throws Exception {
        byte[] body = "second-hop".getBytes(StandardCharsets.UTF_8);
        HttpsServer first = startHttps("127.0.0.1");
        HttpsServer second = startHttps("localhost");
        first.createContext("/go", exchange -> redirect(exchange, 301, url(second, "localhost", "/out.bin")));
        second.createContext("/out.bin", exchange -> writeBody(exchange, 200, body, true));
        PlaywrightNodeSupport.setTrustAllSsl(true);
        Path dest = Files.createTempFile("pw-ssl-hops-", ".bin");
        try {
            PlaywrightNodeSupport.downloadToFile(
                    url(first, "127.0.0.1", "/go"),
                    dest,
                    PlaywrightNodeSupport.DownloadSession.of(null, null, null));
            assertArrayEquals(body, Files.readAllBytes(dest));
        } finally {
            Files.deleteIfExists(dest);
        }
    }

    @Test
    public void rejectsUnsupportedRedirectScheme() throws Exception {
        HttpServer server = startHttp("127.0.0.1");
        server.createContext("/bad", exchange -> redirect(exchange, 302, URI.create("file:///etc/passwd")));
        try {
            PlaywrightNodeSupport.openDownload(url(server, "127.0.0.1", "/bad"));
            fail("expected rejection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("不支援"));
        }
    }

    @Test
    public void progressUiStaysOffWithoutVisibleWindowAndDoesNotThrow() throws Exception {
        boolean shown = PlaywrightNodeSupport.shouldShowDownloadProgressUi();
        if (GraphicsEnvironment.isHeadless()) {
            assertFalse(shown);
        }
        AtomicBoolean ran = new AtomicBoolean(false);
        AtomicReference<TransferProgressDialogHolder> holder = new AtomicReference<>();
        PlaywrightNodeSupport.runDownloadWithOptionalUi(msg -> { }, session -> {
            ran.set(true);
            holder.set(new TransferProgressDialogHolder(session.dialog == null));
            if (!shown) {
                assertNull(session.dialog);
            }
        });
        assertTrue(ran.get());
        assertTrue(holder.get().dialogAbsent || shown);
    }

    @Test
    public void stripInitPrefixRemovesLogTag() {
        assertEquals(
                "正在自 Maven Central 取得瀏覽器驅動…",
                PlaywrightNodeSupport.stripInitPrefix("[初始化] 正在自 Maven Central 取得瀏覽器驅動…"));
        assertEquals("正在解壓瀏覽器驅動…", PlaywrightNodeSupport.stripInitPrefix("正在解壓瀏覽器驅動…"));
        assertEquals("", PlaywrightNodeSupport.stripInitPrefix(null));
    }

    private static final class TransferProgressDialogHolder {
        final boolean dialogAbsent;

        TransferProgressDialogHolder(boolean dialogAbsent) {
            this.dialogAbsent = dialogAbsent;
        }
    }

    private HttpServer startHttp(String host) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(host, 0), 0);
        server.setExecutor(null);
        server.start();
        servers.add(server);
        return server;
    }

    private HttpsServer startHttps(String host) throws Exception {
        Path keystore = keystore();
        char[] password = "testpass".toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            ks.load(in, password);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, password);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(kmf.getKeyManagers(), null, null);
        HttpsServer server = HttpsServer.create(new InetSocketAddress(host, 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.setExecutor(null);
        server.start();
        servers.add(server);
        return server;
    }

    private Path keystore() throws Exception {
        if (tempKeystore != null && Files.isRegularFile(tempKeystore)) {
            return tempKeystore;
        }
        tempKeystore = Files.createTempFile("pw-test-", ".p12");
        Files.deleteIfExists(tempKeystore);
        Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
        Process process = new ProcessBuilder(
                keytool.toString(),
                "-genkeypair",
                "-alias", "test",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "2",
                "-storepass", "testpass",
                "-keypass", "testpass",
                "-dname", "CN=localhost",
                "-storetype", "PKCS12",
                "-keystore", tempKeystore.toString())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0 || !Files.isRegularFile(tempKeystore)) {
            throw new IllegalStateException("無法建立測試憑證：\n" + output);
        }
        return tempKeystore;
    }

    private static URI url(HttpServer server, String host, String path) {
        return URI.create("http://" + host + ":" + server.getAddress().getPort() + path);
    }

    private static URI url(HttpsServer server, String host, String path) {
        return URI.create("https://" + host + ":" + server.getAddress().getPort() + path);
    }

    private static void redirect(HttpExchange exchange, int code, URI location) throws IOException {
        exchange.getResponseHeaders().add("Location", location.toString());
        exchange.sendResponseHeaders(code, -1);
        exchange.close();
    }

    private static void writeBody(HttpExchange exchange, int code, byte[] body, boolean contentLength)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
        if (contentLength) {
            exchange.sendResponseHeaders(code, body.length);
        } else {
            exchange.sendResponseHeaders(code, 0);
        }
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static byte[] bytes(int length, byte value) {
        byte[] body = new byte[length];
        java.util.Arrays.fill(body, value);
        return body;
    }
}
