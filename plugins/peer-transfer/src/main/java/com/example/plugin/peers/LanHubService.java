package com.example.plugin.peers;

import com.example.ui.*;
import com.example.service.*;

import com.example.PeerFileRules;
import com.example.RelayStore;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * #1297 內網迷你伺服器（LAN Hub）：在這台電腦上提供 SysHelper 心跳、線上同事清單與文字／圖片訊息，
 * 同事把「Server 雲端網址」改成這台的區網網址就能用，全程不經外網。
 *
 * <p>安全與資源原則：
 * <ul>
 *   <li>預設關閉；只綁在一個區網 IPv4 位址（10.x／172.16-31.x／192.168.x），不綁 0.0.0.0。</li>
 *   <li>一定要 Token（不接受空白），比對用固定時間比較。</li>
 *   <li>不主動掃描、不廣播，只被動聽一個 TCP 埠。</li>
 *   <li>所有資料只在記憶體：同事清單逾時自動清掉、訊息佇列有上限；停止時全部清空並立刻釋放埠。</li>
 *   <li>可與中繼 Proxy 同時啟用（埠號不同、各用各的執行緒）。</li>
 * </ul>
 * SSE 即時提示（GET /api/client/events）：與正式 Server 同協定，只推「提示」（hello、peer-message、peer-file、
 * friend-presence），內容仍由心跳取走；連線數有上限，停止時全部關閉。
 * 其餘未支援的路徑（例如 /api/peer/upload）回 404，桌面端會自動退回心跳輪詢。
 */
public class LanHubService {

    public static final int DEFAULT_PORT = LanHubSettings.DEFAULT_PORT;
    public static final int MIN_TOKEN_LENGTH = LanHubSettings.MIN_TOKEN_LENGTH;
    /** 同事多久沒心跳就從清單移除。 */
    public static final long CLIENT_EXPIRE_MS = 10 * 60 * 1000L;
    /** 多久沒心跳就顯示為離線（與雲端伺服器一致的概念）。 */
    public static final long OFFLINE_AFTER_MS = 90 * 1000L;
    public static final int MAX_BODY_BYTES = 12 * 1024 * 1024;
    public static final int MAX_PENDING_PER_CLIENT = 100;
    public static final int MAX_CLIENTS = 64;
    /** 直傳需要長輪詢，多留幾條執行緒。 */
    static final int RELAY_THREADS = 16;
    /** 只對最近 1 分鐘內有心跳的收件人發起直傳。 */
    static final long RELAY_RECIPIENT_FRESH_MS = 60_000L;
    public static final int MAX_TEXT_CHARS = 2000;
    public static final int MAX_AVATAR_CHARS = 200_000;
    public static final int MAX_IMAGE_CHARS = 9 * 1024 * 1024;
    /** SSE：全部連線上限、同一台裝置上限、keep-alive 秒數。 */
    public static final int MAX_SSE_TOTAL = 64;
    static final int MAX_SSE_PER_DEVICE = 3;
    public static final int SSE_KEEPALIVE_SECONDS = 25;

    private static final Pattern IMAGE_CHARS = Pattern.compile("^[A-Za-z0-9+/=_,:;.\\-]*$");
    private static final Gson GSON = new Gson();

    private final LongSupplier clock;
    private final Map<String, ClientInfo> clients = new ConcurrentHashMap<>();
    private HttpServer server;
    private ExecutorService executor;
    private volatile String token = "";
    private volatile RelayStore relays = new RelayStore();
    private volatile String bindAddress = "";
    private volatile int port;
    private Consumer<String> logger;
    private final List<SseConn> sseConns = new CopyOnWriteArrayList<>();
    private volatile ScheduledExecutorService sseTimer;
    private volatile int sseKeepAliveSeconds = SSE_KEEPALIVE_SECONDS;

    /** 一條 SSE 連線；所有寫入同步，寫失敗就關掉。 */
    private final class SseConn {
        final String deviceId;
        final HttpExchange ex;
        private final OutputStream out;
        private boolean closed;

        SseConn(String deviceId, HttpExchange ex) {
            this.deviceId = deviceId;
            this.ex = ex;
            this.out = ex.getResponseBody();
        }

