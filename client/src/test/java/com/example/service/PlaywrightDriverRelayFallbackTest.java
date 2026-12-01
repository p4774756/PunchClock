package com.example.service;

import org.junit.After;
import org.junit.Test;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    private static int findFreePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
