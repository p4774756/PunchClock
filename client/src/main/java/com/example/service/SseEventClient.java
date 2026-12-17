package com.example.service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 訂閱伺服器的 SSE 即時提示（{@code GET /api/client/events}）。
 * <p>
 * 設計重點（公司網路友善）：
 * <ul>
 *   <li>純 HTTP 長連線，沿用心跳的 {@link HttpClient}（含「信任所有 SSL」設定）與 Bearer 密鑰。</li>
 *   <li>收到伺服器的 {@code hello} 才算「健康」。若中間的 Proxy 把串流緩衝住（連線開了卻收不到資料），
 *       逾時就判定失敗，呼叫端維持原本的輪詢頻率，不會漏訊息。</li>
 *   <li>斷線自動重連：2、4、8、16、30 秒（上限）；連續多次連不上 hello 就降到每 5 分鐘試一次。
 *       伺服器回 404／405／501／406（或回的不是 text/event-stream）視為不支援，10 分鐘後再試。</li>
 *   <li>事件會做輕量防抖（同一批只通知一次），避免連發的訊息洗版。</li>
 *   <li>全部在自己的 daemon 執行緒上跑，不碰 EDT；{@link #stop()} 會關閉串流並結束執行緒。</li>
 * </ul>
 */
final class SseEventClient {

    enum State { STOPPED, CONNECTING, CONNECTED, RETRYING, UNSUPPORTED }

    /** 一則伺服器推來的事件（hello 與 keep-alive 不會出現在這裡）。 */
    static final class Event {
        final String name;
        final String data;

        Event(String name, String data) {
            this.name = name;
            this.data = data;
        }

        @Override
        public String toString() {
            return name + (data.isEmpty() ? "" : " " + data);
        }
    }

    interface Listener {
        /** 一批（防抖後）事件；在 SSE 內部執行緒呼叫，不可長時間阻塞。 */
        void onEvents(List<Event> events);

        /** 狀態改變；{@code detail} 為人看的原因（可為空）。 */
        void onStateChanged(State state, String detail);
    }

    /** 時間參數（測試可縮短）。 */
    static final class Timing {
        long backoffUnitMs = 1000L;
        long helloTimeoutMs = 15_000L;
        long idleTimeoutMs = 75_000L;
        long connectTimeoutMs = 30_000L;
        long debounceMs = 250L;
        long blockedRetryMs = TimeUnit.MINUTES.toMillis(5);
        long unsupportedRetryMs = TimeUnit.MINUTES.toMillis(10);
        int blockedAfterFailures = 6;
        long watchdogPeriodMs = 1000L;
    }

    static final int[] BACKOFF_STEPS = {2, 4, 8, 16, 30};
    static final String PATH = "/api/client/events";

    private enum Outcome { HEALTHY_END, NO_HELLO, UNSUPPORTED, REJECTED, HTTP_ERROR, IO_ERROR, STOPPED }

    private final HeartbeatEndpoint endpoint;
    private final Listener listener;
    private final Timing timing;
    private final Object wake = new Object();

    private volatile boolean running;
    private volatile State state = State.STOPPED;
    private volatile Thread loopThread;
    private volatile ScheduledExecutorService scheduler;
    private volatile InputStream currentBody;
    private volatile long connectedAtNanos;
    private volatile long lastActivityNanos;
    private volatile boolean helloSeen;
    private volatile String abortReason;
    /** 最近一次 401／403 被拒的說明（401 與 403 原因不同，分開寫）。 */
    private volatile String rejectedDetail = ServerRejectionText.sseRejectedDetail(401, null);
    private boolean restartRequested;

    private final Map<String, Event> pending = new LinkedHashMap<>();
    private boolean flushScheduled;

    SseEventClient(HeartbeatEndpoint endpoint, Listener listener) {
        this(endpoint, listener, new Timing());
    }

    SseEventClient(HeartbeatEndpoint endpoint, Listener listener, Timing timing) {
        this.endpoint = endpoint;
        this.listener = listener;
        this.timing = timing;
    }

    State state() {
        return state;
    }

    /** 已收到 hello 且連線還在：此時呼叫端可以放慢輪詢。 */
    boolean isHealthy() {
        return running && state == State.CONNECTED;
    }

    synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sse-events-timer");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::watchdog, timing.watchdogPeriodMs, timing.watchdogPeriodMs,
                TimeUnit.MILLISECONDS);
        Thread t = new Thread(this::runLoop, "sse-events");
        t.setDaemon(true);
        loopThread = t;
        t.start();
    }

    synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        closeCurrent("stopped");
        synchronized (wake) {
            wake.notifyAll();
        }
        Thread t = loopThread;
        loopThread = null;
        if (t != null) {
            t.interrupt();
        }
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) {
            s.shutdownNow();
        }
        synchronized (pending) {
            pending.clear();
            flushScheduled = false;
        }
        setState(State.STOPPED, "");
    }

    /** 裝置 ID、網址、密鑰或 SSL 設定改變：關掉現有連線並立刻（跳過退避）重連。 */
    void restart() {
        if (!running) {
            return;
        }
        synchronized (wake) {
            restartRequested = true;
            wake.notifyAll();
        }
        closeCurrent("restart");
    }

    // ---- loop ----

    private void runLoop() {
        int failures = 0;
        while (running) {
            Outcome outcome = connectOnce();
            if (!running) {
                break;
            }
            long delayMs;
            String detail;
            State next = State.RETRYING;
            boolean wasRestart;
            synchronized (wake) {
                wasRestart = restartRequested;
                restartRequested = false;
            }
            if (outcome == Outcome.HEALTHY_END) {
                failures = 0;
                delayMs = backoffMs(0);
                detail = "連線中斷，" + (delayMs / 1000) + " 秒後重連";
            } else if (outcome == Outcome.UNSUPPORTED || outcome == Outcome.REJECTED) {
                failures++;
                delayMs = timing.unsupportedRetryMs;
                next = State.UNSUPPORTED;
                detail = outcome == Outcome.UNSUPPORTED
                        ? "伺服器或中繼不支援 SSE，改用輪詢"
                        : rejectedDetail;
            } else {
                failures++;
                if (failures >= timing.blockedAfterFailures) {
                    delayMs = timing.blockedRetryMs;
                    detail = "SSE 連續失敗（可能被 Proxy 擋下或緩衝），改用輪詢，稍後再試";
                } else {
                    delayMs = backoffMs(failures - 1);
                    detail = "SSE 連線失敗，" + (delayMs / 1000) + " 秒後重試";
                }
            }
            if (wasRestart) {
                failures = 0;
                delayMs = 0;
            }
            setState(next, detail);
            if (!sleep(delayMs)) {
                if (!running) {
                    break;
                }
                failures = 0; // restart() 要求立刻重連
            }
        }
    }

    private long backoffMs(int index) {
        int i = Math.max(0, Math.min(index, BACKOFF_STEPS.length - 1));
        return BACKOFF_STEPS[i] * timing.backoffUnitMs;
    }

    /** @return true 表示睡滿；false 表示被 stop／restart 叫醒。 */
    private boolean sleep(long ms) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms);
        synchronized (wake) {
            while (running && !restartRequested) {
                long leftMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (leftMs <= 0) {
                    return true;
                }
                try {
                    wake.wait(leftMs);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            restartRequested = false;
            return false;
        }
    }

    private Outcome connectOnce() {
        String base = endpoint.url();
        String deviceId = endpoint.workerId();
        if (base == null || base.isBlank() || deviceId == null || deviceId.isBlank()) {
            return Outcome.IO_ERROR;
        }
        setState(State.CONNECTING, "");
        helloSeen = false;
        abortReason = null;
        InputStream body = null;
        try {
            URI uri = URI.create(base + PATH + "?deviceId=" + URLEncoder.encode(deviceId, StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(timing.connectTimeoutMs))
                    .header("Accept", "text/event-stream")
                    .header("Cache-Control", "no-cache")
                    .header("Authorization", "Bearer " + endpoint.token())
                    .GET()
                    .build();
            HttpClient client = endpoint.client();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            body = response.body();
            int status = response.statusCode();
            if (!running) {
                return Outcome.STOPPED;
            }
            if (status == 401 || status == 403) {
                // 401 是密鑰／Token 不符；403 多半是裝置 ID 已屬於其他帳號，讀出伺服器說明分開寫
                rejectedDetail = ServerRejectionText.sseRejectedDetail(status, readBodyQuietly(body));
                return Outcome.REJECTED;
            }
            if (status == 404 || status == 405 || status == 406 || status == 501) {
                return Outcome.UNSUPPORTED;
            }
            if (status != 200) {
                return Outcome.HTTP_ERROR;
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("").toLowerCase();
            if (!contentType.startsWith("text/event-stream")) {
                return Outcome.UNSUPPORTED;
            }
            currentBody = body;
            synchronized (wake) {
                if (restartRequested) {
                    // 連線建立期間設定又變了：這條用的是舊設定，丟掉重連。
                    return Outcome.IO_ERROR;
                }
            }
            connectedAtNanos = System.nanoTime();
            lastActivityNanos = connectedAtNanos;
            readStream(body);
            if (!running) {
                return Outcome.STOPPED;
            }
            return helloSeen ? Outcome.HEALTHY_END : Outcome.NO_HELLO;
        } catch (IOException | RuntimeException ex) {
            if (!running) {
                return Outcome.STOPPED;
            }
            if (helloSeen) {
                return Outcome.HEALTHY_END;
            }
            return abortReason != null ? Outcome.NO_HELLO : Outcome.IO_ERROR;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Outcome.STOPPED;
        } finally {
            currentBody = null;
            if (body != null) {
                try {
                    body.close();
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
    }

    /** 讀錯誤回應內容（最多 4 KB）；讀不到回空字串。 */
    private static String readBodyQuietly(InputStream body) {
        if (body == null) {
            return "";
        }
        try {
            byte[] bytes = body.readNBytes(4096);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ex) {
            return "";
        }
    }

    /** 逐行解析（SSE 規格：空行結束一則事件；: 開頭是註解／keep-alive）。 */
    private void readStream(InputStream body) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
        String event = "message";
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        String line;
        while (running && (line = reader.readLine()) != null) {
            lastActivityNanos = System.nanoTime();
            if (line.isEmpty()) {
                if (hasData || !"message".equals(event)) {
                    dispatch(event, data.toString());
                }
                event = "message";
                data.setLength(0);
                hasData = false;
                continue;
            }
            if (line.charAt(0) == ':') {
                continue;
            }
            int colon = line.indexOf(':');
            String field = colon < 0 ? line : line.substring(0, colon);
            String value = colon < 0 ? "" : line.substring(colon + 1);
            if (value.startsWith(" ")) {
                value = value.substring(1);
            }
            switch (field) {
                case "event":
                    event = value.isEmpty() ? "message" : value;
                    break;
                case "data":
                    if (hasData) {
                        data.append('\n');
                    }
                    data.append(value);
                    hasData = true;
                    break;
                default:
                    // id / retry 等欄位用不到
                    break;
            }
        }
    }

    private void dispatch(String name, String data) {
        if ("hello".equals(name)) {
            if (!helloSeen) {
                helloSeen = true;
                setState(State.CONNECTED, "");
            }
            return;
        }
        if (!helloSeen) {
            // 沒打招呼就來的資料不可信（例如 Proxy 吐出的頁面），忽略。
            return;
        }
        ScheduledExecutorService s = scheduler;
        if (s == null) {
            return;
        }
        synchronized (pending) {
            pending.put(name, new Event(name, data));
            if (flushScheduled) {
                return;
            }
            flushScheduled = true;
        }
        try {
            s.schedule(this::flush, timing.debounceMs, TimeUnit.MILLISECONDS);
        } catch (RuntimeException rejected) {
            synchronized (pending) {
                flushScheduled = false;
            }
        }
    }

    private void flush() {
        List<Event> batch;
        synchronized (pending) {
            flushScheduled = false;
            if (pending.isEmpty() || !running) {
                pending.clear();
                return;
            }
            batch = new ArrayList<>(pending.values());
            pending.clear();
        }
        try {
            listener.onEvents(batch);
        } catch (RuntimeException ignored) {
            // 回呼出錯不能拖垮串流
        }
    }

    private void watchdog() {
        InputStream body = currentBody;
        if (body == null || !running) {
            return;
        }
        long now = System.nanoTime();
        if (!helloSeen && now - connectedAtNanos > TimeUnit.MILLISECONDS.toNanos(timing.helloTimeoutMs)) {
            abortReason = "no-hello";
            closeCurrent("no-hello");
        } else if (helloSeen && now - lastActivityNanos > TimeUnit.MILLISECONDS.toNanos(timing.idleTimeoutMs)) {
            abortReason = "idle";
            closeCurrent("idle");
        }
    }

    private void closeCurrent(String reason) {
        InputStream body = currentBody;
        if (body != null) {
            try {
                body.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private void setState(State next, String detail) {
        State previous = state;
        if (previous == next && (detail == null || detail.isEmpty())) {
            return;
        }
        state = next;
        try {
            listener.onStateChanged(next, detail == null ? "" : detail);
        } catch (RuntimeException ignored) {
            // ignore
        }
    }
}
