package com.example.server.web;

import com.example.DonateLink;
import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.example.server.util.DonatePageTokens;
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

/** #1309：水族箱首頁的「請我喝咖啡」只在設定 DONATE_URL 時出現。 */
public class AquariumDonateButtonTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        app = new ServerApp(ClientRelease.NONE, fakeDevStatus).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        DonateLink.setEnvLookupForTests(null);
        System.clearProperty("punchclock.donateUrl");
        if (app != null) {
            app.stop();
        }
    }

    private String home() throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base + "/")).GET()
                .timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, res.statusCode());
        return res.body();
    }

    @Test
    public void hiddenWhenDonateUrlUnset() throws Exception {
        DonateLink.setEnvLookupForTests(key -> null);
        String body = home();
        assertFalse(body.contains("data-aquarium-donate"));
        assertFalse(body.contains("請我喝咖啡"));
        assertFalse(body.contains("example.com/donate"));
        assertFalse("模板代號都要被換掉", body.contains("{{"));
        assertTrue("其他角落圖示照舊", body.contains("data-aquarium-corner"));
    }

    @Test
    public void shownWithSafeAttributesWhenDonateUrlSet() throws Exception {
        DonateLink.setEnvLookupForTests(key -> "DONATE_URL".equals(key) ? "https://ko-fi.com/oki" : null);
        String body = home();
        assertTrue(body.contains("data-aquarium-donate"));
        assertTrue(body.contains("href=\"https://ko-fi.com/oki\""));
        assertTrue(body.contains("target=\"_blank\" rel=\"noopener noreferrer\""));
        assertTrue(body.contains(">請我喝咖啡</span>"));
        int corner = body.indexOf("data-aquarium-corner");
        int donate = body.indexOf("data-aquarium-donate");
        int status = body.indexOf("data-aquarium-status");
        assertTrue("放在右下角的快捷列裡，不在 Oki 狀態卡裡", donate > corner && corner > status);
        assertFalse(body.contains("{{"));
    }

    @Test
    public void placeholderOrExampleUrlCountsAsUnset() throws Exception {
        System.setProperty("punchclock.donateUrl", "https://example.com/donate");
        assertFalse(home().contains("data-aquarium-donate"));
    }

    @Test
    public void homeLinkEscapesUrlAndIsEmptyWhenUnconfigured() {
        assertEquals("", DonatePageTokens.homeLink("https://ko-fi.com/x", false));
        assertEquals("", DonatePageTokens.homeLink("", true));
        String html = DonatePageTokens.homeLink("https://ko-fi.com/a?b=1&c=2", true);
        assertTrue(html.contains("href=\"https://ko-fi.com/a?b=1&amp;c=2\""));
    }
}