        synchronized boolean write(String frame) {
            if (closed) {
                return false;
            }
            try {
                out.write(frame.getBytes(StandardCharsets.UTF_8));
                out.flush();
                return true;
            } catch (IOException | RuntimeException e) {
                close();
                return false;
            }
        }

        synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            sseConns.remove(this);
            try {
                ex.close();
            } catch (RuntimeException ignore) {
                // 已經關了
            }
        }
    }

    static final class ClientInfo {
        final String clientId;
        volatile String status = "ONLINE";
        volatile String appVersion = "";
        volatile String avatar = "";
        volatile String statusText = "";
        volatile int taskCount;
        volatile int scheduledCount;
        volatile long lastSeenMs;
        final Deque<String> pending = new ArrayDeque<>();
        volatile List<String> capabilities = new ArrayList<>();

        ClientInfo(String clientId) {
            this.clientId = clientId;
        }
    }

    public LanHubService() {
        this(System::currentTimeMillis);
    }

    LanHubService(LongSupplier clock) {
        this.clock = clock;
    }

    public static String generateToken() {
        return LanHubSettings.generateToken();
    }

    public static boolean isValidToken(String t) {
        return LanHubSettings.isValidToken(t);
    }

    public static int clampPort(int p) {
        return LanHubSettings.clampPort(p);
    }

    /** 是否為區網（私有）IPv4：10/8、172.16/12、192.168/16。 */
    public static boolean isLanAddress(InetAddress addr) {
        return addr instanceof Inet4Address && addr.isSiteLocalAddress() && !addr.isLoopbackAddress();
    }

    /** 找出這台電腦的區網 IPv4 位址（第一個）；找不到回空字串。 */
    public static String findLanAddress() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (ni.isLoopback() || !ni.isUp() || ni.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (isLanAddress(a)) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // 取不到網卡資訊就當作沒有區網
        }
        return "";
    }

    public synchronized boolean isRunning() {
        return server != null;
    }

    public int getPort() {
        return port;
    }

    public String getBindAddress() {
        return bindAddress;
    }

    /** 給同事貼上的網址，例如 http://192.168.1.5:17380。 */
    public String getShareUrl() {
        return isRunning() ? "http://" + bindAddress + ":" + port : "";
    }

    /** 自動找區網位址後啟動。 */
    public synchronized boolean start(int port, String token, Consumer<String> logger) {
        return start(findLanAddress(), port, token, logger, false);
    }

    /**
     * 啟動。address 必須是區網位址；allowLoopbackForTest 只給單元測試在沒有網卡的環境用。
     */
    synchronized boolean start(String address, int port, String token, Consumer<String> logger,
                               boolean allowLoopbackForTest) {
        stop();
        this.logger = logger;
        if (!isValidToken(token)) {
            log("[內網伺服器] 需要至少 " + MIN_TOKEN_LENGTH + " 個字元的 Token，未啟動");
            return false;
        }
        InetAddress addr;
        try {
            addr = address == null || address.isBlank() ? null : InetAddress.getByName(address);
        } catch (Exception ex) {
            addr = null;
        }
        boolean ok = addr != null && (isLanAddress(addr) || (allowLoopbackForTest && addr.isLoopbackAddress()));
        if (!ok) {
            log("[內網伺服器] 找不到區網位址（10.x／172.16-31.x／192.168.x），未啟動");
            return false;
        }
        try {
            int p = allowLoopbackForTest && port == 0 ? 0 : clampPort(port);
            HttpServer created = HttpServer.create(new InetSocketAddress(addr, p), 0);
            created.createContext("/", this::handle);
            executor = Executors.newFixedThreadPool(RELAY_THREADS, r -> {
                Thread t = new Thread(r, "lan-hub");
                t.setDaemon(true);
                return t;
            });
            created.setExecutor(executor);
            created.start();
            server = created;
            this.token = token;
            this.bindAddress = addr.getHostAddress();
            this.port = created.getAddress().getPort();
            log("[內網伺服器] 已啟動：" + getShareUrl());
            return true;
        } catch (IOException ex) {
            log("[內網伺服器] 無法聽埠 " + port + "：" + ex.getMessage());
            stop();
            return false;
        }
    }

    /**
     * 執行中更換 Token：舊 Bearer 立即失效，關閉 SSE 並清空暫存同事與直傳。
     * 不在日誌印出 Token 內容。
     */
    public synchronized void replaceToken(String newToken) {
        if (!isRunning() || !isValidToken(newToken)) {
            return;
        }
        this.token = newToken;
        closeAllSse();
        clients.clear();
        relays = new RelayStore();
    }

    /** 停止：立刻釋放埠、清空記憶體裡的同事與訊息。 */
    public synchronized void stop() {
        boolean was = server != null;
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        closeAllSse();
        clients.clear();
        relays = new RelayStore();
        token = "";
        if (was) {
            log("[內網伺服器] 已停止，清除暫存資料");
        }
    }

    /** 線上（未逾時）的同事數。 */
    public int onlineCount() {
        long now = clock.getAsLong();
        int n = 0;
        for (ClientInfo c : clients.values()) {
            if (now - c.lastSeenMs <= OFFLINE_AFTER_MS) {
                n++;
            }
        }
        return n;
    }

    void expireClients() {
        long now = clock.getAsLong();
        clients.values().removeIf(c -> now - c.lastSeenMs > CLIENT_EXPIRE_MS);
    }

    private void handle(HttpExchange ex) throws IOException {
        boolean keepOpen = false;
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (!authorized(ex)) {
                send(ex, 401, error("Token 不正確"));
                return;
            }
            if ("POST".equals(method) && "/api/heartbeat".equals(path)) {
                JsonObject body = readJson(ex);
                if (body == null) {
                    send(ex, 400, error("格式錯誤"));
                    return;
                }
                send(ex, 200, heartbeat(body));
                return;
            }
            if ("POST".equals(method) && "/api/peer/message".equals(path)) {
                JsonObject body = readJson(ex);
                if (body == null) {
                    send(ex, 400, error("格式錯誤"));
                    return;
                }
                int code = message(body);
                send(ex, code, code == 200 ? ok() : error(code == 404 ? "同事不在線上" : "訊息不合格"));
                return;
            }
            if (path.equals("/api/peer/relay") || path.startsWith("/api/peer/relay/")) {
                handleRelay(ex, path, method);
                return;
            }
            if ("GET".equals(method) && "/api/client/events".equals(path)) {
                keepOpen = openEvents(ex);
                return;
            }
            send(ex, 404, error("內網迷你伺服器尚未支援這個功能"));
        } catch (Exception e) {
            send(ex, 500, error("內部錯誤"));
        } finally {
            if (!keepOpen) {
                ex.close();
            }
        }
    }

    // ---- SSE 即時提示 ----

    /** 開一條事件串流；回傳 true 表示連線保持開著（由 SseConn 負責關）。 */
    private boolean openEvents(HttpExchange ex) throws IOException {
        String deviceId = cleanClientId(queryParams(ex).getOrDefault("deviceId", ""));
        if (deviceId.isEmpty()) {
            send(ex, 400, error("缺少 deviceId"));
            return false;
        }
        String accept = ex.getRequestHeaders().getFirst("Accept");
        if (accept == null || !accept.trim().equals("text/event-stream")) {
            send(ex, 406, error("請以 Accept: text/event-stream 連線"));
            return false;
        }
        synchronized (sseConns) {
            if (sseConns.size() >= MAX_SSE_TOTAL) {
                send(ex, 503, error("即時連線已滿，請改用輪詢"));
                return false;
            }
            ex.getResponseHeaders().set("Content-Type", "text/event-stream");
            ex.getResponseHeaders().set("Cache-Control", "no-cache");
            ex.getResponseHeaders().set("X-Accel-Buffering", "no");
            ex.sendResponseHeaders(200, 0);
            SseConn conn = new SseConn(deviceId, ex);
            sseConns.add(conn);
            List<SseConn> mine = new ArrayList<>();
            for (SseConn c : sseConns) {
                if (c.deviceId.equals(deviceId)) {
                    mine.add(c);
                }
            }
            for (int i = 0; i < mine.size() - MAX_SSE_PER_DEVICE; i++) {
                mine.get(i).close();
            }
            Map<String, Object> hello = new LinkedHashMap<>();
            hello.put("deviceId", deviceId);
            hello.put("pingSeconds", sseKeepAliveSeconds);
            hello.put("serverTime", clock.getAsLong());
            conn.write(frame("hello", GSON.toJson(hello)));
            ensureSseTimer();
        }
        return true;
    }

    private static String frame(String event, String json) {
        return "event: " + event + "\ndata: " + json + "\n\n";
    }

    private void ensureSseTimer() {
        if (sseTimer != null) {
            return;
        }
        ScheduledExecutorService t = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread th = new Thread(r, "lan-hub-sse");
            th.setDaemon(true);
            return th;
        });
        sseTimer = t;
        t.scheduleAtFixedRate(() -> {
            for (SseConn c : sseConns) {
                c.write(": ping\n\n");
            }
        }, sseKeepAliveSeconds, sseKeepAliveSeconds, TimeUnit.SECONDS);
    }

    /** 測試可縮短 keep-alive；要在第一條連線之前呼叫。 */
    void setSseKeepAliveSeconds(int seconds) {
        sseKeepAliveSeconds = Math.max(1, seconds);
    }

    int sseConnectionCount() {
        return sseConns.size();
    }

    /** 推提示給指定裝置的所有連線；沒連線就什麼都不做。 */
    private void publishEvent(String deviceId, String event, Map<String, Object> data) {
        if (sseConns.isEmpty()) {
            return;
        }
        String f = frame(event, GSON.toJson(data));
        for (SseConn c : sseConns) {
            if (c.deviceId.equals(deviceId)) {
                c.write(f);
            }
        }
    }

    private void broadcastEvent(String event, Map<String, Object> data, String exclude) {
        if (sseConns.isEmpty()) {
            return;
        }
        String f = frame(event, GSON.toJson(data));
        for (SseConn c : sseConns) {
            if (!c.deviceId.equals(exclude)) {
                c.write(f);
            }
        }
    }

    private synchronized void closeAllSse() {
        for (SseConn c : new ArrayList<>(sseConns)) {
            c.close();
        }
        sseConns.clear();
        ScheduledExecutorService t = sseTimer;
        sseTimer = null;
        if (t != null) {
            t.shutdownNow();
        }
    }

    // ---- 同事直傳（檔案只在記憶體轉手，沿用 RelayStore，與正式 Server 同協定） ----

    private static Map<String, String> queryParams(HttpExchange ex) {
        Map<String, String> out = new LinkedHashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            String k = i < 0 ? part : part.substring(0, i);
            String v = i < 0 ? "" : part.substring(i + 1);
            try {
                out.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8"));
            } catch (Exception ignore) {
                // 壞掉的參數直接略過
            }
        }
        return out;
    }

    private static long longParam(Map<String, String> q, String key, long fallback) {
        try {
            return Long.parseLong(q.getOrDefault(key, ""));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String requesterId(HttpExchange ex, Map<String, String> q) {
        String fromQuery = q.getOrDefault("clientId", "");
        if (!fromQuery.isBlank()) {
            return cleanClientId(fromQuery);
        }
        String header = ex.getRequestHeaders().getFirst("X-PunchClock-Client");
        if (header == null || header.isBlank()) {
            return "";
        }
        try {
            return cleanClientId(URLDecoder.decode(header.trim(), "UTF-8"));
        } catch (Exception e) {
            return cleanClientId(header.trim());
        }
    }

    private void handleRelay(HttpExchange ex, String path, String method) throws IOException {
        RelayStore store = relays;
        Map<String, String> q = queryParams(ex);
        String rest = path.length() > "/api/peer/relay".length() ? path.substring("/api/peer/relay/".length()) : "";
        if (rest.isEmpty()) {
            if ("POST".equals(method)) {
                relayBegin(ex, store);
                return;
            }
            send(ex, 404, error("不支援"));
            return;
        }
        String[] seg = rest.split("/");
        String relayId = seg[0];
        String action = seg.length > 1 ? seg[1] : "";
        String who = requesterId(ex, q);
        long waitMs = Math.max(0L, Math.min(PeerFileRules.RELAY_LONG_POLL_MS, longParam(q, "wait", 0L)));
        if (seg.length == 1 && "GET".equals(method)) {
            respondRelay(ex, store.await(relayId, who, longParam(q, "since", 0L), waitMs), who, null);
        } else if (seg.length == 1 && "DELETE".equals(method)) {
            respondRelay(ex, store.cancel(relayId, who), who, null);
        } else if ("accept".equals(action) && "POST".equals(method)) {
            respondRelay(ex, store.accept(relayId, who), who, null);
        } else if ("complete".equals(action) && "POST".equals(method)) {
            respondRelay(ex, store.complete(relayId, who), who, null);
        } else if ("chunk".equals(action) && "PUT".equals(method)) {
            long offset = longParam(q, "offset", -1L);
            if (offset < 0) {
                send(ex, 400, error("缺少 offset"));
                return;
            }
            String len = ex.getRequestHeaders().getFirst("Content-Length");
            if (len != null && len.matches("\\d+") && Long.parseLong(len) > RelayStore.MAX_CHUNK_BYTES) {
                send(ex, 413, error("分段超過上限"));
                return;
            }
            RelayStore.Result result;
            try (InputStream in = ex.getRequestBody()) {
                result = store.push(relayId, who, offset, in);
            } catch (IOException e) {
                result = store.await(relayId, who, Long.MAX_VALUE, 0L);
            }
            respondRelay(ex, result, who, null);
        } else if ("chunk".equals(action) && "GET".equals(method)) {
            long offset = longParam(q, "offset", -1L);
            if (offset < 0) {
                send(ex, 400, error("缺少 offset"));
                return;
            }
            RelayStore.ChunkResult chunk = store.take(relayId, who, offset, waitMs);
            if (chunk.status == RelayStore.ChunkResult.Status.NO_DATA) {
                ex.sendResponseHeaders(204, -1);
                return;
            }
            if (chunk.status != RelayStore.ChunkResult.Status.DATA) {
                respondRelay(ex, chunk.result, who, null);
                return;
            }
            ex.getResponseHeaders().set("Content-Type", "application/octet-stream");
            ex.getResponseHeaders().set("X-Relay-Offset", String.valueOf(chunk.offset));
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.getResponseHeaders().set("Cache-Control", "no-store");
            ex.sendResponseHeaders(200, chunk.data.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(chunk.data);
            }
        } else {
            send(ex, 404, error("不支援"));
        }
    }

    private void relayBegin(HttpExchange ex, RelayStore store) throws IOException {
        JsonObject body = readJson(ex);
        if (body == null) {
            send(ex, 400, error("請求格式錯誤"));
            return;
        }
        String from = cleanClientId(str(body, "fromClientId"));
        String to = cleanClientId(str(body, "toClientId"));
        ClientInfo target = clients.get(to);
        if (to.isEmpty() || from.isEmpty() || !clients.containsKey(from)) {
            send(ex, 400, error("缺少收件人或發送者"));
            return;
        }
        if (target == null || clock.getAsLong() - target.lastSeenMs > RELAY_RECIPIENT_FRESH_MS) {
            Map<String, Object> m = error("對方目前不在線，無法直傳");
            m.put("code", "RECIPIENT_OFFLINE");
            send(ex, 409, m);
            return;
        }
        if (!target.capabilities.contains(PeerFileRules.CAPABILITY_RELAY)) {
            Map<String, Object> m = error("對方的桌面端版本不支援直傳");
            m.put("code", "RECIPIENT_UNSUPPORTED");
            send(ex, 409, m);
            return;
        }
        long size = -1L;
        if (body.has("size") && body.get("size").isJsonPrimitive()) {
            try {
                size = body.get("size").getAsLong();
            } catch (NumberFormatException ignore) {
                size = -1L;
            }
        }
        RelayStore.Result result = store.begin(from, to, str(body, "filename"), str(body, "kind"), size);
        if (result.ok()) {
            String action = "RELAY|" + PeerFileRules.encodeName(result.fromClientId)
                    + "|" + result.relayId
                    + "|" + PeerFileRules.encodeName(result.filename)
                    + "|" + result.size
                    + "|" + PeerFileRules.normalizeKind(result.kind)
                    + "|" + clock.getAsLong();
            synchronized (target.pending) {
                while (target.pending.size() >= MAX_PENDING_PER_CLIENT) {
                    target.pending.pollFirst();
                }
                target.pending.addLast(action);
            }
            Map<String, Object> hint = new LinkedHashMap<>();
            hint.put("from", from);
            hint.put("relayId", result.relayId);
            publishEvent(to, "peer-file", hint);
            respondRelay(ex, result, from, "已通知對方，約 15 秒內會跳出接收提示");
            return;
        }
        respondRelay(ex, result, from, null);
    }

    private static void respondRelay(HttpExchange ex, RelayStore.Result result, String requester,
                                     String messageOverride) throws IOException {
        int status;
        switch (result.status) {
            case OK:
                status = 200;
                break;
            case CONFLICT:
                status = 409;
                break;
            case NOT_FOUND:
                status = 404;
                break;
            case FORBIDDEN:
                status = 403;
                break;
            case GONE:
                status = 410;
                break;
            case BUSY:
                status = 503;
                break;
            default:
                status = 400;
                break;
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", result.ok());
        response.put("message", messageOverride != null ? messageOverride : result.message);
        if (result.status == RelayStore.Result.Status.BUSY) {
            response.put("code", "BUSY");
        }
        response.putAll(result.view(requester));
        send(ex, status, response);
    }

    private boolean authorized(HttpExchange ex) {
        String header = ex.getRequestHeaders().getFirst("Authorization");
        String expected = token;
        if (header == null || expected.isEmpty() || !header.startsWith("Bearer ")) {
            return false;
        }
        byte[] a = header.substring(7).trim().getBytes(StandardCharsets.UTF_8);
        byte[] b = expected.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    private JsonObject readJson(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BODY_BYTES) {
                    return null;
                }
                out.write(buf, 0, n);
            }
            JsonElement el = JsonParser.parseString(out.toString(StandardCharsets.UTF_8));
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (RuntimeException parse) {
            return null;
        }
    }

    /** 處理一次心跳：更新自己的資料，回傳線上清單與排隊中的訊息。 */
    /** clientId 會放進「MSG|from|…」指令，不能含 | 或太長。 */
    static String cleanClientId(String raw) {
        String id = PeerFileRules.normalizeClientId(raw);
        return id.length() > 64 || id.indexOf('|') >= 0 || id.indexOf('\n') >= 0 ? "" : id;
    }

    Map<String, Object> heartbeat(JsonObject body) {
        expireClients();
        String id = cleanClientId(str(body, "clientId"));
        Map<String, Object> resp = new LinkedHashMap<>();
        if (id.isEmpty()) {
            resp.put("success", false);
            resp.put("message", "缺少 clientId");
            return resp;
        }
        ClientInfo c = clients.get(id);
        if (c == null) {
            if (clients.size() >= MAX_CLIENTS) {
                resp.put("success", false);
                resp.put("message", "同事數已達上限");
                return resp;
            }
            c = clients.computeIfAbsent(id, ClientInfo::new);
        }
        String status = str(body, "status");
        String prevStatus = c.status;
        boolean wasStale = c.lastSeenMs == 0 || clock.getAsLong() - c.lastSeenMs > OFFLINE_AFTER_MS;
        c.status = status.isEmpty() || "OFFLINE".equals(status) ? "ONLINE" : status;
        c.appVersion = limit(str(body, "appVersion"), 40);
        if (body.has("avatar")) {
            c.avatar = cleanImage(str(body, "avatar"), MAX_AVATAR_CHARS);
        }
        if (body.has("statusText")) {
            c.statusText = PeerFileRules.sanitizeStatusText(str(body, "statusText"));
        }
        int tasks = 0;
        int scheduled = 0;
        if (body.has("tasks") && body.get("tasks").isJsonArray()) {
            for (JsonElement t : body.getAsJsonArray("tasks")) {
                tasks++;
                if (t.isJsonObject() && "SCHEDULED".equals(str(t.getAsJsonObject(), "status"))) {
                    scheduled++;
                }
            }
        }
        c.taskCount = tasks;
        c.scheduledCount = scheduled;
        if (body.has("capabilities") && body.get("capabilities").isJsonArray()) {
            List<String> caps = new ArrayList<>();
            for (JsonElement e : body.getAsJsonArray("capabilities")) {
                if (e.isJsonPrimitive() && caps.size() < 8) {
                    caps.add(limit(e.getAsString(), 32));
                }
            }
            c.capabilities = caps;
        }
        c.lastSeenMs = clock.getAsLong();
        if (wasStale || !c.status.equals(prevStatus)) {
            Map<String, Object> hint = new LinkedHashMap<>();
            hint.put("clientId", id);
            hint.put("reason", wasStale ? "online" : "status");
            broadcastEvent("friend-presence", hint, id);
        }
        List<String> actions;
        synchronized (c.pending) {
            actions = new ArrayList<>(c.pending);
            c.pending.clear();
        }
        resp.put("success", true);
        resp.put("message", "Heartbeat acknowledged");
        resp.put("action", actions.isEmpty() ? "NONE" : actions.get(0));
        resp.put("actions", actions);
        resp.put("peers", peers(id));
        resp.put("ackTimestamp", Instant.ofEpochMilli(clock.getAsLong()).toString());
        return resp;
    }

    List<Map<String, Object>> peers(String exclude) {
        long now = clock.getAsLong();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ClientInfo c : clients.values()) {
            if (c.clientId.equals(exclude)) {
                continue;
            }
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("clientId", c.clientId);
            p.put("status", now - c.lastSeenMs > OFFLINE_AFTER_MS ? "OFFLINE" : c.status);
            p.put("appVersion", c.appVersion);
            p.put("taskCount", c.taskCount);
            p.put("scheduledCount", c.scheduledCount);
            p.put("lastSeen", Instant.ofEpochMilli(c.lastSeenMs).toString());
            if (!c.avatar.isEmpty()) {
                p.put("avatar", c.avatar);
            }
            if (!c.statusText.isEmpty()) {
                p.put("statusText", c.statusText);
            }
            out.add(p);
        }
        out.sort((a, b) -> String.valueOf(a.get("clientId")).compareTo(String.valueOf(b.get("clientId"))));
        return out;
    }

    /** 轉送文字／圖片訊息：放進收件人的佇列，下一次心跳取走。回傳 HTTP 狀態碼。 */
    int message(JsonObject body) {
        String from = cleanClientId(str(body, "fromClientId"));
        String to = cleanClientId(str(body, "toClientId"));
        String text = str(body, "text").trim();
        String image = cleanImage(str(body, "image"), MAX_IMAGE_CHARS);
        if (from.isEmpty() || to.isEmpty() || text.length() > MAX_TEXT_CHARS
                || (text.isEmpty() && image.isEmpty()) || !clients.containsKey(from)) {
            return 400;
        }
        ClientInfo target = clients.get(to);
        if (target == null || clock.getAsLong() - target.lastSeenMs > CLIENT_EXPIRE_MS) {
            return 404;
        }
        String avatar = cleanImage(str(body, "avatar"), MAX_AVATAR_CHARS);
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
        long now = clock.getAsLong();
        String action = image.isEmpty()
                ? "MSG|" + from + "|" + payload + "|" + now + (avatar.isEmpty() ? "" : "|" + avatar)
                : "MSGI|" + from + "|" + payload + "|" + now + "|" + avatar + "|" + image;
        synchronized (target.pending) {
            while (target.pending.size() >= MAX_PENDING_PER_CLIENT) {
                target.pending.pollFirst();
            }
            target.pending.addLast(action);
        }
        Map<String, Object> hint = new LinkedHashMap<>();
        hint.put("from", from);
        publishEvent(to, "peer-message", hint);
        return 200;
    }

    int pendingCount(String clientId) {
        ClientInfo c = clients.get(clientId);
        if (c == null) {
            return 0;
        }
        synchronized (c.pending) {
            return c.pending.size();
        }
    }

    long relayBufferedBytes() {
        return relays.bufferedBytes();
    }

    int clientCount() {
        return clients.size();
    }

    static String cleanImage(String raw, int max) {
        if (raw == null || raw.isEmpty() || raw.length() > max || raw.indexOf('|') >= 0) {
            return "";
        }
        return IMAGE_CHARS.matcher(raw).matches() ? raw : "";
    }

    private static String limit(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull() || !o.get(key).isJsonPrimitive()) {
            return "";
        }
        return o.get(key).getAsString();
    }

    private static Map<String, Object> ok() {
        return Collections.singletonMap("success", true);
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", message);
        return m;
    }

    private static void send(HttpExchange ex, int code, Object body) throws IOException {
        byte[] bytes = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void log(String msg) {
        Consumer<String> l = logger;
        if (l != null) {
            l.accept(msg);
        }
    }
}
