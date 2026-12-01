package com.example.service;

import com.example.ui.TransferProgressDialog;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.Window;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import javax.net.ssl.HttpsURLConnection;
import javax.swing.SwingUtilities;
import javax.net.ssl.SSLContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 正式 jar 不含任何平台的 Playwright driver（{@code driver/**} 於 shade 排除）。
 * 首次需要 Playwright 時自微軟 CDN 下載並解壓至 {@code ~/.punchclock/playwright-driver/<版本>/}，
 * 以 {@code playwright.cli.dir} 指向；開發／測試 classpath 若仍內嵌 driver 則不另外下載。
 */
public final class PlaywrightNodeSupport {

    static final String NODEJS_PATH_PROPERTY = "playwright.nodejs.path";
    static final String CLI_DIR_PROPERTY = "playwright.cli.dir";
    static final String IGNORE_EMBEDDED_PROPERTY = "playwright.driver.ignoreEmbedded";
    static final String INSTALL_MARKER = "driver.zip.sha256";
    static final String PLAYWRIGHT_DOWNLOAD_HOST =
            "https://cdn.playwright.dev/dbazure/download/playwright";

    private static final Pattern VERSION_FIELD = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");
    private static final long MIN_NODE_BYTES = 8L * 1024 * 1024;
    private static final long MAX_COMPRESSED_BYTES = 80L * 1024 * 1024;
    private static final int DOWNLOAD_BUFFER = 64 * 1024;
    static final int MAX_DOWNLOAD_REDIRECTS = 8;
    static final int HTTP_TEMP_REDIRECT = 307;
    static final int HTTP_PERM_REDIRECT = 308;

    private static volatile boolean trustAllSsl = false;
    private static volatile String serverUrl = "";
    private static final Object STICKY_RELAY_LOCK = new Object();
    private static volatile String stickyRelayServerUrl = "";
    private static volatile long stickyRelayUntilMs = 0L;
    private static final long STICKY_RELAY_TTL_MS = 10L * 60L * 1000L;
    private static final ThreadLocal<Boolean> SIMULATE_DIRECT_FAILURE_FOR_TESTS = new ThreadLocal<>();
    private static final ThreadLocal<DownloadSession> ACTIVE_DOWNLOAD_SESSION = new ThreadLocal<>();
    private static final AtomicInteger DIRECT_DOWNLOAD_ATTEMPTS_FOR_TESTS = new AtomicInteger();

    private PlaywrightNodeSupport() {}

    public static void setTrustAllSsl(boolean trustAllSsl) {
        PlaywrightNodeSupport.trustAllSsl = trustAllSsl;
    }

    public static boolean isTrustAllSsl() {
        return trustAllSsl;
    }

    /** 同事設定的 Server 網址；若是中繼 Proxy，驅動下載失敗時會自動改走代抓。 */
    public static void setServerUrl(String url) {
        String next = formatServerUrl(url);
        synchronized (STICKY_RELAY_LOCK) {
            if (!next.equals(serverUrl)) {
                clearStickyRelayPreference();
            }
            serverUrl = next;
        }
    }

    public static String getServerUrl() {
        return serverUrl;
    }

    static void setSimulateDirectDownloadFailureForTests(boolean enabled) {
        if (enabled) {
            SIMULATE_DIRECT_FAILURE_FOR_TESTS.set(true);
        } else {
            SIMULATE_DIRECT_FAILURE_FOR_TESTS.remove();
        }
    }

    static void clearStickyRelayPreferenceForTests() {
        clearStickyRelayPreference();
    }

    static int directDownloadAttemptsForTests() {
        return DIRECT_DOWNLOAD_ATTEMPTS_FOR_TESTS.get();
    }

    static void resetDirectDownloadAttemptsForTests() {
        DIRECT_DOWNLOAD_ATTEMPTS_FOR_TESTS.set(0);
    }

    private static void countDirectDownloadAttemptForTests() {
        DIRECT_DOWNLOAD_ATTEMPTS_FOR_TESTS.incrementAndGet();
    }

    private static void clearStickyRelayPreference() {
        stickyRelayServerUrl = "";
        stickyRelayUntilMs = 0L;
    }

    private static void rememberStickyRelaySuccess() {
        synchronized (STICKY_RELAY_LOCK) {
            if (serverUrl != null && !serverUrl.isEmpty()) {
                stickyRelayServerUrl = serverUrl;
                stickyRelayUntilMs = System.currentTimeMillis() + STICKY_RELAY_TTL_MS;
            }
        }
    }

    private static boolean shouldUseStickyRelay(URI target) {
        if (target == null || isRelayDownloadUri(target) || toRelayDownloadUri(target) == null) {
            return false;
        }
        synchronized (STICKY_RELAY_LOCK) {
            if (stickyRelayServerUrl.isEmpty() || !stickyRelayServerUrl.equals(serverUrl)) {
                return false;
            }
            if (stickyRelayUntilMs > 0L && System.currentTimeMillis() > stickyRelayUntilMs) {
                clearStickyRelayPreference();
                return false;
            }
            return true;
        }
    }

    static String formatServerUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        if (trimmed.endsWith("/")) {
            return trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    static String preferredRelayBase() {
        return preferredRelayBase(serverUrl);
    }

    static String preferredRelayBase(String configured) {
        String base = formatServerUrl(configured);
        if (base.isEmpty()) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (uri.getScheme() == null || uri.getHost() == null) {
            return null;
        }
        if (!isLikelyRelayServer(uri)) {
            return null;
        }
        return base;
    }

    static boolean isLikelyRelayServer(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (isCloudHost(host)) {
            return false;
        }
        if (isPrivateOrLocalHost(host)) {
            return true;
        }
        // 同事通常把中繼設成 http://區網IP:埠；不要把 https 雲端站當成中繼。
        return "http".equals(scheme);
    }

    static boolean isCloudHost(String host) {
        return host.equals("onrender.com")
                || host.endsWith(".onrender.com")
                || host.equals("github.com")
                || host.endsWith(".github.com")
                || host.equals("githubusercontent.com")
                || host.endsWith(".githubusercontent.com")
                || host.equals("maven.org")
                || host.endsWith(".maven.org")
                || host.equals("playwright.dev")
                || host.endsWith(".playwright.dev")
                || host.equals("playwright.azureedge.net")
                || host.endsWith(".azureedge.net");
    }

    static boolean isPrivateOrLocalHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if ("localhost".equalsIgnoreCase(host) || host.endsWith(".local")) {
            return true;
        }
        try {
            InetAddress addr = InetAddress.getByName(host);
            return addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception ex) {
            return false;
        }
    }

    static boolean isRelayDownloadUri(URI uri) {
        if (uri == null || uri.getPath() == null) {
            return false;
        }
        String path = uri.getPath();
        return path.equals(RelayProxyService.PLAYWRIGHT_DRIVER_PATH)
                || path.startsWith(RelayProxyService.PLAYWRIGHT_DRIVER_PATH + "/");
    }

    static URI toRelayDownloadUri(URI target) {
        String base = preferredRelayBase();
        if (base == null || target == null || isRelayDownloadUri(target)) {
            return null;
        }
        if (!RelayProxyService.isAllowedPlaywrightDownload(target)) {
            return null;
        }
        return URI.create(base + RelayProxyService.PLAYWRIGHT_DRIVER_PATH
                + "?url=" + URLEncoder.encode(target.toString(), StandardCharsets.UTF_8));
    }

    /** 內建 Chromium／Firefox／WebKit 走 Playwright 原生下載時，若已設定中繼就改指向代抓路徑。 */
    static String playwrightDownloadHostForCreate() {
        String base = preferredRelayBase();
        if (base != null) {
            return base + RelayProxyService.PLAYWRIGHT_DRIVER_PATH;
        }
        return PLAYWRIGHT_DOWNLOAD_HOST;
    }

    static boolean isRetryableNetworkFailure(Throwable ex) {
        Throwable t = ex;
        int depth = 0;
        while (t != null && depth < 8) {
            if (t instanceof ConnectException
                    || t instanceof SocketTimeoutException
                    || t instanceof NoRouteToHostException
                    || t instanceof UnknownHostException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("timed out")
                        || lower.contains("time out")
                        || lower.contains("connection refused")
                        || lower.contains("network is unreachable")
                        || lower.contains("connection reset")) {
                    return true;
                }
            }
            Throwable next = t.getCause();
            if (next == t) {
                break;
            }
            t = next;
            depth++;
        }
        return false;
    }

    /** 僅在啟用「信任所有 SSL」時放寬 HTTPS 憑證驗證；未啟用則不改連線設定。 */
    static void applyTrustAllSsl(HttpURLConnection connection) {
        if (!trustAllSsl || !(connection instanceof HttpsURLConnection)) {
            return;
        }
        HttpsURLConnection https = (HttpsURLConnection) connection;
        SSLContext sc = HeartbeatService.trustAllSslContext();
        if (sc != null) {
            https.setSSLSocketFactory(sc.getSocketFactory());
        }
        https.setHostnameVerifier((h, s) -> true);
    }

    public static void ensureNodeForPackagedApp(Consumer<String> logger) {
        if (embeddedNodePresent()) {
            return;
        }
        String existingCli = System.getProperty(CLI_DIR_PROPERTY, "").trim();
        if (!existingCli.isEmpty()) {
            try {
                Path existing = Path.of(existingCli);
                if (isDriverInstalled(existing, platformId())) {
                    return;
                }
            } catch (IOException ignored) {
            }
        }
        if (!System.getProperty(NODEJS_PATH_PROPERTY, "").trim().isEmpty()) {
            return;
        }
        try {
            Path home = Path.of(System.getProperty("user.home", "."));
            String platform = platformId();
            String version = resolvedPlaywrightVersion();
            Path installDir = driverInstallDir(home, version, platform);
            if (isDriverInstalled(installDir, platform) && hasValidMarker(installDir)) {
                applyCliDir(installDir, logger);
                return;
            }
            if (logger != null) {
                logger.accept("[初始化] 正在下載瀏覽器驅動（首次需連網，約數十 MB）…");
            }
            runDownloadWithOptionalUi(logger, (session) ->
                    downloadAndInstallDriver(home, version, platform, installDir, session));
            applyCliDir(installDir, logger);
        } catch (TransferIo.CancelledException e) {
            throw new IllegalStateException("已取消瀏覽器驅動下載", e);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "無法準備瀏覽器驅動：" + e.getMessage()
                            + "。請確認可連線至 Playwright 官方 CDN 或 Maven Central（driver-bundle）。",
                    e);
        }
    }

    private static void applyCliDir(Path installDir, Consumer<String> logger) {
        String absolute = installDir.toAbsolutePath().normalize().toString();
        System.setProperty(CLI_DIR_PROPERTY, absolute);
        if (logger != null) {
            logger.accept("[初始化] 瀏覽器驅動就緒：" + absolute);
        }
    }

    static boolean embeddedNodePresent() {
        if (Boolean.getBoolean(IGNORE_EMBEDDED_PROPERTY)) {
            return false;
        }
        String platform = platformId();
        String resource = "/driver/" + platform + "/" + nodeFileName(platform);
        return PlaywrightNodeSupport.class.getResource(resource) != null;
    }

    static String platformId() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean arm = arch.contains("aarch64") || arch.contains("arm");
        if (os.contains("win")) {
            return "win32_x64";
        }
        if (os.contains("mac")) {
            return arm ? "mac-arm64" : "mac";
        }
        return arm ? "linux-arm64" : "linux";
    }

    static String nodeFileName(String platform) {
        return "win32_x64".equals(platform) ? "node.exe" : "node";
    }

    static Path driverInstallDir(Path home, String version, String platform) {
        return home.resolve(".punchclock")
                .resolve("playwright-driver")
                .resolve(version)
                .resolve(platform);
    }

    static Path nodeDestination(Path home, String version, String platform) {
        return driverInstallDir(home, version, platform).resolve(nodeFileName(platform));
    }

    static void validateDriverCoordinates(String version, String platform) {
        if (version == null || !version.matches("[0-9A-Za-z][0-9A-Za-z._-]{0,40}")
                || platform == null || !platform.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("瀏覽器驅動版本或平台無法使用");
        }
    }

    static List<URI> driverDownloadUrls(String version, String platform) {
        validateDriverCoordinates(version, platform);
        String file = "playwright-" + version + "-" + platform + ".zip";
        String[] hosts = {
            PLAYWRIGHT_DOWNLOAD_HOST + "/builds/driver",
            "https://playwright.download.prss.microsoft.com/dbazure/download/playwright/builds/driver",
            "https://playwright.azureedge.net/builds/driver",
        };
        List<URI> out = new ArrayList<>();
        for (String host : hosts) {
            out.add(URI.create(host + "/" + file));
        }
        out.add(mavenDriverBundle(version));
        return Collections.unmodifiableList(out);
    }

    static URI driverZipUrl(String version, String platform, boolean cdnFallback) {
        validateDriverCoordinates(version, platform);
        String file = "playwright-" + version + "-" + platform + ".zip";
        if (cdnFallback) {
            return URI.create(PLAYWRIGHT_DOWNLOAD_HOST + "/builds/driver/" + file);
        }
        return URI.create("https://playwright.azureedge.net/builds/driver/" + file);
    }

    static List<URI> chromiumBrowserArchiveUrls(int revision, String platform) {
        if (platform == null || !platform.matches("[a-z0-9_-]+") || revision <= 0) {
            throw new IllegalArgumentException("瀏覽器驅動平台或 revision 無法使用");
        }
        String archivePlatform = chromiumArchivePlatform(platform);
        String file = "chromium-" + archivePlatform + ".zip";
        String[] hosts = {
            PLAYWRIGHT_DOWNLOAD_HOST + "/builds/chromium/" + revision,
            "https://playwright.download.prss.microsoft.com/dbazure/download/playwright/builds/chromium/"
                    + revision,
        };
        List<URI> out = new ArrayList<>();
        for (String host : hosts) {
            out.add(URI.create(host + "/" + file));
        }
        return Collections.unmodifiableList(out);
    }

    static String chromiumArchivePlatform(String platform) {
        if ("mac-arm64".equals(platform)) {
            return "mac-arm64";
        }
        if ("mac".equals(platform)) {
            return "mac";
        }
        if ("win32_x64".equals(platform)) {
            return "win64";
        }
        if ("linux-arm64".equals(platform)) {
            return "linux-arm64";
        }
        return "linux";
    }

    static int readBundledChromiumRevision(String platform) throws IOException {
        String resource = "/driver/" + platform + "/package/browsers.json";
        try (InputStream in = PlaywrightNodeSupport.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("找不到瀏覽器版本清單");
            }
            return parseChromiumRevision(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static int readInstalledChromiumRevision(Path driverPlatformDir) throws IOException {
        Path browsers = driverPlatformDir.resolve("package").resolve("browsers.json");
        if (!Files.isRegularFile(browsers)) {
            throw new IOException("找不到瀏覽器版本清單");
        }
        return parseChromiumRevision(Files.readString(browsers, StandardCharsets.UTF_8));
    }

    private static int parseChromiumRevision(String json) throws IOException {
        // browsers.json 是 { "browsers": [ { "name": "chromium", "revision": "1148", ... }, ... ] }
        Matcher matcher = Pattern.compile(
                        "\"name\"\\s*:\\s*\"chromium\"\\s*,[\\s\\S]{0,200}?\"revision\"\\s*:\\s*\"(\\d+)\"")
                .matcher(json);
        if (!matcher.find()) {
            throw new IOException("找不到 Chromium revision");
        }
        return Integer.parseInt(matcher.group(1));
    }

    static String resolvedPlaywrightVersion() throws IOException {
        if (embeddedNodePresent()) {
            return playwrightVersion(platformId());
        }
        return readBundledPlaywrightVersion();
    }

    static String readBundledPlaywrightVersion() throws IOException {
        String resource = "/META-INF/maven/com.microsoft.playwright/playwright/pom.properties";
        try (InputStream in = PlaywrightNodeSupport.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("找不到 Playwright 版本");
            }
            Properties props = new Properties();
            props.load(in);
            String version = props.getProperty("version", "").trim();
            if (!version.matches("[0-9A-Za-z][0-9A-Za-z._-]{0,40}")) {
                throw new IOException("Playwright 版本無法使用");
            }
            return version;
        }
    }

    static String playwrightVersion(String platform) throws IOException {
        String resource = "/driver/" + platform + "/package/package.json";
        try (InputStream in = PlaywrightNodeSupport.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("找不到瀏覽器驅動版本");
            }
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher matcher = VERSION_FIELD.matcher(json);
            if (!matcher.find()) {
                throw new IOException("找不到瀏覽器驅動版本");
            }
            String version = matcher.group(1).trim();
            if (!version.matches("[0-9A-Za-z][0-9A-Za-z._-]{0,40}")) {
                throw new IOException("瀏覽器驅動版本無法使用");
            }
            return version;
        }
    }

    static boolean isDriverInstalled(Path dir, String platform) throws IOException {
        Path node = dir.resolve(nodeFileName(platform));
        if (!Files.isRegularFile(node) || Files.size(node) < MIN_NODE_BYTES) {
            return false;
        }
        return Files.isRegularFile(dir.resolve("package").resolve("cli.js"));
    }

    static boolean hasValidMarker(Path installDir) throws IOException {
        Path marker = installDir.resolve(INSTALL_MARKER);
        if (!Files.isRegularFile(marker)) {
            return false;
        }
        String stored = Files.readString(marker, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        return stored.matches("[0-9a-f]{64}");
    }

    static void verifySha256Hex(String expected, String actual) throws IOException {
        if (expected == null || actual == null
                || !expected.equalsIgnoreCase(actual.trim())) {
            throw new IOException("瀏覽器驅動完整性驗證失敗（SHA-256 不符）");
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(data);
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String sha256Hex(InputStream in) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[DOWNLOAD_BUFFER];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder out = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            out.append(String.format("%02x", b));
        }
        return out.toString();
    }

    private static void downloadAndInstallDriver(
            Path home, String version, String platform, Path installDir, DownloadSession session)
            throws IOException {
        IOException lastFailure = null;
        for (URI uri : driverDownloadUrls(version, platform)) {
            if (uri.getPath().endsWith(".jar")) {
                continue;
            }
            try {
                downloadAndInstallFromZip(installDir, platform, uri, session);
                return;
            } catch (TransferIo.CancelledException e) {
                throw e;
            } catch (IOException e) {
                lastFailure = e;
            }
        }
        try {
            downloadAndInstallFromMavenBundle(installDir, version, platform, session);
            return;
        } catch (IOException e) {
            if (lastFailure == null) {
                throw e;
            }
            throw new IOException(lastFailure.getMessage() + "；Maven 備援：" + e.getMessage(), e);
        }
    }

    private static void downloadAndInstallFromZip(
            Path installDir, String platform, URI uri, DownloadSession session)
            throws IOException {
        Path parent = installDir.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmpZip = Files.createTempFile(parent != null ? parent : installDir, "pw-driver-", ".zip");
        try {
            String hash = downloadZipToFile(uri, tmpZip, session);
            session.throwIfCancelled();
            session.preparing("正在解壓瀏覽器驅動…");
            if (Files.isDirectory(installDir)) {
                cleanInstallDir(installDir);
            }
            Files.createDirectories(installDir);
            try {
                extractZip(tmpZip, installDir, session.cancel);
                finalizeDriverInstall(installDir, platform, hash);
            } catch (IOException e) {
                cleanInstallDir(installDir);
                throw e;
            }
        } finally {
            Files.deleteIfExists(tmpZip);
        }
    }

    static String downloadZipToFile(URI uri, Path dest, DownloadSession session) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            downloadToFile(uri, dest, session, digest);
            return toHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void cleanInstallDir(Path installDir) throws IOException {
        if (!Files.isDirectory(installDir)) {
            return;
        }
        try (var stream = Files.walk(installDir)) {
            stream.sorted((a, b) -> b.compareTo(a))
                    .filter(path -> !path.equals(installDir))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        }
    }

    private static void extractZip(Path zip, Path dest, TransferCancel cancel) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (cancel != null) {
                    cancel.throwIfCancelled();
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(dest.resolve(entry.getName()));
                } else {
                    Path target = dest.resolve(entry.getName()).normalize();
                    if (!target.startsWith(dest)) {
                        throw new IOException("驅動壓縮檔路徑異常");
                    }
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                in.closeEntry();
            }
        }
    }

    private static void finalizeDriverInstall(Path installDir, String platform, String markerHash)
            throws IOException {
        Path node = installDir.resolve(nodeFileName(platform));
        if (!Files.isRegularFile(node) || Files.size(node) < MIN_NODE_BYTES) {
            throw new IOException("解壓後找不到瀏覽器驅動執行檔");
        }
        node.toFile().setExecutable(true);
        if (!Files.isRegularFile(installDir.resolve("package").resolve("cli.js"))) {
            throw new IOException("解壓後瀏覽器驅動不完整");
        }
        Files.writeString(installDir.resolve(INSTALL_MARKER), markerHash + "\n", StandardCharsets.UTF_8);
    }

    private static void downloadAndInstallFromMavenBundle(
            Path installDir, String version, String platform, DownloadSession session) throws IOException {
        URI uri = mavenDriverBundle(version);
        Path parent = installDir.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String mavenStatus = trustAllSsl
                ? "正在自 Maven Central 取得瀏覽器驅動（SSL 信任全部憑證）…"
                : "正在自 Maven Central 取得瀏覽器驅動…";
        session.preparing("[初始化] " + mavenStatus);
        IOException rangeFailure = null;
        try {
            installPlatformFromMavenBundle(
                    new HttpRangeSource(uri, session.cancel), installDir, platform, session, true);
            return;
        } catch (TransferIo.CancelledException e) {
            throw e;
        } catch (IOException e) {
            rangeFailure = e;
        }
        session.preparing("[初始化] " + mavenStatus);
        Path tmpJar = Files.createTempFile(parent != null ? parent : installDir, "pw-bundle-", ".jar");
        try {
            downloadToFile(uri, tmpJar, session, null);
            session.throwIfCancelled();
            session.preparing("正在解壓瀏覽器驅動…");
            installPlatformFromMavenBundle(new FileRangeSource(tmpJar), installDir, platform, session, false);
        } catch (IOException e) {
            cleanInstallDir(installDir);
            if (rangeFailure != null && !(e instanceof TransferIo.CancelledException)) {
                throw new IOException(rangeFailure.getMessage() + "；" + e.getMessage(), e);
            }
            throw e;
        } finally {
            Files.deleteIfExists(tmpJar);
        }
    }

    private static void installPlatformFromMavenBundle(
            RangeSource source, Path installDir, String platform, DownloadSession session,
            boolean reportProgress) throws IOException {
        if (session != null) {
            session.throwIfCancelled();
        }
        if (Files.isDirectory(installDir)) {
            cleanInstallDir(installDir);
        }
        Files.createDirectories(installDir);
        try {
            extractDriverPlatformFromBundle(source, platform, installDir, reportProgress ? session : null);
            if (session != null) {
                session.throwIfCancelled();
            }
            try (InputStream in = Files.newInputStream(installDir.resolve(nodeFileName(platform)))) {
                finalizeDriverInstall(installDir, platform, sha256Hex(in));
            }
        } catch (IOException e) {
            cleanInstallDir(installDir);
            throw e;
        }
    }

    static void extractDriverPlatformFromBundle(RangeSource source, String platform, Path installDir)
            throws IOException {
        extractDriverPlatformFromBundle(source, platform, installDir, null);
    }

    /**
     * 自 driver-bundle JAR 取出指定平台的檔案。
     * 傳入 session 時，以所有待取檔案的壓縮大小總和當 total，每讀完一段就回報累計位元組給
     * {@link DownloadSession#progress}，進度視窗才看得到百分比與 MB。
     */
    static void extractDriverPlatformFromBundle(
            RangeSource source, String platform, Path installDir, DownloadSession session) throws IOException {
        String prefix = "driver/" + platform + "/";
        List<CentralFile> entries = listCentralFiles(source, prefix);
        if (entries.isEmpty()) {
            throw new IOException("驅動檔裡沒有平台 " + platform);
        }
        String nodeName = nodeFileName(platform);
        long total = 0L;
        for (CentralFile entry : entries) {
            String relative = entry.name.substring(prefix.length());
            if (!relative.isEmpty() && !relative.endsWith("/")) {
                total += entry.compressedSize;
            }
        }
        BundleProgress progress = session == null ? null : new BundleProgress(session, total);
        if (progress != null) {
            progress.start();
        }
        for (CentralFile entry : entries) {
            String relative = entry.name.substring(prefix.length());
            if (relative.isEmpty() || relative.endsWith("/")) {
                continue;
            }
            Path dest = installDir.resolve(relative).normalize();
            if (!dest.startsWith(installDir)) {
                throw new IOException("驅動壓縮檔路徑異常");
            }
            extractZipEntry(source, entry.name, dest, progress);
            if (relative.equals(nodeName)) {
                dest.toFile().setExecutable(true);
            }
        }
        if (progress != null) {
            progress.finish();
        }
    }

    /** 分段下載累計進度：已讀壓縮位元組 / 全部待取檔案的壓縮位元組。 */
    static final class BundleProgress {
        private final DownloadSession session;
        private final long total;
        private long done;
        private int lastLoggedPct = -1;

        BundleProgress(DownloadSession session, long total) {
            this.session = session;
            this.total = total > 0L ? total : -1L;
        }

        void start() {
            session.progress(0L, total);
        }

        void advance(long bytes) throws IOException {
            session.throwIfCancelled();
            if (bytes <= 0L) {
                return;
            }
            done += bytes;
            session.progress(total > 0L ? Math.min(done, total) : done, total);
            if (total > 0L) {
                int pct = (int) Math.min(100, (done * 100) / total);
                if (pct >= lastLoggedPct + 10 || pct == 100) {
                    lastLoggedPct = pct;
                    session.log("[初始化] 瀏覽器驅動下載中… " + pct + "%");
                }
            }
        }

        void finish() {
            if (total > 0L && done < total) {
                done = total;
                session.progress(total, total);
            }
        }
    }

    static final class CentralFile {
        final String name;
        final long compressedSize;

        CentralFile(String name, long compressedSize) {
            this.name = name;
            this.compressedSize = compressedSize;
        }
    }

    static List<String> listCentralFileEntries(RangeSource source, String prefix) throws IOException {
        List<String> names = new ArrayList<>();
        for (CentralFile file : listCentralFiles(source, prefix)) {
            names.add(file.name);
        }
        return names;
    }

    static List<CentralFile> listCentralFiles(RangeSource source, String prefix) throws IOException {
        long length = source.length();
        if (length < 22) {
            throw new IOException("驅動壓縮檔不完整");
        }
        int tailLen = (int) Math.min(length, 65557L);
        byte[] tail = source.read(length - tailLen, length - 1);
        int eocd = findEocd(tail);
        long cdSize = u32(tail, eocd + 12);
        long cdOffset = u32(tail, eocd + 16);
        if (cdSize <= 0 || cdSize > 20L * 1024 * 1024 || cdOffset < 0 || cdOffset >= length) {
            throw new IOException("驅動壓縮檔目錄無法讀取");
        }
        byte[] central = source.read(cdOffset, cdOffset + cdSize - 1);
        List<CentralFile> names = new ArrayList<>();
        int pos = 0;
        while (pos + 46 <= central.length) {
            if (u32(central, pos) != 0x02014b50L) {
                break;
            }
            long compressed = u32(central, pos + 20);
            int nameLen = u16(central, pos + 28);
            int extraLen = u16(central, pos + 30);
            int commentLen = u16(central, pos + 32);
            int nameStart = pos + 46;
            if (nameStart + nameLen > central.length) {
                break;
            }
            String name = new String(central, nameStart, nameLen, StandardCharsets.UTF_8);
            if (name.startsWith(prefix) && compressed > 0 && !name.endsWith("/")) {
                names.add(new CentralFile(name, compressed));
            }
            pos = nameStart + nameLen + extraLen + commentLen;
        }
        return names;
    }

    static void downloadToFile(URI uri, Path dest, DownloadSession session) throws IOException {
        downloadToFile(uri, dest, session, null);
    }

    static void downloadToFile(URI uri, Path dest, DownloadSession session, MessageDigest digest)
            throws IOException {
        TransferCancel cancel = session == null ? null : session.cancel;
        DownloadSession previous = ACTIVE_DOWNLOAD_SESSION.get();
        if (session != null) {
            ACTIVE_DOWNLOAD_SESSION.set(session);
        }
        HttpURLConnection connection = null;
        boolean complete = false;
        try {
            connection = openDownload(uri, cancel);
            if (cancel != null) {
                cancel.throwIfCancelled();
                HttpURLConnection abort = connection;
                cancel.onCancel(() -> disconnectQuietly(abort));
            }
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("下載失敗（HTTP " + code + "）：" + uri);
            }
            long total = resolvedContentLength(connection);
            if (session != null) {
                session.progress(0L, total);
            }
            try (InputStream in = connection.getInputStream();
                 OutputStream out = Files.newOutputStream(dest)) {
                byte[] buffer = new byte[DOWNLOAD_BUFFER];
                long done = 0;
                int lastPct = -1;
                int read;
                while ((read = in.read(buffer)) >= 0) {
                    if (cancel != null) {
                        cancel.throwIfCancelled();
                    }
                    if (read > 0) {
                        if (digest != null) {
                            digest.update(buffer, 0, read);
                        }
                        out.write(buffer, 0, read);
                        done += read;
                        if (session != null) {
                            session.progress(done, total);
                            if (total > 0) {
                                int pct = (int) Math.min(100, (done * 100) / total);
                                if (pct >= lastPct + 10 || pct == 100) {
                                    lastPct = pct;
                                    session.log("[初始化] 瀏覽器驅動下載中… " + pct + "%");
                                }
                            }
                        }
                    }
                }
                if (cancel != null) {
                    cancel.throwIfCancelled();
                }
                if (total > 0L && done != total) {
                    throw new IOException("下載不完整（" + done + " / " + total + "）");
                }
            }
            complete = true;
        } catch (IOException e) {
            if (cancel != null && cancel.isCancelled()) {
                throw new TransferIo.CancelledException();
            }
            throw e;
        } finally {
            if (session != null) {
                if (previous == null) {
                    ACTIVE_DOWNLOAD_SESSION.remove();
                } else {
                    ACTIVE_DOWNLOAD_SESSION.set(previous);
                }
            }
            disconnectQuietly(connection);
            if (!complete) {
                Files.deleteIfExists(dest);
            }
        }
    }

    /** 最終回應的 Content-Length；未知或非法時回傳 -1，進度條改走不定進度。 */
    static long resolvedContentLength(HttpURLConnection connection) {
        if (connection == null) {
            return -1L;
        }
        long total = connection.getContentLengthLong();
        return total > 0L ? total : -1L;
    }

    static int httpHeadStatusFollowingRedirects(URI uri) throws IOException {
        return httpHeadStatusFollowingRedirects(uri, null);
    }

    static int httpHeadStatusFollowingRedirects(URI uri, TransferCancel cancel) throws IOException {
        HttpURLConnection connection = openFollowingRedirects(uri, "HEAD", null, 20_000, 60_000, cancel);
        try {
            return connection.getResponseCode();
        } finally {
            disconnectQuietly(connection);
        }
    }

    static HttpURLConnection openDownload(URI uri) throws IOException {
        return openDownload(uri, null);
    }

    static HttpURLConnection openDownload(URI uri, TransferCancel cancel) throws IOException {
        return openFollowingRedirects(uri, "GET", null, 20_000, 600_000, cancel);
    }

    static boolean isRedirectStatus(int code) {
        return code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == HTTP_TEMP_REDIRECT
                || code == HTTP_PERM_REDIRECT;
    }

    static HttpURLConnection openFollowingRedirects(
            URI uri, String method, String range, int connectTimeout, int readTimeout, TransferCancel cancel)
            throws IOException {
        if (!isRelayDownloadUri(uri) && shouldUseStickyRelay(uri)) {
            try {
                return openViaStickyRelay(uri, method, range, connectTimeout, readTimeout, cancel);
            } catch (IOException relayEx) {
                clearStickyRelayPreference();
                // 中繼本身失敗時清掉 sticky，讓後續可再試直連或已復原的中繼。
            }
        }
        if (Boolean.TRUE.equals(SIMULATE_DIRECT_FAILURE_FOR_TESTS.get()) && !isRelayDownloadUri(uri)) {
            countDirectDownloadAttemptForTests();
            ConnectException simulated = new ConnectException("connect timed out");
            return openViaRelayOrThrow(uri, method, range, connectTimeout, readTimeout, cancel, simulated);
        }
        try {
            if (!isRelayDownloadUri(uri)) {
                countDirectDownloadAttemptForTests();
            }
            return openFollowingRedirectsDirect(uri, method, range, connectTimeout, readTimeout, cancel);
        } catch (IOException ex) {
            if (isRelayDownloadUri(uri) || !isRetryableNetworkFailure(ex)) {
                throw ex;
            }
            return openViaRelayOrThrow(uri, method, range, connectTimeout, readTimeout, cancel, ex);
        }
    }

    private static HttpURLConnection openViaStickyRelay(
            URI uri, String method, String range, int connectTimeout, int readTimeout, TransferCancel cancel)
            throws IOException {
        URI relay = toRelayDownloadUri(uri);
        if (relay == null) {
            throw new IOException("沒有可用的中繼備援");
        }
        logRelayFallback();
        HttpURLConnection connection = openFollowingRedirectsDirect(
                relay, method, range, connectTimeout, readTimeout, cancel);
        rememberStickyRelaySuccess();
        return connection;
    }

    private static HttpURLConnection openViaRelayOrThrow(
            URI uri, String method, String range, int connectTimeout, int readTimeout,
            TransferCancel cancel, IOException directFailure) throws IOException {
        URI relay = toRelayDownloadUri(uri);
        if (relay == null) {
            throw directFailure;
        }
        logRelayFallback();
        try {
            HttpURLConnection connection = openFollowingRedirectsDirect(
                    relay, method, range, connectTimeout, readTimeout, cancel);
            rememberStickyRelaySuccess();
            return connection;
        } catch (IOException relayEx) {
            clearStickyRelayPreference();
            throw new IOException(directFailure.getMessage() + "；中繼備援：" + relayEx.getMessage(), relayEx);
        }
    }

    private static void logRelayFallback() {
        String message = "[初始化] 正在透過中繼 Proxy 下載瀏覽器驅動…";
        DownloadSession session = ACTIVE_DOWNLOAD_SESSION.get();
        if (session != null && session.noteRelayFallbackOnce()) {
            session.preparing(message);
        }
    }

    static HttpURLConnection openFollowingRedirectsDirect(
            URI uri, String method, String range, int connectTimeout, int readTimeout, TransferCancel cancel)
            throws IOException {
        if (uri == null) {
            throw new IOException("下載位址無效");
        }
        URI current = uri;
        HttpURLConnection connection = null;
        for (int hop = 0; hop < MAX_DOWNLOAD_REDIRECTS; hop++) {
            if (cancel != null) {
                cancel.throwIfCancelled();
            }
            disconnectQuietly(connection);
            connection = null;
            assertSupportedDownloadUri(current);
            connection = (HttpURLConnection) current.toURL().openConnection();
            applyTrustAllSsl(connection);
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("User-Agent", "SKLbaby");
            if (range != null && !range.isBlank()) {
                connection.setRequestProperty("Range", range);
            }
            int code = connection.getResponseCode();
            if (!isRedirectStatus(code)) {
                return connection;
            }
            String location = connection.getHeaderField("Location");
            if (location == null || location.isBlank()) {
                disconnectQuietly(connection);
                throw new IOException("下載轉址缺少 Location");
            }
            current = current.resolve(location.trim());
            drainRedirectBody(connection);
        }
        disconnectQuietly(connection);
        throw new IOException("下載轉址過多");
    }

    static void assertSupportedDownloadUri(URI uri) throws IOException {
        if (uri == null || uri.getScheme() == null) {
            throw new IOException("不支援的下載位址");
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IOException("不支援的下載位址：" + scheme);
        }
    }

    private static void drainRedirectBody(HttpURLConnection connection) {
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

    static void disconnectQuietly(HttpURLConnection connection) {
        if (connection == null) {
            return;
        }
        try {
            InputStream err = connection.getErrorStream();
            if (err != null) {
                err.close();
            }
        } catch (IOException ignored) {
        }
        connection.disconnect();
    }

    @FunctionalInterface
    interface DownloadWork {
        void run(DownloadSession session) throws IOException;
    }

    static final class DownloadSession {
        final Consumer<String> logger;
        final TransferIo.Progress progress;
        final TransferCancel cancel;
        final TransferProgressDialog dialog;
        private final AtomicBoolean relayFallbackLogged = new AtomicBoolean();

        DownloadSession(Consumer<String> logger, TransferIo.Progress progress, TransferCancel cancel,
                        TransferProgressDialog dialog) {
            this.logger = logger;
            this.progress = progress;
            this.cancel = cancel;
            this.dialog = dialog;
        }

        boolean noteRelayFallbackOnce() {
            return relayFallbackLogged.compareAndSet(false, true);
        }

        static DownloadSession of(Consumer<String> logger, TransferIo.Progress progress, TransferCancel cancel) {
            return new DownloadSession(logger, progress, cancel, null);
        }

        void throwIfCancelled() throws TransferIo.CancelledException {
            if (cancel != null) {
                cancel.throwIfCancelled();
            }
        }

        void log(String message) {
            if (logger != null && message != null) {
                logger.accept(message);
            }
        }

        void progress(long transferred, long total) {
            if (progress != null) {
                progress.onProgress(transferred, total);
            }
        }

        void preparing(String message) {
            log(message);
            if (dialog != null) {
                dialog.setPreparing(stripInitPrefix(message));
            }
        }
    }

    static String stripInitPrefix(String message) {
        if (message == null) {
            return "";
        }
        String prefix = "[初始化] ";
        return message.startsWith(prefix) ? message.substring(prefix.length()) : message;
    }

    static void runWithDownloadSessionForTests(DownloadSession session, DownloadWork work) throws IOException {
        DownloadSession previous = ACTIVE_DOWNLOAD_SESSION.get();
        if (session != null) {
            ACTIVE_DOWNLOAD_SESSION.set(session);
        }
        try {
            work.run(session);
        } finally {
            if (previous == null) {
                ACTIVE_DOWNLOAD_SESSION.remove();
            } else {
                ACTIVE_DOWNLOAD_SESSION.set(previous);
            }
        }
    }

    static void runDownloadWithOptionalUi(Consumer<String> logger, DownloadWork work) throws IOException {
        TransferCancel cancel = new TransferCancel();
        TransferProgressDialog dialog = openDownloadProgressDialog(cancel);
        TransferIo.Progress progress = dialog == null ? null : dialog::setProgress;
        DownloadSession session = new DownloadSession(logger, progress, cancel, dialog);
        DownloadSession previous = ACTIVE_DOWNLOAD_SESSION.get();
        ACTIVE_DOWNLOAD_SESSION.set(session);
        try {
            work.run(session);
            if (dialog != null) {
                dialog.finishAndAwait();
            }
        } finally {
            if (previous == null) {
                ACTIVE_DOWNLOAD_SESSION.remove();
            } else {
                ACTIVE_DOWNLOAD_SESSION.set(previous);
            }
            if (dialog != null) {
                dialog.close();
            }
        }
    }

    static boolean shouldShowDownloadProgressUi() {
        try {
            if (GraphicsEnvironment.isHeadless()) {
                return false;
            }
            for (Window window : Window.getWindows()) {
                if (window != null && window.isShowing()) {
                    return true;
                }
            }
            return false;
        } catch (HeadlessException ex) {
            return false;
        }
    }

    private static TransferProgressDialog openDownloadProgressDialog(TransferCancel cancel) {
        if (!shouldShowDownloadProgressUi()) {
            return null;
        }
        try {
            TransferProgressDialog[] holder = new TransferProgressDialog[1];
            Runnable open = () -> {
                holder[0] = TransferProgressDialog.open(findVisibleWindow(), "瀏覽器驅動");
                holder[0].setOnCancel(cancel::cancel);
                holder[0].setStatus("正在下載瀏覽器驅動（首次需連網，約數十 MB）…");
            };
            if (SwingUtilities.isEventDispatchThread()) {
                open.run();
            } else {
                SwingUtilities.invokeAndWait(open);
            }
            return holder[0];
        } catch (HeadlessException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.lang.reflect.InvocationTargetException ex) {
            return null;
        }
    }

    private static Component findVisibleWindow() {
        try {
            for (Window window : Window.getWindows()) {
                if (window != null && window.isShowing()) {
                    return window;
                }
            }
        } catch (HeadlessException ignored) {
        }
        return null;
    }

    static URI mavenDriverBundle(String version) {
        if (version == null || !version.matches("[0-9A-Za-z][0-9A-Za-z._-]{0,40}")) {
            throw new IllegalArgumentException("瀏覽器驅動版本無法使用");
        }
        return URI.create("https://repo1.maven.org/maven2/com/microsoft/playwright/driver-bundle/"
                + version + "/driver-bundle-" + version + ".jar");
    }

    /** 每段 Range 讀取的大小；大檔（node）分段讀才能回報進度與回應取消。 */
    static final int RANGE_CHUNK_BYTES = 2 * 1024 * 1024;

    static void extractZipEntry(RangeSource source, String entryName, Path dest) throws IOException {
        extractZipEntry(source, entryName, dest, null);
    }

    static void extractZipEntry(RangeSource source, String entryName, Path dest, BundleProgress progress)
            throws IOException {
        long length = source.length();
        if (length < 22) {
            throw new IOException("驅動壓縮檔不完整");
        }
        int tailLen = (int) Math.min(length, 65557L);
        byte[] tail = source.read(length - tailLen, length - 1);
        int eocd = findEocd(tail);
        long cdSize = u32(tail, eocd + 12);
        long cdOffset = u32(tail, eocd + 16);
        if (cdSize <= 0 || cdSize > 20L * 1024 * 1024 || cdOffset < 0 || cdOffset >= length) {
            throw new IOException("驅動壓縮檔目錄無法讀取");
        }
        byte[] central = source.read(cdOffset, cdOffset + cdSize - 1);
        ZipCentral entry = findCentral(central, entryName);
        if (entry.compressedSize <= 0 || entry.compressedSize > MAX_COMPRESSED_BYTES) {
            throw new IOException("驅動檔大小異常");
        }
        byte[] localPrefix = source.read(entry.localOffset, entry.localOffset + 29);
        if (u32(localPrefix, 0) != 0x04034b50L) {
            throw new IOException("驅動壓縮檔內容無法讀取");
        }
        int nameLen = u16(localPrefix, 26);
        int extraLen = u16(localPrefix, 28);
        long dataStart = entry.localOffset + 30L + nameLen + extraLen;
        byte[] compressed = readInChunks(source, dataStart, entry.compressedSize, progress);
        Path parent = dest.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = dest.resolveSibling(dest.getFileName().toString() + ".partial");
        try {
            writeInflated(tmp, compressed, entry.method, entry.uncompressedSize);
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
    }

    private static byte[] readInChunks(RangeSource source, long start, long size, BundleProgress progress)
            throws IOException {
        int total = Math.toIntExact(size);
        byte[] out = new byte[total];
        int filled = 0;
        while (filled < total) {
            int chunk = Math.min(RANGE_CHUNK_BYTES, total - filled);
            long from = start + filled;
            byte[] part = source.read(from, from + chunk - 1);
            if (part.length != chunk) {
                throw new IOException("驅動檔分段下載不完整（" + part.length + " / " + chunk + "）");
            }
            System.arraycopy(part, 0, out, filled, chunk);
            filled += chunk;
            if (progress != null) {
                progress.advance(chunk);
            }
        }
        return out;
    }

    private static void writeInflated(Path tmp, byte[] compressed, int method, long uncompressedSize) throws IOException {
        if (method == ZipEntry.STORED) {
            Files.write(tmp, compressed);
        } else if (method == ZipEntry.DEFLATED) {
            Inflater inflater = new Inflater(true);
            try (InputStream in = new InflaterInputStream(new ByteArrayInputStream(compressed), inflater);
                 OutputStream out = Files.newOutputStream(tmp)) {
                in.transferTo(out);
            } finally {
                inflater.end();
            }
        } else {
            throw new IOException("不支援的驅動壓縮方式");
        }
        long actual = Files.size(tmp);
        if (uncompressedSize > 0 && actual != uncompressedSize) {
            throw new IOException("驅動檔大小不符");
        }
    }

    private static int findEocd(byte[] tail) throws IOException {
        for (int i = tail.length - 22; i >= 0; i--) {
            if (u32(tail, i) == 0x06054b50L) {
                int commentLen = u16(tail, i + 20);
                if (i + 22 + commentLen == tail.length) {
                    return i;
                }
            }
        }
        throw new IOException("驅動壓縮檔目錄無法讀取");
    }

    private static ZipCentral findCentral(byte[] central, String entryName) throws IOException {
        int pos = 0;
        while (pos + 46 <= central.length) {
            if (u32(central, pos) != 0x02014b50L) {
                break;
            }
            long compressed = u32(central, pos + 20);
            long uncompressed = u32(central, pos + 24);
            int nameLen = u16(central, pos + 28);
            int extraLen = u16(central, pos + 30);
            int commentLen = u16(central, pos + 32);
            long localOffset = u32(central, pos + 42);
            if (compressed == 0xffffffffL || uncompressed == 0xffffffffL || localOffset == 0xffffffffL) {
                throw new IOException("不支援的驅動壓縮格式");
            }
            int nameStart = pos + 46;
            if (nameStart + nameLen > central.length) {
                break;
            }
            String name = new String(central, nameStart, nameLen, StandardCharsets.UTF_8);
            if (name.equals(entryName)) {
                return new ZipCentral(u16(central, pos + 10), compressed, uncompressed, localOffset);
            }
            pos = nameStart + nameLen + extraLen + commentLen;
        }
        throw new IOException("驅動檔裡沒有需要的執行檔");
    }

    private static int u16(byte[] data, int offset) {
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8);
    }

    private static long u32(byte[] data, int offset) {
        return (data[offset] & 0xffL)
                | ((data[offset + 1] & 0xffL) << 8)
                | ((data[offset + 2] & 0xffL) << 16)
                | ((data[offset + 3] & 0xffL) << 24);
    }

    private static final class ZipCentral {
        final int method;
        final long compressedSize;
        final long uncompressedSize;
        final long localOffset;

        ZipCentral(int method, long compressedSize, long uncompressedSize, long localOffset) {
            this.method = method;
            this.compressedSize = compressedSize;
            this.uncompressedSize = uncompressedSize;
            this.localOffset = localOffset;
        }
    }

    interface RangeSource {
        long length() throws IOException;

        byte[] read(long startInclusive, long endInclusive) throws IOException;
    }

    static final class FileRangeSource implements RangeSource {
        private final Path path;
        private final long length;

        FileRangeSource(Path path) throws IOException {
            this.path = path;
            this.length = Files.size(path);
        }

        @Override
        public long length() {
            return length;
        }

        @Override
        public byte[] read(long startInclusive, long endInclusive) throws IOException {
            int size = Math.toIntExact(endInclusive - startInclusive + 1);
            byte[] buffer = new byte[size];
            try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
                file.seek(startInclusive);
                file.readFully(buffer);
            }
            return buffer;
        }
    }

    static final class HttpRangeSource implements RangeSource {
        private final URI uri;
        private final TransferCancel cancel;
        private long length = -1;

        HttpRangeSource(URI uri) {
            this(uri, null);
        }

        HttpRangeSource(URI uri, TransferCancel cancel) {
            this.uri = uri;
            this.cancel = cancel;
        }

        @Override
        public long length() throws IOException {
            if (length >= 0) {
                return length;
            }
            HttpURLConnection connection = openRange(null, "HEAD");
            try {
                int code = connection.getResponseCode();
                long reported = connection.getContentLengthLong();
                if (code < 400 && reported > 0) {
                    length = reported;
                    return length;
                }
            } finally {
                connection.disconnect();
            }
            HttpURLConnection probe = openRange("bytes=0-0", "GET");
            try {
                int code = probe.getResponseCode();
                if (code != HttpURLConnection.HTTP_PARTIAL) {
                    throw new IOException("無法取得驅動檔大小（HTTP " + code + "）");
                }
                String header = probe.getHeaderField("Content-Range");
                if (header == null || !header.contains("/")) {
                    throw new IOException("無法取得驅動檔大小");
                }
                long total = Long.parseLong(header.substring(header.lastIndexOf('/') + 1).trim());
                if (total <= 0) {
                    throw new IOException("無法取得驅動檔大小");
                }
                length = total;
                return length;
            } finally {
                probe.disconnect();
            }
        }

        @Override
        public byte[] read(long startInclusive, long endInclusive) throws IOException {
            HttpURLConnection connection = openRange("bytes=" + startInclusive + "-" + endInclusive, "GET");
            try {
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_PARTIAL) {
                    throw new IOException("無法分段下載驅動檔（HTTP " + code + "）");
                }
                try (InputStream in = connection.getInputStream()) {
                    return in.readAllBytes();
                }
            } finally {
                connection.disconnect();
            }
        }

        private HttpURLConnection openRange(String range, String method) throws IOException {
            return openFollowingRedirects(uri, method, range, 20_000, 180_000, cancel);
        }
    }
}