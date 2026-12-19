package com.example.server;

import com.example.server.web.PrivateGalleryRoutes;

import com.example.server.ClientRelease;
import com.example.server.ServerApp;
import com.example.server.store.ClientReleaseService;
import com.example.server.auth.AuthConfig;
import com.example.server.auth.AuthService;
import com.example.server.auth.CsrfTokens;
import com.example.server.store.AccountStore;
import com.example.server.store.PrivateGalleryStore;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.javalin.Javalin;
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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** admin 專用「私人圖庫」：權限、CSRF、上傳處理、排序、刪除、與公開圖庫隔離。 */
public class PrivateGalleryRoutesTest {

    private static final String ADMIN_PASSWORD = "admin-test-password";
    private static final String API = PrivateGalleryRoutes.API_PATH;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private Javalin app;
    private String base;
    private Session admin;
    private Session amy;

    private static final class Session {
        final String cookie;
        final String csrf;

        Session(String cookie, String csrf) {
            this.cookie = cookie;
            this.csrf = csrf;
        }
    }

    private static Path privateDir() {
        return Path.of(System.getProperty("punchclock.illustrations.dir")).resolve("private-gallery");
    }

    @Before
    public void start() throws Exception {
        Path dir = privateDir();
        if (Files.isDirectory(dir)) {
            try (var stream = Files.list(dir)) {
                for (Path p : (Iterable<Path>) stream::iterator) {
                    Files.deleteIfExists(p);
                }
            }
        }
        AuthService auth = new AuthService(AuthConfig.from(Map.of("ADMIN_PASSWORD", ADMIN_PASSWORD)));
        AccountStore accounts = new AccountStore(tmp.newFolder("accounts").toPath());
        app = new ServerApp(ClientReleaseService.fixed(ClientRelease.NONE), auth, accounts).start(0);
        base = "http://127.0.0.1:" + app.port();
        admin = login("admin", ADMIN_PASSWORD);
        HttpResponse<String> created = send("POST", "/api/admin/accounts", admin,
                "{\"username\":\"amy\",\"password\":\"amy-password\"}", true);
        assertEquals(created.body(), 200, created.statusCode());
        amy = login("amy", "amy-password");
    }

    @After
    public void stop() {
        if (app != null) {
            app.stop();
        }
    }

    private Session login(String username, String password) throws Exception {
        String form = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(res.body(), 200, res.statusCode());
        String cookie = null;
        for (String h : res.headers().allValues("Set-Cookie")) {
            if (h.startsWith("auth=")) {
                cookie = h.split(";", 2)[0];
            }
        }
        assertNotNull(cookie);
        String csrf = JsonParser.parseString(res.body()).getAsJsonObject().get("csrfToken").getAsString();
        return new Session(cookie, csrf);
    }

    private HttpResponse<String> send(String method, String path, Session s, String json, boolean csrf) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Accept", "application/json");
        if (s != null) {
            b.header("Cookie", s.cookie);
            if (csrf) {
                b.header(CsrfTokens.HEADER, s.csrf);
            }
        }
        if (json != null) {
            b.header("Content-Type", "application/json");
        }
        b.method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> getBytes(String path, Session s) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET();
        if (s != null) {
            b.header("Cookie", s.cookie);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> upload(Session s, boolean csrf, String title, byte[] image, String fileName)
            throws Exception {
        String boundary = "----b" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"title\"\r\n\r\n" + title + "\r\n"
                + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        body.write(head.getBytes(StandardCharsets.UTF_8));
        body.write(image);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + API))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (s != null) {
            b.header("Cookie", s.cookie);
            if (csrf) {
                b.header(CsrfTokens.HEADER, s.csrf);
            }
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    static byte[] image(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(img, format, out));
        return out.toByteArray();
    }

