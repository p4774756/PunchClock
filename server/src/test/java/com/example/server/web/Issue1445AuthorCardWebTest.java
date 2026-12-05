package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1445 網頁作者小卡：點開後在桌機／手機都能完整顯示，原始碼不含完整信箱。 */
public class Issue1445AuthorCardWebTest {

    private Javalin app;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fake = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fake).start(0);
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
        String ov = System.getProperty("issue1445.shots");
        Path dir = (ov != null && !ov.isEmpty())
                ? Paths.get(ov)
                : Paths.get("/workspace/batch3/shots/1445");
        if (!Files.isDirectory(dir.getParent()) && (ov == null || ov.isEmpty())) {
            dir = Paths.get("target", "shots-1445");
        }
        Files.createDirectories(dir);
        return dir;
    }

    @Test
    public void authorCardFitsDesktopAndPhoneAndStartsClosed() throws Exception {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        String email = "p4774756" + '@' + "gmail.com";
        Path dir = shotDir();
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                shot(browser, dir, "web-desktop", 1280, 800, email, true);
                shot(browser, dir, "web-390", 390, 844, email, true);
            } finally {
                browser.close();
            }
        }
    }

    private void shot(Browser browser, Path dir, String name, int width, int height, String email, boolean openCard) {
        Page page = browser.newPage(new Browser.NewPageOptions().setViewportSize(width, height));
        try {
            page.navigate(base + "/", new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            page.waitForSelector("[data-aquarium-canvas]");
            page.waitForTimeout(400);
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(dir.resolve(name + ".png"))
                    .setType(ScreenshotType.PNG));
            assertFalse("開卡前小卡應隱藏", page.locator("[data-aquarium-author]").isVisible());
            page.evaluate("() => window.PunchclockAquarium && window.PunchclockAquarium.openAuthorCard()");
            Locator card = page.locator("[data-aquarium-author-card]");
            card.waitFor();
            page.waitForTimeout(300);
            assertTrue(name + " 應看到作者小卡", card.isVisible());
            String text = card.innerText();
            assertTrue(text, text.contains("關於這缸魚的主人"));
            assertTrue(text, text.contains("p4774756"));
            assertTrue(text, text.contains(email));
            assertTrue(text, text.contains("東海資工"));
            var box = card.boundingBox();
            assertTrue("小卡要在畫面內", box != null);
            assertTrue(name + " 小卡左緣 " + box.x, box.x >= -1);
            assertTrue(name + " 小卡右緣 " + (box.x + box.width), box.x + box.width <= width + 1);
            assertTrue(name + " 小卡高度 " + box.height + " / " + height, box.height <= height);
            page.screenshot(new Page.ScreenshotOptions()
                    .setPath(dir.resolve(name + "-card.png"))
                    .setType(ScreenshotType.PNG));
            page.locator("[data-aquarium-author-close]").click();
            assertFalse("點關閉後小卡應收起來", page.locator("[data-aquarium-author]").isVisible());
        } finally {
            page.close();
        }
    }
}
