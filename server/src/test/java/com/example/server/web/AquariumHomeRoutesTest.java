package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1202：首頁是像素水族箱，裝置頁與下載頁保留，辦公室與經絡頁移除。 */
public class AquariumHomeRoutesTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fakeDevStatus).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void homeServesPixelAquariumWithGearToConsole() throws Exception {
        HttpResponse<String> home = get("/");
        assertEquals(200, home.statusCode());
        assertTrue(home.headers().firstValue("content-type").orElse("").contains("text/html"));
        String body = home.body();
        assertTrue(body.contains("<title>Oki Reef</title>"));
        assertTrue(body.contains("property=\"og:title\" content=\"Oki Reef\""));
        assertTrue(body.contains("<canvas class=\"aq-canvas\" data-aquarium-canvas"));
        assertTrue(body.contains("<a class=\"aq-icon aq-gear\" href=\"/console.html\" aria-label=\"裝置管理\" title=\"裝置頁面\""));
        assertTrue(body.contains("data-aquarium-corner"));
        assertTrue(body.contains("href=\"/download\""));
        assertTrue(body.contains("aria-label=\"下載 SysHelper\""));
        assertFalse(body.contains("data-aquarium-book"));
        assertFalse(body.contains("魚缸圖鑑"));
        assertFalse(body.contains("data-aquarium-drawer"));
        assertTrue(body.contains("data-aquarium-avatar"));
        assertTrue(body.contains("/img/oki-avatar.webp"));
        assertTrue(body.contains("alt=\"火辣女特助\""));
        assertTrue(body.contains("title=\"下載 JAR / SysHelper\""));
        assertTrue(body.contains("data-aquarium-status"));
        assertTrue(body.contains("Oki 待命中"));
        assertTrue(body, body.matches("(?s).*src=\"/js/v-[^\"/]+/pixel-aquarium\\.js\".*"));
        for (String gone : new String[] {"three", "private-team", "office-page", "meridian", "經絡", "lab-office",
                "downloadBoard", "SKLbaby.jar", "{{"}) {
            assertFalse("首頁不該再有：" + gone, body.contains(gone));
        }
    }

    @Test
    public void aquariumAssetsAreServed() throws Exception {
        assertEquals(200, get("/css/pixel-aquarium.css").statusCode());
        assertEquals(200, get("/js/pixel-aquarium.js").statusCode());
        assertEquals(200, get("/js/pixel-aquarium-sim.js").statusCode());
        assertEquals(200, get("/js/pixel-aquarium-art.js").statusCode());
        assertEquals(200, get("/js/pixel-aquarium-status.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-raising.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-drawer.js").statusCode());
        HttpResponse<String> avatar = get("/img/oki-avatar.webp");
        assertEquals(200, avatar.statusCode());
        assertTrue(avatar.headers().firstValue("content-type").orElse("").toLowerCase().contains("image/webp"));
        assertFalse(avatar.body() == null || avatar.body().isEmpty());
        for (String portrait : new String[] {
                "/img/oki-portrait-blouse.webp",
                "/img/oki-portrait-shirt.webp",
                "/img/oki-portrait-blazer.webp"
        }) {
            HttpResponse<String> img = get(portrait);
            assertEquals(portrait, 200, img.statusCode());
            assertTrue(portrait, img.headers().firstValue("content-type").orElse("").toLowerCase().contains("image/webp"));
            assertFalse(portrait, img.body() == null || img.body().isEmpty());
        }
    }

    @Test
    public void aquariumRaisingApiIsGone() throws Exception {
        assertEquals(404, get("/api/aquarium").statusCode());
        assertEquals(404, get("/api/aquarium/action").statusCode());
    }

    @Test
    public void officeFrontEndIsGoneAndMeridianRedirectsHome() throws Exception {
        assertEquals(302, get("/meridian").statusCode());
        assertEquals(302, get("/meridian/").statusCode());
        assertEquals(404, get("/js/meridian-page.js").statusCode());
        assertEquals(404, get("/css/meridian.css").statusCode());
        assertEquals(404, get("/js/private-team-scene.js").statusCode());
        assertEquals(404, get("/js/office-page.js").statusCode());
        assertEquals(404, get("/assets/private-team/secretary-avatar.webp").statusCode());
        assertEquals(404, get("/audio/office-lofi.m4a").statusCode());
    }

    @Test
    public void consoleAndDownloadStillWork() throws Exception {
        HttpResponse<String> console = get("/console.html");
        assertEquals(200, console.statusCode());
        assertTrue(console.body().contains("panel-guest-gate"));
        assertTrue(console.body().contains("is-guest"));
        assertEquals(200, get("/console").statusCode());
        HttpResponse<String> download = get("/download");
        assertEquals(200, download.statusCode());
        assertTrue(download.body().contains("Java"));
    }

    @Test
    public void publicStatusEndpointsAreReadableWithoutAuth() throws Exception {
        HttpResponse<String> office = get("/api/office/public");
        assertEquals(200, office.statusCode());
        String officeBody = office.body();
        assertTrue(officeBody.contains("\"success\":true") || officeBody.contains("\"success\": true"));
        assertTrue(officeBody.contains("okiDirect"));
        assertFalse("不該洩漏 token", officeBody.toLowerCase().contains("token"));
        assertFalse("不該洩漏密鑰", officeBody.toLowerCase().contains("secret"));
        assertFalse("不該洩漏密碼", officeBody.toLowerCase().contains("password"));
        assertFalse("不該洩漏 authorization", officeBody.toLowerCase().contains("authorization"));

        HttpResponse<String> dev = get("/api/dev-status");
        assertEquals(200, dev.statusCode());
        String devBody = dev.body();
        assertTrue(devBody.contains("\"success\":true") || devBody.contains("\"success\": true"));
        assertTrue(devBody.contains("\"now\""));
        assertFalse("不該洩漏 token", devBody.toLowerCase().contains("token"));
        assertFalse("不該洩漏密鑰", devBody.toLowerCase().contains("secret"));
        assertFalse("不該洩漏密碼", devBody.toLowerCase().contains("password"));
        assertFalse("不該洩漏 authorization", devBody.toLowerCase().contains("authorization"));
    }

    @Test
    public void legacyPathsRedirectHome() throws Exception {
        HttpResponse<String> index = get("/index.html");
        assertEquals(302, index.statusCode());
        assertEquals("/", index.headers().firstValue("location").orElse(""));
        assertEquals("/", get("/office").headers().firstValue("location").orElse(""));
    }

    @Test
    public void homeAndScriptsDoNotExposeAuthorEmailLiteral() throws Exception {
        String email = "p4774756" + '@' + "gmail.com";
        HttpResponse<String> home = get("/");
        assertEquals(200, home.statusCode());
        String body = home.body();
        assertFalse("首頁 HTML 不該出現完整信箱", body.contains(email));
        assertFalse(body.contains("謝沛蒼"));
        assertTrue("首頁要載入 aquarium boot", body.contains("pixel-aquarium.js"));
        String jsBase = body.replaceAll("(?s).*src=\"(/js/v-[^\"]+)/pixel-aquarium\\.js\".*", "$1");
        assertTrue("解析 JS 版本路徑失敗：" + jsBase, jsBase.startsWith("/js/v-"));
        HttpResponse<String> boot = get(jsBase + "/pixel-aquarium.js");
        assertEquals(200, boot.statusCode());
        assertFalse("boot JS 不該出現完整信箱", boot.body().contains(email));
        assertTrue(boot.body().contains("pixel-aquarium-author.js"));
        HttpResponse<String> author = get(jsBase + "/pixel-aquarium-author.js");
        assertEquals(200, author.statusCode());
        assertFalse("作者模組原始碼不該出現完整信箱", author.body().contains(email));
        assertTrue(author.body().contains("mountAuthorCard"));
        HttpResponse<String> css = get("/css/pixel-aquarium.css");
        assertEquals(200, css.statusCode());
        assertFalse(css.body().contains(email));
        assertTrue(css.body().contains(".aq-author"));
    }
}
