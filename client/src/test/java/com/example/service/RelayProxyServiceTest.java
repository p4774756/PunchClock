package com.example.service;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

public class RelayProxyServiceTest {

    @After
    public void clearTestHooks() {
        RelayProxyService.setAllowLoopbackHttpForTests(false);
    }

    @Test
    public void clampPortReturnsDefaultForInvalidPorts() {
        assertEquals(RelayProxyService.DEFAULT_PORT, RelayProxyService.clampPort(0));
        assertEquals(RelayProxyService.DEFAULT_PORT, RelayProxyService.clampPort(-1));
        assertEquals(RelayProxyService.DEFAULT_PORT, RelayProxyService.clampPort(100));
        assertEquals(RelayProxyService.DEFAULT_PORT, RelayProxyService.clampPort(1023));
        assertEquals(RelayProxyService.DEFAULT_PORT, RelayProxyService.clampPort(70000));
    }

    @Test
    public void describeFailureShowsClassWhenMessageIsNull() {
        assertEquals("ConnectException", RelayProxyService.describeFailure(new java.net.ConnectException()));
        assertEquals("IOException（boom） ← ConnectException",
                RelayProxyService.describeFailure(new java.io.IOException("boom", new java.net.ConnectException())));
    }

    @Test
    public void clampPortAcceptsValidPorts() {
        assertEquals(1024, RelayProxyService.clampPort(1024));
        assertEquals(8888, RelayProxyService.clampPort(8888));
        assertEquals(65535, RelayProxyService.clampPort(65535));
    }

    @Test
    public void serviceStartsAndStops() throws Exception {
        RelayProxyService service = new RelayProxyService();
        assertFalse(service.isRunning());

        int port = freePort();
        boolean started = service.start(port, "http://localhost:3000", "token", null);
        assertTrue(started);
        assertTrue(service.isRunning());
        assertEquals(port, service.getPort());
        assertEquals("http://localhost:3000", service.getTargetServerUrl());

        service.stop();
        assertFalse(service.isRunning());
    }

    @Test
    public void serviceDoesNotStartWithoutTargetUrl() {
        RelayProxyService service = new RelayProxyService();
        boolean started = service.start(8888, "", "token", null);
        assertFalse(started);
        assertFalse(service.isRunning());
    }

    @Test
    public void trustAllSslDefaultsOffAndCanToggle() {
        RelayProxyService service = new RelayProxyService();
        assertFalse(service.isTrustAllSsl());
        service.setTrustAllSsl(true);
        assertTrue(service.isTrustAllSsl());
        service.setTrustAllSsl(false);
        assertFalse(service.isTrustAllSsl());
    }

