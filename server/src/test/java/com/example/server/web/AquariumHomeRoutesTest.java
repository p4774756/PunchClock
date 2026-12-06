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

/** #1464：首頁是個人介紹，裝置頁與下載頁保留；網頁水族館前端已移除。 */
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
    public void homeServesPersonalIntroWithDownloadAndConsoleLinks() throws Exception {
        HttpResponse<String> home = get("/");
        assertEquals(200, home.statusCode());
        assertTrue(home.headers().firstValue("content-type").orElse("").contains("text/html"));
        String body = home.body();
        assertTrue(body.contains("<title>Oki Reef</title>"));
        assertTrue(body.contains("property=\"og:title\" content=\"Oki Reef\""));
        assertTrue(body.contains("aria-label=\"個人介紹\""));
        assertTrue(body.contains("關於這缸魚的主人"));
        assertTrue(body.contains("東海資工畢業"));
        assertTrue(body.contains("— p4774756"));
        assertTrue(body.contains("/img/oki-portrait-blouse.webp"));
        assertTrue(body.contains("href=\"/download\">App 下載</a>"));
        assertTrue(body.contains("href=\"/console.html\">裝置主控台</a>"));
        assertTrue(body.contains("/css/home.css?v="));
        assertTrue(body, body.matches("(?s).*src=\"/js/v-[^\"/]+/home\\.js\".*"));
        assertFalse(body.contains("data-aquarium-canvas"));
        assertFalse(body.contains("pixel-aquarium"));
        assertFalse(body.contains("canvas"));
        for (String gone : new String[] {"three", "private-team", "office-page", "meridian", "經絡", "lab-office",
                "downloadBoard", "SKLbaby.jar", "{{"}) {
            assertFalse("首頁不該再有：" + gone, body.contains(gone));
        }
    }

    @Test
    public void homeAssetsAreServedAndAquariumFrontEndIsGone() throws Exception {
        assertEquals(200, get("/css/home.css").statusCode());
        assertEquals(200, get("/js/home.js").statusCode());
        assertEquals(404, get("/css/pixel-aquarium.css").statusCode());
        assertEquals(404, get("/js/pixel-aquarium.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-sim.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-status.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-author.js").statusCode());
        // App 外掛精靈匯出腳本仍從這兩個檔讀取，所以還會靜態提供，但首頁不載入。
        assertEquals(200, get("/js/pixel-aquarium-art.js").statusCode());
        assertEquals(200, get("/js/pixel-aquarium-sub.js").statusCode());
        HttpResponse<String> portrait = get("/img/oki-portrait-blouse.webp");
        assertEquals(200, portrait.statusCode());
        assertTrue(portrait.headers().firstValue("content-type").orElse("").toLowerCase().contains("image/webp"));
        assertFalse(portrait.body() == null || portrait.body().isEmpty());
        assertEquals(404, get("/img/oki-avatar.webp").statusCode());
        assertEquals(404, get("/img/oki-portrait-shirt.webp").statusCode());
        assertEquals(404, get("/img/oki-pose-idle.webp").statusCode());
    }

    @Test
    public void aquariumRaisingApiIsGone() throws Exception {
        assertEquals(404, get("/api/aquarium").statusCode());
        assertEquals(404, get("/api/aquarium/action").statusCode());
    }

    @Test
    public void aquariumSyncApiStillWorks() throws Exception {
        HttpResponse<String> state = get("/api/aquarium/state");
        assertEquals(200, state.statusCode());
        assertTrue(state.body().contains("creatures") || state.body().contains("success"));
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
        assertTrue(console.body().contains("aria-label=\"關閉並回到首頁\""));
        assertTrue(console.body().contains("title=\"回到首頁\""));
        assertEquals(200, get("/console").statusCode());
        HttpResponse<String> download = get("/download");
        assertEquals(200, download.statusCode());
        assertTrue(download.body().contains("Java"));
        assertTrue(download.body().contains("aria-label=\"回首頁\""));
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
        assertTrue("首頁要載入聯絡模組", body.contains("/home.js"));
        String jsBase = body.replaceAll("(?s).*src=\"(/js/v-[^\"]+)/home\\.js\".*", "$1");
        assertTrue("解析 JS 版本路徑失敗：" + jsBase, jsBase.startsWith("/js/v-"));
        HttpResponse<String> boot = get(jsBase + "/home.js");
        assertEquals(200, boot.statusCode());
        assertFalse("home.js 不該出現完整信箱", boot.body().contains(email));
        assertTrue(boot.body().contains("mountHomeContact"));
        HttpResponse<String> css = get("/css/home.css");
        assertEquals(200, css.statusCode());
        assertFalse(css.body().contains(email));
        assertTrue(css.body().contains(".home-card"));
    }
}
