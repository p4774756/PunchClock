package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.WaitUntilState;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.time.Instant;
import java.util.Collections;

import static org.junit.Assert.assertTrue;

/** #1326：水族箱 Oki 展開卡在窄視窗不裁切（內容放得下，或在卡內可捲動且最後一列捲得到）。 */
public class AquariumStatusCardLayoutTest {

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

    private String payload(int extra) {
        String now = Instant.now().toString();
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 2 + extra; i++) {
            if (i > 0) {
                items.append(',');
            }
            items.append("{\"issue\":").append(1300 + i).append(",\"owner\":\"特助 Oki\",\"title\":\"#")
                    .append(1300 + i).append(" 很長很長的測試標題用來撐高展開卡看會不會被裁切\",\"note\":\"#")
                    .append(1300 + i).append(" 測試\",\"since\":\"")
                    .append(Instant.now().minusSeconds(60L * (i + 1)).toString()).append("\"}");
        }
        return "{\"success\":true,\"okiDirect\":{\"active\":true,\"staff\":\"g\",\"lastBeat\":\"" + now + "\",\"since\":\"" + now
                + "\",\"note\":\"#1300 測試\",\"issue\":1300,\"items\":[" + items + "]}}";
    }

    private static String roadmap() {
        return "{\"success\":true,\"issues\":["
                + "{\"number\":1401,\"title\":\"待做一\",\"state\":\"open\",\"status\":\"queued\",\"order\":1},"
                + "{\"number\":1402,\"title\":\"待做二\",\"state\":\"open\",\"status\":\"queued\",\"order\":2},"
                + "{\"number\":1403,\"title\":\"待做三\",\"state\":\"open\",\"status\":\"queued\"},"
                + "{\"number\":1404,\"title\":\"待做四\",\"state\":\"open\",\"status\":\"queued\"}]}";
    }

    private void assertNoClipping(int width, int height, int extra) {
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                Page page = browser.newPage();
                page.setViewportSize(width, height);
                page.route("**/api/office/public", route -> route.fulfill(
                        new com.microsoft.playwright.Route.FulfillOptions()
                                .setStatus(200).setContentType("application/json").setBody(payload(extra))));
                page.route("**/api/roadmap", route -> route.fulfill(
                        new com.microsoft.playwright.Route.FulfillOptions()
                                .setStatus(200).setContentType("application/json").setBody(roadmap())));
                page.navigate(base + "/", new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
                page.waitForSelector("[data-aquarium-status].is-on");
                page.click("[data-aquarium-status-toggle]");
                page.waitForSelector(".aq-status-row-todo");
                page.waitForTimeout(300);
                Object result = page.evaluate("() => {"
                        + "const card = document.querySelector('[data-aquarium-status]');"
                        + "const list = document.querySelector('[data-aquarium-status-list]');"
                        + "const c = card.getBoundingClientRect();"
                        + "const fits = list.scrollHeight <= list.clientHeight + 1;"
                        + "const scrollable = getComputedStyle(list).overflowY === 'auto' && list.scrollHeight > list.clientHeight;"
                        + "list.scrollTop = list.scrollHeight;"
                        + "const last = list.lastElementChild.getBoundingClientRect();"
                        + "const l = list.getBoundingClientRect();"
                        + "return { inViewport: c.top >= 0 && c.bottom <= innerHeight, fits, scrollable,"
                        + " lastVisible: last.bottom <= l.bottom + 1 && last.top >= l.top - 1 };"
                        + "}");
                String json = String.valueOf(result);
                assertTrue(width + "x" + height + " 卡片超出視窗：" + json, json.contains("inViewport=true"));
                assertTrue(width + "x" + height + " 沒有不被裁切（放得下或可捲動）：" + json,
                        json.contains("fits=true") || json.contains("scrollable=true"));
                assertTrue(width + "x" + height + " 最後一列看不到：" + json, json.contains("lastVisible=true"));
            } finally {
                browser.close();
            }
        }
    }

    @Test
    public void expandedCardIsNotClippedAtDesktopAndMobileSizes() {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        assertNoClipping(960, 700, 0);
        assertNoClipping(960, 420, 8);
        assertNoClipping(390, 844, 0);
        assertNoClipping(390, 560, 8);
    }
}
