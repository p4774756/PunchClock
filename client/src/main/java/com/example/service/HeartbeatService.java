package com.example.service;

import com.example.AppVersion;
import com.example.PeerFileRules;
import com.example.model.CheckInTask;
import com.google.gson.Gson;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 專責與 server 進行單向 HTTP POST 存活與多任務狀態上報。
 * 打卡結果存在任務的 lastResult 欄位，跟著一般心跳送；timeout 就等下次 30 秒心跳再帶一次。
 * 同事訊息見 {@link PeerMessageClient}，傳檔與直傳見 {@link PeerFileClient}，
 * 回應解析見 {@link HeartbeatResponseParser}。
 */
public class HeartbeatService implements HeartbeatEvents {

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    /** 單檔可達 400 MB，較慢網路需要比一般心跳更長的逾時。 */
    static final Duration FILE_TRANSFER_TIMEOUT = Duration.ofMinutes(30);
    /**
     * SSE 即時推送連線健康時的保底心跳間隔（秒）。須小於伺服器的離線判定
     * （目前 5 分鐘），留出網路延遲、排程抖動與短暫 SSE 重連的緩衝；
     * 心跳仍負責回報任務狀態、取走指令與訊息，SSE 只是讓這些事「更快發生」。
     * SSE 不通時仍走原本的 30 秒輪詢。
     */
    static final int SSE_HEALTHY_HEARTBEAT_SECONDS = 180;

    /** 本機沒網路時，多久看一次網卡有沒有回來（#1307；純本機查詢）。 */
    static final int NETWORK_WATCH_SECONDS = 5;

    /** 線上同事摘要（由心跳回應 peers[] 解析） */
    public static final class PeerInfo {
        public final String clientId;
        public final String status;
        public final String appVersion;
        public final int taskCount;
        public final int scheduledCount;
        public final String lastSeen;
        public final String statusText;
        /** 心跳 peers 帶回的自訂大頭照（Base64 URL）；空白表示沒有。 */
        public final String avatar;

        public PeerInfo(String clientId, String status, String appVersion,
                        int taskCount, int scheduledCount, String lastSeen, String statusText) {
            this(clientId, status, appVersion, taskCount, scheduledCount, lastSeen, statusText, "");
        }

        public PeerInfo(String clientId, String status, String appVersion,
                        int taskCount, int scheduledCount, String lastSeen, String statusText,
                        String avatar) {
            this.clientId = clientId;
            this.status = status != null ? status : "UNKNOWN";
            this.appVersion = appVersion != null ? appVersion : "";
            this.taskCount = taskCount;
            this.scheduledCount = scheduledCount;
            this.lastSeen = lastSeen != null ? lastSeen : "";
            this.statusText = statusText != null ? statusText : "";
            this.avatar = avatar != null ? avatar.trim() : "";
        }
    }

    /** 心跳回應裡的桌面端更新通知。path 只接受伺服器上的固定下載路徑。 */
    public static final class UpdateNotice {
        public final String version;
        public final String sourceDigest;
        /** 伺服器上那份桌面端的建置（或 commit）時間，ISO-8601 UTC；沒帶為空字串。 */
        public final String releaseTime;
        public final String sha256;
        public final long size;
        public final String path;
        /** 比目前這份桌面端新的提交說明；舊伺服器沒帶時為空。 */
        public final List<String> changes;
        /** {@link #changes} 之外還有幾筆沒列出。 */
        public final int changesMore;
        /** 已整理好的跨版本（或單版）更新說明本文，不含「這次修改：」；舊伺服器沒帶時為空。 */
        public final String releaseNotes;

        public UpdateNotice(String version, String sourceDigest, String sha256, long size, String path) {
            this(version, sourceDigest, "", sha256, size, path);
        }

        public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                            long size, String path) {
            this(version, sourceDigest, releaseTime, sha256, size, path, List.of(), 0);
        }

