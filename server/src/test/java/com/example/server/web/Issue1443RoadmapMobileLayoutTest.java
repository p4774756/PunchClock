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
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1443 施工進度面板：窄螢幕控制區收成精簡列，桌機版不變。 */
public class Issue1443RoadmapMobileLayoutTest {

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

    private static String roadmapJson() {
        StringBuilder issues = new StringBuilder();
        String[] titles = {
                "工具頁外掛卡片改為固定尺寸",
                "精簡版下載與外掛頁修正",
                "Oki 卡片過期後自動恢復",
                "水族箱餵食外形與水質混濁",
                "施工進度手機版控制區收斂",
                "人工放魚與生命週期顯示"
        };
        for (int i = 0; i < titles.length; i++) {
            if (i > 0) {
                issues.append(',');
            }
            issues.append("{\"number\":").append(1430 + i)
                    .append(",\"title\":\"").append(titles[i])
                    .append("\",\"state\":\"open\",\"status\":\"in_progress\",\"updatedAt\":\"2026-12-05T21:43:00Z\"}");
        }
        issues.append(",{\"number\":1291,\"title\":\"訪客魚與自動繁殖調整\",\"state\":\"closed\",\"status\":\"closed\",\"updatedAt\":\"2026-12-04T02:00:00Z\"}");
        issues.append(",{\"number\":1442,\"title\":\"水族箱圖檔與參數抽成共用檔\",\"state\":\"open\",\"status\":\"queued\",\"updatedAt\":\"2026-12-05T20:00:00Z\"}");
        return "{\"success\":true,\"inProgressCount\":6,\"queuedCount\":1,\"closedCount\":1,\"fetchedAt\":\"2026-12-05T21:43:00Z\",\"issues\":["
                + issues + "]}";
    }

