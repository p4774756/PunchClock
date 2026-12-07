package com.example.server.web;

import com.example.ClientUpdatePolicy;
import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.FrameLocator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.BoundingBox;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PublicDownloadRoutesTest {

    private static final String SHA =
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String DOWNLOAD =
            "https://github.com/p4774756/PunchClock/releases/download/v1.8.0/SysHelper.jar";
    private static final String SYSHELPER_DOWNLOAD =
            "https://github.com/p4774756/PunchClock/releases/download/v1.9.0/SysHelper.jar";
    private static final long JAR_SIZE_BYTES = 220_200_960L;

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
            app = null;
        }
    }

    @Test
    public void formatClientDownloadSizeMb_usesMbIntegerOrOneDecimal() {
        assertEquals("", PublicDownloadRoutes.formatClientDownloadSizeMb(0));
        assertEquals("210 MB", PublicDownloadRoutes.formatClientDownloadSizeMb(JAR_SIZE_BYTES));
        assertEquals("0.1 MB", PublicDownloadRoutes.formatClientDownloadSizeMb(102_400L));
        assertEquals("1.5 MB", PublicDownloadRoutes.formatClientDownloadSizeMb(1_572_864L));
    }

    @Test
    public void applyHomeDownloadTokens_hidesSizeWhenReleaseUnavailable() {
        String tpl = "<span{{HOME_SIZE_HIDDEN}}>約 {{HOME_CLIENT_SIZE}}</span>";
        String out = PublicDownloadRoutes.applyHomeDownloadTokens(tpl, ClientRelease.NONE);
        assertTrue(out.contains(" hidden"));
        assertTrue(out.contains("約 "));
        assertFalse(out.contains("{{HOME"));
    }

    @Test
    public void applyHomeDownloadTokens_showsSizeWhenReleaseAvailable() {
        ClientRelease release = new ClientRelease("1.8.0", "", SHA, JAR_SIZE_BYTES, DOWNLOAD, List.of());
        String tpl = "<span{{HOME_SIZE_HIDDEN}}>約 {{HOME_CLIENT_SIZE}}</span>";
        String out = PublicDownloadRoutes.applyHomeDownloadTokens(tpl, release);
        assertTrue(out.contains("約 210 MB"));
        assertFalse(out.contains(" hidden"));
    }

    @Test
    public void downloadPageLinksToGithubWhenReleaseAvailable() throws Exception {
        startWithRelease();
        HttpResponse<String> page = get("/download");
        assertEquals(200, page.statusCode());
        String body = page.body();
        assertTrue(body.contains("下載 SysHelper"));
        assertTrue(body.contains("在此下載 Oki Reef 的桌面端 SysHelper jar。請先安裝 Java，再以 jar 啟動。"));
        assertTrue(body.contains(">下載 SysHelper.jar<"));
        assertTrue(body.contains("java -Xdock:name=SysHelper -jar SysHelper.jar"));
        assertFalse(body.contains("下載小寶貝"));
        assertFalse(body.contains(">下載 SKLbaby.jar<"));
        assertFalse(body.contains("-Xdock:name=小寶貝"));
        assertTrue(body.contains("約 210 MB"));
        assertTrue(body.contains("目前版本：v1.8.0"));
        assertFalse(body.contains("Mac（Apple 晶片"));
        assertFalse(body.contains("安裝檔（macOS"));
        assertTrue(body.contains(DOWNLOAD));
        assertTrue(body.contains("data-download-missing hidden"));
        assertFalse(body.contains("punchclock-client-standalone"));
    }

    private static final String CORE_DOWNLOAD =
            "https://github.com/p4774756/PunchClock/releases/download/v1.9.0/SysHelper-core.jar";

    private void startWithCoreRelease() {
        ClientRelease release = new ClientRelease("1.9.0", "2026-12-06T00:00:00Z", SHA, 6_476_210L,
                SYSHELPER_DOWNLOAD, List.of(), List.of(), CORE_DOWNLOAD, 1_589_579L);
        app = new ServerApp(release, emptyDevStatus()).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @Test
    public void downloadPageMainButtonIsCoreJarWithItsOwnSizeAndMatchingCommand() throws Exception {
        startWithCoreRelease();
        String body = get("/download").body();
        assertTrue(body.contains("data-download-jar href=\"" + CORE_DOWNLOAD + "\" target=\"_blank\" rel=\"noopener noreferrer\""));
        assertTrue(body.contains(">下載 SysHelper-core.jar<"));
        assertTrue(body.contains("約 1.5 MB"));
        assertTrue(body.contains("java -Xdock:name=SysHelper -jar SysHelper-core.jar"));
        assertFalse("指令只該出現精簡版檔名", body.contains("<code class=\"download-cmd\">java -Xdock:name=SysHelper -jar SysHelper.jar"));
        assertTrue(body.contains("設定 → 外掛"));
        assertTrue("要明說精簡版不含任何外掛", body.contains("不含任何外掛工具"));
        assertTrue(body.contains("下載安裝"));
        // 完整版是次要連結，大小各自標示
        assertTrue(body.contains("<a href=\"" + SYSHELPER_DOWNLOAD + "\" target=\"_blank\" rel=\"noopener noreferrer\">完整版 SysHelper.jar</a>"));
        assertTrue(body.contains("約 6.2 MB"));
        assertFalse(body.contains("data-download-full hidden"));
        assertFalse(body.contains("打卡"));
    }

    @Test
    public void downloadPageGithubLinksOpenInNewTab() throws Exception {
        startWithCoreRelease();
        String body = get("/download").body();
        // 精簡版、完整版，加上沒有 exe 時隱藏的 Windows 按鈕（#1492）
        assertEquals(3, countOccurrences(body, "target=\"_blank\" rel=\"noopener noreferrer\""));
        assertTrue(body.contains("href=\"" + CORE_DOWNLOAD + "\" target=\"_blank\" rel=\"noopener noreferrer\""));
        assertTrue(body.contains("href=\"" + SYSHELPER_DOWNLOAD + "\" target=\"_blank\" rel=\"noopener noreferrer\""));
    }

    /** #1452：魚缸浮窗是 iframe，直接導向 github.com 會被擋；連結必須開新分頁。 */
    @Test
    public void downloadLinksInOverlayIframeOpenNewTab() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        startWithCoreRelease();
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                BrowserContext context = browser.newContext();
                context.route("https://github.com/**", route -> route.fulfill(
                        new Route.FulfillOptions().setStatus(200).setContentType("text/plain").setBody("ok")));
                Page page = context.newPage();
                try {
                    // 先開同源頁再塞 iframe，否則 about:blank 會被 X-Frame-Options: SAMEORIGIN 擋住。
                    page.navigate(base + "/download", new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
                    page.setContent("<!DOCTYPE html><title>host</title>"
                            + "<iframe data-aquarium-overlay-iframe src=\"" + base + "/download?embed=1\" "
                            + "style=\"width:720px;height:640px;border:0\"></iframe>");
                    FrameLocator frame = page.frameLocator("[data-aquarium-overlay-iframe]");
                    frame.locator("[data-download-jar]").waitFor();
                    assertEquals("_blank", frame.locator("[data-download-jar]").getAttribute("target"));
                    assertEquals("noopener noreferrer", frame.locator("[data-download-jar]").getAttribute("rel"));
                    assertEquals("_blank", frame.locator("[data-download-full] a").getAttribute("target"));
                    assertEquals("noopener noreferrer", frame.locator("[data-download-full] a").getAttribute("rel"));

                    Page corePopup = page.waitForPopup(() -> frame.locator("[data-download-jar]").click());
                    corePopup.waitForLoadState(LoadState.DOMCONTENTLOADED);
                    assertEquals(CORE_DOWNLOAD, corePopup.url());
                    corePopup.close();

                    Page fullPopup = page.waitForPopup(() -> frame.locator("[data-download-full] a").click());
                    fullPopup.waitForLoadState(LoadState.DOMCONTENTLOADED);
                    assertEquals(SYSHELPER_DOWNLOAD, fullPopup.url());
                    fullPopup.close();
                } finally {
                    page.close();
                }
                context.close();
            } finally {
                browser.close();
            }
        }
    }

    @Test
    public void downloadPageFallsBackToFullJarWhenReleaseHasNoCore() throws Exception {
        startWithRelease();
        String body = get("/download").body();
        assertTrue(body.contains(">下載 SysHelper.jar<"));
        assertTrue(body.contains("約 210 MB"));
        assertTrue(body.contains("data-download-full hidden"));
        assertTrue(body.contains("data-download-core-note hidden"));
        assertTrue(body.contains("class=\"download-core-step\" hidden"));
    }

    @Test
    public void coreJarPathRedirectsToCoreAndOldPathsStillGiveFullJar() throws Exception {
        startWithCoreRelease();
        for (String path : new String[] {"/download/SysHelper-core.jar"}) {
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(302, r.statusCode());
            assertEquals(CORE_DOWNLOAD, r.headers().firstValue("Location").orElse(""));
        }
        for (String path : new String[] {"/download/SysHelper.jar"}) {
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(path, SYSHELPER_DOWNLOAD, r.headers().firstValue("Location").orElse(""));
        }
    }

    @Test
    public void downloadJarRedirectsToActualReleaseAsset() throws Exception {
        startWithRelease();
        HttpResponse<Void> jarResp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/download/SysHelper.jar"))
                        .GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(302, jarResp.statusCode());
        assertEquals(DOWNLOAD, jarResp.headers().firstValue("Location").orElse(""));
    }

    /** #1457 舊檔名路徑已移除。 */
    @Test
    public void legacyJarPathsAreGone() throws Exception {
        startWithRelease();
        for (String path : new String[] {"/download/app.jar", "/download/SKLbaby.jar", "/download/XiaoBaobei.jar"}) {
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(path, 404, r.statusCode());
        }
    }

    @Test
    public void downloadJarPrefersSysHelperAssetWhenPresent() throws Exception {
        ClientRelease release = new ClientRelease(
                "1.9.0", "2026-12-02T00:00:00Z", SHA, JAR_SIZE_BYTES, SYSHELPER_DOWNLOAD, List.of());
        app = new ServerApp(release, emptyDevStatus()).start(0);
        base = "http://127.0.0.1:" + app.port();
        HttpResponse<Void> jarResp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/download/SysHelper.jar"))
                        .GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(302, jarResp.statusCode());
        assertEquals(SYSHELPER_DOWNLOAD, jarResp.headers().firstValue("Location").orElse(""));
    }

    @Test
    public void jarDownloadUrlFallsBackToLatestSysHelperWhenNoRelease() {
        assertEquals(ClientUpdatePolicy.unresolvedLatestJarUrl(),
                PublicDownloadRoutes.jarDownloadUrl(ClientRelease.NONE));
        assertEquals(ClientUpdatePolicy.GITHUB_LATEST_JAR_URL,
                PublicDownloadRoutes.jarDownloadUrl(null));
        assertTrue(PublicDownloadRoutes.jarDownloadUrl(ClientRelease.NONE).endsWith("/SysHelper.jar"));
    }

    @Test
    public void downloadJarFallsBackToLatestWhenNoRelease() throws Exception {
        startWithoutRelease();
        HttpResponse<Void> jarResp = http.send(
                HttpRequest.newBuilder(URI.create(base + "/download/SysHelper.jar"))
                        .GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(302, jarResp.statusCode());
        assertEquals(ClientUpdatePolicy.unresolvedLatestJarUrl(), jarResp.headers().firstValue("Location").orElse(""));
        assertTrue(jarResp.headers().firstValue("Location").orElse("").endsWith("/SysHelper.jar"));
    }

    @Test
    public void downloadPageShowsLatestLinkWithoutRelease() throws Exception {
        startWithoutRelease();
        HttpResponse<String> page = get("/download");
        assertEquals(200, page.statusCode());
        String body = page.body();
        assertTrue(body.contains(ClientUpdatePolicy.unresolvedLatestJarUrl()));
        assertTrue(body.contains("data-download-missing hidden"));
        assertTrue(body.contains(">下載 SysHelper.jar<"));
        assertTrue(body.contains("java -Xdock:name=SysHelper -jar SysHelper.jar"));
        assertFalse(body.contains(">下載 SKLbaby.jar<"));
        assertTrue(body.contains("需要已安裝"));
        assertTrue(body.contains("Java 11"));
        assertTrue(body.contains("class=\"download-size\" data-download-jar-size hidden"));
    }

    @Test
    public void availableReleaseHidesMissingMessageByComputedStyle() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        startWithRelease();
        assertDownloadVisibility(true);
    }


    @Test
    public void downloadModalScreenshotForReview() throws Exception {
        String dir = System.getProperty("syshelper.screenshot.dir", "");
        Assume.assumeFalse("screenshot dir not set", dir.isBlank());
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        startWithRelease();
        Path outDir = Path.of(dir).toAbsolutePath();
        Files.createDirectories(outDir);
        Path dest = outDir.resolve("download-modal.png");
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions().setHeadless(true));
            try {
                Page page = browser.newPage();
                page.setViewportSize(900, 720);
                try {
                    page.navigate(base + "/download", new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.LOAD));
                    assertTrue(page.locator("h1").innerText().contains("下載 SysHelper"));
                    page.screenshot(new Page.ScreenshotOptions().setPath(dest).setFullPage(true));
                } finally {
                    page.close();
                }
            } finally {
                browser.close();
            }
        }
        assertTrue(Files.size(dest) > 0);
    }

    private static final String WIN_DOWNLOAD =
            "https://github.com/p4774756/PunchClock/releases/download/v1.9.0/SysHelper-win.exe";

    private void startWithWindowsRelease() {
        ClientRelease release = new ClientRelease("1.9.0", "2026-12-06T00:00:00Z", SHA, 6_476_210L,
                SYSHELPER_DOWNLOAD, List.of(), List.of(), CORE_DOWNLOAD, 1_589_579L)
                .withWindowsInstaller(WIN_DOWNLOAD, 43_590_656L);
        app = new ServerApp(release, emptyDevStatus()).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    /** #1492 Release 有 Windows 安裝檔時，下載頁多一顆 Windows 按鈕並標大小、註明不用裝 Java。 */
    @Test
    public void downloadPageShowsWindowsInstallerButtonWithSize() throws Exception {
        startWithWindowsRelease();
        String body = get("/download").body();
        assertTrue(body.contains("data-download-win href=\"" + WIN_DOWNLOAD + "\" target=\"_blank\" rel=\"noopener noreferrer\">Windows 版（exe）</a>"));
        assertTrue(body.contains("約 41.6 MB・不用裝 Java"));
        assertFalse(body.contains("data-download-win-note hidden"));
        assertFalse(body.contains("{{WIN_"));
        assertFalse(body.contains("打卡"));
    }

    @Test
    public void downloadPageHidesWindowsButtonWithoutInstaller() throws Exception {
        startWithCoreRelease();
        String body = get("/download").body();
        assertTrue(body.contains("data-download-win href=\"\" target=\"_blank\" rel=\"noopener noreferrer\" hidden>"));
        assertTrue(body.contains("data-download-win-note hidden"));
        assertFalse(body.contains("{{WIN_"));
    }

    @Test
    public void windowsInstallerPathRedirectsToReleaseAssetOrBackToPage() throws Exception {
        startWithWindowsRelease();
        HttpResponse<String> r = get("/download/SysHelper-win.exe");
        assertEquals(302, r.statusCode());
        assertEquals(WIN_DOWNLOAD, r.headers().firstValue("Location").orElse(""));
        app.stop();
        startWithCoreRelease();
        HttpResponse<String> none = get("/download/SysHelper-win.exe");
        assertEquals(302, none.statusCode());
        assertEquals("/download", none.headers().firstValue("Location").orElse(""));
    }

    /** #1492 Windows 按鈕在真瀏覽器裡（桌面與窄螢幕）看得到、不橫向捲動。 */
    @Test
    public void windowsButtonVisibleAndFitsNarrowScreens() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        startWithWindowsRelease();
        String dir = System.getProperty("syshelper.screenshot.dir", "");
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                for (int width : new int[] {900, 380}) {
                    Page page = browser.newPage();
                    page.setViewportSize(width, 760);
                    try {
                        page.navigate(base + "/download", new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
                        assertTrue(page.locator("[data-download-win]").isVisible());
                        assertEquals("Windows 版（exe）", page.locator("[data-download-win]").innerText().trim());
                        assertTrue(page.locator("[data-download-win-size]").innerText().contains("41.6 MB"));
                        assertTrue(page.locator("[data-download-win-note]").isVisible());
                        assertTrue(page.locator("[data-download-jar]").isVisible());
                        Boolean overflow = (Boolean) page.evaluate(
                                "() => document.documentElement.scrollWidth > document.documentElement.clientWidth + 1");
                        assertFalse("窄螢幕不該橫向捲動", overflow);
                        if (!dir.isBlank()) {
                            Path outDir = Path.of(dir).toAbsolutePath();
                            Files.createDirectories(outDir);
                            page.screenshot(new Page.ScreenshotOptions()
                                    .setPath(outDir.resolve("download-win-" + width + ".png")).setFullPage(true));
                        }
                    } finally {
                        page.close();
                    }
                }
            } finally {
                browser.close();
            }
        }
    }

    /** #1430：預設精簡版的下載頁在真瀏覽器裡的樣子（桌面與窄螢幕），有設截圖資料夾才存檔。 */
    @Test
    public void coreDownloadPageIsVisibleAndFitsNarrowScreens() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        startWithCoreRelease();
        String dir = System.getProperty("syshelper.screenshot.dir", "");
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                for (int width : new int[] {900, 380}) {
                    Page page = browser.newPage();
                    page.setViewportSize(width, 760);
                    try {
                        page.navigate(base + "/download", new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
                        assertTrue(page.locator("[data-download-jar]").isVisible());
                        assertEquals("下載 SysHelper-core.jar", page.locator("[data-download-jar]").innerText().trim());
                        assertTrue(page.locator("[data-download-jar-size]").innerText().contains("1.5 MB"));
                        assertFalse("沒有 exe 時不顯示 Windows 按鈕", page.locator("[data-download-win]").isVisible());
                        assertTrue(page.locator("[data-download-full]").isVisible());
                        assertTrue(page.locator("[data-download-full]").innerText().contains("6.2 MB"));
                        assertTrue(page.locator(".download-core-step").isVisible());
                        assertTrue(page.locator(".download-cmd").innerText().contains("-jar SysHelper-core.jar"));
                        Boolean overflow = (Boolean) page.evaluate(
                                "() => document.documentElement.scrollWidth > document.documentElement.clientWidth + 1");
                        assertFalse("窄螢幕不該橫向捲動", overflow);
                        if (!dir.isBlank()) {
                            Path outDir = Path.of(dir).toAbsolutePath();
                            Files.createDirectories(outDir);
                            page.screenshot(new Page.ScreenshotOptions()
                                    .setPath(outDir.resolve("download-core-" + width + ".png")).setFullPage(true));
                        }
                    } finally {
                        page.close();
                    }
                }
            } finally {
                browser.close();
            }
        }
    }

    private static Boolean chromiumReady;

    private static boolean chromiumAvailable() {
        if (chromiumReady != null) {
            return chromiumReady;
        }
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions().setHeadless(true));
            browser.close();
            chromiumReady = true;
        } catch (Throwable ex) {
            chromiumReady = false;
        }
        return chromiumReady;
    }

    private void assertDownloadVisibility(boolean available) {
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions().setHeadless(true));
            try {
                Page page = browser.newPage();
                try {
                    page.navigate(base + "/download", new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.LOAD));
                    String text = page.locator("body").innerText();
                    boolean missingHiddenAttr = Boolean.TRUE.equals(page.locator("[data-download-missing]")
                            .evaluate("el => el.hasAttribute('hidden')"));
                    assertTrue(missingHiddenAttr);
                    assertTrue(page.locator("[data-download-jar]").isVisible());
                    if (available) {
                        assertTrue(text.contains("下載 SysHelper.jar"));
                        assertTrue(text.contains("java -Xdock:name=SysHelper -jar SysHelper.jar"));
                        assertTrue(text.contains("目前版本：v1.8.0"));
                        assertNotNull(page.locator("[data-download-jar]").boundingBox());
                    }
                    assertNull(page.locator("[data-download-missing]").boundingBox());
                } finally {
                    page.close();
                }
            } finally {
                browser.close();
            }
        }
    }

    private void startWithRelease() {
        ClientRelease release = new ClientRelease("1.8.0", "2026-10-20T07:58:00Z", SHA, JAR_SIZE_BYTES, DOWNLOAD, List.of());
        app = new ServerApp(release, emptyDevStatus()).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    private void startWithoutRelease() {
        app = new ServerApp(ClientRelease.NONE, emptyDevStatus()).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    private static DevStatusService emptyDevStatus() {
        return new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptySet()
        ), "p4774756/PunchClock");
    }

    private static int countOccurrences(String haystack, String needle) {
        int n = 0;
        for (int i = 0; (i = haystack.indexOf(needle, i)) >= 0; i += needle.length()) {
            n++;
        }
        return n;
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(base + path))
                        .GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}