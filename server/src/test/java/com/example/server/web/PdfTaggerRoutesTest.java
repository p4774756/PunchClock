package com.example.server.web;

import com.example.server.AdminTestServer;
import com.example.server.ClientRelease;
import com.example.server.store.DevStatusModels;
import com.example.server.store.DevStatusService;
import com.example.server.store.RoadmapModels;
import com.example.server.store.RoadmapService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1251 登入後 PDF 標籤工具：登入保護、上傳→畫頁→標欄位→下載、token 隔離、用完不留檔。 */
public class PdfTaggerRoutesTest {

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G'};

    private AdminTestServer server;
    private HttpClient http;
    private String base;
    private String cookie;
    private String csrf;

    @BeforeClass
    public static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Before
    public void setUp() throws Exception {
        DevStatusService fakeDevStatus = new DevStatusService(repo -> new DevStatusModels.Snapshot(
                Collections.emptyList(), Collections.emptyList(), Collections.emptySet()), "p4774756/PunchClock");
        RoadmapService fakeRoadmap = new RoadmapService(
                repo -> new RoadmapModels.Document(Collections.emptyList()), "p4774756/PunchClock");
        server = AdminTestServer.builder()
                .clientRelease(ClientRelease.NONE)
                .devStatusService(fakeDevStatus)
                .roadmapService(fakeRoadmap)
                .start();
        base = server.baseUrl();
        http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        cookie = server.loginCookie(http);
        csrf = server.csrfHeaderFromCookie(cookie);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    public void unauthenticatedRequestsAreRejected() throws Exception {
        assertEquals(401, send("GET", "/api/pdf-tagger/page?token=x&page=0", null, null, null).statusCode());
        assertEquals(401, send("POST", "/api/pdf-tagger/upload?name=a.pdf", null, "application/pdf",
                syntheticPdf(1)).statusCode());
        assertEquals(401, send("POST", "/api/pdf-tagger/fields", null, "application/json",
                "{\"token\":\"x\",\"action\":\"delete\",\"id\":\"w1\"}".getBytes(StandardCharsets.UTF_8)).statusCode());
        assertEquals(401, send("POST", "/api/pdf-tagger/download", null, "application/json",
                "{\"token\":\"x\"}".getBytes(StandardCharsets.UTF_8)).statusCode());
        assertEquals(401, send("POST", "/api/pdf-tagger/close", null, "application/x-www-form-urlencoded",
                "token=x".getBytes(StandardCharsets.UTF_8)).statusCode());
        assertEquals(401, send("GET", "/api/pdf-tagger/files", null, null, null).statusCode());

        HttpResponse<byte[]> page = send("GET", "/tools/pdf-tagger", null, null, null);
        assertEquals(302, page.statusCode());
        assertTrue(page.headers().firstValue("Location").orElse("").startsWith("/login"));
    }

    @Test
    public void writesRequireCsrf() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/api/pdf-tagger/upload?name=a.pdf"))
                .header("Cookie", cookie)
                .header("Content-Type", "application/pdf")
                .POST(HttpRequest.BodyPublishers.ofByteArray(syntheticPdf(1)))
                .build();
        assertEquals(403, http.send(request, HttpResponse.BodyHandlers.ofByteArray()).statusCode());
    }

