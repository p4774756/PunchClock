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

/** #1200：GET /meridian 獨立二樓經絡分享頁，不導向首頁、不含一樓或超時空入口。 */
public class MeridianPublicRoutesTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptySet()
        ), "p4774756/PunchClock");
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

    @Test
    public void meridianAndTrailingSlashReturnStandaloneHtml() throws Exception {
        for (String path : new String[]{"/meridian", "/meridian/"}) {
            HttpResponse<String> response = get(path);
            assertEquals(path, 200, response.statusCode());
            String type = response.headers().firstValue("content-type").orElse("");
            assertTrue(path + " content-type " + type, type.toLowerCase().contains("text/html"));
            String body = response.body();
            assertTrue(body.contains("<title>經絡穴位 3D 研習模型</title>"));
            assertTrue(body.contains("property=\"og:title\" content=\"經絡穴位 3D 研習模型\""));
            assertTrue(body.contains("og:description"));
            assertTrue(body.contains("meridian-page.js"));
            assertTrue(body.contains("id=\"meridianPage\""));
            assertFalse(body.contains("office-page.js"));
            assertFalse(body.contains("loginBoard"));
            assertFalse(body.contains("tasksBoard"));
            assertFalse(body.contains("downloadBoard"));
            assertFalse(body.contains("data-pt-floor"));
            assertFalse(body.contains("超時空"));
            assertFalse(body.contains("一樓"));
            assertFalse(body.contains("href=\"/\""));
            assertFalse(body.contains("/api/tasks"));
            assertFalse(body.contains("/api/dev-status"));
        }
    }

    @Test
    public void officeHomeIsUnchangedAndNotRedirectedFromMeridian() throws Exception {
        HttpResponse<String> home = get("/");
        assertEquals(200, home.statusCode());
        assertTrue(home.body().contains("office-page.js"));
        assertTrue(home.body().contains("私人女秘書"));
        assertFalse(home.body().contains("meridian-page.js"));

        HttpResponse<String> css = get("/css/meridian.css");
        assertEquals(200, css.statusCode());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
