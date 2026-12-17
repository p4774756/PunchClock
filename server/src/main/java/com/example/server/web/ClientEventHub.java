package com.example.server.web;

import com.example.PeerFileRules;
import com.google.gson.Gson;
import io.javalin.http.sse.SseClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 桌面端 SSE 連線登錄與即時推送。
 * <p>
 * 推的只是「提示」：桌面端收到後立刻跑一次既有的心跳同步（指令、同事列表、訊息、直傳邀請都還是由心跳回應取走），
 * 所以 SSE 斷線或被公司 Proxy 擋掉時，行為會退回原本的輪詢，不會漏資料。
 * <p>
 * 事件名稱：
 * <ul>
 *   <li>{@code peer-message}：有同事訊息排入該裝置佇列</li>
 *   <li>{@code peer-file}：有同事要直傳檔案給該裝置</li>
 *   <li>{@code device-action}：後台排入了取消排程／取消任務等指令</li>
 *   <li>{@code peer-update}：其他排入佇列的指令（未知種類）</li>
 *   <li>{@code friend-presence}：有同事上線／離線／換狀態（廣播給其他裝置）</li>
 * </ul>
 * 所有送出動作都在背景執行緒做，呼叫端（可能持有 ClientStore 鎖）不會被慢連線拖住。
 */
public final class ClientEventHub {

    public static final String EVENT_HELLO = "hello";
    public static final String EVENT_PEER_MESSAGE = "peer-message";
    public static final String EVENT_PEER_FILE = "peer-file";
    public static final String EVENT_PEER_UPDATE = "peer-update";
    public static final String EVENT_DEVICE_ACTION = "device-action";
    public static final String EVENT_FRIEND_PRESENCE = "friend-presence";

    public static final int KEEPALIVE_SECONDS = 25;
    /** 同一台裝置最多同時幾條連線；超過時關掉最舊的（重連時舊連線常還沒被偵測到斷線）。 */
    static final int MAX_PER_DEVICE = 3;
    /** 全站上限，避免被大量連線拖垮；超過時新連線回 503，桌面端自動退回輪詢。 */
    static final int MAX_TOTAL = 1000;

    private final Gson gson;
    private final Map<String, Set<Connection>> byDevice = new ConcurrentHashMap<>();
    private final AtomicInteger total = new AtomicInteger();
    private final ScheduledExecutorService keepAlive;
    private final ExecutorService dispatcher;
    private final int keepAliveSeconds;

    public ClientEventHub(Gson gson) {
        this(gson, KEEPALIVE_SECONDS);
    }

