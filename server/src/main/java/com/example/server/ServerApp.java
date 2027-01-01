package com.example.server;

import com.example.BuildInfo;
import com.example.ClientUpdatePolicy;
import com.example.PeerFileRules;
import com.example.server.auth.AuthConfig;
import com.example.server.auth.AuthCookies;
import com.example.server.auth.AuthService;
import com.example.server.ClientRelease;
import com.example.server.store.ClientReleaseService;
import com.example.server.store.AccountStore;
import com.example.server.store.ClientStore;
import com.example.server.store.JournalStore;
import com.example.RelayStore;
import com.example.server.util.IpResolver;
import com.example.server.web.ChatRoutes;
import com.example.server.web.ClientEventHub;
import com.example.server.web.ClientEventRoutes;
import com.example.server.web.DashboardBroadcaster;
import com.example.server.web.JournalRoutes;
import com.example.server.web.PublicDownloadRoutes;
import com.example.server.web.PublicFaviconRoutes;
import com.example.server.web.RelayRoutes;
import com.example.server.web.RouteSupport;
import com.example.server.web.HttpSecurity;
import com.example.server.web.LoginNextPath;
import com.example.server.web.LoginPageRenderer;
import com.example.server.util.DonatePageTokens;
import com.example.server.util.HtmlEscape;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.javalin.Javalin;
import io.javalin.config.SizeUnit;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.staticfiles.Location;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import io.javalin.http.staticfiles.StaticFileConfig;

public final class ServerApp {

    /** 「關於我」文字（主控台可編輯）；路由註冊前為 null，這時用內建預設。 */
    private volatile com.example.server.store.HomeAboutStore homeAboutStore;

    static final String HOME_ABOUT_START = "<!--HOME_ABOUT_START-->";
    static final String HOME_ABOUT_END = "<!--HOME_ABOUT_END-->";

    /** 把 {@code start} 與 {@code end} 標記之間的內容換成 {@code replacement}；找不到標記就原樣回傳。 */
    static String replaceBetween(String html, String start, String end, String replacement) {
        int a = html.indexOf(start);
        int b = a < 0 ? -1 : html.indexOf(end, a + start.length());
        if (a < 0 || b < 0) {
            return html;
        }
        return html.substring(0, a + start.length()) + replacement + html.substring(b);
    }

    private String aboutText() {
        com.example.server.store.HomeAboutStore store = homeAboutStore;
        return store == null ? com.example.server.store.HomeAboutStore.DEFAULT_TEXT : store.text();
    }

    private static final BuildInfo BUILD_INFO = BuildInfo.load(ServerApp.class, "/server-build.properties");
    private static final String SERVER_VERSION = BUILD_INFO.version();
    /** #1323 部署的 git commit 短碼（Render 執行時環境變數 RENDER_GIT_COMMIT）。 */
    private static final String SITE_COMMIT = com.example.server.web.SiteVersion.shortCommit(System.getenv());
    private static final String STATIC_JS_CSS_CACHE = "public, max-age=86400";
    private static final String STATIC_JS_CSS_REVALIDATE = "no-cache, must-revalidate";
    private static final String PAGE_CACHE = "no-cache, must-revalidate";
    private static final long MAX_HTTP_REQUEST_BYTES = 64L * 1024L * 1024L;
    private static final String LOGIN_FAILURE_MESSAGE = "[警告] 帳號或密碼錯誤";

    private final AuthService authService;
    private HttpSecurity httpSecurity;
    private final ClientStore clientStore;
    /** #1926 一般帳號與裝置歸屬（永久磁碟）。 */
    private final AccountStore accountStore;
    private final RelayStore relayStore;
    private final Gson gson;
    private final DashboardBroadcaster broadcaster;
    /** 桌面端 SSE 即時提示（訊息、直傳、取消指令、同事上下線）；SSE 失敗時桌面端退回輪詢。 */
    private final ClientEventHub clientEventHub;
    private final ClientEventRoutes clientEventRoutes;
    private final RelayRoutes relayRoutes;
    private final ChatRoutes chatRoutes;
    private final JournalStore journalStore;
    private final JournalRoutes journalRoutes;
    private final ClientReleaseService clientReleaseService;

    public ServerApp() {
        this(ClientReleaseService.live(), null);
    }

    public ServerApp(ClientRelease clientRelease) {
        this(ClientReleaseService.fixed(clientRelease), null);
    }

    /** 測試可注入 {@link AuthService}（例如隔離的 {@link AuthConfig}）。 */
    ServerApp(ClientRelease clientRelease, AuthService authService) {
        this(ClientReleaseService.fixed(clientRelease), authService);
    }

    ServerApp(ClientReleaseService clientReleaseService, AuthService authService) {
        this(clientReleaseService, authService, null);
    }

