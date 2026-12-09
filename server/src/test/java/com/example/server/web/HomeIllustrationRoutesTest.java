package com.example.server.web;

import com.example.server.AdminTestServer;
import com.example.server.auth.CsrfTokens;
import com.example.server.store.HomeIllustrationStore;
import com.google.gson.JsonArray;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HomeIllustrationRoutesTest {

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
        dir = folder.getRoot().toPath().resolve("illustrations");
        HomeIllustrationStore store = new HomeIllustrationStore(dir);
        store.seedFromClasspath();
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
        HomeIllustrationRoutes routes = new HomeIllustrationRoutes(auth.authService(), store);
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

    private HttpResponse<byte[]> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).GET()
                .timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonArray manifest() throws Exception {
        HttpResponse<byte[]> res = get(HomeIllustrationRoutes.API_PATH);
        assertEquals(200, res.statusCode());
        return JsonParser.parseString(new String(res.body(), StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonArray("illustrations");
    }

    private HttpResponse<String> upload(String title, byte[] image, String fileName, boolean admin, boolean withCsrf)
            throws Exception {
        String boundary = "----b" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n" + title + "\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        body.write(head.getBytes(StandardCharsets.UTF_8));
        body.write(image);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + HomeIllustrationRoutes.ADMIN_PATH))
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

    private HttpResponse<String> adminJson(String method, String path, String json) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(15))
                .header("Cookie", adminCookie)
                .header(CsrfTokens.HEADER, csrf)
                .header("Content-Type", "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] png(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(120, 160, 200));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.RED);
        g.fillOval(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @Test
    public void seededManifestServesRealisticIllustrationsWithHashes() throws Exception {
        JsonArray list = manifest();
        assertEquals(7, list.size());
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            JsonObject o = list.get(i).getAsJsonObject();
            ids.add(o.get("id").getAsString());
            HttpResponse<byte[]> full = get(o.get("url").getAsString());
            assertEquals(200, full.statusCode());
            assertEquals(o.get("size").getAsLong(), full.body().length);
            assertEquals(o.get("sha256").getAsString(), HomeIllustrationStore.sha256(full.body()));
            HttpResponse<byte[]> thumb = get(o.get("thumbUrl").getAsString());
            assertEquals(200, thumb.statusCode());
            assertEquals(o.get("thumbSha256").getAsString(), HomeIllustrationStore.sha256(thumb.body()));
            BufferedImage t = ImageIO.read(new ByteArrayInputStream(thumb.body()));
            assertTrue(t.getWidth() <= HomeIllustrationStore.THUMB_W && t.getHeight() <= HomeIllustrationStore.THUMB_H);
        }
        assertEquals(List.of("h", "r2-2", "r2-4", "r4-4", "blue-satin", "pool-sun", "sofa-nap"), ids);
        assertEquals("加油女孩（紅衣）", list.get(0).getAsJsonObject().get("title").getAsString());
        // 已退掉的動漫風櫻花公園（d）、加班夜景（f）不在圖庫
        assertEquals(404, get(HomeIllustrationRoutes.FILE_PREFIX + "d.jpg").statusCode());
        assertEquals(404, get(HomeIllustrationRoutes.FILE_PREFIX + "index.json").statusCode());
        // 永久磁碟上的檔案
        assertTrue(Files.isRegularFile(dir.resolve("h.jpg")));
        assertTrue(Files.isRegularFile(dir.resolve("index.json")));
    }

    @Test
    public void seedingIsIdempotentAndDeletedSeedsStayDeleted() throws Exception {
        HomeIllustrationStore again = new HomeIllustrationStore(dir);
        assertEquals(0, again.seedFromClasspath());
        assertEquals(7, again.list().size());
        assertTrue(again.delete("r2-4").ok);
        HomeIllustrationStore reopened = new HomeIllustrationStore(dir);
        assertEquals(0, reopened.seedFromClasspath());
        assertEquals(6, reopened.list().size());
    }

    @Test
    public void newSeedIsAddedOnExistingDiskWithoutRevivingDeletedSeeds() throws Exception {
        // 模擬正式站永久磁碟：舊種子都種過了，其中 r2-4、r4-4 已被站長刪掉
        Path existing = folder.getRoot().toPath().resolve("existing");
        Files.createDirectories(existing);
        Files.writeString(existing.resolve("seeded.json"), "[\"h\",\"r2-2\",\"r2-4\",\"r4-4\"]");
        HomeIllustrationStore upgraded = new HomeIllustrationStore(existing);
        assertEquals(3, upgraded.seedFromClasspath());
        List<String> ids = new ArrayList<>();
        for (HomeIllustrationStore.Item item : upgraded.list()) {
            ids.add(item.id);
        }
        assertEquals(List.of("blue-satin", "pool-sun", "sofa-nap"), ids);
        assertEquals(0, upgraded.seedFromClasspath());
    }

    @Test
    public void guestsCannotWrite() throws Exception {
        assertEquals(401, upload("x", png(400, 300), "a.png", false, false).statusCode());
        assertEquals(403, upload("x", png(400, 300), "a.png", true, false).statusCode());
        HttpResponse<String> del = http.send(HttpRequest.newBuilder(
                        URI.create(base + HomeIllustrationRoutes.ADMIN_PATH + "/h")).DELETE()
                .timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(401, del.statusCode());
        assertEquals(7, manifest().size());
    }

    @Test
    public void uploadResizesCompressesAndShowsUpInManifest() throws Exception {
        HttpResponse<String> res = upload("海邊散步", png(2400, 3200), "beach.png", true, true);
        assertEquals(res.body(), 201, res.statusCode());
        JsonObject item = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("item");
        String id = item.get("id").getAsString();
        assertEquals(HomeIllustrationStore.TARGET_W, item.get("width").getAsInt());
        assertEquals(HomeIllustrationStore.TARGET_H, item.get("height").getAsInt());
        JsonArray list = manifest();
        assertEquals(8, list.size());
        assertEquals(id, list.get(7).getAsJsonObject().get("id").getAsString());
        HttpResponse<byte[]> full = get(HomeIllustrationRoutes.FILE_PREFIX + id + ".jpg");
        assertEquals(200, full.statusCode());
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(full.body()));
        assertNotNull(img);
        assertEquals(HomeIllustrationStore.TARGET_W, img.getWidth());
        assertTrue(Files.isRegularFile(dir.resolve("originals").resolve(id + ".png")));

        // 改名、排序、刪除
        assertEquals(200, adminJson("POST", HomeIllustrationRoutes.ADMIN_PATH + "/" + id + "/title",
                "{\"title\":\"夕陽海邊\"}").statusCode());
        assertEquals(200, adminJson("POST", HomeIllustrationRoutes.ADMIN_PATH + "/order",
                "{\"ids\":[\"" + id + "\",\"h\"]}").statusCode());
        list = manifest();
        assertEquals(id, list.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("夕陽海邊", list.get(0).getAsJsonObject().get("title").getAsString());
        assertEquals("h", list.get(1).getAsJsonObject().get("id").getAsString());
        assertEquals(200, adminJson("DELETE", HomeIllustrationRoutes.ADMIN_PATH + "/" + id, null).statusCode());
        assertEquals(7, manifest().size());
        assertEquals(404, get(HomeIllustrationRoutes.FILE_PREFIX + id + ".jpg").statusCode());
        assertFalse(Files.exists(dir.resolve("originals").resolve(id + ".png")));
    }

    @Test
    public void rejectsNonImages() throws Exception {
        HttpResponse<String> res = upload("壞檔", "<svg></svg>".getBytes(StandardCharsets.UTF_8), "x.svg", true, true);
        assertEquals(415, res.statusCode());
        assertEquals(7, manifest().size());
    }

    @Test
    public void rejectsOversizedUpload() throws Exception {
        byte[] big = new byte[(int) HomeIllustrationStore.MAX_UPLOAD_BYTES + 1024];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        HttpResponse<String> res = upload("太大", big, "big.jpg", true, true);
        assertEquals(413, res.statusCode());
    }
}