    /** 上游用 chunked（沒有 Content-Length）回應，例如心跳回應較大時；中繼不能因此失敗。 */
    @Test
    public void relaysChunkedResponseWithoutContentLength() throws Exception {
        byte[] payload = new byte[200 * 1024];
        java.util.Arrays.fill(payload, (byte) 'x');
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, 0); // 0 = chunked
            try (java.io.OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();
        RelayProxyService service = new RelayProxyService();
        java.util.List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), "token", logs::add));
            java.net.http.HttpResponse<byte[]> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/heartbeat"))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, response.statusCode());
            assertEquals(payload.length, response.body().length);
            // 正常 2xx 不應出現轉發請求／回應 log，只會留下啟動與停止訊息。
            assertTrue(logs.toString(), logs.stream().noneMatch(line ->
                    line.contains("轉發失敗")
                            || line.contains("← 200")
                            || line.contains("POST /api/heartbeat")));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    /** 上游回 204 或 Content-Length: 0 時，中繼要把回應結束掉，不能讓呼叫端一直等。 */
    @Test
    public void relaysEmptyResponseAndFinishesIt() throws Exception {
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        upstream.start();
        RelayProxyService service = new RelayProxyService();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), "token", null));
            java.net.http.HttpResponse<byte[]> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/x"))
                            .timeout(java.time.Duration.ofSeconds(5))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(204, response.statusCode());
            assertEquals(0, response.body().length);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }



    /** 中繼請求 body 超過上限時回 413、不轉發；上限內的 body 照常轉發。 */
    @Test
    public void oversizedRequestBodyIsRejectedWith413AndNormalBodyPasses() throws Exception {
        java.util.concurrent.atomic.AtomicInteger upstreamHits = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger upstreamBytes = new java.util.concurrent.atomic.AtomicInteger();
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", exchange -> {
            upstreamHits.incrementAndGet();
            upstreamBytes.set(exchange.getRequestBody().readAllBytes().length);
            byte[] ok = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(ok);
            }
        });
        upstream.start();
        RelayProxyService service = new RelayProxyService();
        service.setMaxBodyBytesForTests(64 * 1024);
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), "token", null));
            java.net.URI uri = java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/peer/relay/x/chunk");

            // 有 Content-Length 且超過上限
            java.net.http.HttpResponse<String> tooBig = client.send(
                    java.net.http.HttpRequest.newBuilder().uri(uri)
                            .timeout(java.time.Duration.ofSeconds(10))
                            .PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(new byte[64 * 1024 + 1]))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(413, tooBig.statusCode());
            assertTrue(tooBig.body(), tooBig.body().contains("請求內容過大"));

            // chunked（沒有 Content-Length）超過上限
            java.io.InputStream chunked = new java.io.InputStream() {
                private int left = 200 * 1024;
                @Override
                public int read() {
                    return left-- > 0 ? 0 : -1;
                }
                @Override
                public int read(byte[] b, int off, int len) {
                    if (left <= 0) {
                        return -1;
                    }
                    int n = Math.min(len, left);
                    java.util.Arrays.fill(b, off, off + n, (byte) 0);
                    left -= n;
                    return n;
                }
            };
            java.net.http.HttpResponse<String> chunkedTooBig = client.send(
                    java.net.http.HttpRequest.newBuilder().uri(uri)
                            .timeout(java.time.Duration.ofSeconds(10))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofInputStream(() -> chunked))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(413, chunkedTooBig.statusCode());
            assertEquals("超過上限的請求不應轉發到上游", 0, upstreamHits.get());

            // 剛好等於上限：照常轉發
            java.net.http.HttpResponse<String> ok = client.send(
                    java.net.http.HttpRequest.newBuilder().uri(uri)
                            .timeout(java.time.Duration.ofSeconds(10))
                            .PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(new byte[64 * 1024]))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, ok.statusCode());
            assertEquals("ok", ok.body());
            assertEquals(1, upstreamHits.get());
            assertEquals(64 * 1024, upstreamBytes.get());
            assertEquals(64 * 1024 * 1024, RelayProxyService.MAX_BODY_BYTES);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition, long timeoutMs, String message) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError(message);
    }

    private static int freePort() throws java.io.IOException {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    /** 成功轉發 200 時，不印請求或回應 log，只留啟動／停止。 */
    @Test
    public void successful2xxForwardProducesNoForwardingLogs() throws Exception {
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = "ok".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        upstream.start();
        RelayProxyService service = new RelayProxyService();
        java.util.List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), "token", logs::add));
            logs.clear();
            java.net.http.HttpResponse<byte[]> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/heartbeat"))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200, response.statusCode());
            Thread.sleep(200);
            assertTrue("2xx 轉發不應印 log，實際：" + logs, logs.isEmpty());
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    /** 上游回非 2xx 時，要印一行含 IP、方法、路徑、狀態碼與位元組數的錯誤 log。 */
    @Test
    public void non2xxForwardLogsErrorLine() throws Exception {
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = "boom".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (java.io.OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        upstream.start();
        RelayProxyService service = new RelayProxyService();
        java.util.List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort,
                    "http://127.0.0.1:" + upstream.getAddress().getPort(), "token", logs::add));
            logs.clear();
            java.net.http.HttpResponse<byte[]> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/heartbeat"))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(500, response.statusCode());
            waitUntil(() -> logs.stream().anyMatch(line -> line.contains(" ← 500 (4 bytes)")),
                    3000, "等到非 2xx log，實際：" + logs);
            assertEquals(1, logs.size());
            String line = logs.get(0);
            assertTrue(line, line.contains("[中繼] "));
            assertTrue(line, line.contains(" POST /api/heartbeat ← 500 (4 bytes)"));
            assertFalse(line, line.contains("轉發失敗"));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    /** 上游連線失敗時，要印轉發失敗，不能沉默。 */
    @Test
    public void forwardingFailureLogsError() throws Exception {
        int closedPort = freePort();
        RelayProxyService service = new RelayProxyService();
        java.util.List<String> logs = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort, "http://127.0.0.1:" + closedPort, "token", logs::add));
            logs.clear();
            java.net.http.HttpResponse<byte[]> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/heartbeat"))
                            .timeout(java.time.Duration.ofSeconds(5))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(502, response.statusCode());
            waitUntil(() -> logs.stream().anyMatch(line -> line.contains("轉發失敗")),
                    3000, "等到轉發失敗 log，實際：" + logs);
        } finally {
            service.stop();
        }
    }

    @Test
    public void serviceTrimsTrailingSlash() {
        RelayProxyService service = new RelayProxyService();
        service.start(9998, "http://localhost:3000/", "token", null);
        assertEquals("http://localhost:3000", service.getTargetServerUrl());
        service.stop();
    }

    @Test
    public void allowlistAcceptsOfficialDriverAndChromiumUrls() {
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://cdn.playwright.dev/dbazure/download/playwright/builds/driver/playwright-1.49.0-win32_x64.zip")));
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://cdn.playwright.dev/dbazure/download/playwright/builds/chromium/1148/chromium-win64.zip")));
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://playwright.download.prss.microsoft.com/dbazure/download/playwright/builds/driver/playwright-1.49.0-mac-arm64.zip")));
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://playwright.azureedge.net/builds/driver/playwright-1.49.0-mac.zip")));
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://playwright.azureedge.net/builds/chromium/1148/chromium-win64.zip")));
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://repo1.maven.org/maven2/com/microsoft/playwright/driver-bundle/1.49.0/driver-bundle-1.49.0.jar")));
    }

    @Test
    public void allowlistRejectsOpenProxyTargets() {
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "http://cdn.playwright.dev/dbazure/download/playwright/builds/driver/x.zip")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://example.com/builds/driver/x.zip")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://cdn.playwright.dev.evil.com/dbazure/download/playwright/builds/driver/x.zip")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://repo1.maven.org/maven2/com/example/secret/1.0/secret.jar")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://user:pass@cdn.playwright.dev/dbazure/download/playwright/builds/driver/x.zip")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://cdn.playwright.dev:8443/dbazure/download/playwright/builds/driver/x.zip")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(URI.create(
                "https://cdn.playwright.dev/etc/passwd")));
        assertFalse(RelayProxyService.isAllowedPlaywrightDownload(null));
    }

    @Test
    public void parseTargetFromQueryAndPathStyle() {
        URI query = URI.create("http://127.0.0.1:8888/relay/playwright-driver?url="
                + URLEncoder.encode(
                        "https://cdn.playwright.dev/dbazure/download/playwright/builds/driver/playwright-1.49.0-win32_x64.zip",
                        StandardCharsets.UTF_8));
        assertEquals(
                "https://cdn.playwright.dev/dbazure/download/playwright/builds/driver/playwright-1.49.0-win32_x64.zip",
                RelayProxyService.parsePlaywrightDriverTarget(query).toString());

        URI pathStyle = URI.create(
                "http://127.0.0.1:8888/relay/playwright-driver/builds/chromium/1148/chromium-win64.zip");
        URI mapped = RelayProxyService.parsePlaywrightDriverTarget(pathStyle);
        assertEquals(
                CloudEndpointSettings.PLAYWRIGHT_DOWNLOAD_HOST + "/builds/chromium/1148/chromium-win64.zip",
                mapped.toString());
        assertTrue(RelayProxyService.isAllowedPlaywrightDownload(mapped));
    }

    @Test
    public void driverRelayAllowsGetAndStreamsContentLength() throws Exception {
        byte[] payload = "playwright-driver-bytes".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/builds/driver/foo.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        RelayProxyService service = new RelayProxyService();
        List<String> logs = new CopyOnWriteArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, logs);
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort() + "/builds/driver/foo.zip");
            HttpURLConnection connection = openRelay(relayPort, target, "GET");
            try {
                assertEquals(200, connection.getResponseCode());
                assertEquals("application/zip", connection.getContentType());
                assertEquals(String.valueOf(payload.length), connection.getHeaderField("Content-Length"));
                assertEquals("bytes", connection.getHeaderField("Accept-Ranges"));
                assertArrayEquals(payload, readAll(connection));
            } finally {
                connection.disconnect();
            }
            assertTrue(logs.toString(), logs.stream().anyMatch(line -> line.contains("開始代抓瀏覽器驅動")));
            // #1600 「代抓完成」是中繼把回應寫完、關掉輸出串流之後才記的，呼叫端讀完 body 時可能還沒記，輪詢等它。
            waitUntil(() -> logs.stream().anyMatch(line -> line.contains("代抓完成")
                    && line.contains("(" + payload.length + " bytes)")), 5000, "等到代抓完成 log，實際：" + logs);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void driverRelayForwardsRangeAndContentRange() throws Exception {
        byte[] payload = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/builds/driver/foo.zip", exchange -> {
            String range = exchange.getRequestHeaders().getFirst("Range");
            assertEquals("bytes=2-6", range);
            byte[] slice = "CDEFG".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().add("Content-Range", "bytes 2-6/" + payload.length);
            exchange.sendResponseHeaders(206, slice.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(slice);
            }
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, null);
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort() + "/builds/driver/foo.zip");
            HttpURLConnection connection = openRelay(relayPort, target, "GET");
            connection.setRequestProperty("Range", "bytes=2-6");
            try {
                assertEquals(206, connection.getResponseCode());
                assertEquals("bytes 2-6/26", connection.getHeaderField("Content-Range"));
                assertEquals("5", connection.getHeaderField("Content-Length"));
                assertArrayEquals("CDEFG".getBytes(StandardCharsets.UTF_8), readAll(connection));
            } finally {
                connection.disconnect();
            }
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void driverRelayHeadAndRangeDoNotThrowHeadersNotSent() throws Exception {
        byte[] payload = new byte[256];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) i;
        }
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/builds/driver/foo.zip", exchange -> {
            String method = exchange.getRequestMethod();
            String range = exchange.getRequestHeaders().getFirst("Range");
            exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(payload.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            if ("bytes=10-13".equals(range)) {
                exchange.getResponseHeaders().add("Content-Range", "bytes 10-13/" + payload.length);
                exchange.sendResponseHeaders(206, 4);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(payload, 10, 4);
                }
                return;
            }
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        RelayProxyService service = new RelayProxyService();
        List<String> logs = new CopyOnWriteArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, logs);
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort() + "/builds/driver/foo.zip");

            HttpURLConnection head = openRelay(relayPort, target, "HEAD");
            try {
                assertEquals(200, head.getResponseCode());
                assertEquals(String.valueOf(payload.length), head.getHeaderField("Content-Length"));
                assertEquals(-1, head.getInputStream().read());
            } finally {
                head.disconnect();
            }

            HttpURLConnection ranged = openRelay(relayPort, target, "GET");
            ranged.setRequestProperty("Range", "bytes=10-13");
            try {
                assertEquals(206, ranged.getResponseCode());
                assertEquals("bytes 10-13/256", ranged.getHeaderField("Content-Range"));
                assertArrayEquals(new byte[] {10, 11, 12, 13}, readAll(ranged));
            } finally {
                ranged.disconnect();
            }

            waitUntil(() -> logs.stream().anyMatch(line ->
                    line.contains("代抓完成") && line.contains("200") && line.contains("(0 bytes)")),
                    5000, "等到 HEAD 代抓完成 log，實際：" + logs);
            waitUntil(() -> logs.stream().anyMatch(line ->
                    line.contains("代抓完成") && line.contains("206") && line.contains("(4 bytes)")),
                    5000, "等到 Range 代抓完成 log，實際：" + logs);
            assertTrue(logs.toString(), logs.stream().noneMatch(line ->
                    line.contains("代抓失敗") || line.contains("response headers not sent yet")));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void driverRelayFollowsAllowlistedRedirect() throws Exception {
        byte[] payload = "redirected-driver".getBytes(StandardCharsets.UTF_8);
        int[] upstreamPort = new int[1];
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/builds/driver/start.zip", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    "http://127.0.0.1:" + upstreamPort[0] + "/builds/driver/final.zip");
            exchange.sendResponseHeaders(302, -1);
        });
        upstream.createContext("/builds/driver/final.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();
        upstreamPort[0] = upstream.getAddress().getPort();
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, null);
            URI target = URI.create("http://127.0.0.1:" + upstreamPort[0] + "/builds/driver/start.zip");
            HttpURLConnection connection = openRelay(relayPort, target, "GET");
            try {
                assertEquals(200, connection.getResponseCode());
                assertArrayEquals(payload, readAll(connection));
            } finally {
                connection.disconnect();
            }
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void driverRelayRejectsRedirectOutsideAllowlist() throws Exception {
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/builds/driver/start.zip", exchange -> {
            exchange.getResponseHeaders().add("Location", "https://example.com/secret.zip");
            exchange.sendResponseHeaders(302, -1);
        });
        RelayProxyService service = new RelayProxyService();
        List<String> logs = new CopyOnWriteArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, logs);
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort() + "/builds/driver/start.zip");
            HttpURLConnection connection = openRelay(relayPort, target, "GET");
            try {
                assertEquals(403, connection.getResponseCode());
                assertTrue(new String(readError(connection), StandardCharsets.UTF_8).contains("轉址不在允許清單"));
            } finally {
                connection.disconnect();
            }
            assertTrue(logs.toString(), logs.stream().anyMatch(line -> line.contains("轉址不在允許清單")));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void driverRelayRejectsDisallowedUrlAndNonGetMethods() throws Exception {
        int[] hits = {0};
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/builds/driver/foo.zip", exchange -> {
            hits[0]++;
            boolean head = "HEAD".equalsIgnoreCase(exchange.getRequestMethod());
            exchange.sendResponseHeaders(200, head ? -1 : 0);
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, null);
            HttpURLConnection forbidden = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + relayPort + "/relay/playwright-driver?url="
                            + URLEncoder.encode("https://example.com/secret.zip", StandardCharsets.UTF_8))
                    .toURL().openConnection();
            forbidden.setConnectTimeout(3000);
            forbidden.setReadTimeout(5000);
            try {
                assertEquals(403, forbidden.getResponseCode());
            } finally {
                forbidden.disconnect();
            }

            URI allowed = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort() + "/builds/driver/foo.zip");
            HttpURLConnection post = openRelay(relayPort, allowed, "POST");
            try {
                assertEquals(403, post.getResponseCode());
            } finally {
                post.disconnect();
            }

            HttpURLConnection head = openRelay(relayPort, allowed, "HEAD");
            try {
                assertEquals(200, head.getResponseCode());
                assertEquals(-1, head.getInputStream().read());
            } finally {
                head.disconnect();
            }
            assertEquals(1, hits[0]);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }


    @Test
    public void clientUpdateAllowlistAcceptsGithubReleaseAndRedirectHosts() throws Exception {
        assertTrue(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://github.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar")));
        assertTrue(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://github.com/p4774756/PunchClock/releases/latest/download/SysHelper.jar")));
        assertTrue(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://release-assets.githubusercontent.com/github-production-release-asset/123/SysHelper.jar")));
        assertTrue(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://objects.githubusercontent.com/github-production-release-asset/123/SysHelper.jar")));
    }

    @Test
    public void clientUpdateAllowlistRejectsOpenProxyTargets() {
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "http://github.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar")));
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://evil.example/SysHelper.jar")));
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://github.com.evil.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar")));
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://user:pass@github.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar")));
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(URI.create(
                "https://github.com:8443/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar")));
        assertFalse(RelayProxyService.isAllowedClientUpdateDownload(null));
    }

    @Test
    public void parseClientUpdateTargetReadsUrlQuery() {
        URI request = URI.create("http://127.0.0.1:8888/relay/client-update?url="
                + URLEncoder.encode(
                "https://github.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar",
                StandardCharsets.UTF_8));
        assertEquals(
                "https://github.com/p4774756/PunchClock/releases/download/v4.4.7/SysHelper.jar",
                RelayProxyService.parseClientUpdateTarget(request).toString());
        assertNull(RelayProxyService.parseClientUpdateTarget(
                URI.create("http://127.0.0.1:8888/relay/client-update")));
        assertNull(RelayProxyService.parseClientUpdateTarget(
                URI.create("http://127.0.0.1:8888/relay/client-update?url=")));
    }

    @Test
    public void clientUpdateRelayAllowsGetAndStreamsContentLength() throws Exception {
        byte[] payload = "sklbaby-update-bytes".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/releases/download/v4.4.7/SysHelper.jar", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        RelayProxyService service = new RelayProxyService();
        List<String> logs = new CopyOnWriteArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, logs);
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SysHelper.jar");
            HttpURLConnection connection = openClientUpdateRelay(relayPort, target, "GET");
            try {
                assertEquals(200, connection.getResponseCode());
                assertEquals(String.valueOf(payload.length), connection.getHeaderField("Content-Length"));
                assertArrayEquals(payload, readAll(connection));
            } finally {
                connection.disconnect();
            }
            assertTrue(logs.stream().anyMatch(line -> line.contains("開始代抓客戶端更新")));
            waitUntil(() -> logs.stream().anyMatch(line -> line.contains("代抓完成")),
                    5000, "等到代抓完成 log，實際：" + logs);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void clientUpdateRelayFollowsAllowlistedRedirect() throws Exception {
        byte[] payload = "redirected-update".getBytes(StandardCharsets.UTF_8);
        int[] finalHits = {0};
        com.sun.net.httpserver.HttpServer finalServer = startPathServer("/final/SysHelper.jar", exchange -> {
            finalHits[0]++;
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        com.sun.net.httpserver.HttpServer startServer = startPathServer("/releases/download/v4.4.7/SysHelper.jar", exchange -> {
            exchange.getResponseHeaders().set("Location",
                    "http://127.0.0.1:" + finalServer.getAddress().getPort() + "/final/SysHelper.jar");
            exchange.sendResponseHeaders(302, -1);
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, null);
            URI target = URI.create("http://127.0.0.1:" + startServer.getAddress().getPort()
                    + "/releases/download/v4.4.7/SysHelper.jar");
            HttpURLConnection connection = openClientUpdateRelay(relayPort, target, "GET");
            try {
                assertEquals(200, connection.getResponseCode());
                assertEquals(String.valueOf(payload.length), connection.getHeaderField("Content-Length"));
                assertArrayEquals(payload, readAll(connection));
            } finally {
                connection.disconnect();
            }
            assertEquals(1, finalHits[0]);
        } finally {
            service.stop();
            startServer.stop(0);
            finalServer.stop(0);
        }
    }

    @Test
    public void clientUpdateRelayRejectsRedirectOutsideAllowlist() throws Exception {
        com.sun.net.httpserver.HttpServer startServer = startPathServer("/releases/download/v4.4.7/SysHelper.jar", exchange -> {
            exchange.getResponseHeaders().set("Location", "https://evil.example/SysHelper.jar");
            exchange.sendResponseHeaders(302, -1);
        });
        RelayProxyService service = new RelayProxyService();
        List<String> logs = new CopyOnWriteArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, logs);
            URI target = URI.create("http://127.0.0.1:" + startServer.getAddress().getPort()
                    + "/releases/download/v4.4.7/SysHelper.jar");
            HttpURLConnection connection = openClientUpdateRelay(relayPort, target, "GET");
            try {
                assertEquals(403, connection.getResponseCode());
                String error = new String(readError(connection), StandardCharsets.UTF_8);
                assertTrue(error.contains("轉址不在允許清單"));
            } finally {
                connection.disconnect();
            }
            assertTrue(logs.stream().anyMatch(line -> line.contains("轉址不在允許清單")));
        } finally {
            service.stop();
            startServer.stop(0);
        }
    }

    @Test
    public void clientUpdateRelayRejectsMissingAndDisallowedUrlAndNonGetMethods() throws Exception {
        com.sun.net.httpserver.HttpServer upstream = startPathServer("/releases/download/v4.4.7/SysHelper.jar", exchange -> {
            byte[] payload = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        try {
            int relayPort = startRelay(service, null);

            HttpURLConnection missing = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + relayPort + "/relay/client-update")
                    .toURL().openConnection();
            missing.setConnectTimeout(3000);
            missing.setReadTimeout(5000);
            try {
                assertEquals(400, missing.getResponseCode());
                String error = new String(readError(missing), StandardCharsets.UTF_8);
                assertTrue(error.contains("缺少下載位址"));
            } finally {
                missing.disconnect();
            }

            HttpURLConnection forbidden = (HttpURLConnection) URI.create(
                    "http://127.0.0.1:" + relayPort + "/relay/client-update?url="
                            + URLEncoder.encode("https://example.com/secret.jar", StandardCharsets.UTF_8))
                    .toURL().openConnection();
            forbidden.setConnectTimeout(3000);
            forbidden.setReadTimeout(5000);
            try {
                assertEquals(403, forbidden.getResponseCode());
                String error = new String(readError(forbidden), StandardCharsets.UTF_8);
                assertTrue(error.contains("不在允許清單"));
            } finally {
                forbidden.disconnect();
            }

            URI allowed = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SysHelper.jar");
            HttpURLConnection post = openClientUpdateRelay(relayPort, allowed, "POST");
            try {
                assertEquals(403, post.getResponseCode());
            } finally {
                post.disconnect();
            }

            HttpURLConnection head = openClientUpdateRelay(relayPort, allowed, "HEAD");
            try {
                assertEquals(200, head.getResponseCode());
                assertEquals(-1, head.getInputStream().read());
            } finally {
                head.disconnect();
            }
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    /** 同事經中繼訂閱 SSE：事件要即時（逐段 flush）抵達，不能被 HttpServer 的 chunked 緩衝卡住。 */
    @Test
    public void relaysSseStreamIncrementallyAndPassesAuthAndQuery() throws Exception {
        FakeSseServer upstream = new FakeSseServer();
        upstream.handler = (ex, n) -> {
            FakeSseServer.startStream(ex);
            FakeSseServer.write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
            Thread.sleep(300);
            FakeSseServer.write(ex.getResponseBody(), "event: peer-message\ndata: {\"from\":\"a\"}\n\n");
            Thread.sleep(60_000);
        };
        RelayProxyService service = new RelayProxyService();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort, upstream.url(), "relay-token", null));
            java.net.http.HttpResponse<java.io.InputStream> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort
                                    + "/api/client/events?deviceId=colleague"))
                            .header("Accept", "text/event-stream")
                            .GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, response.statusCode());
            assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(response.body(), StandardCharsets.UTF_8));
            long start = System.nanoTime();
            java.util.concurrent.CompletableFuture<String> firstTwoEvents = java.util.concurrent.CompletableFuture
                    .supplyAsync(() -> {
                        try {
                            StringBuilder seen = new StringBuilder();
                            String line;
                            int blank = 0;
                            while (blank < 2 && (line = reader.readLine()) != null) {
                                seen.append(line).append('\n');
                                if (line.isEmpty()) {
                                    blank++;
                                }
                            }
                            return seen.toString();
                        } catch (java.io.IOException ex) {
                            return "ERR " + ex;
                        }
                    });
            String seen = firstTwoEvents.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(seen, seen.contains("event: hello"));
            assertTrue(seen, seen.contains("event: peer-message"));
            assertTrue("events must be flushed through the relay promptly",
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 4000);
            assertEquals("Bearer relay-token", upstream.authHeaders.get(0));
            assertTrue(upstream.queries.get(0), upstream.queries.get(0).contains("deviceId=colleague"));
            response.body().close();
        } finally {
            service.stop();
            upstream.close();
        }
    }

    /** SSE 長連線不能佔用一般轉發的 worker：開滿 SSE 之後心跳照樣能轉發。 */
    @Test
    public void sseStreamsDoNotStarveRegularRelayWorkers() throws Exception {
        FakeSseServer upstream = new FakeSseServer();
        RelayProxyService service = new RelayProxyService();
        java.util.List<java.io.InputStream> open = new java.util.ArrayList<>();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort, upstream.url(), "token", null));
            java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
            for (int i = 0; i < 10; i++) { // 比一般 worker 數（8）還多
                java.net.http.HttpResponse<java.io.InputStream> response = http.send(
                        java.net.http.HttpRequest.newBuilder()
                                .uri(java.net.URI.create("http://127.0.0.1:" + relayPort
                                        + "/api/client/events?deviceId=c" + i))
                                .header("Accept", "text/event-stream")
                                .GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofInputStream());
                assertEquals(200, response.statusCode());
                open.add(response.body());
            }
            java.net.http.HttpResponse<String> heartbeat = http.send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/heartbeat"))
                            .timeout(java.time.Duration.ofSeconds(5))
                            .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{}")).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200, heartbeat.statusCode());
        } finally {
            for (java.io.InputStream in : open) {
                in.close();
            }
            service.stop();
            upstream.close();
        }
    }

    /** 上游不支援 SSE（404）時照樣轉給同事端，讓它退回輪詢，不會卡住。 */
    @Test
    public void relaysNonSseUpstreamAnswerSoColleagueCanFallBack() throws Exception {
        FakeSseServer upstream = new FakeSseServer();
        upstream.handler = (ex, n) -> {
            byte[] body = "{\"message\":\"nope\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.sendResponseHeaders(404, body.length);
            ex.getResponseBody().write(body);
        };
        RelayProxyService service = new RelayProxyService();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort, upstream.url(), "token", null));
            java.net.http.HttpResponse<String> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/client/events?deviceId=x"))
                            .header("Accept", "text/event-stream")
                            .timeout(java.time.Duration.ofSeconds(5))
                            .GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(404, response.statusCode());
            assertTrue(response.body().contains("nope"));
        } finally {
            service.stop();
            upstream.close();
        }
    }

    /** 中繼停止時要結束所有 SSE 轉發執行緒，不能留著阻塞的串流。 */
    @Test
    public void stoppingRelayEndsSseForwardingThreads() throws Exception {
        FakeSseServer upstream = new FakeSseServer();
        RelayProxyService service = new RelayProxyService();
        try {
            int relayPort = freePort();
            assertTrue(service.start(relayPort, upstream.url(), "token", null));
            java.net.http.HttpResponse<java.io.InputStream> response = java.net.http.HttpClient.newHttpClient().send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + relayPort + "/api/client/events?deviceId=x"))
                            .header("Accept", "text/event-stream")
                            .GET().build(),
                    java.net.http.HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, response.statusCode());
            long deadline = System.currentTimeMillis() + 3000;
            while (relaySseThreads() == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertTrue(relaySseThreads() >= 1);
            service.stop();
            deadline = System.currentTimeMillis() + 3000;
            while (relaySseThreads() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(0, relaySseThreads());
        } finally {
            service.stop();
            upstream.close();
        }
    }

    private static long relaySseThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.isAlive() && t.getName().equals("relay-sse")).count();
    }

    private static int startRelay(RelayProxyService service, List<String> logs) throws Exception {
        int port = findFreePort();
        assertTrue(service.start(port, "http://127.0.0.1:9", "token", logs == null ? null : logs::add));
        return service.getPort();
    }

    private static com.sun.net.httpserver.HttpServer startPathServer(
            String path, com.sun.net.httpserver.HttpHandler handler) throws Exception {
        com.sun.net.httpserver.HttpServer server =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, handler);
        server.start();
        return server;
    }

    private static HttpURLConnection openRelay(int relayPort, URI target, String method) throws Exception {
        String url = "http://127.0.0.1:" + relayPort + "/relay/playwright-driver?url="
                + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8);
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(5000);
        connection.setRequestMethod(method);
        return connection;
    }

    private static HttpURLConnection openClientUpdateRelay(int relayPort, URI target, String method) throws Exception {
        String url = "http://127.0.0.1:" + relayPort + "/relay/client-update?url="
                + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8);
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(5000);
        connection.setRequestMethod(method);
        return connection;
    }

    private static byte[] readAll(HttpURLConnection connection) throws Exception {
        try (InputStream in = connection.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            in.transferTo(out);
            return out.toByteArray();
        }
    }

    private static byte[] readError(HttpURLConnection connection) throws Exception {
        try (InputStream in = connection.getErrorStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in != null) {
                in.transferTo(out);
            }
            return out.toByteArray();
        }
    }

    private static int findFreePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
