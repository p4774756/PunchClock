package com.example.service;

import com.example.ClientUpdatePolicy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;

/**
 * 本機 HTTP 中繼 Proxy：讓同事透過你的電腦連到雲端 Server。
 * <p>
 * 同事把他的 PunchClock Server 網址設成 http://你的IP:port，
 * 本服務會將請求轉發到實際的雲端 Server。
 * <p>
 * 範例：
 * <ul>
 *   <li>你的電腦啟動中繼，監聽 0.0.0.0:8888</li>
 *   <li>同事把 Server 設成 http://192.168.1.100:8888</li>
 *   <li>同事的心跳 POST /api/heartbeat → 你的電腦 → 實際 Server</li>
 * </ul>
 */
public class RelayProxyService {

    public static final int DEFAULT_PORT = 8888;
    public static final String PLAYWRIGHT_DRIVER_PATH = "/relay/playwright-driver";
    public static final String CLIENT_UPDATE_PATH = "/relay/client-update";
    public static final int MIN_PORT = 1024;
    public static final int MAX_PORT = 65535;

    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(10);
    private static final int THREAD_POOL_SIZE = 8;
    /** 同事的 SSE 即時推送路徑；長連線串流，必須逐段 flush 轉發，且不可佔用一般轉發的 worker 執行緒。 */
    static final String SSE_EVENTS_PATH = "/api/client/events";
    /** 同時轉發的 SSE 串流上限；超過就回 503，該同事的桌面端會自動退回輪詢。 */
    static final int MAX_SSE_STREAMS = 32;
    static final int MAX_DRIVER_REDIRECTS = 8;
    private static final int DRIVER_CONNECT_TIMEOUT_MS = 20_000;
    private static final int DRIVER_READ_TIMEOUT_MS = 600_000;
    private static final int DRIVER_BUFFER = 8192;
    /**
     * 轉發請求 body 的上限。雲端本身的單一請求上限是 64 MB（ServerApp），單款雲端遊戲上傳最多 50 MB，
     * 所以取 64 MB：正常的中繼流量都放得過，又不會讓區網端用超大 body 把桌面端記憶體吃爆。
     */
    static final int MAX_BODY_BYTES = 64 * 1024 * 1024;
    private volatile int maxBodyBytes = MAX_BODY_BYTES;

    // 測試用：handler 跑在 HttpServer 執行緒池，不可用 ThreadLocal。
    private static volatile boolean allowLoopbackHttpForTests = false;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private HttpServer server;
    private ExecutorService executor;
    private ExecutorService sseExecutor;
    private final java.util.Set<InputStream> sseUpstreams = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.Semaphore sseSlots = new java.util.concurrent.Semaphore(MAX_SSE_STREAMS);
    private volatile HttpClient httpClient;
    private boolean trustAllSsl = false;

    private String targetServerUrl = "";
    private String heartbeatToken = "";
    private int port = DEFAULT_PORT;
    private Consumer<String> logger;

    public RelayProxyService() {
        this.httpClient = CloudHttp.buildHttpClient(false);
    }

    /** 與心跳共用「信任所有 SSL」設定；公司網路做 SSL 攔截時轉發才不會 PKIX 失敗。 */
    public synchronized void setTrustAllSsl(boolean trustAllSsl) {
        if (this.trustAllSsl == trustAllSsl) {
            return;
        }
        this.trustAllSsl = trustAllSsl;
        this.httpClient = CloudHttp.buildHttpClient(trustAllSsl);
    }

