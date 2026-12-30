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
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1464／#1654：首頁是個人介紹，裝置頁與下載頁保留；水族箱前端、魚缸 API 與 Oki 上工狀態已移除。 */
public class HomeRoutesTest {

    private Javalin app;
    private HttpClient http;
    private String base;

    @Before
    public void setUp() {
        app = new ServerApp(ClientRelease.NONE).start(0);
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
        assertTrue(body.contains("關於我"));
        assertTrue(body.contains("東海資工系畢業，軟韌體工程師，擅長推拿拔罐。"));
        assertFalse(body.contains("{{HOME_ABOUT_TEXT}}"));
        assertFalse(body.contains("施工進度"));
        assertFalse(body.contains("魚缸"));
        
        assertTrue(body.contains("— p4774756"));
        assertTrue(body.contains("src=\"/api/home-photo\""));
        assertTrue(body.contains("href=\"/download\">App 下載</a>"));
        assertTrue(body.contains("href=\"/console.html\">裝置主控台</a>"));
        assertFalse(body.contains("簽到本"));
        assertFalse(body.contains("graffiti"));
        assertTrue(body.contains("/css/home.css?v="));
        assertTrue(body, body.matches("(?s).*src=\"/js/v-[^\"/]+/home-nav\\.js\".*"));
        assertFalse(body.contains("data-aquarium-canvas"));
        assertFalse(body.contains("pixel-aquarium"));
        assertFalse(body.contains("aquarium-canvas"));
        for (String gone : new String[] {"three", "private-team", "office-page", "meridian-page", "lab-office",
                "downloadBoard", "SKLbaby.jar", "{{"}) {
            assertFalse("首頁不該再有：" + gone, body.contains(gone));
        }
        // 首頁的 (J) 經絡穴位入口已移除；/meridian 頁面本身仍可直接用網址開啟
        assertFalse(body.contains("/meridian"));
        assertFalse(body.contains("經絡穴位"));
        assertFalse(body.contains("data-bbs-key=\"j\""));
        assertFalse(body.contains("(J)"));
        assertEquals(200, get("/meridian").statusCode());
    }

