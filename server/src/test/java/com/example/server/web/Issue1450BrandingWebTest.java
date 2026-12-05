package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ScreenshotType;
import com.microsoft.playwright.options.WaitUntilState;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1450 對外名稱 Oki Reef：首頁／下載頁標題與截圖（桌機、手機 390）。 */
public class Issue1450BrandingWebTest {

    private static final String SHA =
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String FULL =
            "https://github.com/p4774756/PunchClock/releases/download/v4.4.24/SysHelper.jar";
    private static final String CORE =
            "https://github.com/p4774756/PunchClock/releases/download/v4.4.24/SysHelper-core.jar";

    private Javalin app;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fake = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        ClientRelease release = new ClientRelease(
                "4.4.24", "2026-12-05T00:00:00Z", SHA, 8_000_000L, FULL, List.of(), List.of(),
                CORE, 1_589_579L);
        app = new ServerApp(release, fake).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private static boolean chromiumAvailable() {
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            browser.close();
            return true;
        } catch (Throwable ex) {
            return false;
        }
    }

    private static Path shotDir() throws Exception {
        String ov = System.getProperty("issue1450.shots");
        Path dir = (ov != null && !ov.isEmpty())
                ? Paths.get(ov)
                : Paths.get("/workspace/batch3/shots/1450");
        if (!Files.isDirectory(dir.getParent()) && (ov == null || ov.isEmpty())) {
            dir = Paths.get("target", "shots-1450");
        }
        Files.createDirectories(dir);
        return dir;
    }

    @Test
    public void homeAndDownloadTitlesAreOkiReefAndScreenshots() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        Path dir = shotDir();
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                shotHome(browser, dir, "web-desktop", 1280, 800);
                shotHome(browser, dir, "web-390", 390, 844);
                shotDownload(browser, dir, "download", 900, 720);
            } finally {
                browser.close();
            }
        }
    }

    private void shotHome(Browser browser, Path dir, String name, int width, int height) {
        Page page = browser.newPage(new Browser.NewPageOptions().setViewportSize(width, height));
        try {
            page.navigate(base + "/", new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            page.waitForSelector("[data-aquarium-canvas]");
            page.waitForTimeout(400);
            assertEquals("Oki Reef", page.title());
            String html = page.content();
            assertFalse(name + " 畫面不應出現對外 PunchClock 字樣", visiblePunchClock(html));
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(dir.resolve(name + ".png"))
                    .setType(ScreenshotType.PNG));
        } finally {
            page.close();
        }
    }

    private void shotDownload(Browser browser, Path dir, String name, int width, int height) {
        Page page = browser.newPage(new Browser.NewPageOptions().setViewportSize(width, height));
        try {
            page.navigate(base + "/download", new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
            assertEquals("Oki Reef · 下載 SysHelper", page.title());
            String text = page.locator("body").innerText();
            assertTrue(text, text.contains("Oki Reef"));
            assertTrue(text, text.contains("SysHelper"));
            assertFalse(text, text.contains("PunchClock"));
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(dir.resolve(name + ".png"))
                    .setType(ScreenshotType.PNG)
                    .setFullPage(true));
        } finally {
            page.close();
        }
    }

    /** 允許 repo 連結裡的 p4774756/PunchClock，但不允許當標題或內文品牌。 */
    private static boolean visiblePunchClock(String html) {
        String stripped = html.replaceAll("https://github.com/p4774756/PunchClock[^\"'\\s<]*", "");
        return stripped.contains("PunchClock");
    }
}