    @Test
    public void rejectsNonPdfUpload() throws Exception {
        HttpResponse<byte[]> response = upload(cookie, csrf, "fake.pdf", "hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(400, response.statusCode());
    }

    @Test
    public void uploadRenderTagDownloadEndToEndAndPurges() throws Exception {
        Set<String> tmpBefore = tmpFiles();

        HttpResponse<byte[]> pageHtml = send("GET", "/tools/pdf-tagger", cookie, null, null);
        assertEquals(200, pageHtml.statusCode());
        String html = new String(pageHtml.body(), StandardCharsets.UTF_8);
        assertTrue(html.contains("PDF 標籤工具"));
        assertTrue(html.contains("用完不留檔"));
        assertTrue(html.contains(csrf));
        assertFalse(html.contains("{{CSRF_TOKEN}}"));

        JSONObject opened = json(upload(cookie, csrf, "合成表單.pdf", syntheticPdf(2)));
        String token = opened.getString("token");
        assertEquals("合成表單.pdf", opened.getString("fileName"));
        assertEquals(2, opened.getJSONArray("pages").length());
        assertEquals(0, opened.getJSONArray("fields").length());
        assertFalse(opened.has("path"));

        HttpResponse<byte[]> png = send("GET", "/api/pdf-tagger/page?token=" + token + "&page=1", cookie, null, null);
        assertEquals(200, png.statusCode());
        assertTrue(png.headers().firstValue("Content-Type").orElse("").startsWith("image/png"));
        assertArrayEquals(PNG_MAGIC, java.util.Arrays.copyOf(png.body(), 4));

        JSONArray fields = json(postJson("/api/pdf-tagger/fields", new JSONObject()
                .put("action", "create").put("token", token).put("type", "text").put("name", "#data.name")
                .put("page", 0).put("x", 72).put("y", 600).put("w", 160).put("h", 18))).getJSONArray("fields");
        assertEquals(1, fields.length());
        String id = fields.getJSONObject(0).getString("id");
        fields = json(postJson("/api/pdf-tagger/fields", new JSONObject()
                .put("action", "create").put("token", token).put("type", "checkbox").put("name", "#data.agree")
                .put("page", 1).put("x", 72).put("y", 500).put("w", 12).put("h", 12).put("onValue", "Y")))
                .getJSONArray("fields");
        assertEquals(2, fields.length());
        fields = json(postJson("/api/pdf-tagger/fields", new JSONObject()
                .put("action", "update").put("token", token).put("id", id).put("name", "#data.fullName")
                .put("page", 0).put("x", 80).put("y", 610).put("w", 200).put("h", 20))).getJSONArray("fields");
        assertEquals(2, fields.length());

        HttpResponse<byte[]> download = postJson("/api/pdf-tagger/download", new JSONObject().put("token", token));
        assertEquals(200, download.statusCode());
        assertEquals("1", download.headers().firstValue("X-Pdf-Tagger-Purged").orElse(""));
        assertTrue(download.headers().firstValue("Content-Disposition").orElse("").contains(".tagged.pdf"));
        try (PDDocument tagged = Loader.loadPDF(download.body())) {
            PDAcroForm form = tagged.getDocumentCatalog().getAcroForm(null);
            assertNotNull(form);
            List<String> names = new ArrayList<>();
            for (PDField field : form.getFieldTree()) {
                names.add(field.getFullyQualifiedName());
            }
            assertTrue(names.toString(), names.contains("#data.fullName"));
            assertTrue(names.toString(), names.contains("#data.agree"));
            assertFalse(names.toString(), names.contains("#data.name"));
            assertEquals(2, tagged.getNumberOfPages());
        }

        // 下載後伺服器上的這份已經釋放
        assertEquals(400, send("GET", "/api/pdf-tagger/page?token=" + token + "&page=0", cookie, null, null)
                .statusCode());
        assertEquals(400, postJson("/api/pdf-tagger/download", new JSONObject().put("token", token)).statusCode());
        assertNoNewPdfInTmp(tmpBefore);
    }

    @Test
    public void twoTokensDoNotOverwriteEachOtherAndOtherSessionsCannotAccess() throws Exception {
        String tokenA = json(upload(cookie, csrf, "a.pdf", syntheticPdf(1))).getString("token");
        String tokenB = json(upload(cookie, csrf, "b.pdf", syntheticPdf(3))).getString("token");
        assertFalse(tokenA.equals(tokenB));

        json(postJson("/api/pdf-tagger/fields", new JSONObject()
                .put("action", "create").put("token", tokenA).put("type", "text").put("name", "#data.onlyA")
                .put("page", 0).put("x", 50).put("y", 50).put("w", 100).put("h", 20)));
        json(postJson("/api/pdf-tagger/fields", new JSONObject()
                .put("action", "create").put("token", tokenB).put("type", "signature").put("name", "#SIGN_01")
                .put("page", 2).put("x", 50).put("y", 50).put("w", 100).put("h", 40)));

        // 另一個登入 session 拿到 token 也打不開
        String otherCookie = server.loginCookie(http);
        String otherCsrf = server.csrfHeaderFromCookie(otherCookie);
        assertEquals(400, send("GET", "/api/pdf-tagger/page?token=" + tokenA + "&page=0", otherCookie, null, null)
                .statusCode());
        HttpRequest stealClose = HttpRequest.newBuilder(URI.create(base + "/api/pdf-tagger/close"))
                .header("Cookie", otherCookie)
                .header("X-Csrf-Token", otherCsrf)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(new JSONObject().put("token", tokenA).toString()))
                .build();
        JSONObject stealResult = json(http.send(stealClose, HttpResponse.BodyHandlers.ofByteArray()));
        assertFalse(stealResult.getBoolean("closed"));

        byte[] pdfA = postJson("/api/pdf-tagger/download", new JSONObject().put("token", tokenA)).body();
        byte[] pdfB = postJson("/api/pdf-tagger/download", new JSONObject().put("token", tokenB)).body();
        try (PDDocument a = Loader.loadPDF(pdfA); PDDocument b = Loader.loadPDF(pdfB)) {
            assertEquals(1, a.getNumberOfPages());
            assertEquals(3, b.getNumberOfPages());
            assertEquals(List.of("#data.onlyA"), terminalNames(a));
            assertEquals(List.of("#SIGN_01"), terminalNames(b));
        }
    }

