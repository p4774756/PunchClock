package com.example.service;

import com.example.ClientUpdatePolicy;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PeerFileClientRelayUpdateTest {

    private String previousHome;
    private Path tempHome;

    @After
    public void cleanup() {
        PeerFileClient.setSimulateDirectDownloadFailureForTests(false);
        RelayProxyService.setAllowLoopbackHttpForTests(false);
        restoreHome();
    }

    @Test
    public void toClientUpdateRelayUriEncodesAllowlistedTargetOnLanRelay() {
        URI target = URI.create("https://github.com/p4774756/PunchClock/releases/download/v4.4.7/SKLbaby.jar");
        URI relay = PeerFileClient.toClientUpdateRelayUri("http://10.20.242.120:8888/", target);
        assertNotNull(relay);
        assertEquals("http", relay.getScheme());
        assertEquals("10.20.242.120", relay.getHost());
        assertEquals(8888, relay.getPort());
        assertEquals(RelayProxyService.CLIENT_UPDATE_PATH, relay.getPath());
        assertEquals(target.toString(), java.net.URLDecoder.decode(
                relay.getRawQuery().substring("url=".length()), StandardCharsets.UTF_8));
    }

    @Test
    public void toClientUpdateRelayUriIgnoresCloudEndpointAndDisallowedTargets() {
        URI github = URI.create("https://github.com/p4774756/PunchClock/releases/download/v4.4.7/SKLbaby.jar");
        assertNull(PeerFileClient.toClientUpdateRelayUri("https://punchclock.onrender.com", github));
        assertNull(PeerFileClient.toClientUpdateRelayUri("http://10.20.242.120:8888",
                URI.create("https://evil.example/SKLbaby.jar")));
        assertNull(PeerFileClient.toClientUpdateRelayUri("", github));
    }

    @Test
    public void rejectsDisallowedUpdateUrlBeforeDownloading() throws Exception {
        useTempHome();
        PeerFileClient client = new PeerFileClient(new FakeEndpoint(
                HeartbeatService.buildHttpClient(false), "http://127.0.0.1:8888"));
        try {
            client.downloadClientUpdate("https://evil.example/SKLbaby.jar");
            fail("expected invalid update path");
        } catch (IOException ex) {
            assertEquals("更新路徑無效", ex.getMessage());
        }
    }

    @Test
    public void downloadsViaLanRelayWhenDirectWouldMissRequiredUserAgent() throws Exception {
        byte[] payload = "relayed-sklbaby-jar".getBytes(StandardCharsets.UTF_8);
        AtomicInteger relayHeaderHits = new AtomicInteger();
        com.sun.net.httpserver.HttpServer upstream = startJarServer(exchange -> {
            String ua = exchange.getRequestHeaders().getFirst("User-Agent");
            if (ua != null && ua.contains("SKLbaby-relay")) {
                relayHeaderHits.incrementAndGet();
                exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            } else {
                byte[] msg = "direct-not-allowed".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(403, msg.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(msg);
                }
            }
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        useTempHome();
        try {
            int relayPort = startRelay(service);
            URI jar = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SKLbaby.jar");
            PeerFileClient client = new PeerFileClient(new FakeEndpoint(
                    HeartbeatService.buildHttpClient(false), "http://127.0.0.1:" + relayPort));
            List<long[]> progress = new ArrayList<>();
            Path dest = client.downloadClientUpdate(jar.toString(), payload.length,
                    (transferred, total) -> progress.add(new long[]{transferred, total}), null);
            assertEquals("punchclock-client-next.jar", dest.getFileName().toString());
            assertArrayEquals(payload, Files.readAllBytes(dest));
            assertEquals(1, relayHeaderHits.get());
            assertFalse(progress.isEmpty());
            assertEquals(payload.length, progress.get(progress.size() - 1)[0]);
            assertEquals(payload.length, progress.get(progress.size() - 1)[1]);
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void fallsBackToRelayWhenDirectDownloadIsSimulatedToFail() throws Exception {
        byte[] payload = "fallback-sklbaby-jar".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream = startJarServer(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        PeerFileClient.setSimulateDirectDownloadFailureForTests(true);
        useTempHome();
        try {
            int relayPort = startRelay(service);
            URI jar = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SKLbaby.jar");
            PeerFileClient client = new PeerFileClient(new FakeEndpoint(
                    HeartbeatService.buildHttpClient(false), "http://127.0.0.1:" + relayPort));
            Path dest = client.downloadClientUpdate(jar.toString());
            assertArrayEquals(payload, Files.readAllBytes(dest));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void downloadsDirectlyWhenEndpointIsNotALanRelay() throws Exception {
        byte[] payload = "direct-sklbaby-jar".getBytes(StandardCharsets.UTF_8);
        AtomicInteger hits = new AtomicInteger();
        com.sun.net.httpserver.HttpServer upstream = startJarServer(exchange -> {
            hits.incrementAndGet();
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        useTempHome();
        try {
            URI jar = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SKLbaby.jar");
            PeerFileClient client = new PeerFileClient(new FakeEndpoint(
                    HeartbeatService.buildHttpClient(false), "https://punchclock.onrender.com"));
            Path dest = client.downloadClientUpdate(jar.toString(), payload.length, null, null);
            assertArrayEquals(payload, Files.readAllBytes(dest));
            assertEquals(1, hits.get());
        } finally {
            upstream.stop(0);
        }
    }

    @Test
    public void cancelDuringRelayDownloadThrowsCancelledException() throws Exception {
        byte[] payload = new byte[256 * 1024];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xff);
        }
        com.sun.net.httpserver.HttpServer upstream = startJarServer(exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/java-archive");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload, 0, 8 * 1024);
                out.flush();
                try {
                    Thread.sleep(400);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
                out.write(payload, 8 * 1024, payload.length - 8 * 1024);
            }
        });
        RelayProxyService service = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        useTempHome();
        try {
            int relayPort = startRelay(service);
            URI jar = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/releases/download/v4.4.7/SKLbaby.jar");
            PeerFileClient client = new PeerFileClient(new FakeEndpoint(
                    HeartbeatService.buildHttpClient(false), "http://127.0.0.1:" + relayPort));
            TransferCancel cancel = new TransferCancel();
            try {
                client.downloadClientUpdate(jar.toString(), payload.length, (transferred, total) -> {
                    if (transferred > 0) {
                        cancel.cancel();
                    }
                }, cancel);
                fail("expected cancel");
            } catch (TransferIo.CancelledException expected) {
                assertTrue(cancel.isCancelled());
            }
            Path part = ClientUpdateInstaller.updateDir().resolve("punchclock-client-next.jar.part");
            Path dest = ClientUpdateInstaller.updateDir().resolve("punchclock-client-next.jar");
            assertFalse(Files.exists(part));
            assertFalse(Files.exists(dest));
        } finally {
            service.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void officialGithubReleaseUrlIsStillAnAllowedSource() {
        assertTrue(PeerFileClient.isAllowedUpdateSource(
                ClientUpdatePolicy.GITHUB_JAR_DOWNLOAD_PREFIX + "v4.4.7/" + ClientUpdatePolicy.RELEASE_JAR_FILENAME));
        assertFalse(PeerFileClient.isAllowedUpdateSource("https://example.com/SKLbaby.jar"));
        assertFalse(PeerFileClient.isAllowedUpdateSource(""));
    }

    private void useTempHome() throws IOException {
        tempHome = Files.createTempDirectory("peerfile-client-update-home");
        previousHome = System.getProperty("user.home");
        System.setProperty("user.home", tempHome.toString());
    }

    private void restoreHome() {
        if (previousHome != null) {
            System.setProperty("user.home", previousHome);
            previousHome = null;
        }
        if (tempHome != null) {
            deleteRecursively(tempHome);
            tempHome = null;
        }
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try {
            Files.walk(root)
                    .sorted((a, b) -> b.getNameCount() - a.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (IOException ignored) {
        }
    }

    private static int startRelay(RelayProxyService service) throws Exception {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
            socket.setReuseAddress(true);
            int port = socket.getLocalPort();
            socket.close();
            assertTrue(service.start(port, "http://127.0.0.1:9", "token", null));
            return service.getPort();
        }
    }

    private static com.sun.net.httpserver.HttpServer startJarServer(
            com.sun.net.httpserver.HttpHandler handler) throws Exception {
        com.sun.net.httpserver.HttpServer server =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/releases/download/v4.4.7/SKLbaby.jar", handler);
        server.start();
        return server;
    }

    private static final class FakeEndpoint implements HeartbeatEndpoint {
        private final HttpClient client;
        private final String url;

        FakeEndpoint(HttpClient client, String url) {
            this.client = client;
            this.url = url;
        }

        @Override
        public HttpClient client() {
            return client;
        }

        @Override
        public String url() {
            return url;
        }

        @Override
        public String workerId() {
            return "test-worker";
        }

        @Override
        public String token() {
            return "token";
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
        public void log(Consumer<String> logger, String message) {
            if (logger != null) {
                logger.accept(message);
            }
        }
    }
}