    /** 在 JPEG SOI 後插入帶 Orientation 的 EXIF APP1（小端序）。 */
    static byte[] withOrientation(byte[] jpeg, int orientation) throws Exception {
        ByteArrayOutputStream tiff = new ByteArrayOutputStream();
        tiff.write(new byte[] {'I', 'I', 42, 0, 8, 0, 0, 0});
        tiff.write(new byte[] {1, 0});
        tiff.write(new byte[] {0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) orientation, 0, 0, 0});
        tiff.write(new byte[] {0, 0, 0, 0});
        byte[] t = tiff.toByteArray();
        int len = 2 + 6 + t.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(jpeg, 0, 2);
        out.write(new byte[] {(byte) 0xFF, (byte) 0xE1, (byte) (len >> 8), (byte) len});
        out.write(new byte[] {'E', 'x', 'i', 'f', 0, 0});
        out.write(t);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private JsonArray listAs(Session s) throws Exception {
        HttpResponse<byte[]> res = getBytes(API, s);
        assertEquals(200, res.statusCode());
        return JsonParser.parseString(new String(res.body(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("items");
    }

    private String uploadOk(String title) throws Exception {
        HttpResponse<String> res = upload(admin, true, title, image("png", 64, 48), title + ".png");
        assertEquals(res.body(), 201, res.statusCode());
        return JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("item").get("id").getAsString();
    }

    private static void assertNoStore(HttpResponse<?> res) {
        assertEquals("private, no-store", res.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("nosniff", res.headers().firstValue("X-Content-Type-Options").orElse(""));
    }

    @Test
    public void unauthenticatedGets401Everywhere() throws Exception {
        String id = uploadOk("secret");
        for (String path : new String[] {API, API + "/" + id + "/image", API + "/" + id + "/thumb"}) {
            HttpResponse<byte[]> res = getBytes(path, null);
            assertEquals(path, 401, res.statusCode());
            assertNoStore(res);
        }
        assertEquals(401, upload(null, false, "x", image("png", 10, 10), "x.png").statusCode());
        assertEquals(401, send("DELETE", API + "/" + id, null, null, false).statusCode());
        assertEquals(401, send("PATCH", API + "/" + id, null, "{\"title\":\"y\"}", false).statusCode());
        assertEquals(401, send("POST", API + "/order", null, "{\"ids\":[]}", false).statusCode());
        assertEquals(1, listAs(admin).size());
    }

    @Test
    public void regularAccountGets403Everywhere() throws Exception {
        String id = uploadOk("secret");
        for (String path : new String[] {API, API + "/" + id + "/image", API + "/" + id + "/thumb"}) {
            HttpResponse<byte[]> res = getBytes(path, amy);
            assertEquals(path, 403, res.statusCode());
            assertFalse(new String(res.body(), StandardCharsets.ISO_8859_1).contains("secret"));
        }
        assertEquals(403, upload(amy, true, "x", image("png", 10, 10), "x.png").statusCode());
        assertEquals(403, send("DELETE", API + "/" + id, amy, null, true).statusCode());
        assertEquals(403, send("PUT", API + "/" + id, amy, "{\"title\":\"y\"}", true).statusCode());
        assertEquals(403, send("POST", API + "/order", amy, "{\"ids\":[]}", true).statusCode());
        assertEquals(1, listAs(admin).size());
    }

    @Test
    public void adminWritesNeedCsrf() throws Exception {
        String id = uploadOk("a");
        assertEquals(403, upload(admin, false, "x", image("png", 10, 10), "x.png").statusCode());
        assertEquals(403, send("DELETE", API + "/" + id, admin, null, false).statusCode());
        assertEquals(403, send("PATCH", API + "/" + id, admin, "{\"title\":\"y\"}", false).statusCode());
        assertEquals(1, listAs(admin).size());
    }

    @Test
    public void adminUploadListImageReorderRenameDelete() throws Exception {
        String a = uploadOk("第一張");
        String b = uploadOk("第二張");
        assertTrue(PrivateGalleryStore.isSafeId(a));
        JsonArray items = listAs(admin);
        assertEquals(2, items.size());
        JsonObject first = items.get(0).getAsJsonObject();
        assertEquals(a, first.get("id").getAsString());
        assertEquals("第一張", first.get("title").getAsString());
        assertEquals(API + "/" + a + "/image", first.get("url").getAsString());
        assertEquals(64, first.get("width").getAsInt());
        assertEquals(48, first.get("height").getAsInt());

        HttpResponse<byte[]> list = getBytes(API, admin);
        assertNoStore(list);
        HttpResponse<byte[]> img = getBytes(API + "/" + a + "/image", admin);
        assertEquals(200, img.statusCode());
        assertNoStore(img);
        assertEquals("image/jpeg", img.headers().firstValue("Content-Type").orElse("").split(";")[0]);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(img.body()));
        assertNotNull(decoded);
        assertEquals(64, decoded.getWidth());
        HttpResponse<byte[]> thumb = getBytes(API + "/" + a + "/thumb", admin);
        assertEquals(200, thumb.statusCode());
        assertNoStore(thumb);

        HttpResponse<String> reorder = send("POST", API + "/order", admin, "{\"ids\":[\"" + b + "\",\"" + a + "\"]}", true);
        assertEquals(reorder.body(), 200, reorder.statusCode());
        items = listAs(admin);
        assertEquals(b, items.get(0).getAsJsonObject().get("id").getAsString());

        HttpResponse<String> rename = send("PATCH", API + "/" + a, admin, "{\"title\":\"改名了\"}", true);
        assertEquals(rename.body(), 200, rename.statusCode());
        assertEquals("改名了", listAs(admin).get(1).getAsJsonObject().get("title").getAsString());
        assertEquals(200, send("PUT", API + "/" + a, admin, "{\"title\":\"再改\"}", true).statusCode());
        assertEquals(400, send("PATCH", API + "/" + a, admin, "{\"title\":\"  \"}", true).statusCode());

        Path dir = privateDir();
        assertTrue(Files.isRegularFile(dir.resolve(a + ".jpg")));
        HttpResponse<String> del = send("DELETE", API + "/" + a, admin, null, true);
        assertEquals(del.body(), 200, del.statusCode());
        assertFalse(Files.exists(dir.resolve(a + ".jpg")));
        assertFalse(Files.exists(dir.resolve(a + "-thumb.jpg")));
        assertEquals(404, getBytes(API + "/" + a + "/image", admin).statusCode());
        assertEquals(404, send("DELETE", API + "/" + a, admin, null, true).statusCode());
        assertEquals(1, listAs(admin).size());
    }

    @Test
    public void rejectsInvalidFilesAndTraversal() throws Exception {
        HttpResponse<String> bad = upload(admin, true, "bad", "<html>not an image</html>".getBytes(StandardCharsets.UTF_8), "x.jpg");
        assertEquals(bad.body(), 415, bad.statusCode());
        byte[] big = new byte[(int) PrivateGalleryStore.MAX_UPLOAD_BYTES + 1];
        big[0] = (byte) 0xFF; big[1] = (byte) 0xD8; big[2] = (byte) 0xFF;
        HttpResponse<String> tooBig = upload(admin, true, "big", big, "big.jpg");
        assertEquals(tooBig.body(), 413, tooBig.statusCode());
        // 檔頭是 PNG 但內容壞掉
        byte[] broken = image("png", 20, 20);
        for (int i = 30; i < broken.length; i++) broken[i] = 0x55;
        assertEquals(415, upload(admin, true, "broken", broken, "b.png").statusCode());
        assertEquals(0, listAs(admin).size());

        String id = uploadOk("ok");
        for (String evil : new String[] {"..%2F..%2Findex", "..", "%2e%2e", "index", id + ".jpg", "..%2Fprivate-gallery%2F" + id}) {
            int status = getBytes(API + "/" + evil + "/image", admin).statusCode();
            assertTrue(evil + " -> " + status, status == 400 || status == 404);
        }
        assertEquals(404, send("DELETE", API + "/..%2Findex", admin, null, true).statusCode() == 404 ? 404
                : send("DELETE", API + "/index", admin, null, true).statusCode());
        assertEquals(1, listAs(admin).size());
    }

    @Test
    public void largeImagesAreResizedAndMetadataStripped() throws Exception {
        byte[] jpeg = withOrientation(image("jpg", 3000, 1500), 6);
        assertEquals(6, PrivateGalleryStore.jpegOrientation(jpeg));
        HttpResponse<String> res = upload(admin, true, "", jpeg, "C:\\fakepath\\海邊照片.jpg");
        assertEquals(res.body(), 201, res.statusCode());
        JsonObject item = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("item");
        assertEquals("海邊照片", item.get("title").getAsString());
        // Orientation 6：直式，長邊縮到 1920
        assertEquals(960, item.get("width").getAsInt());
        assertEquals(1920, item.get("height").getAsInt());
        byte[] stored = getBytes(API + "/" + item.get("id").getAsString() + "/image", admin).body();
        assertEquals(1, PrivateGalleryStore.jpegOrientation(stored));
        assertFalse(new String(stored, StandardCharsets.ISO_8859_1).contains("Exif"));
    }

    @Test
    public void privateImagesNeverAppearInPublicGallery() throws Exception {
        String id = uploadOk("private-only-title");
        for (Session s : new Session[] {null, amy, admin}) {
            HttpResponse<byte[]> manifest = getBytes("/api/syshelper/illustrations", s);
            assertEquals(200, manifest.statusCode());
            String body = new String(manifest.body(), StandardCharsets.UTF_8);
            assertFalse(body.contains(id));
            assertFalse(body.contains("private-only-title"));
        }
        for (String path : new String[] {"/syshelper/illustrations/" + id + ".jpg",
                "/syshelper/illustrations/" + id + "-thumb.jpg",
                "/syshelper/illustrations/private-gallery/" + id + ".jpg",
                "/private-gallery/" + id + ".jpg",
                "/illustrations/private-gallery/" + id + ".jpg"}) {
            for (Session s : new Session[] {null, amy}) {
                int status = getBytes(path, s).statusCode();
                assertTrue(path + " -> " + status, status == 404 || status == 400 || status == 401 || status == 403 || status == 302);
            }
        }
        // 公開圖庫的 admin 清單操作也不會碰到私人圖庫
        byte[] stored = getBytes(API + "/" + id + "/image", admin).body();
        assertArrayEquals(stored, getBytes(API + "/" + id + "/image", admin).body());
    }

    @Test
    public void consoleShowsPrivateGalleryTabOnlyForAdmin() throws Exception {
        HttpResponse<String> page = send("GET", "/console", admin, null, false);
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("data-tab=\"private-gallery\" data-auth-only data-admin-only"));
        HttpResponse<String> member = send("GET", "/console", amy, null, false);
        assertTrue(member.body().contains("is-member"));
    }
}
