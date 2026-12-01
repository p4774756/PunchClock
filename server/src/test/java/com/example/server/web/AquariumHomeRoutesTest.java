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
        assertTrue(body.contains("<canvas class=\"aq-canvas\" data-aquarium-canvas"));
        assertTrue(body.contains("<a class=\"aq-gear\" href=\"/console.html\" aria-label=\"裝置管理\" title=\"裝置頁面\""));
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
    public void legacyPathsRedirectHome() throws Exception {
        HttpResponse<String> index = get("/index.html");
        assertEquals(302, index.statusCode());
        assertEquals("/", index.headers().firstValue("location").orElse(""));
        assertEquals("/", get("/office").headers().firstValue("location").orElse(""));
    }
}
