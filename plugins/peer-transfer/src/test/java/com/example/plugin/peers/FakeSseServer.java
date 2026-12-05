package com.example.plugin.peers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 測試用的迴圈（loopback）SSE 伺服器，同時可當 /api/heartbeat。 */
final class FakeSseServer implements AutoCloseable {

    interface SseHandler {
        /** n 從 1 開始（第幾條 SSE 連線）。 */
        void handle(HttpExchange exchange, int n) throws Exception;
    }

    final HttpServer server;
    final AtomicInteger sseConnections = new AtomicInteger();
    final AtomicInteger heartbeats = new AtomicInteger();
    final List<String> authHeaders = new CopyOnWriteArrayList<>();
    final List<String> queries = new CopyOnWriteArrayList<>();
    volatile SseHandler handler = (ex, n) -> {
        startStream(ex);
        write(ex.getResponseBody(), "event: hello\ndata: {}\n\n");
        Thread.sleep(60_000);
    };

    FakeSseServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "fake-sse");
            t.setDaemon(true);
            return t;
        }));
        server.createContext("/api/client/events", exchange -> {
            int n = sseConnections.incrementAndGet();
            authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            queries.add(String.valueOf(exchange.getRequestURI().getRawQuery()));
            try {
                handler.handle(exchange, n);
            } catch (Exception ignored) {
                // 客戶端斷線時寫入會失敗
            } finally {
                exchange.close();
            }
        });
        server.createContext("/api/heartbeat", exchange -> {
            exchange.getRequestBody().readAllBytes();
            heartbeats.incrementAndGet();
            byte[] body = "{\"success\":true,\"actions\":[],\"peers\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    static void startStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0L);
    }

    static void write(OutputStream os, String text) throws IOException {
        os.write(text.getBytes(StandardCharsets.UTF_8));
        os.flush();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