    /** 測試可注入獨立目錄的 {@link AccountStore}。 */
    ServerApp(ClientReleaseService clientReleaseService, AuthService authService, AccountStore accountStore) {
        this.clientReleaseService = clientReleaseService != null
                ? clientReleaseService
                : ClientReleaseService.fixed(ClientRelease.NONE);
        this.authService = authService != null ? authService : new AuthService();
        this.accountStore = accountStore != null ? accountStore : new AccountStore(AccountStore.defaultDirectory());
        this.authService.attachAccountStore(this.accountStore);
        this.clientStore = new ClientStore();
        this.relayStore = new RelayStore();
        this.gson = new GsonBuilder().disableHtmlEscaping().create();
        this.broadcaster = new DashboardBroadcaster(gson);
        this.broadcaster.configureViewers(this.authService::sessionUserForToken, this::visibleClientsFor);
        this.clientEventHub = new ClientEventHub(gson);
        this.clientEventRoutes = new ClientEventRoutes(this.authService, clientEventHub);
        this.clientStore.setActionQueuedListener(clientEventHub::onActionQueued);
        this.relayRoutes = new RelayRoutes(
                this.authService, clientStore, relayStore, gson, broadcaster, this::statusUpdatePayload,
                clientEventHub);
        this.chatRoutes = new ChatRoutes(
                this.authService, clientStore, gson, broadcaster, this::statusUpdatePayload);
        this.journalStore = new JournalStore();
        this.journalRoutes = new JournalRoutes(this.authService, journalStore);
    }

    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "3000"));
        new ServerApp().start(port);
    }

    public Javalin start(int port) {
        clientStore.startOfflineMonitor(payload -> {
            broadcaster.broadcast(payload);
            clientEventHub.friendPresenceChanged(null, "offline");
        });
        Javalin app = Javalin.create(config -> {
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/css";
                sf.directory = "/public/css";
                sf.location = Location.CLASSPATH;
                applyStaticCache(sf, STATIC_JS_CSS_REVALIDATE);
            });
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/assets";
                sf.directory = "/public/assets";
                sf.location = Location.CLASSPATH;
                sf.mimeTypes.add("image/webp", "webp");
                /* #1299：經絡模特模型（glb）。 */
                sf.mimeTypes.add("model/gltf-binary", "glb");
                applyStaticCache(sf, "public, max-age=86400");
            });
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/js";
                sf.directory = "/public/js";
                sf.location = Location.CLASSPATH;
                applyStaticCache(sf, STATIC_JS_CSS_REVALIDATE);
            });
            /* #1811 經絡手機版：穴位資料與人體圖，#1839 起直接放在 server/src/main/resources/public/meridian-data（桌面穴位外掛已移除）。 */
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/meridian-data";
                sf.directory = "/public/meridian-data";
                sf.location = Location.CLASSPATH;
                /* 規則頁手指量寸法的真人手照片（cun-*.webp）與 3D 經絡模型（*.glb）。 */
                sf.mimeTypes.add("image/webp", "webp");
                sf.mimeTypes.add("model/gltf-binary", "glb");
                applyStaticCache(sf, STATIC_JS_CSS_REVALIDATE);
            });
            /* 不公開的 GNM Body 模型對照測試頁資料（不影響既有 /meridian-data 與 Service Worker 快取）。 */
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/meridian-gnm-test-data";
                sf.directory = "/public/meridian-gnm-test-data";
                sf.location = Location.CLASSPATH;
                sf.mimeTypes.add("model/gltf-binary", "glb");
                applyStaticCache(sf, STATIC_JS_CSS_REVALIDATE);
            });
            config.staticFiles.add(sf -> {
                sf.hostedPath = "/img";
                sf.directory = "/public/img";
                sf.location = Location.CLASSPATH;
                applyStaticCache(sf, STATIC_JS_CSS_CACHE);
            });
            /* 帶建置戳記的 JS 根路徑：相對／動態 import 會跟著換 URL，避開 max-age 舊快取。 */
            config.staticFiles.add(sf -> {
                sf.hostedPath = versionedJsHostedPath();
                sf.directory = "/public/js";
                sf.location = Location.CLASSPATH;
                applyStaticCache(sf, STATIC_JS_CSS_CACHE);
            });
            config.showJavalinBanner = false;
            config.events(e -> e.serverStopping(clientEventHub::shutdown));
            long maxRequest = MAX_HTTP_REQUEST_BYTES;
            config.http.maxRequestSize = maxRequest;
            config.jetty.multipartConfig.maxFileSize(maxRequest, SizeUnit.BYTES);
            config.jetty.multipartConfig.maxTotalRequestSize(maxRequest, SizeUnit.BYTES);
            config.jetty.multipartConfig.maxInMemoryFileSize(1, SizeUnit.MB);
        });

        httpSecurity = new HttpSecurity(authService, System.getenv());
        httpSecurity.register(app);
        registerRoutes(app);
        registerWebSocket(app);

        app.start(port);
        int boundPort = app.port();
        System.out.println("Server v" + SERVER_VERSION + " listening on port " + boundPort
                + " (built " + serverBuildLabel() + ")");
        System.out.println("- Home: http://localhost:" + boundPort + "/");
        System.out.println("- Device console: http://localhost:" + boundPort + "/console.html");
        System.out.println("- Heartbeat API: POST /api/heartbeat (Bearer token required)");
        System.out.println("- Protocol: HTTP heartbeat for workers; Dashboard WS for status push only");
        System.out.println("- Mini BBS (ANSI 80x24): ws://localhost:" + boundPort + "/ws/bbs");
        System.out.println("- Client events (SSE): GET /api/client/events?deviceId=... (Bearer token required)");
        System.out.println("- Peer relay: /api/peer/relay (both online, in-memory only, no disk, max "
                + PeerFileRules.MAX_SIZE_LABEL + ")");
        ClientRelease clientRelease = clientReleaseService.get(Instant.now().toEpochMilli());
        if (clientRelease.isAvailable()) {
            System.out.println("- Client release: v" + clientRelease.version()
                    + " from GitHub (" + clientRelease.size() + " bytes)");
        } else {
            System.out.println("- Client release: none (GitHub)");
        }
        System.out.println("- Admin password: "
                + (System.getenv("ADMIN_PASSWORD") != null ? "from ADMIN_PASSWORD env (bcrypt)" : "default dev (secret)"));
        System.out.println("- JVM heap max: " + (Runtime.getRuntime().maxMemory() / (1024L * 1024L)) + " MB");
        return app;
    }

    /**
     * 帶版本號的 3D 經絡模型與外部貼圖（例如 {@code model/meridian-white-bikini-v15.glb}、
     * {@code model/meridian-white-bikini-v15/t04.webp}）：檔名含版本，內容不會原地修改，可長期快取。
     * 授權說明文字、穴位座標 JSON 不在此列。
     */
    static final java.util.regex.Pattern VERSIONED_MERIDIAN_MODEL = java.util.regex.Pattern.compile(
            "^/meridian-data/model/meridian-white-bikini-v\\d+(\\.glb|/[^/]+\\.(webp|png|jpe?g))$",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    static final String VERSIONED_MODEL_CACHE = "public, max-age=31536000, immutable";

    public static boolean isVersionedMeridianModel(String path) {
        return path != null && VERSIONED_MERIDIAN_MODEL.matcher(path).matches();
    }

    /**
     * 帶版本號的 3D 模型本體與外部貼圖：內容不變，回 {@code public, max-age=31536000, immutable}。
     * 其他路徑（授權說明文字等）照原本靜態檔的方式回 {@code no-cache, must-revalidate}。
     */
    private void versionedMeridianModel(Context ctx) throws IOException {
        String path = ctx.path();
        boolean versioned = isVersionedMeridianModel(path);
        try (InputStream in = ServerApp.class.getResourceAsStream("/public" + path)) {
            if (in == null || path.contains("..")) {
                ctx.status(HttpStatus.NOT_FOUND);
                return;
            }
            byte[] bytes = in.readAllBytes();
            String lower = path.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(".glb")) {
                ctx.contentType("model/gltf-binary");
            } else if (lower.endsWith(".webp")) {
                ctx.contentType("image/webp");
            } else if (lower.endsWith(".png")) {
                ctx.contentType("image/png");
            } else if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
                ctx.contentType("image/jpeg");
            } else if (lower.endsWith(".txt")) {
                ctx.contentType("text/plain");
            }
            ctx.header("Cache-Control", versioned ? VERSIONED_MODEL_CACHE : STATIC_JS_CSS_REVALIDATE);
            // GLB 經 gzip 傳輸時不一定有 Content-Length；提供解壓後大小供前端顯示下載進度（不影響壓縮）。
            if (lower.endsWith(".glb")) ctx.header("X-File-Size", String.valueOf(bytes.length));
            ctx.result(bytes);
        }
    }

    private void registerRoutes(Javalin app) {
        // 帶版本號的 3D 模型與貼圖：明確路由優先於靜態檔，回長期快取標頭（靜態檔預設 no-cache）。
        app.get("/meridian-data/model/{file}", this::versionedMeridianModel);
        app.get("/meridian-data/model/{dir}/{file}", this::versionedMeridianModel);
        app.head("/meridian-data/model/{file}", this::versionedMeridianModel);
        app.head("/meridian-data/model/{dir}/{file}", this::versionedMeridianModel);
        app.get("/login", this::loginGet);
        app.post("/login", this::loginPost);
        app.get("/logout", this::logoutGet);
        app.post("/logout", this::logoutPost);
        app.get("/api/auth/session", this::authSessionGet);
        app.get("/ping", this::ping);
        app.get("/api/site-version", this::siteVersion);
        app.post("/api/heartbeat", this::heartbeat);
        clientEventRoutes.register(app);
        relayRoutes.register(app);
        chatRoutes.register(app);
        journalRoutes.register(app);
        new PublicDownloadRoutes(clientReleaseService).register(app);
        new com.example.server.web.ClientPluginRoutes(clientReleaseService).register(app);
        // #1661 DOS 外掛的遊戲雲端存檔（/var/data/saves）
        new com.example.server.saves.CloudSaveRoutes(authService, new com.example.server.saves.CloudSaveStore())
                .register(app);
        // #1665 私人雲端遊戲庫（目前只有 DOS，/var/data/cloud-games）
        new com.example.server.games.CloudGameRoutes(authService, new com.example.server.games.CloudGameStore())
                .register(app);
        PublicFaviconRoutes.register(app);
        com.example.server.store.HomeIllustrationStore illustrationStore =
                new com.example.server.store.HomeIllustrationStore(
                        com.example.server.store.HomeIllustrationStore.defaultDirectory());
        illustrationStore.seedFromClasspath();
        com.example.server.web.HomeIllustrationRoutes illustrationRoutes =
                new com.example.server.web.HomeIllustrationRoutes(authService, illustrationStore);
        illustrationRoutes.bindHttpSecurity(httpSecurity);
        illustrationRoutes.register(app);
        com.example.server.web.HomePhotoRoutes homePhotoRoutes = new com.example.server.web.HomePhotoRoutes(
                authService,
                new com.example.server.store.HomePhotoStore(illustrationStore.directory().resolve("home-photo")),
                illustrationStore);
        homePhotoRoutes.bindHttpSecurity(httpSecurity);
        homePhotoRoutes.register(app);
        homeAboutStore = new com.example.server.store.HomeAboutStore(
                illustrationStore.directory().resolve("home-about"));
        com.example.server.web.HomeAboutRoutes homeAboutRoutes =
                new com.example.server.web.HomeAboutRoutes(authService, homeAboutStore);
        homeAboutRoutes.bindHttpSecurity(httpSecurity);
        homeAboutRoutes.register(app);
        // #1926 帳號管理（只有 admin）
        com.example.server.web.AccountRoutes accountRoutes = new com.example.server.web.AccountRoutes(
                authService, accountStore, httpSecurity, this::onAccountLockedOut);
        accountRoutes.register(app);
        // 一般帳號自助改密碼（admin 不行）
        new com.example.server.web.SelfPasswordRoutes(authService, accountStore, httpSecurity).register(app);
        app.get("/api/status", this::status);
        app.post("/api/clients/{clientId}/cancel-schedule", this::cancelSchedule);
        app.post("/api/clients/{clientId}/cancel-task/{taskId}", this::cancelTask);
        app.delete("/api/clients/{clientId}", this::deleteClient);
        app.get("/", this::publicHome);
        // #1791 網頁版茶水間 BBS：同站 /ws/bbs 的瀏覽器終端機（電腦與手機）
        app.get("/bbs", this::publicBbs);
        app.get("/bbs.html", ctx -> ctx.redirect("/bbs"));
        // #1811 經絡穴位手機版（PWA）：取代首頁原本的 BBS 入口；資料在 public/meridian-data（#1839 起由 server 單獨維護）
        app.get("/meridian", this::publicMeridian);
        app.get("/meridian.html", ctx -> ctx.redirect("/meridian"));
        app.get("/meridians", ctx -> ctx.redirect("/meridian"));
        app.get("/acupoints", ctx -> ctx.redirect("/meridian"));
        app.get("/meridian.webmanifest", ctx -> sendPwaText(ctx, "/public/meridian.webmanifest", "application/manifest+json"));
        app.get("/meridian-sw.js", ctx -> sendPwaText(ctx, "/public/meridian-sw.js", "text/javascript"));
        app.get("/meridian-gnm-test", this::publicMeridianGnmTest);
        app.get("/console", this::adminConsole);
        app.get("/console.html", this::adminConsole);
        app.get("/index.html", ctx -> ctx.redirect("/"));
        app.get("/office", ctx -> ctx.redirect("/"));
        app.get("/office.html", ctx -> ctx.redirect("/"));
    }

    private void registerWebSocket(Javalin app) {
        app.ws("/ws/dashboard", ws -> {
            ws.onConnect(ctx -> {
                String cookieHeader = ctx.header("Cookie");
                String viewer = authService.sessionUserFromCookieHeader(cookieHeader);
                if (viewer == null) {
                    ctx.session.close();
                    return;
                }
                broadcaster.add(ctx, viewer, AuthService.sessionTokenFromCookieHeader(cookieHeader));
                System.out.println("[WebSocket Dashboard] Dashboard 畫面已連線");
                broadcaster.sendInitialSnapshot(ctx, this::statusUpdatePayload);
            });
            ws.onClose(broadcaster::remove);
        });
        // #1656 公開迷你 BBS（帳號需設密碼並經站長核准：new 註冊、guest 唯讀參觀，站長用同一組管理密碼）
        new com.example.server.bbs.BbsRoutes(authService, new com.example.server.bbs.BbsStore()).register(app);
    }

    private void loginGet(Context ctx) {
        String nextSafe = LoginNextPath.sanitize(ctx.queryParam("next"));
        if (authService.sessionUser(ctx) != null) {
            ctx.redirect(nextSafe != null ? nextSafe : "/");
            return;
        }
        String ip = IpResolver.clientIp(ctx);
        AuthService.LoginLockStatus lockStatus = authService.getLoginLockStatus(ip);
        String alertMessage = "";
        if (lockStatus.isLocked() || "1".equals(ctx.queryParam("error"))) {
            alertMessage = "<div class=\"error-alert\">" + LOGIN_FAILURE_MESSAGE + "</div>";
        }
        ctx.html(LoginPageRenderer.render(alertMessage, lockStatus, SERVER_VERSION, nextSafe));
    }

    private void loginPost(Context ctx) {
        String ip = IpResolver.clientIp(ctx);
        String nextSafe = LoginNextPath.sanitize(ctx.formParam("next"));
        boolean json = wantsJsonLogin(ctx);
        AuthService.LoginLockStatus lockBefore = authService.getLoginLockStatus(ip);
        if (lockBefore.isLocked()) {
            if (json) {
                respondLoginJsonFailure(ctx, lockBefore);
                return;
            }
            ctx.redirect(loginUrlWithNext(null));
            return;
        }
        String password = ctx.formParam("password");
        // #1926 帳號＋密碼；沒填帳號視為 admin（相容舊的只有密碼表單）
        String user = authService.authenticate(ctx.formParam("username"), password);
        if (user != null) {
            authService.clearLoginAttempt(ip);
            String session = authService.createSessionToken(user);
            setAuthCookie(ctx, session);
            if (json) {
                ctx.status(HttpStatus.OK).json(Map.of(
                        "success", true,
                        "username", user,
                        "admin", AuthService.ADMIN.equals(user),
                        "csrfToken", authService.csrfTokenForSession(session)));
                return;
            }
            ctx.redirect(nextSafe != null ? nextSafe : "/");
            return;
        }
        authService.recordLoginFailure(ip);
        AuthService.LoginLockStatus lockAfter = authService.getLoginLockStatus(ip);
        if (json) {
            respondLoginJsonFailure(ctx, lockAfter);
            return;
        }
        ctx.redirect(loginUrlWithNext(nextSafe, true));
    }

    private static boolean wantsJsonLogin(Context ctx) {
        String accept = ctx.header("Accept");
        return accept != null && accept.toLowerCase().contains("application/json");
    }

    private static void respondLoginJsonFailure(Context ctx, AuthService.LoginLockStatus lockStatus) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", LOGIN_FAILURE_MESSAGE);
        if (lockStatus.isLocked()) {
            body.put("locked", true);
            ctx.status(HttpStatus.FORBIDDEN).json(body);
            return;
        }
        ctx.status(HttpStatus.UNAUTHORIZED).json(body);
    }

    private static String loginUrlWithNext(String nextSafe) {
        return loginUrlWithNext(nextSafe, false);
    }

    private static String loginUrlWithNext(String nextSafe, boolean error) {
        String url = error ? "/login?error=1" : "/login";
        if (nextSafe != null && !nextSafe.isEmpty()) {
            url += (error ? "&" : "?") + "next=" + java.net.URLEncoder.encode(nextSafe, java.nio.charset.StandardCharsets.UTF_8);
        }
        return url;
    }

    private void logoutGet(Context ctx) {
        ctx.status(HttpStatus.OK);
        ctx.html("<!DOCTYPE html><html lang=\"zh-TW\"><head><meta charset=\"UTF-8\">"
                + "<title>登出</title></head><body><p>請從站內頁面登出，無法以連結直接登出。</p>"
                + "<p><a href=\"/\">回首頁</a></p></body></html>");
    }

    private void logoutPost(Context ctx) {
        if (!httpSecurity.requireAdminWrite(ctx)) {
            return;
        }
        authService.revokeSession(ctx.cookie("auth"));
        clearAuthCookie(ctx);
        if ("application/json".equalsIgnoreCase(ctx.contentType())
                || wantsJsonLogin(ctx)) {
            ctx.status(HttpStatus.OK).json(Map.of("success", true));
            return;
        }
        ctx.redirect("/");
    }

    /** 已登入時回傳 CSRF，供重整後或記憶體遺失時補拿；未登入不發 token。 */
    private void authSessionGet(Context ctx) {
        String user = authService.sessionUser(ctx);
        if (user == null) {
            ctx.status(HttpStatus.OK).json(Map.of("authenticated", false));
            return;
        }
        String session = ctx.cookie("auth");
        String csrf = session != null ? authService.csrfTokenForSession(session) : "";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("authenticated", true);
        body.put("username", user);
        body.put("admin", AuthService.ADMIN.equals(user));
        body.put("csrfToken", csrf);
        ctx.status(HttpStatus.OK).json(body);
    }

    /** #1578 公開的部署版本（commit sha、建置時間），給部署確認腳本比對；不含秘密。 */
    private void siteVersion(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.json(com.example.server.web.SiteVersion.versionJson(System.getenv(), BUILD_INFO.buildTimeIso()));
    }

    private void ping(Context ctx) {
        if (authService.isAuth(ctx)) {
            ctx.json(Map.of(
                    "message", "pong",
                    "timestamp", Instant.now().toString(),
                    "version", SERVER_VERSION,
                    "buildTime", BUILD_INFO.buildTimeIso()));
            return;
        }
        ctx.json(Map.of(
                "message", "pong",
                "timestamp", Instant.now().toString()));
    }

    private void heartbeat(Context ctx) {
        String owner = authService.heartbeatOwner(ctx);
        if (owner == null) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of(
                    "success", false,
                    "message", "Unauthorized: invalid or missing heartbeat token"
            ));
            return;
        }

        Map<String, Object> body = gson.fromJson(ctx.body(), RouteSupport.MAP_TYPE);
        if (body == null) {
            body = new LinkedHashMap<>();
        }
        String clientId = RouteSupport.stringOrDefault(body.get("clientId"), "company-worker");
        // #1926 裝置第一次連上就歸給這個 Token 的帳號；已經屬於別的帳號就拒絕，不能用同一個裝置 ID 蓋掉別人的裝置
        if (!accountStore.claim(clientId, owner)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of(
                    "success", false,
                    "code", "DEVICE_OWNED",
                    "message", "這個裝置 ID 已經屬於其他帳號，請在設定裡換一個裝置 ID"
            ));
            return;
        }
        String status = RouteSupport.stringOrDefault(body.get("status"), "ONLINE");
        String message = RouteSupport.stringOrDefault(body.get("message"), "");
        String appVersion = RouteSupport.stringOrDefault(body.get("appVersion"), "");
        String appReleaseTime = RouteSupport.stringOrDefault(body.get("appReleaseTime"), "");
        String appSourceDigest = RouteSupport.stringOrDefault(body.get("appSourceDigest"), "");
        List<Map<String, Object>> tasks = RouteSupport.tasksFromBody(body.get("tasks"));
        ClientStore.normalizeReportedTaskNames(tasks);

        Map<String, Object> heartbeatBody = body;
        String clientIp = IpResolver.clientIp(ctx);
        String presenceBefore = clientStore.presenceFingerprint(clientId);
        boolean stale = clientStore.withMetadataLock(() -> recordHeartbeat(
                heartbeatBody, tasks, clientId, status, message, appVersion, appReleaseTime, appSourceDigest, clientIp));
        if (!presenceBefore.equals(clientStore.presenceFingerprint(clientId))) {
            clientEventHub.friendPresenceChanged(PeerFileRules.normalizeClientId(clientId), "presence");
        }

        broadcaster.broadcast(statusUpdatePayload());

        writeHeartbeatResponse(ctx, clientId, !stale, appVersion, appReleaseTime, appSourceDigest);
    }

    /** 須在 {@link ClientStore#withMetadataLock} 內呼叫；回傳 true 表示是亂序晚到、只更新了 lastSeen。 */
    private boolean recordHeartbeat(Map<String, Object> body, List<Map<String, Object>> tasks, String clientId,
                                    String status, String message, String appVersion, String appReleaseTime,
                                    String appSourceDigest, String clientIp) {
        Map<String, Object> existing = clientStore.getOrCreateClient(clientId);
        long incomingSeq = RouteSupport.numberFrom(body.get("heartbeatSeq"));
        long storedSeq = RouteSupport.numberFrom(existing.get("heartbeatSeq"));

        // 僅擋「同階段亂序晚到」；客戶端重啟後 seq 會重數，不可當成過期而拒收
        if (isOutOfOrderStaleHeartbeat(incomingSeq, storedSeq)) {
            Map<String, Object> clientInfo = new LinkedHashMap<>(existing);
            clientInfo.put("lastSeen", Instant.now().toString());
            // 有心跳就視為在線，避免停在 OFFLINE 卻任務永遠不同步
            clientInfo.put("status", "OFFLINE".equals(status) ? "ONLINE" : status);
            clientStore.setClient(clientId, clientInfo);
            return true;
        }

        List<Map<String, Object>> effectiveTasks = tasks.isEmpty() ? clientStore.getTasks(existing) : tasks;

        clientStore.logTaskTransitions(existing, effectiveTasks);

        Map<String, Object> clientInfo = new LinkedHashMap<>(existing);
        clientInfo.put("clientId", clientId);
        clientInfo.put("status", "OFFLINE".equals(status) ? "ONLINE" : status);
        clientInfo.put("tasks", effectiveTasks);
        clientInfo.put("message", message.isEmpty() ? RouteSupport.stringOrDefault(existing.get("message"), "") : message);
        clientInfo.put("appVersion", appVersion.isEmpty() ? RouteSupport.stringOrDefault(existing.get("appVersion"), "") : appVersion);
        if (!appVersion.isEmpty()) {
            // 舊版 app 不送 appReleaseTime，跟著版號一起更新，避免殘留上一個版本的時間
            clientInfo.put("appReleaseTime", appReleaseTime);
            clientInfo.put("appSourceDigest", appSourceDigest);
        }
        clientInfo.put("lastSeen", Instant.now().toString());
        clientInfo.put("transport", "http");
        clientInfo.put("clientIp", clientIp);
        if (incomingSeq > 0) {
            clientInfo.put("heartbeatSeq", incomingSeq);
        }
        if (body.containsKey("avatar")) {
            String avatar = ClientStore.sanitizeAvatar(body.get("avatar"));
            if (avatar.isEmpty()) {
                clientInfo.remove("avatar");
            } else {
                clientInfo.put("avatar", avatar);
            }
        }
        if (body.containsKey("statusText")) {
            String statusText = ClientStore.sanitizeStatusText(body.get("statusText"));
            if (statusText.isEmpty()) {
                clientInfo.remove("statusText");
            } else {
                clientInfo.put("statusText", statusText);
            }
        }
        ClientStore.applyCapabilities(clientInfo, body);
        clientStore.setClient(clientId, clientInfo);
        return false;
    }

    private void writeHeartbeatResponse(Context ctx, String clientId, boolean logDrained,
                                        String appVersion, String appReleaseTime, String appSourceDigest) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("message", "Heartbeat acknowledged");
        response.put("action", "NONE");
        response.put("actions", List.of());
        response.put("peers", clientStore.peerSnapshot(clientId));
        response.put("ackTimestamp", Instant.now().toString());
        ClientRelease clientRelease = clientReleaseService.get(Instant.now().toEpochMilli());
        if (clientRelease.isAvailable()
                && ClientUpdatePolicy.shouldOffer(appVersion, clientRelease.version())) {
            Map<String, Object> update = new LinkedHashMap<>();
            update.put("version", clientRelease.version());
            update.put("releaseTime", clientRelease.releaseTime());
            // #1488 給主程式 jar（外掛由 plugins.json 各自更新）；Release 沒附主程式才退回完整包。
            // 4.4.21 以前的舊版外掛內建在主程式裡、不會自己補外掛，所以改給含外掛的完整包。
            update.put("sha256", clientRelease.updateSha256(appVersion));
            update.put("size", clientRelease.updateSize(appVersion));
            update.put("path", clientRelease.updateDownloadUrl(appVersion));
            if (!clientRelease.changeLines().isEmpty()) {
                update.put("changes", clientRelease.changeLines());
            }
            String releaseNotes = clientRelease.releaseNotesFor(appVersion);
            if (!releaseNotes.isEmpty()) {
                update.put("releaseNotes", releaseNotes);
            }
            response.put("update", update);
        }
        // 取走即從佇列移除，之後若回應沒送到桌面端（逾時、斷線）這批指令就遺失；
        // 所以放在組好其他欄位之後，只剩序列化與寫出這一段無法補救。
        List<String> drainedActions = clientStore.drainPendingActions(clientId);
        response.put("action", drainedActions.isEmpty() ? "NONE" : drainedActions.get(0));
        response.put("actions", drainedActions);
        if (logDrained && !drainedActions.isEmpty()) {
            clientStore.appendClientEvent(clientId, "桌面端心跳已取走指令：" + String.join("、", drainedActions));
        }
        ctx.json(response);
    }








    private void status(Context ctx) {
        String viewer = authService.sessionUser(ctx);
        if (viewer == null) {
            ctx.status(HttpStatus.UNAUTHORIZED).json(Map.of("success", false, "message", "未登入或權限不足"));
            return;
        }
        List<Map<String, Object>> visible = visibleClientsFor(viewer, clientStore.publicClientsSnapshot());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("serverTimestamp", Instant.now().toString());
        payload.put("serverVersion", SERVER_VERSION);
        payload.put("serverBuildTime", BUILD_INFO.buildTimeIso());
        payload.put("totalClients", visible.size());
        payload.put("clients", visible);
        ctx.json(payload);
    }

    /**
     * #1926 依登入帳號過濾裝置清單並標上所屬帳號（owner）：admin 收到全部（前端預設只顯示自己的，
     * 打開「顯示全部裝置」才看到其他帳號的），一般帳號只收到自己名下的裝置。
     */
    List<Map<String, Object>> visibleClientsFor(String viewer, List<Map<String, Object>> clients) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (clients == null || viewer == null) {
            return out;
        }
        boolean admin = AuthService.ADMIN.equals(viewer);
        for (Map<String, Object> c : clients) {
            if (c == null) {
                continue;
            }
            String owner = accountStore.effectiveOwnerOf(String.valueOf(c.get("clientId")));
            if (!admin && !owner.equals(viewer)) {
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<>(c);
            copy.put("owner", owner);
            out.add(copy);
        }
        return out;
    }

    /** #1926 admin 可以操作所有裝置；一般帳號只能操作自己名下的（沒登記的舊裝置算 admin 的）。 */
    private boolean canManageDevice(String viewer, String clientId) {
        if (AuthService.ADMIN.equals(viewer)) {
            return true;
        }
        return viewer != null && viewer.equals(accountStore.ownerOf(clientId));
    }

    private String requireDeviceWrite(Context ctx, String clientId) {
        String viewer = httpSecurity.requireSignedInWrite(ctx);
        if (viewer == null) {
            return null;
        }
        if (!canManageDevice(viewer, clientId)) {
            ctx.status(HttpStatus.FORBIDDEN).json(Map.of("success", false, "message", "這台裝置不屬於你的帳號"));
            return null;
        }
        return viewer;
    }

    private void cancelSchedule(Context ctx) {
        String clientId = ctx.pathParam("clientId");
        if (requireDeviceWrite(ctx, clientId) == null) {
            return;
        }
        clientStore.queueClientAction(clientId, "CANCEL_SCHEDULE");
        broadcaster.broadcast(statusUpdatePayload());
        ctx.json(Map.of("success", true, "message", "已成功將【取消所有排程】指令派送至 " + clientId + " 佇列"));
    }

    private void cancelTask(Context ctx) {
        String clientId = ctx.pathParam("clientId");
        if (requireDeviceWrite(ctx, clientId) == null) {
            return;
        }
        String taskId = ctx.pathParam("taskId");
        clientStore.queueClientAction(clientId, "CANCEL_TASK:" + taskId);
        broadcaster.broadcast(statusUpdatePayload());
        ctx.json(Map.of("success", true, "message", "已成功將【取消任務 " + taskId + "】指令派送至 " + clientId + " 佇列"));
    }

    private void deleteClient(Context ctx) {
        String clientId = ctx.pathParam("clientId");
        if (requireDeviceWrite(ctx, clientId) == null) {
            return;
        }
        clientStore.deleteClient(clientId);
        // 一併釋放帳號歸屬：移除後同一個裝置 ID 可以改由別的帳號（或新 Token）連上，不再回 403 DEVICE_OWNED
        accountStore.releaseDevice(clientId);
        broadcaster.broadcast(statusUpdatePayload());
        clientEventHub.friendPresenceChanged(PeerFileRules.normalizeClientId(clientId), "removed");
        ctx.json(Map.of("success", true, "message", "已移除設備紀錄：" + clientId));
    }


    /** 首頁：個人介紹（#1464），免登入、無秘密 token。 */
    private void publicHome(Context ctx) {
        String html = applyServerBuildTokens(DonatePageTokens.apply(readResource("/public/index.html")));
        html = replaceBetween(html, HOME_ABOUT_START, HOME_ABOUT_END,
                com.example.server.web.HomeAboutRoutes.escapeHtml(aboutText()));
        ctx.header("Cache-Control", PAGE_CACHE);
        ctx.html(html);
    }

    /** #1791 網頁版茶水間 BBS：自成一頁的終端機畫面，連同站 {@code /ws/bbs}。 */
    private void publicBbs(Context ctx) {
        ctx.header("Cache-Control", PAGE_CACHE);
        ctx.header("Content-Security-Policy", com.example.server.web.HttpSecurity.cspForWebSocketPage(ctx.host()));
        ctx.html(applyServerBuildTokens(readResource("/public/bbs.html")));
    }

    /** #1811 經絡穴位手機版：清單／搜尋／詳細都在前端，資料讀 {@code /meridian-data/acupoints.json}。 */
    private void publicMeridian(Context ctx) {
        ctx.header("Cache-Control", PAGE_CACHE);
        ctx.html(applyServerBuildTokens(readResource("/public/meridian.html")));
    }

    /** 不公開的 GNM Body 3D 模型對照測試頁（不列入導覽、禁止搜尋索引）。 */
    private void publicMeridianGnmTest(Context ctx) {
        ctx.header("Cache-Control", PAGE_CACHE);
        ctx.header("X-Robots-Tag", "noindex, nofollow");
        ctx.html(applyServerBuildTokens(readResource("/public/meridian-gnm-test.html")));
    }

    /** #1811 manifest 與 Service Worker：帶建置戳記（快取名稱跟著換版），不可被長快取。 */
    private static void sendPwaText(Context ctx, String resource, String contentType) {
        ctx.header("Cache-Control", "no-cache");
        ctx.contentType(contentType + "; charset=utf-8");
        ctx.result(applyServerBuildTokens(readResource(resource)));
    }

    /** 裝置管理頁：未登入顯示登入提示，登入後才看得到裝置與操作（寫入另有 CSRF 檢查）。 */
    private void adminConsole(Context ctx) {
        String viewer = authService.sessionUser(ctx);
        boolean authenticated = viewer != null;
        String csrf = "";
        if (authenticated) {
            String session = ctx.cookie("auth");
            if (session != null) {
                csrf = authService.csrfTokenForSession(session);
            }
        }
        String html = applyAuthPageTokens(applyServerBuildTokens(
                DonatePageTokens.apply(readResource("/public/console.html"))),
                viewer, csrf);
        ctx.header("Cache-Control", PAGE_CACHE);
        ctx.html(html);
    }

    private static String applyServerBuildTokens(String html) {
        return html
                .replace("{{SERVER_VERSION}}", SERVER_VERSION)
                .replace("{{SITE_VERSION_HTML}}", com.example.server.web.SiteVersion.headerHtml(
                        SERVER_VERSION, SITE_COMMIT, BUILD_INFO.buildTimeIso()))
                .replace("{{SERVER_BUILD_TIME}}", serverBuildLabel())
                .replace("{{SERVER_ASSET_QUERY}}", serverAssetQuery())
                .replace("{{SERVER_JS_BASE}}", versionedJsHostedPath());
    }

    /**
     * 首頁 ES module 的版本化根路徑（例如 {@code /js/v-4.0.0.202611281607}）。
     * 進入口與相對／動態 import 都走這裡，才能避開未帶查詢字串、已快取 24 小時的舊模組。
     */
    static String versionedJsHostedPath() {
        String q = serverAssetQuery();
        if (q == null || q.isBlank()) {
            return "/js/v-dev";
        }
        return "/js/v-" + q;
    }

    /**
     * 靜態 JS/CSS 的快取破壞參數。版本號在多次部署之間可能不變，
     * 必須再串上建置時間，否則手機仍會用 max-age=86400 的舊檔
     * （例如 #819 把 login.css 移出 index 後，舊 JS 不會去載 CSS）。
     */
    static String serverAssetQuery() {
        String ver = SERVER_VERSION == null ? "" : SERVER_VERSION.trim();
        String built = compactAssetBuildStamp(serverBuildLabel());
        if (built.isEmpty()) {
            return ver;
        }
        if (ver.isEmpty()) {
            return built;
        }
        return ver + "." + built;
    }

    static String compactAssetBuildStamp(String label) {
        if (label == null) {
            return "";
        }
        String trimmed = label.trim();
        if (trimmed.isEmpty() || trimmed.contains("開發")) {
            return "";
        }
        return trimmed.replaceAll("[^0-9A-Za-z]+", "");
    }

    static String applyAuthPageTokens(String html, String viewer, String csrfToken) {
        boolean authenticated = viewer != null;
        boolean admin = AuthService.ADMIN.equals(viewer);
        String safeCsrf = csrfToken == null ? "" : HtmlEscape.escape(csrfToken);
        // 帳號只允許英數字與 _.-，仍跳脫一次（同時放在 HTML 與 JS 字串裡）
        String safeUser = authenticated ? HtmlEscape.escape(viewer) : "";
        String bodyClass = !authenticated ? "is-guest" : (admin ? "is-authenticated is-admin" : "is-authenticated is-member");
        return html
                .replace("{{AUTH_BODY_CLASS}}", bodyClass)
                .replace("{{AUTH_JS_BOOL}}", authenticated ? "true" : "false")
                .replace("{{AUTH_ADMIN_JS_BOOL}}", admin ? "true" : "false")
                .replace("{{AUTH_USERNAME}}", safeUser)
                .replace("{{CSRF_TOKEN}}", safeCsrf);
    }

    private static void applyStaticCache(StaticFileConfig sf, String cacheControl) {
        if (sf.headers == null) {
            sf.headers = new HashMap<>();
        }
        sf.headers.put("Cache-Control", cacheControl);
    }

    /** Render 容器是 UTC，後台固定以台北時間顯示。 */
    private static String serverBuildLabel() {
        String label = BUILD_INFO.buildTimeLabel(BuildInfo.TAIPEI);
        return label.isEmpty() ? "開發版" : label;
    }

    /**
     * #1926 帳號被停用（或刪除）時：踢掉網頁登入、關掉主控台連線與它名下裝置的即時連線，
     * 裝置從清單移除（好友清單立刻看不到）；重新啟用後下次心跳會再出現。
     */
    private void onAccountLockedOut(String username, List<String> devices) {
        authService.revokeSessionsFor(username);
        broadcaster.closeViewer(username);
        for (String deviceId : devices) {
            String id = PeerFileRules.normalizeClientId(deviceId);
            clientEventHub.disconnect(id);
            if (clientStore.deleteClient(id)) {
                clientEventHub.friendPresenceChanged(id, "removed");
            }
        }
        broadcaster.broadcast(statusUpdatePayload());
    }

    private Map<String, Object> statusUpdatePayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "STATUS_UPDATE");
        payload.put("clients", clientStore.publicClientsSnapshot());
        return payload;
    }


    private void setAuthCookie(Context ctx, String value) {
        AuthCookies.setAuthCookie(ctx, value, System.getenv());
    }

    private void clearAuthCookie(Context ctx) {
        AuthCookies.clearAuthCookie(ctx, System.getenv());
    }

    private static String readResource(String path) {
        try (InputStream in = ServerApp.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read resource: " + path, e);
        }
    }


    /**
     * 判斷是否為同階段亂序晚到的舊心跳。
     * 客戶端重啟後 heartbeatSeq 會從 1 重數，此時應接受並覆蓋，否則會一直停在過期狀態：
     * 後台顯示離線／任務不同步，但桌面端仍以為連線正常。
     */
    static boolean isOutOfOrderStaleHeartbeat(long incomingSeq, long storedSeq) {
        if (incomingSeq <= 0 || storedSeq <= 0 || incomingSeq >= storedSeq) {
            return false;
        }
        // 重啟特徵：seq 回到開頭，或大幅倒退（遠超過短時間內的亂序差距）
        if (incomingSeq <= 10 || (storedSeq - incomingSeq) > 20) {
            return false;
        }
        return true;
    }
}
