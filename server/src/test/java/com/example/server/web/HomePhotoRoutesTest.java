package com.example.server.web;

import com.example.server.AdminTestServer;
import com.example.server.auth.CsrfTokens;
import com.example.server.store.HomeIllustrationStore;
import com.example.server.store.HomePhotoLowFi;
import com.example.server.store.HomePhotoStore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
import io.javalin.config.SizeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1493 首頁照片：公開讀取、站長上傳／從圖庫挑／清除照片，重啟後仍在；沒有照片時不放預設圖。 */
public class HomePhotoRoutesTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Javalin app;
    private HttpClient http;
    private String base;
    private String adminCookie;
    private String csrf;
    private Path photoDir;
    private HomeIllustrationStore gallery;

    @Before
    public void setUp() throws Exception {
        Path illDir = folder.getRoot().toPath().resolve("illustrations");
        gallery = new HomeIllustrationStore(illDir);
        gallery.seedFromClasspath();
        photoDir = illDir.resolve("home-photo");
        AdminTestServer.IsolatedAuth auth = AdminTestServer.isolatedAuth();
        app = Javalin.create(config -> {
            config.showJavalinBanner = false;
            config.jetty.multipartConfig.maxFileSize(32, SizeUnit.MB);
            config.jetty.multipartConfig.maxTotalRequestSize(32, SizeUnit.MB);
            config.jetty.multipartConfig.maxInMemoryFileSize(1, SizeUnit.MB);
        }).start(0);
        AdminTestServer.registerLogin(app, auth.authService());
        HttpSecurity security = new HttpSecurity(auth.authService(), java.util.Map.of());
        security.register(app);
        HomePhotoRoutes routes = new HomePhotoRoutes(auth.authService(), new HomePhotoStore(photoDir), gallery);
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

    private HttpResponse<byte[]> get(String path, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET().timeout(Duration.ofSeconds(15));
        if (headers.length > 0) {
            b.headers(headers);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> send(String method, String path, String json, boolean admin, boolean withCsrf)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json));
        if (admin) {
            b.header("Cookie", adminCookie);
        }
        if (withCsrf) {
            b.header(CsrfTokens.HEADER, csrf);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> upload(byte[] image, String fileName, boolean admin, boolean withCsrf) throws Exception {
        String boundary = "----b" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(image);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + HomePhotoRoutes.ADMIN_PATH))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (admin) {
            b.header("Cookie", adminCookie);
        }
        if (withCsrf) {
            b.header(CsrfTokens.HEADER, csrf);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] png(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(200, 120, 90));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.WHITE);
        g.fillOval(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static JsonObject json(HttpResponse<String> res) {
        return JsonParser.parseString(res.body()).getAsJsonObject();
    }

    @Test
    public void noPhotoMeans404AndMetadataSaysNoPhoto() throws Exception {
        assertFalse(Files.exists(photoDir.resolve("current.jpg")));
        assertEquals("沒有自訂照片就不放預設圖", 404, get(HomePhotoRoutes.PUBLIC_PATH).statusCode());
        HttpResponse<String> status = send("GET", HomePhotoRoutes.ADMIN_PATH, null, true, false);
        assertEquals(200, status.statusCode());
        assertFalse(json(status).get("custom").getAsBoolean());
        assertEquals("站長預覽也沒有預設圖", 404,
                get(HomePhotoRoutes.ADMIN_IMAGE_PATH, "Cookie", adminCookie).statusCode());
        // 沒登入仍然先擋 401
        assertEquals(401, get(HomePhotoRoutes.ADMIN_IMAGE_PATH).statusCode());
    }

    @Test
    public void uploadedPhotoSupportsConditionalRequests304() throws Exception {
        assertEquals(200, upload(png(900, 1200), "a.png", true, true).statusCode());
        HttpResponse<byte[]> res = get(HomePhotoRoutes.PUBLIC_PATH);
        assertEquals(200, res.statusCode());
        assertEquals("image/png", res.headers().firstValue("content-type").orElse(""));
        assertEquals("no-cache", res.headers().firstValue("cache-control").orElse(""));
        assertEquals("lowfi16", res.headers().firstValue("x-photo-style").orElse(""));
        assertLowFi(res.body());
        String etag = res.headers().firstValue("etag").orElse("");
        assertFalse(etag.isEmpty());
        HttpResponse<byte[]> again = get(HomePhotoRoutes.PUBLIC_PATH, "If-None-Match", etag);
        assertEquals(304, again.statusCode());
    }

    @Test
    public void writesAndAdminStatusRequireLogin() throws Exception {
        assertEquals(401, send("GET", HomePhotoRoutes.ADMIN_PATH, null, false, false).statusCode());
        assertEquals(401, upload(png(300, 400), "a.png", false, false).statusCode());
        assertEquals(401, send("POST", HomePhotoRoutes.ADMIN_PATH + "/from-gallery", "{\"id\":\"h\"}", false, false).statusCode());
        assertEquals(401, send("DELETE", HomePhotoRoutes.ADMIN_PATH, null, false, false).statusCode());
        // 登入了但沒帶 CSRF 也不行
        int noCsrf = upload(png(300, 400), "a.png", true, false).statusCode();
        assertTrue("沒有 CSRF 要被擋：" + noCsrf, noCsrf == 401 || noCsrf == 403);
        assertEquals(404, get(HomePhotoRoutes.PUBLIC_PATH).statusCode());
        assertFalse(Files.exists(photoDir.resolve("current.jpg")));
    }

    @Test
    public void adminUploadResizesServesAndSurvivesRestart() throws Exception {
        HttpResponse<String> res = upload(png(2400, 3200), "big.png", true, true);
        assertEquals(res.body(), 200, res.statusCode());
        JsonObject body = json(res);
        assertTrue(body.get("custom").getAsBoolean());
        assertTrue(body.get("width").getAsInt() <= HomeIllustrationStore.TARGET_W);
        assertTrue(body.get("height").getAsInt() <= HomeIllustrationStore.TARGET_H);
        assertTrue(body.get("size").getAsLong() < 600 * 1024);

        HttpResponse<byte[]> photo = get(HomePhotoRoutes.PUBLIC_PATH);
        assertEquals("image/png", photo.headers().firstValue("content-type").orElse(""));
        BufferedImage img = assertLowFi(photo.body());
        assertEquals(HomePhotoLowFi.MAX_WIDTH, img.getWidth());

        // 重新部署（重新建立 store）後還是同一張；原圖只留在伺服器，對外的不是原檔
        HomePhotoStore reloaded = new HomePhotoStore(photoDir);
        assertNotNull(reloaded.current());
        assertFalse(Arrays.equals(photo.body(), reloaded.current().bytes));
        assertEquals(body.get("width").getAsInt(), reloaded.current().width);

        HttpResponse<String> status = send("GET", HomePhotoRoutes.ADMIN_PATH, null, true, false);
        assertEquals(200, status.statusCode());
        assertTrue(json(status).get("custom").getAsBoolean());
    }

    @Test
    public void adminCanPickFromGalleryAndClearPhoto() throws Exception {
        String id = gallery.list().get(0).id;
        HttpResponse<String> pick = send("POST", HomePhotoRoutes.ADMIN_PATH + "/from-gallery",
                "{\"id\":\"" + id + "\"}", true, true);
        assertEquals(pick.body(), 200, pick.statusCode());
        assertTrue(json(pick).get("custom").getAsBoolean());
        HttpResponse<byte[]> photo = get(HomePhotoRoutes.PUBLIC_PATH);
        assertEquals("image/png", photo.headers().firstValue("content-type").orElse(""));
        assertLowFi(photo.body());

        assertEquals(404, send("POST", HomePhotoRoutes.ADMIN_PATH + "/from-gallery",
                "{\"id\":\"nope\"}", true, true).statusCode());
        assertEquals(404, send("POST", HomePhotoRoutes.ADMIN_PATH + "/from-gallery",
                "not json", true, true).statusCode());

        HttpResponse<String> reset = send("DELETE", HomePhotoRoutes.ADMIN_PATH, null, true, true);
        assertEquals(200, reset.statusCode());
        assertFalse(json(reset).get("custom").getAsBoolean());
        assertEquals("清除照片後不再顯示照片", "已清除首頁照片", json(reset).get("message").getAsString());
        assertEquals("清除照片後不再顯示照片", 404, get(HomePhotoRoutes.PUBLIC_PATH).statusCode());
        assertEquals(404, get(HomePhotoRoutes.ADMIN_IMAGE_PATH, "Cookie", adminCookie).statusCode());
        assertFalse(json(send("GET", HomePhotoRoutes.ADMIN_PATH, null, true, false)).get("custom").getAsBoolean());
        assertFalse(Files.exists(photoDir.resolve("current.jpg")));
        assertFalse(new HomePhotoStore(photoDir).current() != null);
    }

    @Test
    public void rejectsWebpGarbageAndOversizedUploads() throws Exception {
        byte[] webp = new byte[64];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, webp, 0, 4);
        System.arraycopy("WEBP".getBytes(StandardCharsets.US_ASCII), 0, webp, 8, 4);
        HttpResponse<String> w = upload(webp, "x.webp", true, true);
        assertEquals(415, w.statusCode());
        assertTrue(json(w).get("message").getAsString().contains("WebP"));
        assertEquals(415, upload("hello world, not an image".getBytes(StandardCharsets.UTF_8), "x.png", true, true).statusCode());
        byte[] huge = new byte[(int) HomeIllustrationStore.MAX_UPLOAD_BYTES + 1024];
        System.arraycopy(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0}, 0, huge, 0, 8);
        assertEquals(413, upload(huge, "huge.png", true, true).statusCode());
        assertFalse(Files.exists(photoDir.resolve("current.jpg")));
    }
    /** 有效 PNG、寬度不超過卡片寬、實際色數不超過 16 色。 */
    private static BufferedImage assertLowFi(byte[] body) throws Exception {
        assertTrue("PNG 檔頭", body.length > 8 && (body[0] & 0xff) == 0x89 && body[1] == 'P');
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(body));
        assertNotNull(img);
        assertTrue(img.getWidth() <= HomePhotoLowFi.MAX_WIDTH);
        java.util.Set<Integer> colors = new java.util.HashSet<>();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                colors.add(img.getRGB(x, y) & 0xffffff);
            }
        }
        assertTrue("色數 " + colors.size(), colors.size() <= 16);
        return img;
    }

    @Test
    public void lowFiCacheIsReusedAndRebuiltAfterUploadAndReset() throws Exception {
        assertEquals(404, get(HomePhotoRoutes.PUBLIC_PATH).statusCode());
        assertEquals(200, upload(png(900, 1200), "a.png", true, true).statusCode());
        HttpResponse<byte[]> first = get(HomePhotoRoutes.PUBLIC_PATH);
        String etag = first.headers().firstValue("etag").orElse("");
        HttpResponse<byte[]> second = get(HomePhotoRoutes.PUBLIC_PATH);
        assertArrayEquals("沒換圖就用快取（同一份結果）", first.body(), second.body());
        assertEquals(etag, second.headers().firstValue("etag").orElse(""));

        assertEquals(200, upload(png(700, 500), "b.png", true, true).statusCode());
        HttpResponse<byte[]> uploaded = get(HomePhotoRoutes.PUBLIC_PATH, "If-None-Match", etag);
        assertEquals("換圖後舊 ETag 失效", 200, uploaded.statusCode());
        assertLowFi(uploaded.body());
        String uploadedEtag = uploaded.headers().firstValue("etag").orElse("");
        assertFalse(uploadedEtag.equals(etag));
        assertEquals(304, get(HomePhotoRoutes.PUBLIC_PATH, "If-None-Match", uploadedEtag).statusCode());

        assertEquals(200, send("DELETE", HomePhotoRoutes.ADMIN_PATH, null, true, true).statusCode());
        assertEquals("清除照片後回 404", 404, get(HomePhotoRoutes.PUBLIC_PATH).statusCode());
        // 再上傳同一張：抖色結果重建且內容一致
        assertEquals(200, upload(png(900, 1200), "a.png", true, true).statusCode());
        assertArrayEquals(first.body(), get(HomePhotoRoutes.PUBLIC_PATH).body());
    }

    @Test
    public void adminPreviewGetsTheOriginalImageButGuestsDoNot() throws Exception {
        // 沒登入讀不到原圖
        assertEquals(401, get(HomePhotoRoutes.ADMIN_IMAGE_PATH).statusCode());

        // 沒有照片：站長預覽 404（不放預設圖）
        assertEquals(404, get(HomePhotoRoutes.ADMIN_IMAGE_PATH, "Cookie", adminCookie).statusCode());

        // 上傳 16:9 橫圖後：站長預覽是保存的原檔（尺寸不變、不是抖色 PNG），公開網址仍是抖色版
        assertEquals(200, upload(png(1792, 1008), "wide.png", true, true).statusCode());
        HttpResponse<byte[]> orig = get(HomePhotoRoutes.ADMIN_IMAGE_PATH, "Cookie", adminCookie);
        assertEquals(200, orig.statusCode());
        HomePhotoStore.Photo stored = new HomePhotoStore(photoDir).current();
        assertNotNull(stored);
        assertArrayEquals(stored.bytes, orig.body());
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(orig.body()));
        assertEquals(stored.width, img.getWidth());
        assertEquals(stored.height, img.getHeight());
        assertTrue("保持 16:9 比例", Math.abs(img.getWidth() / (double) img.getHeight() - 1792.0 / 1008.0) < 0.02);
        assertFalse(Arrays.equals(orig.body(), get(HomePhotoRoutes.PUBLIC_PATH).body()));
        assertLowFi(get(HomePhotoRoutes.PUBLIC_PATH).body());
        assertEquals(401, get(HomePhotoRoutes.ADMIN_IMAGE_PATH).statusCode());

        // 清除照片後預覽也 404
        assertEquals(200, send("DELETE", HomePhotoRoutes.ADMIN_PATH, null, true, true).statusCode());
        assertEquals(404, get(HomePhotoRoutes.ADMIN_IMAGE_PATH, "Cookie", adminCookie).statusCode());
    }
}
