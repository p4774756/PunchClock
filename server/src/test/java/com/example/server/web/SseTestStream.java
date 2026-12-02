package com.example.server.web;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 測試用的最小 SSE 讀取器：背景執行緒把 event／comment 放進佇列。 */
final class SseTestStream implements AutoCloseable {

    static final class Item {
        final String event;
        final String data;

        Item(String event, String data) {
            this.event = event;
            this.data = data;
        }

        @Override
        public String toString() {
            return event + ":" + data;
        }
    }

    final int status;
    final String contentType;
    final BlockingQueue<Item> items = new LinkedBlockingQueue<>();
    private final InputStream body;
    private final Thread reader;
    private volatile boolean ended;

    private SseTestStream(HttpResponse<InputStream> response) {
        this.status = response.statusCode();
        this.contentType = response.headers().firstValue("Content-Type").orElse("");
        this.body = response.body();
        this.reader = new Thread(this::pump, "sse-test-reader");
        this.reader.setDaemon(true);
        this.reader.start();
    }

    static SseTestStream open(HttpClient http, String url, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "text/event-stream")
                .GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return new SseTestStream(http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream()));
    }

    private void pump() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String event = "message";
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isEmpty()) {
                    if (data.length() > 0) {
                        items.add(new Item(event, data.toString()));
                    }
                    event = "message";
                    data.setLength(0);
                } else if (line.startsWith(":")) {
                    items.add(new Item("(comment)", line.substring(1).trim()));
                } else if (line.startsWith("event:")) {
                    event = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    if (data.length() > 0) {
                        data.append('\n');
                    }
                    data.append(line.substring(5).trim());
                }
            }
        } catch (IOException ignored) {
            // 關閉或斷線
        } finally {
            ended = true;
        }
    }

    /** 等到指定事件（略過其他項目）；逾時回 null。 */
    Item await(String event, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) {
                return null;
            }
            Item item = items.poll(left, TimeUnit.MILLISECONDS);
            if (item == null) {
                return null;
            }
            if (event.equals(item.event)) {
                return item;
            }
        }
    }

    boolean hasEnded() {
        return ended;
    }

    @Override
    public void close() {
        try {
            body.close();
        } catch (IOException ignored) {
            // ignore
        }
    }
}
