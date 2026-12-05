package com.example.plugin.punch;

import com.example.service.*;

import org.junit.After;
import org.junit.Test;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlaywrightDriverRelayFallbackTest {

    @After
    public void resetHooks() {
        PlaywrightNodeSupport.setServerUrl("");
        PlaywrightNodeSupport.setSimulateDirectDownloadFailureForTests(false);
        PlaywrightNodeSupport.setTrustAllSsl(false);
        PlaywrightNodeSupport.clearStickyRelayPreferenceForTests();
        PlaywrightNodeSupport.resetDirectDownloadAttemptsForTests();
        RelayProxyService.setAllowLoopbackHttpForTests(false);
    }

    @Test
    public void downloadFallsBackToRelayAndReportsProgress() throws Exception {
        byte[] payload = new byte[64 * 1024];
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i & 0xff);
        }
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/builds/driver/foo.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();

        RelayProxyService relay = new RelayProxyService();
        List<String> logs = new ArrayList<>();
        LongAdder lastTransferred = new LongAdder();
        LongAdder lastTotal = new LongAdder();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        Path dest = Files.createTempFile("pw-relay-fallback-", ".zip");
        try {
            int relayPort = findFreePort();
            assertTrue(relay.start(relayPort, "http://127.0.0.1:9", "token", null));
            PlaywrightNodeSupport.setServerUrl("http://127.0.0.1:" + relay.getPort());
            PlaywrightNodeSupport.setSimulateDirectDownloadFailureForTests(true);

            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/builds/driver/foo.zip");
            PlaywrightNodeSupport.DownloadSession session = PlaywrightNodeSupport.DownloadSession.of(
                    logs::add, (transferred, total) -> {
                        lastTransferred.reset();
                        lastTransferred.add(transferred);
                        lastTotal.reset();
                        lastTotal.add(total);
                    }, null);
            PlaywrightNodeSupport.downloadToFile(target, dest, session);

            assertArrayEquals(payload, Files.readAllBytes(dest));
            assertEquals(payload.length, lastTransferred.intValue());
            assertEquals(payload.length, lastTotal.intValue());
            assertTrue(logs.toString(), logs.stream().anyMatch(
                    line -> line.contains("正在透過中繼 Proxy 下載瀏覽器驅動")));
        } finally {
            Files.deleteIfExists(dest);
            relay.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void chromiumArchiveUrlAlsoFallsBackToRelay() throws Exception {
        byte[] payload = "chromium-archive".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/builds/chromium/1148/chromium-win64.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();

        RelayProxyService relay = new RelayProxyService();
        List<String> logs = new ArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        Path dest = Files.createTempFile("pw-chromium-relay-", ".zip");
        try {
            int relayPort = findFreePort();
            assertTrue(relay.start(relayPort, "http://127.0.0.1:9", "token", null));
            PlaywrightNodeSupport.setServerUrl("http://127.0.0.1:" + relay.getPort());
            PlaywrightNodeSupport.setSimulateDirectDownloadFailureForTests(true);

            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/builds/chromium/1148/chromium-win64.zip");
            assertTrue(RelayProxyService.isAllowedPlaywrightDownload(target));
            PlaywrightNodeSupport.downloadToFile(
                    target, dest, PlaywrightNodeSupport.DownloadSession.of(logs::add, null, null));
            assertArrayEquals(payload, Files.readAllBytes(dest));
            assertTrue(logs.toString(), logs.stream().anyMatch(
                    line -> line.contains("正在透過中繼 Proxy 下載瀏覽器驅動")));
        } finally {
            Files.deleteIfExists(dest);
            relay.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void afterFirstDirectFailureLaterRangeRequestsSkipDirectAndDoNotSpamLogs() throws Exception {
        byte[] payload = "RANGE-PAYLOAD".getBytes(StandardCharsets.UTF_8);
        AtomicInteger upstreamHits = new AtomicInteger();
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/builds/driver/foo.zip", exchange -> {
            upstreamHits.incrementAndGet();
            String method = exchange.getRequestMethod();
            String range = exchange.getRequestHeaders().getFirst("Range");
            exchange.getResponseHeaders().add("Accept-Ranges", "bytes");
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            if ("HEAD".equalsIgnoreCase(method)) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(payload.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            if (range != null && range.startsWith("bytes=")) {
                String[] parts = range.substring("bytes=".length()).split("-", 2);
                int start = Integer.parseInt(parts[0]);
                int end = Integer.parseInt(parts[1]);
                int len = end - start + 1;
                exchange.getResponseHeaders().add("Content-Range",
                        "bytes " + start + "-" + end + "/" + payload.length);
                exchange.sendResponseHeaders(206, len);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(payload, start, len);
                }
                return;
            }
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();

        RelayProxyService relay = new RelayProxyService();
        List<String> logs = new ArrayList<>();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        PlaywrightNodeSupport.resetDirectDownloadAttemptsForTests();
        try {
            int relayPort = findFreePort();
            assertTrue(relay.start(relayPort, "http://127.0.0.1:9", "token", null));
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/builds/driver/foo.zip");
            PlaywrightNodeSupport.setServerUrl("http://127.0.0.1:" + relay.getPort());
            PlaywrightNodeSupport.setSimulateDirectDownloadFailureForTests(true);

            PlaywrightNodeSupport.runWithDownloadSessionForTests(
                    PlaywrightNodeSupport.DownloadSession.of(logs::add, null, null), session -> {
                HttpURLConnection head = PlaywrightNodeSupport.openFollowingRedirects(
                        target, "HEAD", null, 20_000, 60_000, session.cancel);
                try {
                    assertEquals(200, head.getResponseCode());
                    assertEquals(String.valueOf(payload.length), head.getHeaderField("Content-Length"));
                } finally {
                    head.disconnect();
                }

                HttpURLConnection first = PlaywrightNodeSupport.openFollowingRedirects(
                        target, "GET", "bytes=0-4", 20_000, 60_000, session.cancel);
                try {
                    assertEquals(206, first.getResponseCode());
                    assertArrayEquals("RANGE".getBytes(StandardCharsets.UTF_8), first.getInputStream().readAllBytes());
                } finally {
                    first.disconnect();
                }

                HttpURLConnection second = PlaywrightNodeSupport.openFollowingRedirects(
                        target, "GET", "bytes=5-7", 20_000, 60_000, session.cancel);
                try {
                    assertEquals(206, second.getResponseCode());
                    assertArrayEquals("-PA".getBytes(StandardCharsets.UTF_8), second.getInputStream().readAllBytes());
                } finally {
                    second.disconnect();
                }
            });

            assertEquals("HEAD + two Range GETs should reach the upstream via relay", 3, upstreamHits.get());
            assertEquals("direct should be attempted only once before sticky relay kicks in",
                    1, PlaywrightNodeSupport.directDownloadAttemptsForTests());
            long relayLogs = logs.stream()
                    .filter(line -> line.contains("正在透過中繼 Proxy 下載瀏覽器驅動"))
                    .count();
            assertEquals("relay fallback log should not spam on every Range chunk\n" + logs, 1, relayLogs);
        } finally {
            relay.stop();
            upstream.stop(0);
        }
    }

    @Test
    public void changingServerUrlResetsStickyRelayPreference() throws Exception {
        byte[] payload = "sticky-reset".getBytes(StandardCharsets.UTF_8);
        com.sun.net.httpserver.HttpServer upstream =
                com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/builds/driver/foo.zip", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/zip");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(payload);
            }
        });
        upstream.start();

        RelayProxyService relay = new RelayProxyService();
        RelayProxyService.setAllowLoopbackHttpForTests(true);
        PlaywrightNodeSupport.resetDirectDownloadAttemptsForTests();
        Path dest1 = Files.createTempFile("pw-sticky-1-", ".zip");
        Path dest2 = Files.createTempFile("pw-sticky-2-", ".zip");
        try {
            int relayPort = findFreePort();
            assertTrue(relay.start(relayPort, "http://127.0.0.1:9", "token", null));
            URI target = URI.create("http://127.0.0.1:" + upstream.getAddress().getPort()
                    + "/builds/driver/foo.zip");
            PlaywrightNodeSupport.setServerUrl("http://127.0.0.1:" + relay.getPort());
            PlaywrightNodeSupport.setSimulateDirectDownloadFailureForTests(true);

            PlaywrightNodeSupport.downloadToFile(
                    target, dest1, PlaywrightNodeSupport.DownloadSession.of(null, null, null));
            assertEquals(1, PlaywrightNodeSupport.directDownloadAttemptsForTests());
            assertArrayEquals(payload, Files.readAllBytes(dest1));

            PlaywrightNodeSupport.setServerUrl("");
            PlaywrightNodeSupport.setServerUrl("http://127.0.0.1:" + relay.getPort());
            PlaywrightNodeSupport.downloadToFile(
                    target, dest2, PlaywrightNodeSupport.DownloadSession.of(null, null, null));
            assertEquals("changing serverUrl must clear sticky and try direct again",
                    2, PlaywrightNodeSupport.directDownloadAttemptsForTests());
            assertArrayEquals(payload, Files.readAllBytes(dest2));
        } finally {
            Files.deleteIfExists(dest1);
            Files.deleteIfExists(dest2);
            relay.stop();
            upstream.stop(0);
        }
    }

    private static int findFreePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