    @Test
    public void meridianPwaPageManifestWorkerAndSharedData() throws Exception {
        HttpResponse<String> page = get("/meridian");
        assertEquals(200, page.statusCode());
        String html = page.body();
        assertTrue(html.contains("<title>經絡穴位｜Oki Reef</title>"));
        // 左上「◀ 首頁」連結已移除
        assertFalse(html.contains("◀ 首頁"));
        assertFalse(html.contains("data-mer-home"));
        // 鍵盤 ← 回首頁與底部「回首頁」提示也已移除
        assertFalse(html.contains("回首頁"));
        assertTrue(html.contains("<strong class=\"mer-title\">經絡穴位</strong>"));
        assertTrue(html.contains("rel=\"manifest\" href=\"/meridian.webmanifest\""));
        assertTrue(html.contains("name=\"viewport\""));
        assertTrue(html, html.matches("(?s).*src=\"/js/v-[^\"/]+/meridian-pwa\\.js\".*"));
        assertFalse(html.contains("{{"));
        assertFalse(html.contains("打卡"));
        assertTrue("底部狀態列", html.contains("class=\"mer-foot\""));
        assertFalse("2D 平面照片詳情頁已移除", html.contains("data-mer-detail-view") || html.contains("data-mer-pager") || html.contains("data-mer-img"));
        assertFalse("右上角清單／3D 切換已移除", html.contains("data-mer-list-toggle") || html.contains("data-mer-3d-toggle") || html.contains("data-mer-2d-toggle"));
        // 「依經絡」「依部位」合併成單一「穴位」分頁：上方兩分頁（穴位／經絡規則），篩選列左邊放依經絡／依部位切換鍵
        // 預設直接進 3D：上方分頁簡化為 3D／經絡規則／養生功法
        assertTrue("預設 3D", html.contains("data-mer-shell data-mode=\"3d\""));
        assertTrue("3D 分頁", html.contains("data-mer-3d-open aria-selected=\"true\">3D</button>"));
        assertFalse("穴位清單分頁已移除", html.contains("data-mer-mode=\"points\""));
        assertTrue("3D 搜尋框", html.contains("data-mer-3d-search "));
        assertTrue("回到頂部按鈕", html.contains("data-mer-to-top"));
        assertTrue("服裝面板", html.contains("data-mer-3d-outfit-panel"));
        assertFalse("不再有回清單", html.contains("回清單"));
        assertFalse(html.contains("data-mer-mode=\"region\""));
        assertTrue("單排篩選列的切換鍵", html.contains("data-mer-filter-toggle"));
        assertTrue(html.contains("<b>[1-3]</b> 分頁"));
        assertFalse(html.contains("子午流注"));
        assertFalse(html.contains("data-mer-ziwu"));
        assertFalse(html.contains("[1-5]"));
        assertFalse("神經分頁已移除", html.contains("data-mer-nerves-open") || html.contains("data-mer-nerves-view"));
        for (String alias : new String[] {"/meridians", "/acupoints", "/meridian.html"}) {
            HttpResponse<String> r = get(alias);
            assertEquals(alias, 302, r.statusCode());
            assertTrue(alias, r.headers().firstValue("Location").orElse("").endsWith("/meridian"));
        }

        HttpResponse<String> manifest = get("/meridian.webmanifest");
        assertEquals(200, manifest.statusCode());
        assertTrue(manifest.headers().firstValue("content-type").orElse("").contains("application/manifest+json"));
        String m = manifest.body();
        assertTrue(m.contains("\"name\": \"經絡穴位\""));
        assertTrue(m.contains("\"short_name\": \"經絡\""));
        assertTrue(m.contains("\"display\": \"standalone\""));
        assertTrue(m.contains("\"start_url\": \"/meridian\""));
        assertTrue(m.contains("maskable"));

        HttpResponse<String> sw = get("/meridian-sw.js");
        assertEquals(200, sw.statusCode());
        assertTrue(sw.headers().firstValue("content-type").orElse("").contains("javascript"));
        assertFalse(sw.body().contains("{{"));
        assertTrue(sw.body().contains("/meridian-data/acupoints.json"));
        assertTrue("快取升版", sw.body().contains("meridian-v86-"));

        for (String icon : new String[] {"/meridian-icon-192.png", "/meridian-icon-512.png",
                "/meridian-icon-maskable-512.png", "/meridian-apple-touch-icon.png"}) {
            assertEquals(icon, 200, get(icon).statusCode());
        }

        // #1839 資料由 server 單獨維護：public/meridian-data/acupoints.json
        HttpResponse<String> data = get("/meridian-data/acupoints.json");
        assertEquals(200, data.statusCode());
        java.nio.file.Path src = java.nio.file.Paths.get("src", "main", "resources", "public", "meridian-data", "acupoints.json");
        if (java.nio.file.Files.exists(src)) {
            assertEquals(new String(java.nio.file.Files.readAllBytes(src), java.nio.charset.StandardCharsets.UTF_8), data.body());
        }
        assertTrue(data.body().contains("\"code\":\"LI4\""));
        HttpResponse<byte[]> fig = http.send(HttpRequest.newBuilder(URI.create(base + "/meridian-data/figure-front.jpg"))
                .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, fig.statusCode());
        assertTrue(fig.body().length > 1000);
        // 膝關節內側新視角與陰陵泉、曲泉、陰谷標點
        HttpResponse<byte[]> km = http.send(HttpRequest.newBuilder(URI.create(base + "/meridian-data/figure-knee-medial.jpg"))
                .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, km.statusCode());
        assertTrue(km.body().length > 1000);
        assertFalse("人體圖不再預先快取", sw.body().contains("'knee-medial'"));
        String kneeData = get("/meridian-data/acupoints.json").body();
        assertTrue(kneeData.contains("\"id\":\"knee-medial\",\"name\":\"膝關節內側\""));
        assertTrue(kneeData.contains("\"views\":[\"knee-front\",\"knee-medial\",\"knee-back\"]"));
        for (String k : new String[]{"thumb", "middle", "two", "four"}) {
            HttpResponse<byte[]> cun = http.send(HttpRequest.newBuilder(URI.create(base + "/meridian-data/cun-" + k + ".webp"))
                    .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals("手指量寸法照片 " + k, 200, cun.statusCode());
            assertTrue(cun.headers().firstValue("content-type").orElse("").contains("image/webp"));
            assertTrue(cun.body().length > 3000 && cun.body().length <= 80 * 1024);
        }

        // 公開 3D 經絡模型（v19）與 165/165 穴位座標
        assertTrue("3D 分頁", html.contains("data-mer-3d-open"));
        assertTrue("3D 檢視區", html.contains("data-mer-3d-view"));
        HttpResponse<String> coords3d = get("/meridian-data/acupoints-3d.json");
        assertEquals(200, coords3d.statusCode());
        assertTrue(coords3d.body().contains("\"pointCount\":165"));
        assertTrue(coords3d.body().contains("\"code\":\"SI12\""));
        HttpResponse<byte[]> glb = http.send(HttpRequest.newBuilder(URI.create(base + "/meridian-data/model/meridian-white-bikini-v19.glb"))
                .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, glb.statusCode());
        assertTrue(glb.headers().firstValue("content-type").orElse("").contains("model/gltf-binary"));
        assertTrue(glb.body().length > 3_000_000);
        HttpResponse<byte[]> tex = http.send(HttpRequest.newBuilder(URI.create(base + "/meridian-data/model/meridian-white-bikini-v19/t04.webp"))
                .GET().timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, tex.statusCode());
        assertTrue(tex.headers().firstValue("content-type").orElse("").contains("image/webp"));
        assertTrue(tex.body().length > 10_000);
    }

    @Test
    public void versionedMeridianModelAssetsAreImmutableButDataAndWorkerAreNot() throws Exception {
        String immutable = "public, max-age=31536000, immutable";
        for (String path : new String[] {"/meridian-data/model/meridian-white-bikini-v19.glb",
                "/meridian-data/model/meridian-white-bikini-v19/t04.webp",
                "/meridian-data/model/meridian-white-bikini-v19/t00.webp"}) {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .GET().timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(path, 200, r.statusCode());
            assertEquals(path, immutable, r.headers().firstValue("cache-control").orElse(""));
        }
        HttpResponse<byte[]> head = http.send(HttpRequest.newBuilder(
                URI.create(base + "/meridian-data/model/meridian-white-bikini-v19.glb"))
                .method("HEAD", HttpRequest.BodyPublishers.noBody()).timeout(Duration.ofSeconds(10)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, head.statusCode());
        assertEquals(immutable, head.headers().firstValue("cache-control").orElse(""));

        for (String path : new String[] {"/meridian-data/acupoints-3d.json", "/meridian-data/acupoints.json",
                "/meridian-sw.js", "/meridian", "/meridian-data/model/HAIR_LICENSE_ATTRIBUTION.txt",
                "/meridian-data/figure-front.jpg", "/meridian-data/cun-thumb.webp"}) {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                    .GET().timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(path, 200, r.statusCode());
            String cc = r.headers().firstValue("cache-control").orElse("");
            assertFalse(path + " 不應長期快取：" + cc, cc.contains("immutable"));
        }
        assertTrue(ServerApp.isVersionedMeridianModel("/meridian-data/model/meridian-white-bikini-v19.glb"));
        assertFalse(ServerApp.isVersionedMeridianModel("/meridian-data/model/HAIR_LICENSE_ATTRIBUTION.txt"));
        assertFalse(ServerApp.isVersionedMeridianModel("/meridian-data/acupoints-3d.json"));
    }

    @Test
    public void homeAssetsAreServedAndLegacyAquariumFrontEndIsGone() throws Exception {
        assertEquals(200, get("/css/home.css").statusCode());
        assertEquals(404, get("/js/home.js").statusCode());
        assertEquals(404, get("/css/pixel-aquarium.css").statusCode());
        assertEquals(404, get("/js/pixel-aquarium.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-sim.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-status.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-author.js").statusCode());
        // #1654：殘留的精靈 JS 一併移除。
        assertEquals(404, get("/js/pixel-aquarium-art.js").statusCode());
        assertEquals(404, get("/js/pixel-aquarium-sub.js").statusCode());
        HttpResponse<String> portrait = get("/img/oki-portrait-blouse.webp");
        assertEquals(200, portrait.statusCode());
        assertTrue(portrait.headers().firstValue("content-type").orElse("").toLowerCase().contains("image/webp"));
        assertFalse(portrait.body() == null || portrait.body().isEmpty());
        HttpResponse<String> homePhoto = get("/api/home-photo");
        assertEquals("沒有自訂首頁照片時不放預設圖", 404, homePhoto.statusCode());
        assertEquals("no-store", homePhoto.headers().firstValue("cache-control").orElse(""));
        assertEquals(401, get("/api/admin/home-photo").statusCode());
        assertEquals("預設原圖不放在公開靜態目錄（#1647）", 404, get("/img/oki-portrait-me.jpg").statusCode());
        assertEquals(404, get("/img/oki-avatar.webp").statusCode());
        assertEquals(404, get("/img/oki-portrait-shirt.webp").statusCode());
        assertEquals(404, get("/img/oki-pose-idle.webp").statusCode());
    }

    @Test
    public void aquariumApisAreGone() throws Exception {
        assertEquals(404, get("/api/aquarium").statusCode());
        assertEquals(404, get("/api/aquarium/action").statusCode());
        assertEquals(404, get("/api/aquarium/state").statusCode());
        assertEquals(404, get("/api/aquarium/tank").statusCode());
    }

    @Test
    public void okiDevStatusApisAreGone() throws Exception {
        assertEquals(404, http.send(HttpRequest.newBuilder(URI.create(base + "/api/dev-machines/heartbeat"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, http.send(HttpRequest.newBuilder(URI.create(base + "/api/dev-machines/oki-direct"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    public void officeFrontEndIsGone() throws Exception {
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
        // #1528 不再有「需登入」空白頁，改成同一個面板裡的登入表單
        assertFalse(console.body().contains("panel-guest-gate"));
        assertTrue(console.body().contains("id=\"consoleLoginView\""));
        assertTrue(console.body().contains("is-guest"));
        assertTrue(console.body().contains("aria-label=\"關閉並回到首頁\""));
        assertTrue(console.body().contains("title=\"回到首頁\""));
        assertEquals(200, get("/console").statusCode());
        HttpResponse<String> download = get("/download");
        assertEquals(200, download.statusCode());
        assertTrue(download.body().contains("Java"));
        assertTrue(download.body().contains("aria-label=\"回首頁\""));
        assertEquals(200, get("/download.html").statusCode());
    }

    @Test
    public void unusedPublicStatusGetsAreGone() throws Exception {
        assertEquals(404, get("/api/office/public").statusCode());
        assertEquals(404, get("/api/dev-status").statusCode());
        assertEquals(404, get("/api/dev-machines").statusCode());
        assertEquals(404, get("/api/roadmap").statusCode());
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
        assertFalse("首頁已移除寫信給站長", body.contains("寫信給站長") || body.contains("/home.js"));
        String jsBase = body.replaceAll("(?s).*src=\"(/js/v-[^\"]+)/home-nav\\.js\".*", "$1");
        assertTrue("解析 JS 版本路徑失敗：" + jsBase, jsBase.startsWith("/js/v-"));
        HttpResponse<String> boot = get(jsBase + "/home-nav.js");
        assertEquals(200, boot.statusCode());
        assertFalse("home-nav.js 不該出現完整信箱", boot.body().contains(email));
        HttpResponse<String> oldMail = get("/js/home.js");
        assertEquals(404, oldMail.statusCode());
        HttpResponse<String> css = get("/css/home.css");
        assertEquals(200, css.statusCode());
        assertFalse(css.body().contains(email));
        assertTrue(css.body().contains(".home-card"));
    }
}