    @Test
    public void beaconStyleCloseWithFormCsrfPurgesSession() throws Exception {
        Set<String> tmpBefore = tmpFiles();
        String token = json(upload(cookie, csrf, "c.pdf", syntheticPdf(1))).getString("token");
        assertEquals(200, send("GET", "/api/pdf-tagger/page?token=" + token + "&page=0", cookie, null, null)
                .statusCode());
        String form = "token=" + URLEncoder.encode(token, StandardCharsets.UTF_8)
                + "&csrfToken=" + URLEncoder.encode(csrf, StandardCharsets.UTF_8);
        HttpResponse<byte[]> closed = send("POST", "/api/pdf-tagger/close", cookie,
                "application/x-www-form-urlencoded", form.getBytes(StandardCharsets.UTF_8));
        assertEquals(200, closed.statusCode());
        assertTrue(json(closed).getBoolean("closed"));
        assertEquals(400, send("GET", "/api/pdf-tagger/page?token=" + token + "&page=0", cookie, null, null)
                .statusCode());
        assertNoNewPdfInTmp(tmpBefore);
    }

    @Test
    public void folderAndLocalFileEndpointsDoNotExist() throws Exception {
        String[] paths = {
                "/api/pdf-tagger/folder", "/api/pdf-tagger/pick-folder", "/api/pdf-tagger/open",
                "/api/pdf-tagger/save", "/api/pdf-tagger/properties",
                "/api/folder", "/api/pick-folder", "/api/open", "/api/save"};
        for (String path : paths) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Cookie", cookie)
                    .header("X-Csrf-Token", csrf)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"path\":\"/etc\",\"name\":\"passwd\"}"))
                    .build();
            int status = http.send(request, HttpResponse.BodyHandlers.ofByteArray()).statusCode();
            assertTrue(path + " -> " + status, status == 404 || status == 405);
        }
        assertEquals(404, send("GET", "/api/pdf-tagger/files", cookie, null, null).statusCode());
    }

    // ---- helpers ----

    private static List<String> terminalNames(PDDocument doc) {
        List<String> names = new ArrayList<>();
        PDAcroForm form = doc.getDocumentCatalog().getAcroForm(null);
        if (form == null) {
            return names;
        }
        for (PDField field : form.getFieldTree()) {
            if (field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDTerminalField) {
                names.add(field.getFullyQualifiedName());
            }
        }
        return names;
    }

    static byte[] syntheticPdf(int pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 18);
                    cs.newLineAtOffset(72, 760);
                    cs.showText("Synthetic test form - page " + (i + 1));
                    cs.endText();
                    cs.addRect(70, 595, 220, 30);
                    cs.stroke();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private HttpResponse<byte[]> upload(String authCookie, String csrfToken, String name, byte[] body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + "/api/pdf-tagger/upload?name="
                        + URLEncoder.encode(name, StandardCharsets.UTF_8)))
                .header("Cookie", authCookie)
                .header("Content-Type", "application/pdf")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (csrfToken != null) {
            builder.header("X-Csrf-Token", csrfToken);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> postJson(String path, JSONObject body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Cookie", cookie)
                .header("X-Csrf-Token", csrf)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> send(String method, String path, String authCookie, String contentType, byte[] body)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(60));
        if (authCookie != null) {
            builder.header("Cookie", authCookie);
        }
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if ("POST".equals(method)) {
            builder.POST(body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        } else {
            builder.GET();
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static JSONObject json(HttpResponse<byte[]> response) {
        String text = new String(response.body(), StandardCharsets.UTF_8);
        assertEquals(text, 200, response.statusCode());
        return new JSONObject(text);
    }

    private static Set<String> tmpFiles() {
        Set<String> names = new HashSet<>();
        File tmp = new File(System.getProperty("java.io.tmpdir"));
        collect(tmp, 0, names);
        return names;
    }

    private static void collect(File dir, int depth, Set<String> names) {
        File[] list = dir.listFiles();
        if (list == null) {
            return;
        }
        for (File file : list) {
            names.add(file.getAbsolutePath());
            if (file.isDirectory() && depth < 1) {
                collect(file, depth + 1, names);
            }
        }
    }

    /** 新出現在 tmpdir 的檔案都不可以是 PDF 或預覽 PNG。 */
    private static void assertNoNewPdfInTmp(Set<String> before) throws IOException {
        for (String path : tmpFiles()) {
            if (before.contains(path)) {
                continue;
            }
            File file = new File(path);
            if (!file.isFile() || !file.canRead()) {
                continue;
            }
            byte[] head = new byte[4];
            int n;
            try (InputStream in = Files.newInputStream(file.toPath())) {
                n = in.read(head);
            } catch (IOException e) {
                continue;
            }
            if (n == 4) {
                assertFalse("leftover PDF in tmp: " + path, head[0] == '%' && head[1] == 'P' && head[2] == 'D'
                        && head[3] == 'F');
                assertFalse("leftover page PNG in tmp: " + path, java.util.Arrays.equals(head, PNG_MAGIC));
            }
            assertFalse("leftover pdf-tagger temp: " + path, path.toLowerCase().contains("pdf-tagger"));
        }
    }
}