    /** 測試可縮短 keep-alive 間隔。 */
    ClientEventHub(Gson gson, int keepAliveSeconds) {
        this.gson = gson;
        this.keepAliveSeconds = Math.max(1, keepAliveSeconds);
        this.keepAlive = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sse-keepalive");
            t.setDaemon(true);
            return t;
        });
        this.dispatcher = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "sse-dispatch");
            t.setDaemon(true);
            return t;
        });
        this.keepAlive.scheduleAtFixedRate(this::pingAll, this.keepAliveSeconds, this.keepAliveSeconds, TimeUnit.SECONDS);
    }

    public int keepAliveSeconds() {
        return keepAliveSeconds;
    }

    public boolean hasCapacity() {
        return total.get() < MAX_TOTAL;
    }

    public int connectionCount() {
        return total.get();
    }

    public boolean isConnected(String deviceId) {
        Set<Connection> set = byDevice.get(PeerFileRules.normalizeClientId(deviceId));
        return set != null && !set.isEmpty();
    }

    /** 登錄一條新連線並送出 hello；連線關閉時自動移除。 */
    public void register(String deviceId, SseClient client) {
        String id = PeerFileRules.normalizeClientId(deviceId);
        Connection conn = new Connection(id, client);
        Set<Connection> set = byDevice.computeIfAbsent(id, k -> new CopyOnWriteArraySet<>());
        set.add(conn);
        total.incrementAndGet();
        client.onClose(() -> remove(conn));
        client.keepAlive();
        // 超過單裝置上限：關掉最舊的
        List<Connection> snapshot = new ArrayList<>(set);
        for (int i = 0; i < snapshot.size() - MAX_PER_DEVICE; i++) {
            snapshot.get(i).close();
        }
        Map<String, Object> hello = new LinkedHashMap<>();
        hello.put("deviceId", id);
        hello.put("pingSeconds", keepAliveSeconds);
        hello.put("serverTime", System.currentTimeMillis());
        conn.send(EVENT_HELLO, gson.toJson(hello));
    }

    /** 非同步推給指定裝置；沒有連線就什麼都不做。 */
    public void publish(String deviceId, String event, Map<String, Object> data) {
        String id = PeerFileRules.normalizeClientId(deviceId);
        Set<Connection> set = byDevice.get(id);
        if (set == null || set.isEmpty()) {
            return;
        }
        String json = gson.toJson(data == null ? Map.of() : data);
        runAsync(() -> {
            for (Connection conn : set) {
                conn.send(event, json);
            }
        });
    }

    /** 非同步推給所有連線中的裝置（可排除自己）。 */
    public void broadcast(String event, Map<String, Object> data, String excludeDeviceId) {
        if (total.get() == 0) {
            return;
        }
        String exclude = PeerFileRules.normalizeClientId(excludeDeviceId);
        String json = gson.toJson(data == null ? Map.of() : data);
        runAsync(() -> {
            for (Map.Entry<String, Set<Connection>> entry : byDevice.entrySet()) {
                if (entry.getKey().equals(exclude)) {
                    continue;
                }
                for (Connection conn : entry.getValue()) {
                    conn.send(event, json);
                }
            }
        });
    }

    /** ClientStore 排入指令時的對應：訊息、直傳邀請、後台取消指令。 */
    public void onActionQueued(String deviceId, String action) {
        if (action == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        String event;
        if (action.startsWith("MSG|") || action.startsWith("MSGI|")) {
            event = EVENT_PEER_MESSAGE;
            String[] parts = action.split("\\|", 3);
            if (parts.length > 1) {
                data.put("from", parts[1]);
            }
        } else if (action.startsWith("RELAY|")) {
            event = EVENT_PEER_FILE;
            String[] parts = action.split("\\|", -1);
            if (parts.length > 1) {
                data.put("from", PeerFileRules.decodeName(parts[1]));
            }
            if (parts.length > 2) {
                data.put("relayId", parts[2]);
            }
        } else if (action.equals("CANCEL_SCHEDULE") || action.startsWith("CANCEL_TASK:")) {
            event = EVENT_DEVICE_ACTION;
            data.put("action", action.startsWith("CANCEL_TASK:") ? "CANCEL_TASK" : "CANCEL_SCHEDULE");
        } else {
            event = EVENT_PEER_UPDATE;
        }
        publish(deviceId, event, data);
    }

    /** #1926 關掉這台裝置所有即時連線（帳號被停用或刪除）。 */
    public int disconnect(String deviceId) {
        Set<Connection> set = byDevice.get(PeerFileRules.normalizeClientId(deviceId));
        if (set == null) {
            return 0;
        }
        int closed = 0;
        for (Connection conn : new ArrayList<>(set)) {
            conn.close();
            closed++;
        }
        return closed;
    }

    /** 有人上線／離線／換狀態。{@code deviceId} 為空表示不特定（例如逾時監控標記離線）。 */
    public void friendPresenceChanged(String deviceId, String reason) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (deviceId != null && !deviceId.isEmpty()) {
            data.put("clientId", deviceId);
        }
        data.put("reason", reason);
        broadcast(EVENT_FRIEND_PRESENCE, data, deviceId);
    }

    public void shutdown() {
        keepAlive.shutdownNow();
        dispatcher.shutdownNow();
        for (Set<Connection> set : new ArrayList<>(byDevice.values())) {
            for (Connection conn : new ArrayList<>(set)) {
                conn.close();
            }
        }
        byDevice.clear();
    }

    private void runAsync(Runnable work) {
        try {
            dispatcher.execute(work);
        } catch (RejectedExecutionException ignored) {
            // 伺服器關閉中
        }
    }

    private void pingAll() {
        for (Set<Connection> set : byDevice.values()) {
            for (Connection conn : set) {
                conn.ping();
            }
        }
    }

    private void remove(Connection conn) {
        Set<Connection> set = byDevice.get(conn.deviceId);
        if (set != null && set.remove(conn)) {
            total.decrementAndGet();
            if (set.isEmpty()) {
                byDevice.remove(conn.deviceId, set);
            }
        }
    }

    private final class Connection {
        final String deviceId;
        private final SseClient client;

        Connection(String deviceId, SseClient client) {
            this.deviceId = deviceId;
            this.client = client;
        }

        synchronized void send(String event, String json) {
            if (client.terminated()) {
                remove(this);
                return;
            }
            try {
                client.sendEvent(event, json);
            } catch (RuntimeException ex) {
                close();
            }
        }

        synchronized void ping() {
            if (client.terminated()) {
                remove(this);
                return;
            }
            try {
                client.sendComment("ping");
            } catch (RuntimeException ex) {
                close();
            }
        }

        void close() {
            remove(this);
            try {
                client.close();
            } catch (RuntimeException ignored) {
                // 已關閉
            }
        }
    }
}