    @Test
    public void mobileControlsAreCompactAndDesktopStaysTheSame() {
        Assume.assumeTrue("Playwright headless browser not available", chromiumAvailable());
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true));
            try {
                int[][] phones = {{360, 800}, {390, 844}, {430, 932}};
                for (int[] size : phones) {
                    assertMobile(browser, size[0], size[1]);
                }
                assertDesktop(browser, 1280, 800);
            } finally {
                browser.close();
            }
        }
    }

    private Page openRoadmap(Browser browser, int width, int height) {
        Page page = browser.newPage(new Browser.NewPageOptions().setViewportSize(width, height));
        page.route("**/api/roadmap", route -> route.fulfill(
                new com.microsoft.playwright.Route.FulfillOptions()
                        .setStatus(200).setContentType("application/json").setBody(roadmapJson())));
        page.navigate(base + "/console.html?open=roadmap",
                new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        page.waitForSelector("[data-roadmap-list] .roadmap-issue");
        page.waitForTimeout(200);
        return page;
    }

    private void assertMobile(Browser browser, int width, int height) {
        Page page = openRoadmap(browser, width, height);
        try {
            Locator compact = page.locator("[data-roadmap-compact-summary]");
            assertTrue(width + " 應顯示精簡摘要", compact.isVisible());
            String summary = compact.innerText();
            assertTrue(summary, summary.contains("進行中 6") && summary.contains("待開發 1")
                    && summary.contains("近期完成 1") && summary.endsWith("更新"));
            assertTrue("桌機大標應隱藏", !page.locator(".roadmap-banner-text").isVisible());

            Map<String, Object> layout = measure(page);
            assertEquals(width + " 篩選應單列", true, layout.get("filtersOneRow"));
            assertEquals(width + " 搜尋與排序同一列", true, layout.get("searchSortOneRow"));
            int visible = ((Number) layout.get("visibleCards")).intValue();
            assertTrue(width + " 可見卡片不足 3 張：" + layout, visible >= 3);

            writeShot(page, "roadmap-" + width + ".png");

            Object sticky = page.evaluate("() => {"
                    + "const el = document.querySelector('.roadmap-search');"
                    + "const css = getComputedStyle(el);"
                    + "const list = document.querySelector('[data-roadmap-list]');"
                    + "const pad = document.createElement('div');"
                    + "pad.setAttribute('data-sticky-probe', '1');"
                    + "pad.style.height = '900px';"
                    + "list.appendChild(pad);"
                    + "const scroller = document.scrollingElement || document.documentElement;"
                    + "scroller.scrollTop = 600;"
                    + "const bar = document.querySelector('.roadmap-filters').getBoundingClientRect();"
                    + "return { position: css.position, top: css.top, filterTop: bar.top, scrollTop: scroller.scrollTop };"
                    + "}");
            @SuppressWarnings("unchecked")
            Map<String, Object> after = (Map<String, Object>) sticky;
            assertEquals(width + " 篩選列應為 sticky：" + after, "sticky", String.valueOf(after.get("position")));
            double filterTop = ((Number) after.get("filterTop")).doubleValue();
            assertTrue(width + " 篩選列未黏頂：" + after, filterTop >= -2 && filterTop <= 8);
            writeShot(page, "roadmap-" + width + "-scrolled.png");
        } finally {
            page.close();
        }
    }

    private void assertDesktop(Browser browser, int width, int height) {
        Page page = openRoadmap(browser, width, height);
        try {
            assertTrue("桌機應顯示黃底完整摘要", page.locator(".roadmap-banner-text").isVisible());
            assertTrue("桌機精簡列應隱藏", !page.locator("[data-roadmap-compact-summary]").isVisible());
            String headline = page.locator("[data-roadmap-headline]").innerText();
            assertTrue(headline, headline.contains("張") && headline.contains("進行中"));
            Map<String, Object> chrome = desktopChrome(page);
            assertEquals("桌機摘要應維持黃底：" + chrome, true, chrome.get("bannerGold"));
            assertEquals("桌機篩選應是分開的膠囊，不是連成一條：" + chrome, true, chrome.get("separatePills"));
            writeShot(page, "roadmap-desktop.png");
        } finally {
            page.close();
        }
    }


    @SuppressWarnings("unchecked")
    private static Map<String, Object> desktopChrome(Page page) {
        Object raw = page.evaluate("() => {"
                + "const banner = document.querySelector('.roadmap-banner');"
                + "const bc = getComputedStyle(banner);"
                + "const gold = (bc.backgroundColor || '').replace(/\\s/g,'');"
                + "const bannerGold = gold.indexOf('236,196,64') >= 0;"
                + "const bar = document.querySelector('.roadmap-filters');"
                + "const first = document.querySelector('.roadmap-filter');"
                + "const gap = parseFloat(getComputedStyle(bar).columnGap || getComputedStyle(bar).gap || '0');"
                + "const radius = getComputedStyle(first).borderTopLeftRadius;"
                + "const separatePills = gap >= 4 && parseFloat(radius) > 8;"
                + "return { bannerGold, gold, separatePills, gap, radius, overflow: getComputedStyle(bar).overflow };"
                + "}");
        return (Map<String, Object>) raw;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> measure(Page page) {
        Object raw = page.evaluate("() => {"
                + "const filters = Array.from(document.querySelectorAll('[data-roadmap-filter]'));"
                + "const fr = filters.map(el => el.getBoundingClientRect());"
                + "const sameRow = (a, b) => Math.abs(a.top - b.top) <= 4;"
                + "const filtersOneRow = fr.length >= 4 && fr.every(r => sameRow(r, fr[0]));"
                + "const input = document.querySelector('[data-roadmap-search]').getBoundingClientRect();"
                + "const sort = document.querySelector('[data-roadmap-sort]').getBoundingClientRect();"
                + "const cards = Array.from(document.querySelectorAll('[data-roadmap-list] .roadmap-issue'));"
                + "const visibleCards = cards.filter(el => {"
                + "  const r = el.getBoundingClientRect();"
                + "  return r.top >= 0 && r.bottom <= innerHeight + 1 && r.height > 8;"
                + "}).length;"
                + "const bar = document.querySelector('.roadmap-filters').getBoundingClientRect();"
                + "return { filtersOneRow, searchSortOneRow: sameRow(input, sort),"
                + " visibleCards, filterTop: bar.top, filterWidth: fr[0] ? fr[0].width : 0,"
                + " inputTop: input.top, sortTop: sort.top };"
                + "}");
        return (Map<String, Object>) raw;
    }

    private static void writeShot(Page page, String name) {
        try {
            List<Path> dirs = List.of(Paths.get("target", "shots-1443"), Paths.get("/workspace/batch3/shots/1443"));
            byte[] png = page.screenshot(new Page.ScreenshotOptions().setType(ScreenshotType.PNG).setFullPage(false));
            for (Path dir : dirs) {
                if ("/workspace/batch3/shots/1443".equals(dir.toString()) && !Files.isDirectory(dir)) {
                    continue;
                }
                Files.createDirectories(dir);
                Files.write(dir.resolve(name), png);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
