package com.example.server.web;

import com.example.server.AdminTestServer;
import com.example.server.auth.CsrfTokens;
import com.example.server.store.HomeAboutStore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「關於我」文字：公開讀取、站長編輯／恢復預設，重啟後仍在，HTML 跳脫。 */
public class HomeAboutRoutesTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private String adminCookie;
    private String csrf;
    private Path dir;

    @Before
    public void setUp() throws Exception {
        dir = folder.getRoot().toPath().resolve("illustrations").resolve("home-about");
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create(config -> config.showJavalinBanner = false).start(0);
        AdminTestServer.registerLogin(app, auth.authService());
        HttpSecurity security = new HttpSecurity(auth.authService(), java.util.Map.of());
        security.register(app);
        HomeAboutRoutes routes = new HomeAboutRoutes(auth.authService(), new HomeAboutStore(dir));
        routes.bindHttpSecurity(security);
        routes.register(app);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        adminCookie = AdminTestServer.loginCookie(base, auth.adminPassword(), http);
        csrf = auth.authService().csrfTokenForSession(adminCookie.substring("auth=".length()));
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> send(String method, String path, String json, boolean admin, boolean withCsrf)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        if (admin) {
            b.header("Cookie", adminCookie);
        }
        if (withCsrf) {
            b.header(CsrfTokens.HEADER, csrf);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static JsonObject json(HttpResponse<String> res) {
        return JsonParser.parseString(res.body()).getAsJsonObject();
    }

    private static String putBody(String text) {
        JsonObject o = new JsonObject();
        o.addProperty("text", text);
        return o.toString();
    }

    @Test
    public void publicGetReturnsDefaultText() throws Exception {
        HttpResponse<String> res = send("GET", HomeAboutRoutes.PUBLIC_PATH, null, false, false);
        assertEquals(200, res.statusCode());
        assertTrue(res.headers().firstValue("content-type").orElse("").contains("application/json"));
        JsonObject body = json(res);
        assertEquals("東海資工系畢業，軟韌體工程師，擅長推拿拔罐。", body.get("text").getAsString());
        assertFalse(body.get("custom").getAsBoolean());
    }

    @Test
    public void adminCanEditAndResetAndItSurvivesRestart() throws Exception {
        String text = "第一行 <b>粗體</b>\n第二行 & 符號";
        HttpResponse<String> put = send("PUT", HomeAboutRoutes.ADMIN_PATH, putBody(text), true, true);
        assertEquals(put.body(), 200, put.statusCode());
        assertTrue(json(put).get("custom").getAsBoolean());

        JsonObject pub = json(send("GET", HomeAboutRoutes.PUBLIC_PATH, null, false, false));
        assertEquals(text, pub.get("text").getAsString());

        // 重啟：重新從磁碟讀
        HomeAboutStore reopened = new HomeAboutStore(dir);
        assertEquals(text, reopened.text());
        assertTrue(reopened.isCustom());

        HttpResponse<String> del = send("DELETE", HomeAboutRoutes.ADMIN_PATH, null, true, true);
        assertEquals(200, del.statusCode());
        assertFalse(json(del).get("custom").getAsBoolean());
        assertEquals(HomeAboutStore.DEFAULT_TEXT, json(send("GET", HomeAboutRoutes.PUBLIC_PATH, null, false, false))
                .get("text").getAsString());
        assertFalse(Files.exists(dir.resolve("about.json")));
    }

    @Test
    public void writesRequireLoginAndCsrf() throws Exception {
        assertEquals(401, send("PUT", HomeAboutRoutes.ADMIN_PATH, putBody("x"), false, false).statusCode());
        assertEquals(403, send("PUT", HomeAboutRoutes.ADMIN_PATH, putBody("x"), true, false).statusCode());
        assertEquals(401, send("DELETE", HomeAboutRoutes.ADMIN_PATH, null, false, false).statusCode());
        assertEquals(403, send("DELETE", HomeAboutRoutes.ADMIN_PATH, null, true, false).statusCode());
        assertEquals(401, send("GET", HomeAboutRoutes.ADMIN_PATH, null, false, false).statusCode());
        assertEquals(HomeAboutStore.DEFAULT_TEXT,
                json(send("GET", HomeAboutRoutes.PUBLIC_PATH, null, false, false)).get("text").getAsString());
    }

    @Test
    public void rejectsBlankBadJsonAndTooLong() throws Exception {
        assertEquals(400, send("PUT", HomeAboutRoutes.ADMIN_PATH, putBody("   \n "), true, true).statusCode());
        assertEquals(400, send("PUT", HomeAboutRoutes.ADMIN_PATH, "not json", true, true).statusCode());
        assertEquals(400, send("PUT", HomeAboutRoutes.ADMIN_PATH, "{}", true, true).statusCode());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < HomeAboutStore.MAX_LENGTH + 1; i++) {
            sb.append("字");
        }
        assertEquals(400, send("PUT", HomeAboutRoutes.ADMIN_PATH, putBody(sb.toString()), true, true).statusCode());
        assertFalse(json(send("GET", HomeAboutRoutes.PUBLIC_PATH, null, false, false)).get("custom").getAsBoolean());
    }

    @Test
    public void htmlEscapingKeepsLineBreaksAndNeutralizesMarkup() {
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt;<br>\nTom &amp; Jerry &quot;q&quot; &#39;s&#39;",
                HomeAboutRoutes.escapeHtml("<script>alert(1)</script>\nTom & Jerry \"q\" 's'"));
    }

    @Test
    public void normalizeUnifiesNewlinesAndStripsControls() {
        assertEquals("a\nb\nc", HomeAboutStore.normalize("  a\r\nb\rc\u0007  "));
    }
}
