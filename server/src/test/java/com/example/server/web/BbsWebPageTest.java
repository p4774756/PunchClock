package com.example.server.web;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1791 網頁版茶水間 BBS：{@code /bbs} 頁、靜態資源、安全標頭、首頁入口，以及頁面實際會連的同站 {@code /ws/bbs}。 */
public class BbsWebPageTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        app = new ServerApp(ClientRelease.NONE).start(0);
        base = "http://127.0.0.1:" + app.port();
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @After
    public void tearDown() {
        if (app != null) {
            app.stop();
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET()
                .timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    public void bbsPageIsServedWithoutLogin() throws Exception {
        HttpResponse<String> res = get("/bbs");
        assertEquals(200, res.statusCode());
        assertTrue(res.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        String body = res.body();
        assertFalse("模板代號都要被換掉", body.contains("{{"));
        assertTrue(body.contains("茶水間 BBS"));
        assertTrue(body.contains("data-bbs-canvas"));
        assertTrue("手機快捷鍵列", body.contains("data-bbs-keybar"));
        assertTrue("中文輸入列", body.contains("data-bbs-ime-input"));
        assertTrue(body.contains("送出+Enter"));
        assertFalse("頁面不能引用外部站台", Pattern.compile("(src|href)=\"https?://").matcher(body).find());
        assertFalse(body.contains("打卡"));
        assertEquals("no-cache, must-revalidate", res.headers().firstValue("Cache-Control").orElse(""));
    }

    @Test
    public void bbsHtmlAliasRedirectsAndTrailingSlashWorks() throws Exception {
        HttpResponse<String> res = get("/bbs.html");
        assertEquals(302, res.statusCode());
        assertTrue(res.headers().firstValue("Location").orElse("").endsWith("/bbs"));
        assertEquals(200, get("/bbs/").statusCode());
    }

    @Test
    public void bbsPageScriptsAndStylesLoadFromSameOrigin() throws Exception {
        String body = get("/bbs").body();
        Matcher css = Pattern.compile("href=\"(/css/bbs-web\\.css[^\"]*)\"").matcher(body);
        assertTrue(css.find());
        HttpResponse<String> cssRes = get(css.group(1));
        assertEquals(200, cssRes.statusCode());
        assertTrue(cssRes.body().contains(".bbs-web-keybar"));

        Matcher js = Pattern.compile("src=\"(/js/[^\"]*/bbs-web\\.js)\"").matcher(body);
        assertTrue(js.find());
        HttpResponse<String> jsRes = get(js.group(1));
        assertEquals(200, jsRes.statusCode());
        assertTrue(jsRes.headers().firstValue("Content-Type").orElse("").contains("javascript"));
        assertTrue(jsRes.body().contains("/ws/bbs"));
        // 相對 import 的終端機核心也走同一個版本化路徑
        String dir = js.group(1).substring(0, js.group(1).lastIndexOf('/'));
        HttpResponse<String> term = get(dir + "/bbs-term.js");
        assertEquals(200, term.statusCode());
        assertTrue(term.body().contains("export class Terminal"));
    }

    @Test
    public void bbsPageSecurityHeadersAllowSameOriginScriptsAndWebSocketOnly() throws Exception {
        HttpResponse<String> res = get("/bbs");
        String csp = res.headers().firstValue("Content-Security-Policy").orElse("");
        assertTrue(csp, csp.contains("default-src 'self'"));
        assertTrue(csp, csp.contains("script-src 'self'"));
        String connect = Pattern.compile("connect-src ([^;]*);").matcher(csp).results()
                .map(m -> m.group(1)).findFirst().orElse("");
        assertTrue(connect, connect.contains("'self'"));
        assertTrue("舊 Safari 也要能連同站 ws：" + connect, connect.contains("ws://127.0.0.1:" + app.port()));
        assertFalse("不開放任何外部站台：" + connect, connect.contains("*") || connect.contains("ptt.cc"));
        assertFalse(csp, csp.contains("frame-ancestors *"));
        assertEquals("nosniff", res.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertEquals("SAMEORIGIN", res.headers().firstValue("X-Frame-Options").orElse(""));
        // 其他頁的 CSP 不受影響
        String home = get("/").headers().firstValue("Content-Security-Policy").orElse("");
        assertTrue(home, home.contains("connect-src 'self';"));
    }

    @Test
    public void cspHelperIgnoresWeirdHostHeaders() {
        String plain = HttpSecurity.cspForWebSocketPage("bad host; script-src *");
        assertFalse(plain.contains("script-src *"));
        assertTrue(plain.contains("connect-src 'self';"));
        assertTrue(HttpSecurity.cspForWebSocketPage("example.com").contains("wss://example.com"));
        assertTrue(HttpSecurity.cspForWebSocketPage(null).contains("connect-src 'self';"));
    }

    @Test
    public void homepageNoLongerLinksToBbsButPageStays() throws Exception {
        // #1811 首頁不再有 BBS 入口；之後首頁的經絡入口也移除；/bbs 頁與 /ws/bbs（桌面 BBS 外掛也用）照舊
        String home = get("/").body();
        assertFalse(home.contains("href=\"/bbs\""));
        assertFalse(home.contains("data-bbs-key=\"b\""));
        assertFalse(home.contains("/meridian"));
        assertFalse(home.contains("經絡穴位"));
        assertEquals(200, get("/meridian").statusCode());
        assertEquals(200, get("/bbs").statusCode());
    }

    @Test
    public void pageSocketPathIsSameOriginBbsAndSpeaksAnsi() throws Exception {
        LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();
        WebSocket ws = http.newWebSocketBuilder().buildAsync(
                URI.create("ws://127.0.0.1:" + app.port() + "/ws/bbs"), new WebSocket.Listener() {
                    private final StringBuilder part = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
                        part.append(data);
                        if (last) {
                            frames.add(part.toString());
                            part.setLength(0);
                        }
                        w.request(1);
                        return null;
                    }
                }).get(10, TimeUnit.SECONDS);
        try {
            String first = frames.poll(10, TimeUnit.SECONDS);
            assertNotNull(first);
            assertTrue("整個畫面重畫：游標歸位 + 清屏", first.contains("\u001b[H\u001b[2J"));
            assertTrue(first.contains("歡迎光臨"));
            // 手機輸入列會送的就是文字 frame（含中文與 CR）
            ws.sendText("guest\r", true).get(5, TimeUnit.SECONDS);
            assertNotNull(frames.poll(10, TimeUnit.SECONDS));
        } finally {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        }
    }
}