        public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                            long size, String path, List<String> changes, int changesMore) {
            this(version, sourceDigest, releaseTime, sha256, size, path, changes, changesMore, "");
        }

        public UpdateNotice(String version, String sourceDigest, String releaseTime, String sha256,
                            long size, String path, List<String> changes, int changesMore, String releaseNotes) {
            this.version = version == null ? "" : version;
            this.sourceDigest = sourceDigest == null ? "" : sourceDigest;
            this.releaseTime = releaseTime == null ? "" : releaseTime;
            this.sha256 = sha256 == null ? "" : sha256;
            this.size = size;
            this.path = path == null ? "" : path;
            this.changes = changes == null || changes.isEmpty() ? List.of() : List.copyOf(changes);
            this.changesMore = Math.max(0, changesMore);
            this.releaseNotes = releaseNotes == null ? "" : releaseNotes;
        }
    }

    /** 即時直傳的結果。對方不在線或伺服器不支援時不會改走暫存。 */
    public enum RelayOutcome { DELIVERED, FAILED, CANCELLED, UNSUPPORTED_SERVER, RECIPIENT_UNAVAILABLE }

    private volatile HttpClient httpClient;
    private final Gson gson = new Gson();
    private final PeerFileClient peerFiles = new PeerFileClient(this);
    private final PeerMessageClient peerMessages = new PeerMessageClient(this);
    private final HeartbeatResponseParser responses = new HeartbeatResponseParser(this);
    private ScheduledExecutorService scheduler;

    private String serverUrl = "";
    private String clientId = "company-worker";
    private String heartbeatToken = "punchclock-dev-secret";
    private String currentStatus = "ONLINE";
    private String message = null;
    private boolean isServiceActive = false;
    private boolean trustAllSsl = false;
    private volatile String avatarEncoded = "";
    private volatile String statusText = "";

    private Supplier<List<CheckInTask>> tasksProvider;
    private Consumer<String> commandListener;
    private Consumer<List<PeerInfo>> peersListener;
    private Consumer<UpdateNotice> updateListener;
    private final AtomicBoolean heartbeatInFlight = new AtomicBoolean(false);
    private final AtomicBoolean heartbeatPending = new AtomicBoolean(false);
    /** 上一發還在飛時又有人要送，完成後補一發，並把這些 callback 掛上去。 */
    private final List<Consumer<Boolean>> queuedHeartbeatCallbacks = new ArrayList<>();
    private final java.util.concurrent.atomic.AtomicLong heartbeatSeq = new java.util.concurrent.atomic.AtomicLong(0);
    private final HeartbeatFailurePolicy failurePolicy;
    private volatile ScheduledFuture<?> networkWatchTask;
    private Consumer<String> heartbeatLogger;
    private Consumer<Boolean> heartbeatStatusCallback;
    private volatile ScheduledFuture<?> nextHeartbeatTask;
    /** SSE 即時推送；連不上或被擋時自動沿用原本的輪詢。系統屬性 punchclock.sse=false 可關閉。 */
    private volatile boolean sseEnabled = !"false".equalsIgnoreCase(System.getProperty("punchclock.sse"));
    private volatile SseEventClient sseClient;
    private volatile boolean sseHealthy;
    private volatile SseEventClient.State lastLoggedSseState = SseEventClient.State.STOPPED;

    public void setCommandListener(Consumer<String> commandListener) {
        this.commandListener = commandListener;
    }

    public void setPeersListener(Consumer<List<PeerInfo>> peersListener) {
        this.peersListener = peersListener;
    }

    /** 每次心跳成功都會呼叫。沒有新版時傳 null。 */
    public void setUpdateListener(Consumer<UpdateNotice> updateListener) {
        this.updateListener = updateListener;
    }

    public void setTasksProvider(Supplier<List<CheckInTask>> tasksProvider) {
        this.tasksProvider = tasksProvider;
    }

    public HeartbeatService() {
        this(LocalNetworkProbe.system());
    }

    /** 供單元測試注入「本機有沒有網路」的判斷。 */
    HeartbeatService(LocalNetworkProbe network) {
        this.httpClient = buildHttpClient(false);
        this.failurePolicy = new HeartbeatFailurePolicy(java.time.Clock.systemDefaultZone(), network);
    }

    /**
     * 是否信任所有 SSL 憑證（僅建議本機除錯；預設 false）
     */
    public synchronized void setTrustAllSsl(boolean trustAllSsl) {
        if (this.trustAllSsl == trustAllSsl && httpClient != null) {
            return;
        }
        this.trustAllSsl = trustAllSsl;
        this.httpClient = buildHttpClient(trustAllSsl);
        restartSse();
    }

    public boolean isTrustAllSsl() {
        return trustAllSsl;
    }

    static HttpClient buildHttpClient(boolean trustAllSsl) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(CONNECT_TIMEOUT);

        if (trustAllSsl) {
            SSLContext sc = trustAllSslContext();
            if (sc != null) {
                builder.sslContext(sc);
            }
        }

        return builder.build();
    }

    /** 不驗證憑證的 SSLContext（公司 SSL 攔截除錯用）；初始化失敗回 null。 */
    static SSLContext trustAllSslContext() {
        try {
            TrustManager[] trustAllCerts = new TrustManager[]{
                new X509TrustManager() {
                    public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                    public void checkServerTrusted(X509Certificate[] certs, String authType) {}
                }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAllCerts, new java.security.SecureRandom());
            return sc;
        } catch (Exception e) {
            System.err.println("初始化 SSL 繞過失敗: " + e.getMessage());
            return null;
        }
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String newClientId) {
        String normalized = PeerFileRules.normalizeClientId(newClientId);
        if (!normalized.isEmpty()) {
            boolean changed = !normalized.equals(this.clientId);
            this.clientId = normalized;
            if (changed) {
                restartSse();
            }
        }
    }

    public void setHeartbeatToken(String token) {
        if (token != null && !token.trim().isEmpty()) {
            boolean changed = !token.trim().equals(this.heartbeatToken);
            this.heartbeatToken = token.trim();
            if (changed) {
                restartSse();
            }
        }
    }

    /** 是否啟用 SSE 即時推送（預設啟用）；關閉後完全走輪詢。 */
    public void setSseEnabled(boolean enabled) {
        this.sseEnabled = enabled;
        if (!enabled) {
            stopSse();
        } else if (isServiceActive && sseClient == null) {
            startSse();
        }
    }

    /** SSE 目前已連線且健康（心跳因此放慢為保底頻率）。 */
    public boolean isSseConnected() {
        SseEventClient client = sseClient;
        return client != null && client.isHealthy();
    }

    public void setAvatarEncoded(String encoded) {
        this.avatarEncoded = encoded != null ? encoded.trim() : "";
    }

    public String getAvatarEncoded() {
        return avatarEncoded;
    }

    public void setStatusText(String text) {
        this.statusText = PeerFileRules.sanitizeStatusText(text);
    }

    public String getStatusText() {
        return statusText;
    }

    /**
     * 啟動定期單向 HTTP POST 心跳
     */
    public void startHeartbeat(String serverUrl, Consumer<String> logger, Consumer<Boolean> statusCallback) {
        stopHeartbeat();

        if (serverUrl == null || serverUrl.isBlank()) {
            log(logger, "[警告] [HTTP POST 服務] 伺服器網址為空，未開啟連線。");
            return;
        }

        this.serverUrl = formatServerUrl(serverUrl);
        this.isServiceActive = true;

        String endpoint = this.serverUrl + "/api/heartbeat";
        log(logger, "[連線] [HTTP POST 服務] 啟動單向心跳上報 (純 HTTP POST)：" + endpoint
                + (trustAllSsl ? " [SSL 信任全部憑證]" : ""));

        scheduler = Executors.newScheduledThreadPool(1);
        this.heartbeatLogger = logger;
        this.heartbeatStatusCallback = statusCallback;
        failurePolicy.reset();

        sendPostHeartbeat(logger, statusCallback);
        startSse();
    }

    // ---- SSE 即時推送（失敗時沿用輪詢）----

    private synchronized void startSse() {
        if (!sseEnabled || !isServiceActive || sseClient != null) {
            return;
        }
        sseHealthy = false;
        lastLoggedSseState = SseEventClient.State.STOPPED;
        SseEventClient created = new SseEventClient(this, new SseEventClient.Listener() {
            @Override
            public void onEvents(List<SseEventClient.Event> events) {
                onSseEvents(events);
            }

            @Override
            public void onStateChanged(SseEventClient.State state, String detail) {
                onSseState(state, detail);
            }
        });
        sseClient = created;
        created.start();
    }

    private synchronized void stopSse() {
        SseEventClient existing = sseClient;
        sseClient = null;
        sseHealthy = false;
        if (existing != null) {
            existing.stop();
        }
    }

    private void restartSse() {
        SseEventClient existing = sseClient;
        if (existing != null) {
            existing.restart();
        }
    }

    /** 伺服器提示有事：立刻同步一次（指令、訊息、直傳邀請、同事列表都由心跳回應取走，不重複實作）。 */
    private void onSseEvents(List<SseEventClient.Event> events) {
        if (!isServiceActive || events == null || events.isEmpty()) {
            return;
        }
        sendPostHeartbeat(heartbeatLogger, heartbeatStatusCallback);
    }

    private void onSseState(SseEventClient.State state, String detail) {
        boolean healthy = state == SseEventClient.State.CONNECTED;
        boolean wasHealthy = sseHealthy;
        sseHealthy = healthy;
        // 只在「健康 ↔ 不健康」與首次進入不支援時寫一行，重連失敗期間不洗版。
        SseEventClient.State previousLogged = lastLoggedSseState;
        if (healthy && !wasHealthy) {
            log(heartbeatLogger, "[即時] SSE 即時推送已連線，心跳改為每 "
                    + SSE_HEALTHY_HEARTBEAT_SECONDS + " 秒保底");
            lastLoggedSseState = state;
            // 補一次同步，涵蓋「上次輪詢到訂閱成功」之間可能漏掉的通知。
            if (isServiceActive) {
                sendPostHeartbeat(heartbeatLogger, heartbeatStatusCallback);
            }
        } else if (!healthy && wasHealthy) {
            if (!failurePolicy.isLocalNetworkUp()) {
                // #1307：本機沒網路時直接說明原因，網路回來會立刻重連，不必等退避。
                log(heartbeatLogger, "[即時] 本機無網路，SSE 暫停，等待網路恢復");
                startNetworkWatch();
            } else {
                log(heartbeatLogger, "[即時] SSE 已中斷，退回輪詢（" + (detail == null ? "" : detail) + "）");
            }
            lastLoggedSseState = state;
            rescheduleHeartbeatForPolling();
        } else if (!healthy && state != previousLogged
                && (state == SseEventClient.State.UNSUPPORTED)) {
            log(heartbeatLogger, "[即時] " + detail);
            lastLoggedSseState = state;
        }
    }

    /**
     * 下一次心跳的間隔：平常依失敗退避政策（正常 30 秒）；SSE 連線健康時放慢為保底頻率
     * （失敗退避期間仍取較長的那個），SSE 不健康立刻回到原本的輪詢頻率。
     */
    long nextHeartbeatDelaySeconds() {
        long delaySeconds = failurePolicy.currentIntervalSeconds();
        if (sseHealthy) {
            delaySeconds = Math.max(delaySeconds, SSE_HEALTHY_HEARTBEAT_SECONDS);
        }
        return delaySeconds;
    }

    /** SSE 不再健康時，若下一次心跳排得比輪詢間隔還晚，就提前。 */
    private void rescheduleHeartbeatForPolling() {
        if (!isServiceActive || scheduler == null || scheduler.isShutdown() || heartbeatInFlight.get()) {
            return;
        }
        ScheduledFuture<?> current = nextHeartbeatTask;
        long pollingDelay = nextHeartbeatDelaySeconds();
        if (current != null && current.getDelay(TimeUnit.SECONDS) > pollingDelay) {
            scheduleNextHeartbeat();
        }
    }

    /** 連線層失敗：寫日誌（依原因去重）；本機沒網路時開始盯網卡，網路一回來就立刻重連（#1307）。 */
    private void noteConnectionFailure(String detail, Consumer<String> logger) {
        failurePolicy.onConnectionFailure(detail).ifPresent(line -> log(logger, line));
        if (failurePolicy.isLocalNetworkOutage()) {
            startNetworkWatch();
        }
    }

    /** 本機是否正處於「沒網路」的斷線（供狀態列用小字說明，不彈窗）。 */
    public boolean isLocalNetworkOutage() {
        return isServiceActive && failurePolicy.isLocalNetworkOutage();
    }

    /**
     * 本機沒網路期間每 {@link #NETWORK_WATCH_SECONDS} 秒看一次網卡（純本機查詢，不對外連線）；
     * 網路回來就停止盯梢、略過退避立刻重連 SSE 與心跳。
     */
    private synchronized void startNetworkWatch() {
        if (!isServiceActive || scheduler == null || scheduler.isShutdown()) {
            return;
        }
        ScheduledFuture<?> existing = networkWatchTask;
        if (existing != null && !existing.isDone()) {
            return;
        }
        networkWatchTask = scheduler.scheduleWithFixedDelay(() -> {
            if (!isServiceActive) {
                cancelNetworkWatch();
                return;
            }
            if (failurePolicy.isLocalNetworkUp()) {
                cancelNetworkWatch();
                reconnectNow();
            }
        }, NETWORK_WATCH_SECONDS, NETWORK_WATCH_SECONDS, TimeUnit.SECONDS);
    }

    private synchronized void cancelNetworkWatch() {
        ScheduledFuture<?> task = networkWatchTask;
        networkWatchTask = null;
        if (task != null) {
            task.cancel(false);
        }
    }

    /** 網路恢復：不等下一輪退避，馬上重連 SSE 並送一次心跳。 */
    void reconnectNow() {
        if (!isServiceActive) {
            return;
        }
        ScheduledFuture<?> pending = nextHeartbeatTask;
        if (pending != null) {
            pending.cancel(false);
        }
        restartSse();
        sendPostHeartbeat(heartbeatLogger, heartbeatStatusCallback);
    }

    /**
     * 發送單向 HTTP POST 心跳請求
     */
    public void sendPostHeartbeat(Consumer<String> logger, Consumer<Boolean> statusCallback) {
        if (!isServiceActive || serverUrl.isBlank()) {
            if (statusCallback != null) statusCallback.accept(false);
            return;
        }

        if (!heartbeatInFlight.compareAndSet(false, true)) {
            heartbeatPending.set(true);
            if (statusCallback != null) {
                synchronized (queuedHeartbeatCallbacks) {
                    queuedHeartbeatCallbacks.add(statusCallback);
                }
            }
            return;
        }

        String endpoint = serverUrl + "/api/heartbeat";
        List<CheckInTask> tasks = tasksProvider != null ? tasksProvider.get() : Collections.emptyList();

        List<Map<String, Object>> tasksList = new ArrayList<>();
        for (CheckInTask t : tasks) {
            tasksList.add(toTaskPayload(t));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("clientId", clientId);
        payload.put("status", currentStatus);
        payload.put("message", message);
        payload.put("appVersion", AppVersion.VERSION);
        payload.put("appReleaseTime", AppVersion.RELEASE_TIME_ISO);
        payload.put("appSourceDigest", AppVersion.SOURCE_DIGEST);
        payload.put("tasks", tasksList);
        payload.put("heartbeatSeq", heartbeatSeq.incrementAndGet());
        payload.put("avatar", avatarEncoded == null ? "" : avatarEncoded);
        payload.put("statusText", statusText == null ? "" : statusText);
        payload.put("capabilities", List.of(PeerFileRules.CAPABILITY_RELAY));

        String jsonBody = gson.toJson(payload);

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + heartbeatToken)
                    .timeout(REQUEST_TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((response, ex) -> {
                        try {
                            if (ex != null) {
                                noteConnectionFailure(ex.getMessage(), logger);
                                if (statusCallback != null) statusCallback.accept(false);
                            } else if (response.statusCode() == 200) {
                                failurePolicy.onSuccess().ifPresent(line -> log(logger, line));
                                responses.parse(response.body(), logger);
                                if (statusCallback != null) statusCallback.accept(true);
                            } else {
                                int statusCode = response.statusCode();
                                failurePolicy.onHttpError(statusCode).ifPresent(line -> log(logger, line));
                                if (HeartbeatFailurePolicy.shouldLog401Hint(statusCode, false)) {
                                    log(logger, HeartbeatFailurePolicy.unauthorizedHintLine());
                                }
                                if (statusCallback != null) statusCallback.accept(false);
                            }
                        } finally {
                            finishHeartbeatSend(logger, statusCallback);
                        }
                    });
        } catch (Exception ex) {
            noteConnectionFailure(ex.getMessage(), logger);
            if (statusCallback != null) statusCallback.accept(false);
            finishHeartbeatSend(logger, statusCallback);
        }
    }

    static Map<String, Object> toTaskPayload(CheckInTask t) {
        Map<String, Object> taskMap = new LinkedHashMap<>();
        taskMap.put("id", t.getId());
        taskMap.put("name", t.getName());
        taskMap.put("targetUrl", t.getTargetUrl());
        taskMap.put("buttonId", t.getButtonId());
        taskMap.put("targetTime", t.getFormattedTargetTime());
        taskMap.put("actualTime", t.getFormattedActualTime());
        taskMap.put("useRandomOffset", t.isUseRandomOffset());
        taskMap.put("browserType", t.getBrowserType());
        taskMap.put("status", t.getStatus() != null ? t.getStatus().name() : "PENDING");
        taskMap.put("message", t.getResultMessage());
        if (t.getLastResultStatus() != null) {
            taskMap.put("lastResultStatus", t.getLastResultStatus().name());
            taskMap.put("lastResultMessage", t.getLastResultMessage());
        }
        return taskMap;
    }

    private void finishHeartbeatSend(Consumer<String> logger, Consumer<Boolean> statusCallback) {
        heartbeatInFlight.set(false);
        List<Consumer<Boolean>> queued;
        synchronized (queuedHeartbeatCallbacks) {
            queued = new ArrayList<>(queuedHeartbeatCallbacks);
            queuedHeartbeatCallbacks.clear();
        }
        if (!heartbeatPending.getAndSet(false)) {
            scheduleNextHeartbeat();
            return;
        }
        Consumer<Boolean> followUp = statusCallback;
        if (!queued.isEmpty()) {
            Consumer<Boolean> earlier = statusCallback;
            followUp = ok -> {
                if (earlier != null) earlier.accept(ok);
                for (Consumer<Boolean> callback : queued) {
                    callback.accept(ok);
                }
            };
        }
        sendPostHeartbeat(logger, followUp);
    }

    private void scheduleNextHeartbeat() {
        if (!isServiceActive || scheduler == null || scheduler.isShutdown()) {
            return;
        }
        ScheduledFuture<?> previous = nextHeartbeatTask;
        if (previous != null) {
            previous.cancel(false);
        }
        long delaySeconds = nextHeartbeatDelaySeconds();
        nextHeartbeatTask = scheduler.schedule(() -> {
            if (!isServiceActive) {
                return;
            }
            sendPostHeartbeat(heartbeatLogger, heartbeatStatusCallback);
        }, delaySeconds, TimeUnit.SECONDS);
    }

    /**
     * 使用 Gson 安全解析伺服器回應中的指令與同事列表
     * 協定：優先讀取 actions[]，並相容舊版單一 action 欄位；peers[] 為其他連線裝置
     */



    /** 供測試與心跳回應解析共用。格式不符時回 null。 */
    public static UpdateNotice parseUpdateNotice(String body) {
        return HeartbeatResponseParser.parseUpdateNotice(body);
    }

    public static String displayNameOf(List<Path> files) {
        if (files == null || files.isEmpty()) {
            return "檔案";
        }
        if (files.size() > 1) {
            return files.size() + " 個項目";
        }
        Path only = files.get(0);
        return only != null && only.getFileName() != null ? only.getFileName().toString() : "檔案";
    }


    static String describeTransferFailure(Throwable ex) {
        Throwable t = ex;
        while (t != null && t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t == null || t.getMessage() == null || t.getMessage().isBlank()
                ? String.valueOf(ex)
                : t.getMessage().trim();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("header parser received no bytes") || lower.contains("received no bytes")) {
            return "連線在伺服器回應前被關閉（常見：雲端記憶體不足崩潰、服務重啟或上傳中斷）。請看 Render log。"
                    + " 原始錯誤：" + msg;
        }
        return msg;
    }




    public void sendPeerMessage(String toClientId, String text, Consumer<String> logger, Consumer<Boolean> callback) {
        peerMessages.sendPeerMessage(toClientId, text, logger, callback);
    }

    public void sendPeerMessage(String toClientId, String text, String imageEncoded,
                                Consumer<String> logger, Consumer<Boolean> callback) {
        peerMessages.sendPeerMessage(toClientId, text, imageEncoded, logger, callback);
    }

    public void sendPeerFileRelay(String toClientId, Path file, Consumer<String> logger,
                                  TransferIo.Progress progress, Consumer<String> statusUpdate,
                                  TransferCancel cancel, Consumer<RelayOutcome> callback) {
        peerFiles.sendPeerFileRelay(toClientId, file, logger, progress, statusUpdate, cancel, callback);
    }

    public void sendPeerFileRelay(String toClientId, List<Path> files, Consumer<String> logger,
                                  TransferIo.Progress progress, Consumer<String> statusUpdate,
                                  TransferCancel cancel, Consumer<RelayOutcome> callback) {
        peerFiles.sendPeerFileRelay(toClientId, files, logger, progress, statusUpdate, cancel, callback);
    }

    public void receivePeerRelay(String relayId, Path destination, Consumer<String> logger,
                                 TransferIo.Progress progress, Consumer<String> statusUpdate,
                                 TransferCancel cancel, Consumer<Boolean> callback) {
        peerFiles.receivePeerRelay(relayId, destination, logger, progress, statusUpdate, cancel, callback);
    }

    public void declinePeerRelay(String relayId, Consumer<String> logger) {
        peerFiles.declinePeerRelay(relayId, logger);
    }

    public Path downloadClientUpdate(String path) throws IOException, InterruptedException {
        return peerFiles.downloadClientUpdate(path);
    }

    public Path downloadClientUpdate(String path, long expectedSize, TransferIo.Progress progress,
                                     TransferCancel cancel) throws IOException, InterruptedException {
        return peerFiles.downloadClientUpdate(path, expectedSize, progress, cancel);
    }

    /** @deprecated 僅供測試反射呼叫；請使用 {@link HeartbeatResponseParser} */
    @SuppressWarnings("unused")
    private void parseServerCommand(String body, Consumer<String> logger) {
        responses.parse(body, logger);
    }

    public void sendHeartbeat(Consumer<String> logger, Consumer<Boolean> statusCallback) {
        sendPostHeartbeat(logger, statusCallback);
    }

    public void updateStatus(String status, String message) {
        this.currentStatus = status;
        this.message = message;
    }

    public void stopHeartbeat() {
        this.isServiceActive = false;
        stopSse();
        cancelNetworkWatch();
        failurePolicy.reset();
        ScheduledFuture<?> pending = nextHeartbeatTask;
        nextHeartbeatTask = null;
        if (pending != null) {
            pending.cancel(false);
        }
        heartbeatInFlight.set(false);
        heartbeatPending.set(false);
        List<Consumer<Boolean>> abandoned;
        synchronized (queuedHeartbeatCallbacks) {
            abandoned = new ArrayList<>(queuedHeartbeatCallbacks);
            queuedHeartbeatCallbacks.clear();
        }
        for (Consumer<Boolean> callback : abandoned) {
            callback.accept(false);
        }
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
        }
    }

    private String formatServerUrl(String url) {
        String trimmed = url.trim();
        if (trimmed.endsWith("/")) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }


    @Override
    public HttpClient client() {
        return httpClient;
    }

    @Override
    public String url() {
        return serverUrl;
    }

    @Override
    public String workerId() {
        return clientId;
    }

    @Override
    public String token() {
        return heartbeatToken;
    }

    @Override
    public boolean active() {
        return isServiceActive;
    }

    @Override
    public String avatar() {
        return avatarEncoded;
    }

    @Override
    public Consumer<String> commandListener() {
        return commandListener;
    }

    @Override
    public Consumer<List<PeerInfo>> peersListener() {
        return peersListener;
    }

    @Override
    public Consumer<UpdateNotice> updateListener() {
        return updateListener;
    }

    @Override
    public void log(Consumer<String> logger, String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }
}
