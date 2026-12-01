package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Rule;
import org.junit.Before;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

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

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private String previousAquariumDir;
    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        previousAquariumDir = System.getProperty("punchclock.aquarium.dir");
        System.setProperty("punchclock.aquarium.dir", folder.getRoot().toPath().resolve("aquarium").toString());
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
        if (previousAquariumDir == null) {
            System.clearProperty("punchclock.aquarium.dir");
        } else {
            System.setProperty("punchclock.aquarium.dir", previousAquariumDir);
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
        assertTrue(body.contains("<canvas class=\"aq-canvas\" data-aquarium-canvas"));
        assertTrue(body.contains("<a class=\"aq-icon aq-gear\" href=\"/console.html\" aria-label=\"裝置管理\" title=\"裝置頁面\""));
        assertTrue(body.contains("data-aquarium-corner"));
        assertTrue(body.contains("href=\"/download\""));
        assertTrue(body.contains("aria-label=\"下載小寶貝\""));
        assertTrue(body.contains("data-aquarium-book"));
        assertTrue(body.contains("aria-label=\"魚缸圖鑑與擺飾\""));
        assertTrue(body.contains("data-aquarium-drawer"));
        assertTrue(body.contains("title=\"下載 JAR / 小寶貝\""));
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
        assertEquals(200, get("/js/pixel-aquarium-raising.js").statusCode());
        assertEquals(200, get("/js/pixel-aquarium-drawer.js").statusCode());
    }

    @Test
    public void aquariumRaisingApiIsPublic() throws Exception {
        HttpResponse<String> snap = get("/api/aquarium");
        assertEquals(200, snap.statusCode());
        String body = snap.body();
        assertTrue(body.contains("\"success\":true") || body.contains("\"success\": true"));
        assertTrue(body.contains("\"xp\""));
        assertTrue(body.contains("\"pearls\""));
        assertFalse("不該洩漏 token", body.toLowerCase().contains("token"));
        assertFalse("不該洩漏密鑰", body.toLowerCase().contains("secret"));
        assertFalse("不該洩漏密碼", body.toLowerCase().contains("password"));
    }

    @Test
    public void meridianAndOfficeFrontEndAreGone() throws Exception {
        assertEquals(404, get("/meridian").statusCode());
        assertEquals(404, get("/meridian/").statusCode());
        assertEquals(404, get("/js/private-team-scene.js").statusCode());
        assertEquals(404, get("/js/office-page.js").statusCode());
        assertEquals(404, get("/js/meridian-page.js").statusCode());
        assertEquals(404, get("/js/vendor/three.module.min.js").statusCode());
        assertEquals(404, get("/css/private-team.css").statusCode());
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
}