    public boolean isTrustAllSsl() {
        return trustAllSsl;
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getPort() {
        return port;
    }

    public String getTargetServerUrl() {
        return targetServerUrl;
    }

    /**
     * 啟動中繼 Proxy。
     *
     * @param port            監聽埠（建議 8888）
     * @param targetServerUrl 實際雲端 Server 網址（如 https://xxx.onrender.com）
     * @param heartbeatToken  認證 Token（用於轉發請求）
     * @param logger          日誌輸出
     * @return 啟動成功返回 true
     */
    public synchronized boolean start(int port, String targetServerUrl, String heartbeatToken, Consumer<String> logger) {
        if (running.get()) {
            log("[中繼] 已在執行中，先停止再重啟");
            stop();
        }

        this.port = clampPort(port);
        this.targetServerUrl = formatUrl(targetServerUrl);
        this.heartbeatToken = heartbeatToken != null ? heartbeatToken.trim() : "";
        this.logger = logger;

        if (this.targetServerUrl.isEmpty()) {
            log("[中繼] 未設定目標 Server 網址");
            return false;
        }

        try {
            executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE);
            sseExecutor = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "relay-sse");
                t.setDaemon(true);
                return t;
            });
            server = HttpServer.create(new InetSocketAddress("0.0.0.0", this.port), 0);
            server.setExecutor(executor);

            server.createContext(PLAYWRIGHT_DRIVER_PATH, new PlaywrightDriverRelayHandler());
            server.createContext(CLIENT_UPDATE_PATH, new ClientUpdateRelayHandler());
            server.createContext("/", new RelayHandler());

            server.start();
            running.set(true);

            log("[中繼] 已啟動本機中繼 Proxy");
            log("[中繼] 監聽：0.0.0.0:" + this.port);
            log("[中繼] 目標：" + this.targetServerUrl + (trustAllSsl ? " [SSL 信任全部憑證]" : ""));
            log("[中繼] 同事請把 Server 網址設成 http://你的IP:" + this.port);

            return true;
        } catch (Exception ex) {
            log("[中繼] 啟動失敗：" + ex.getMessage());
            stop();
            return false;
        }
    }

    public synchronized void stop() {
        running.set(false);

        // SSE 串流會一直阻塞在上游讀取，先關上游才能讓轉發執行緒結束。
        for (InputStream upstream : sseUpstreams) {
            try {
                upstream.close();
            } catch (IOException ignored) {
            }
        }
        sseUpstreams.clear();
        if (sseExecutor != null) {
            sseExecutor.shutdownNow();
            sseExecutor = null;
        }

        if (server != null) {
            try {
                server.stop(1);
            } catch (Exception ignored) {
            }
            server = null;
        }

        if (executor != null) {
            try {
                executor.shutdown();
                if (!executor.awaitTermination(3, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (Exception ignored) {
            }
            executor = null;
        }

        log("[中繼] 已停止本機中繼 Proxy");
    }

    /** 測試用：縮小 body 上限，不必真的送 64 MB。 */
    void setMaxBodyBytesForTests(int bytes) {
        this.maxBodyBytes = bytes;
    }

    private void rejectTooLarge(HttpExchange exchange, String clientIp, String method, String fullPath, int limit) {
        log("[中繼] " + clientIp + " " + method + " " + fullPath + " ← 413（請求內容超過上限 " + limit + " bytes）");
        new RelayHandler().sendError(exchange, 413, "請求內容過大");
        exchange.close();
    }

    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }

    /**
     * JDK 的 ConnectException 等常沒有訊息（{@code getMessage()} 為 null），
     * 改成「類別名稱（訊息）← 原因…」，才看得出是連線失敗、DNS、逾時還是 SSL。
     */
    static String describeFailure(Throwable ex) {
        if (ex == null) {
            return "未知錯誤";
        }
        StringBuilder sb = new StringBuilder();
        Throwable t = ex;
        int depth = 0;
        while (t != null && depth < 5) {
            if (depth > 0) {
                sb.append(" ← ");
            }
            sb.append(t.getClass().getSimpleName());
            String msg = t.getMessage();
            if (msg != null && !msg.isBlank()) {
                sb.append('（').append(msg.trim()).append('）');
            }
            Throwable next = t.getCause();
            if (next == t) {
                break;
            }
            t = next;
            depth++;
        }
        return sb.toString();
    }

    public static int clampPort(int port) {
        if (port < MIN_PORT) {
            return DEFAULT_PORT;
        }
        if (port > MAX_PORT) {
            return DEFAULT_PORT;
        }
        return port;
    }

    private static String formatUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        if (trimmed.endsWith("/")) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private class RelayHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getRawPath();
            String query = exchange.getRequestURI().getRawQuery();

            String fullPath = path + (query != null && !query.isEmpty() ? "?" + query : "");
            String targetUrl = targetServerUrl + fullPath;

            String clientIp = exchange.getRemoteAddress().getAddress().getHostAddress();

            if ("GET".equalsIgnoreCase(method) && SSE_EVENTS_PATH.equals(path)) {
                relaySse(exchange, targetUrl, fullPath, clientIp);
                return;
            }

            try {
                byte[] requestBody = new byte[0];
                if ("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method)) {
                    int limit = maxBodyBytes;
                    String declaredLength = exchange.getRequestHeaders().getFirst("Content-Length");
                    if (declaredLength != null && declaredLength.trim().matches("\\d+")
                            && Long.parseLong(declaredLength.trim()) > limit) {
                        rejectTooLarge(exchange, clientIp, method, fullPath, limit);
                        return;
                    }
                    try (InputStream is = exchange.getRequestBody()) {
                        // 最多讀到上限 +1 bytes，就能判斷是否超過；區網端塞超大 body 也不會把記憶體吃光。
                        requestBody = is.readNBytes(limit + 1);
                    }
                    if (requestBody.length > limit) {
                        rejectTooLarge(exchange, clientIp, method, fullPath, limit);
                        return;
                    }
                }

                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(targetUrl))
                        .timeout(REQUEST_TIMEOUT);

                copyRequestHeaders(exchange, builder);

                switch (method.toUpperCase()) {
                    case "GET":
                        builder.GET();
                        break;
                    case "POST":
                        builder.POST(HttpRequest.BodyPublishers.ofByteArray(requestBody));
                        break;
                    case "PUT":
                        builder.PUT(HttpRequest.BodyPublishers.ofByteArray(requestBody));
                        break;
                    case "DELETE":
                        builder.DELETE();
                        break;
                    case "PATCH":
                        builder.method("PATCH", HttpRequest.BodyPublishers.ofByteArray(requestBody));
                        break;
                    default:
                        builder.method(method, HttpRequest.BodyPublishers.noBody());
                }

                HttpResponse<InputStream> response = httpClient.send(
                        builder.build(), HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream in = response.body()) {
                    copyResponseHeaders(response, exchange);
                    int status = response.statusCode();
                    long declared = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
                    boolean noBody = "HEAD".equalsIgnoreCase(method) || status == 204 || status == 304
                            || (status >= 100 && status < 200) || declared == 0;
                    // HttpExchange：-1 = 沒有 body；0 = chunked（長度未知）；>0 = 固定長度。
                    // 上游用 chunked（沒有 Content-Length，例如心跳回應較大時）一定要走 chunked，
                    // 傳 -1 會讓 body 被丟掉並使後續寫入失敗（StreamClosedException）。
                    long sendLength = noBody ? -1L : (declared > 0 ? declared : 0L);
                    exchange.sendResponseHeaders(status, sendLength);
                    long copied = 0;
                    try (OutputStream os = exchange.getResponseBody()) {
                        if (!noBody) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) >= 0) {
                                os.write(buf, 0, n);
                                copied += n;
                            }
                        }
                    }
                    // 正常 2xx 轉發不印，避免同事心跳把 UI log 洗版；非 2xx 才記一行。
                    if (status < 200 || status >= 300) {
                        log("[中繼] " + clientIp + " " + method + " " + fullPath + " ← " + status + " (" + copied + " bytes)");
                    }
                }

            } catch (Exception ex) {
                String detail = describeFailure(ex);
                log("[中繼] 轉發失敗：" + detail + "（目標：" + targetUrl + "）");
                sendError(exchange, 502, "中繼失敗：" + detail);
            }
        }

        /**
         * 同事的 SSE 訂閱：不佔用一般轉發的 8 條 worker，改交給獨立執行緒池，
         * 逐段 flush 轉發（HttpServer 的 chunked 輸出不 flush 就會緩衝，事件會卡住）。
         * 超過上限或中繼停止中就回 503，同事端會自動退回輪詢。
         */
        private void relaySse(HttpExchange exchange, String targetUrl, String fullPath, String clientIp) {
            ExecutorService pool = sseExecutor;
            if (pool == null || !sseSlots.tryAcquire()) {
                sendError(exchange, 503, "即時連線已滿，請改用輪詢");
                return;
            }
            try {
                pool.execute(() -> {
                    try {
                        streamSse(exchange, targetUrl, fullPath, clientIp);
                    } finally {
                        sseSlots.release();
                    }
                });
            } catch (RuntimeException rejected) {
                sseSlots.release();
                sendError(exchange, 503, "中繼停止中");
            }
        }

        private void streamSse(HttpExchange exchange, String targetUrl, String fullPath, String clientIp) {
            InputStream upstream = null;
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create(targetUrl))
                        .timeout(Duration.ofSeconds(30))
                        .GET();
                copyRequestHeaders(exchange, builder);
                HttpResponse<InputStream> response = httpClient.send(
                        builder.build(), HttpResponse.BodyHandlers.ofInputStream());
                upstream = response.body();
                sseUpstreams.add(upstream);
                int status = response.statusCode();
                String contentType = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
                copyResponseHeaders(response, exchange);
                if (status != 200 || !contentType.startsWith("text/event-stream")) {
                    // 上游不是串流（401、404…）：照一般回應轉給同事端，由它判斷要不要退回輪詢。
                    byte[] body = upstream.readAllBytes();
                    exchange.sendResponseHeaders(status, body.length == 0 ? -1L : body.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        if (body.length > 0) {
                            os.write(body);
                        }
                    }
                    log("[中繼] " + clientIp + " GET " + fullPath + " ← " + status + "（非 SSE）");
                    return;
                }
                exchange.getResponseHeaders().set("Cache-Control", "no-cache");
                exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
                exchange.sendResponseHeaders(200, 0L);
                try (OutputStream os = exchange.getResponseBody()) {
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = upstream.read(buf)) >= 0) {
                        if (n == 0) {
                            continue;
                        }
                        os.write(buf, 0, n);
                        os.flush(); // 每一段都要送出，事件才會即時抵達
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (Exception ex) {
                // 同事端斷線（寫入失敗）或上游中斷：關掉兩邊即可，同事端會自己重連或退回輪詢。
                if (running.get() && !(ex instanceof IOException)) {
                    log("[中繼] SSE 轉發失敗：" + describeFailure(ex) + "（目標：" + targetUrl + "）");
                }
                try {
                    exchange.close();
                } catch (RuntimeException ignored) {
                }
            } finally {
                if (upstream != null) {
                    sseUpstreams.remove(upstream);
                    try {
                        upstream.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }

        private void copyRequestHeaders(HttpExchange exchange, HttpRequest.Builder builder) {
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType != null && !contentType.isBlank()) {
                builder.header("Content-Type", contentType);
            }

            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (auth != null && !auth.isBlank()) {
                builder.header("Authorization", auth);
            } else if (!heartbeatToken.isEmpty()) {
                builder.header("Authorization", "Bearer " + heartbeatToken);
            }

            String accept = exchange.getRequestHeaders().getFirst("Accept");
            if (accept != null && !accept.isBlank()) {
                builder.header("Accept", accept);
            }

            String clientHeader = exchange.getRequestHeaders().getFirst("X-PunchClock-Client");
            if (clientHeader != null && !clientHeader.isBlank() && isAsciiHeaderValue(clientHeader)) {
                builder.header("X-PunchClock-Client", clientHeader);
            }

            String clientIp = exchange.getRemoteAddress().getAddress().getHostAddress();
            String existingForwarded = exchange.getRequestHeaders().getFirst("X-Forwarded-For");
            if (existingForwarded != null && !existingForwarded.isBlank()) {
                builder.header("X-Forwarded-For", existingForwarded + ", " + clientIp);
            } else {
                builder.header("X-Forwarded-For", clientIp);
            }
        }

        private void copyResponseHeaders(HttpResponse<?> response, HttpExchange exchange) {
            for (var entry : response.headers().map().entrySet()) {
                String key = entry.getKey();
                if (key == null || key.startsWith(":") || key.equalsIgnoreCase("transfer-encoding")
                        || key.equalsIgnoreCase("content-length")) {
                    continue;
                }
                List<String> values = entry.getValue();
                if (values != null && !values.isEmpty()) {
                    for (String v : values) {
                        exchange.getResponseHeaders().add(key, v);
                    }
                }
            }
        }

        private void sendError(HttpExchange exchange, int code, String message) {
            try {
                String body = "{\"error\":\"" + escapeJson(message) + "\"}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                exchange.sendResponseHeaders(code, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            } catch (IOException ignored) {
            }
        }

        private String escapeJson(String s) {
            if (s == null) {
                return "";
            }
            return s.replace("\\", "\\\\").replace("\"", "\\\"");
        }

        private boolean isAsciiHeaderValue(String value) {
            if (value == null) {
                return false;
            }
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c < 0x20 || c > 0x7e) {
                    return false;
                }
            }
            return true;
        }
    }

    public static void setAllowLoopbackHttpForTests(boolean enabled) {
        allowLoopbackHttpForTests = enabled;
    }

    public static boolean isAllowedPlaywrightDownload(URI uri) {
        if (uri == null || uri.getScheme() == null || uri.getHost() == null) {
            return false;
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (path.contains("..")) {
            return false;
        }
        if (allowLoopbackHttpForTests
                && isLoopbackHost(host)
                && ("http".equals(scheme) || "https".equals(scheme))) {
            int port = uri.getPort();
            if (port != -1 && (port < 1 || port > 65535)) {
                return false;
            }
            return pathMatchesAny(path,
                    "/dbazure/download/playwright/builds/driver/",
                    "/dbazure/download/playwright/builds/chromium/",
                    "/builds/driver/",
                    "/builds/chromium/",
                    "/maven2/com/microsoft/playwright/driver-bundle/");
        }
        if (!"https".equals(scheme)) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            return false;
        }
        switch (host) {
            case "cdn.playwright.dev":
                return pathMatchesAny(path,
                        "/dbazure/download/playwright/builds/driver/",
                        "/dbazure/download/playwright/builds/chromium/",
                        "/builds/driver/");
            case "playwright.download.prss.microsoft.com":
                return pathMatchesAny(path,
                        "/dbazure/download/playwright/builds/driver/",
                        "/dbazure/download/playwright/builds/chromium/");
            case "playwright.azureedge.net":
                return pathMatchesAny(path,
                        "/builds/driver/",
                        "/builds/chromium/");
            case "repo1.maven.org":
                return pathMatchesAny(path, "/maven2/com/microsoft/playwright/driver-bundle/");
            default:
                return false;
        }
    }

    static boolean isAllowedClientUpdateDownload(URI uri) {
        if (uri == null || uri.getScheme() == null || uri.getHost() == null) {
            return false;
        }
        if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (path.contains("..")) {
            return false;
        }
        if (allowLoopbackHttpForTests
                && isLoopbackHost(host)
                && ("http".equals(scheme) || "https".equals(scheme))) {
            int port = uri.getPort();
            if (port != -1 && (port < 1 || port > 65535)) {
                return false;
            }
            return true;
        }
        if (!"https".equals(scheme)) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            return false;
        }
        return ClientUpdatePolicy.isAllowedClientUpdateUrl(uri.toString())
                || ClientUpdatePolicy.isAllowedGithubHost(host);
    }

    static boolean isLoopbackHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host)
                || "0:0:0:0:0:0:0:1".equals(host)) {
            return true;
        }
        try {
            return InetAddress.getByName(host).isLoopbackAddress();
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean pathMatchesAny(String path, String... prefixes) {
        for (String prefix : prefixes) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static URI parsePlaywrightDriverTarget(URI requestUri) {
        if (requestUri == null) {
            return null;
        }
        String encoded = rawQueryParam(requestUri.getRawQuery(), "url");
        if (encoded != null && !encoded.isEmpty()) {
            try {
                String decoded = URLDecoder.decode(encoded, StandardCharsets.UTF_8);
                return URI.create(decoded.trim());
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        String path = requestUri.getRawPath() == null ? "" : requestUri.getRawPath();
        String prefix = PLAYWRIGHT_DRIVER_PATH;
        if (path.startsWith(prefix + "/builds/")) {
            try {
                return URI.create(CloudEndpointSettings.PLAYWRIGHT_DOWNLOAD_HOST + path.substring(prefix.length()));
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        return null;
    }

    static URI parseClientUpdateTarget(URI requestUri) {
        if (requestUri == null) {
            return null;
        }
        String encoded = rawQueryParam(requestUri.getRawQuery(), "url");
        if (encoded == null) {
            return null;
        }
        if (encoded.isEmpty()) {
            return null;
        }
        try {
            String decoded = URLDecoder.decode(encoded, StandardCharsets.UTF_8);
            if (decoded == null || decoded.isBlank()) {
                return null;
            }
            return URI.create(decoded.trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static String rawQueryParam(String rawQuery, String name) {
        if (rawQuery == null || rawQuery.isEmpty() || name == null) {
            return null;
        }
        for (String part : rawQuery.split("&")) {
            int eq = part.indexOf('=');
            String key = eq < 0 ? part : part.substring(0, eq);
            try {
                if (name.equals(URLDecoder.decode(key, StandardCharsets.UTF_8))) {
                    return eq < 0 ? "" : part.substring(eq + 1);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    static String describeTarget(URI uri) {
        if (uri == null || uri.getHost() == null) {
            return "未知";
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        return uri.getHost() + path;
    }

    private static void drainQuietly(HttpURLConnection connection) {
        if (connection == null) {
            return;
        }
        try (InputStream in = connection.getErrorStream() == null
                ? connection.getInputStream()
                : connection.getErrorStream()) {
            if (in != null) {
                in.readAllBytes();
            }
        } catch (IOException ignored) {
        }
    }

    private static void disconnectQuietly(HttpURLConnection connection) {
        if (connection != null) {
            connection.disconnect();
        }
    }

    static final class ForbiddenDownloadException extends IOException {
        private static final long serialVersionUID = 1L;
        final URI uri;

        ForbiddenDownloadException(URI uri) {
            super("轉址不在允許清單");
            this.uri = uri;
        }
    }

    private void applyTrustAllSsl(HttpURLConnection connection) {
        if (!trustAllSsl || !(connection instanceof HttpsURLConnection)) {
            return;
        }
        SSLContext sc = CloudHttp.trustAllSslContext();
        if (sc == null) {
            return;
        }
        HttpsURLConnection https = (HttpsURLConnection) connection;
        https.setSSLSocketFactory(sc.getSocketFactory());
        https.setHostnameVerifier((hostname, session) -> true);
    }

    private HttpURLConnection openAllowlistedDownload(URI uri, String method, String range,
            Predicate<URI> allowed) throws IOException {
        URI current = uri;
        HttpURLConnection connection = null;
        for (int hop = 0; hop < MAX_DRIVER_REDIRECTS; hop++) {
            if (allowed == null || !allowed.test(current)) {
                disconnectQuietly(connection);
                throw new ForbiddenDownloadException(current);
            }
            disconnectQuietly(connection);
            connection = (HttpURLConnection) current.toURL().openConnection();
            applyTrustAllSsl(connection);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(DRIVER_CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(DRIVER_READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("User-Agent", "SysHelper-relay");
            if (range != null && !range.isBlank()) {
                connection.setRequestProperty("Range", range);
            }
            int code = connection.getResponseCode();
            if (!CloudEndpointSettings.isRedirectStatus(code)) {
                return connection;
            }
            String location = connection.getHeaderField("Location");
            if (location == null || location.isBlank()) {
                disconnectQuietly(connection);
                throw new IOException("下載轉址缺少 Location");
            }
            current = current.resolve(location.trim());
            drainQuietly(connection);
        }
        disconnectQuietly(connection);
        throw new IOException("下載轉址過多");
    }

    private void streamAllowlistedDownload(HttpExchange exchange, URI target, String method, String range,
            Predicate<URI> allowed) throws Exception {
        HttpURLConnection connection = null;
        boolean headersSent = false;
        try {
            connection = openAllowlistedDownload(target, method, range, allowed);
            int status = connection.getResponseCode();
            copySelectedResponseHeaders(connection, exchange);
            long declared = connection.getContentLengthLong();
            boolean noBody = "HEAD".equals(method) || status == 204 || status == 304
                    || (status >= 100 && status < 200) || declared == 0;
            if (noBody && declared > 0) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(declared));
            }
            // HttpExchange：-1 = 沒有 body。HEAD / 無 body 時不可再 close getResponseBody()，
            // 否則 PlaceholderOutputStream.close() 會丟出 "response headers not sent yet"。
            long sendLength = noBody ? -1L : (declared > 0 ? declared : 0L);
            exchange.sendResponseHeaders(status, sendLength);
            headersSent = true;
            long copied = 0;
            if (!noBody) {
                try (OutputStream os = exchange.getResponseBody()) {
                    InputStream in = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                    if (in == null) {
                        in = connection.getInputStream();
                    }
                    if (in != null) {
                        try (InputStream stream = in) {
                            byte[] buf = new byte[DRIVER_BUFFER];
                            int n;
                            while ((n = stream.read(buf)) >= 0) {
                                os.write(buf, 0, n);
                                copied += n;
                            }
                        }
                    }
                }
            } else {
                exchange.close();
            }
            log("[中繼] 代抓完成：" + describeTarget(target) + " ← " + status + " (" + copied + " bytes)");
        } catch (Exception ex) {
            if (headersSent) {
                log("[中繼] 代抓失敗：" + describeFailure(ex) + "（目標：" + describeTarget(target) + "）");
                return;
            }
            throw ex;
        } finally {
            disconnectQuietly(connection);
        }
    }

    private static void copySelectedResponseHeaders(HttpURLConnection connection, HttpExchange exchange) {
        copyDownloadHeader(connection, exchange, "Content-Type");
        copyDownloadHeader(connection, exchange, "Content-Range");
        copyDownloadHeader(connection, exchange, "Accept-Ranges");
    }

    private static void copyDownloadHeader(HttpURLConnection connection, HttpExchange exchange, String name) {
        String value = connection.getHeaderField(name);
        if (value != null && !value.isBlank()) {
            exchange.getResponseHeaders().set(name, value);
        }
    }

    private static void sendJsonError(HttpExchange exchange, int code, String message) {
        try {
            String body = "{\"error\":\"" + escapeDownloadJson(message) + "\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(code, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } catch (IOException ignored) {
        }
    }

    private static String escapeDownloadJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private class PlaywrightDriverRelayHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String method = exchange.getRequestMethod() == null
                    ? "" : exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            String clientIp = exchange.getRemoteAddress().getAddress().getHostAddress();
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（只允許 GET/HEAD）");
                sendJsonError(exchange, 403, "只允許 GET 或 HEAD");
                return;
            }
            URI target;
            try {
                target = parsePlaywrightDriverTarget(exchange.getRequestURI());
            } catch (Exception ex) {
                target = null;
            }
            if (target == null || !isAllowedPlaywrightDownload(target)) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（不在允許清單）");
                sendJsonError(exchange, 403, "不在允許清單的下載位址");
                return;
            }
            String range = exchange.getRequestHeaders().getFirst("Range");
            log("[中繼] 開始代抓瀏覽器驅動：" + describeTarget(target));
            try {
                streamAllowlistedDownload(exchange, target, method, range,
                        RelayProxyService::isAllowedPlaywrightDownload);
            } catch (ForbiddenDownloadException ex) {
                log("[中繼] 代抓拒絕：" + clientIp + " 轉址不在允許清單（" + describeTarget(ex.uri) + "）");
                sendJsonError(exchange, 403, "轉址不在允許清單");
            } catch (Exception ex) {
                String detail = describeFailure(ex);
                log("[中繼] 代抓失敗：" + detail + "（目標：" + describeTarget(target) + "）");
                sendJsonError(exchange, 502, "代抓失敗：" + detail);
            }
        }
    }

    private class ClientUpdateRelayHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String method = exchange.getRequestMethod() == null
                    ? "" : exchange.getRequestMethod().toUpperCase(Locale.ROOT);
            String clientIp = exchange.getRemoteAddress().getAddress().getHostAddress();
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（只允許 GET/HEAD）");
                sendJsonError(exchange, 403, "只允許 GET 或 HEAD");
                return;
            }
            String rawUrl = rawQueryParam(exchange.getRequestURI().getRawQuery(), "url");
            if (rawUrl == null || rawUrl.isEmpty()) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（缺少下載位址）");
                sendJsonError(exchange, 400, "缺少下載位址");
                return;
            }
            URI target;
            try {
                target = parseClientUpdateTarget(exchange.getRequestURI());
            } catch (Exception ex) {
                target = null;
            }
            if (target == null) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（下載位址無效）");
                sendJsonError(exchange, 400, "下載位址無效");
                return;
            }
            if (!isAllowedClientUpdateDownload(target)) {
                log("[中繼] 代抓拒絕：" + clientIp + " " + method + "（不在允許清單）");
                sendJsonError(exchange, 403, "不在允許清單的下載位址");
                return;
            }
            String range = exchange.getRequestHeaders().getFirst("Range");
            log("[中繼] 開始代抓客戶端更新：" + describeTarget(target));
            try {
                streamAllowlistedDownload(exchange, target, method, range,
                        RelayProxyService::isAllowedClientUpdateDownload);
            } catch (ForbiddenDownloadException ex) {
                log("[中繼] 代抓拒絕：" + clientIp + " 轉址不在允許清單（" + describeTarget(ex.uri) + "）");
                sendJsonError(exchange, 403, "轉址不在允許清單");
            } catch (Exception ex) {
                String detail = describeFailure(ex);
                log("[中繼] 代抓失敗：" + detail + "（目標：" + describeTarget(target) + "）");
                sendJsonError(exchange, 502, "代抓失敗：" + detail);
            }
        }
    }
}
