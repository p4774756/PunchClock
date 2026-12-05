package com.example.plugin.aquarium;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

/**
 * #1405 共養缸的 SSE 串流客戶端（只為了看到潛水艇的駕駛狀態與在線人數）。
 * 只在分頁看得到、且有啟用連線時才連；斷線自動以退避重連；不彈窗、不發聲。
 * 事件回呼在背景執行緒，呼叫端自己轉回 Swing 事件緒。
 */
final class AquariumSubStream {

    interface Listener {
        void onEvent(String event, String data);

        void onConnection(boolean connected);
    }

    static final long IDLE_RECONNECT_MS = 20_000L;
    static final long BACKOFF_MIN_MS = 3_000L;
    static final long BACKOFF_MAX_MS = 30_000L;

    private final AquariumApi api;
    private final Listener listener;
    private volatile boolean stopped;
    private volatile InputStream current;
    private volatile long lastActivity;
    private volatile boolean connected;
    private Thread thread;

    AquariumSubStream(AquariumApi api, Listener listener) {
        this.api = api;
        this.listener = listener;
    }

    AquariumApi api() {
        return api;
    }

    synchronized void start() {
        if (thread != null) {
            return;
        }
        thread = new Thread(this::run, "pixel-aquarium-sse");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        stopped = true;
        closeCurrent();
        Thread t;
        synchronized (this) {
            t = thread;
        }
        if (t != null) {
            t.interrupt();
        }
    }

    boolean isConnected() {
        return connected;
    }

    /** 太久沒收到任何位元組（伺服器每 5 秒會送 keepalive）就切掉重連。 */
    void checkIdle(long nowMs) {
        if (connected && nowMs - lastActivity > IDLE_RECONNECT_MS) {
            closeCurrent();
        }
    }

    private void closeCurrent() {
        InputStream in = current;
        if (in != null) {
            try {
                in.close();
            } catch (IOException ignored) {
                // 關閉失敗不用管
            }
        }
    }

    private void run() {
        long backoff = BACKOFF_MIN_MS;
        while (!stopped) {
            long startedAt = System.currentTimeMillis();
            try {
                HttpResponse<InputStream> r = api.openStream();
                if (r.statusCode() != 200) {
                    r.body().close();
                    throw new IOException("HTTP " + r.statusCode());
                }
                current = r.body();
                lastActivity = System.currentTimeMillis();
                setConnected(true);
                readEvents(r.body());
            } catch (IOException | RuntimeException ignored) {
                // 安靜失敗，稍後重連
            } finally {
                closeCurrent();
                current = null;
                setConnected(false);
            }
            if (stopped) {
                break;
            }
            if (System.currentTimeMillis() - startedAt > 60_000L) {
                backoff = BACKOFF_MIN_MS;
            }
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                break;
            }
            backoff = Math.min(BACKOFF_MAX_MS, backoff * 2);
        }
    }

    private void setConnected(boolean value) {
        if (connected == value) {
            return;
        }
        connected = value;
        if (!stopped) {
            listener.onConnection(value);
        }
    }

    private void readEvents(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String event = "message";
        StringBuilder data = new StringBuilder();
        String line;
        while (!stopped && (line = reader.readLine()) != null) {
            lastActivity = System.currentTimeMillis();
            if (line.isEmpty()) {
                if (data.length() > 0) {
                    dispatch(event, data.toString());
                }
                event = "message";
                data.setLength(0);
            } else if (line.startsWith(":")) {
                continue;
            } else if (line.startsWith("event:")) {
                event = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                String v = line.substring(5);
                data.append(v.startsWith(" ") ? v.substring(1) : v);
            }
        }
    }

    private void dispatch(String event, String data) {
        if (!stopped) {
            listener.onEvent(event, data);
        }
    }
}
