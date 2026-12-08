package com.example.plugin.pdftagger;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PdfTaggerServerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private PdfTaggerServer server;
    private String cookie;

    @Before
    public void setUp() throws Exception {
        folder = tmp.newFolder("forms").toPath();
        writeBlankPdf(folder.resolve("申請書.pdf"));
        writeBlankPdf(folder.resolve("b.PDF"));
        Files.writeString(folder.resolve("notes.txt"), "not a pdf");
        Files.writeString(tmp.getRoot().toPath().resolve("outside.pdf"), "%PDF-1.4 secret");
        server = new PdfTaggerServer(folder);
        server.start();
    }

    @After
    public void tearDown() {
        server.close();
    }

    private static void writeBlankPdf(Path p) throws Exception {
        try (PDDocument d = new PDDocument()) {
            d.addPage(new PDPage());
            d.save(p.toFile());
        }
    }

    private String base() {
        return "http://127.0.0.1:" + server.port();
    }

    private static final class Res {
        int status;
        String body;
        String setCookie;
        String location;
    }

    private Res call(String method, String path, String json, String cookieHeader, String csrf) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(base() + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookieHeader != null) {
            c.setRequestProperty("Cookie", cookieHeader);
        }
        if (csrf != null) {
            c.setRequestProperty("X-Csrf-Token", csrf);
        }
        if (json != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) {
                o.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
        Res r = new Res();
        r.status = c.getResponseCode();
        r.setCookie = c.getHeaderField("Set-Cookie");
        r.location = c.getHeaderField("Location");
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        r.body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return r;
    }

    private void login() throws Exception {
        Res r = call("GET", "/?k=" + server.key(), null, null, null);
        assertEquals(303, r.status);
        assertEquals("/", r.location);
        assertNotNull(r.setCookie);
        assertTrue(r.setCookie.contains("HttpOnly"));
        assertTrue(r.setCookie.contains("SameSite=Strict"));
        cookie = r.setCookie.split(";")[0];
    }

    @Test
    public void bindsLoopbackOnly() {
        assertTrue(server.launchUri().toString().startsWith("http://127.0.0.1:"));
        assertTrue(server.port() > 0);
    }

    @Test
    public void pageNeedsKeyOrCookie() throws Exception {
        assertEquals(403, call("GET", "/", null, null, null).status);
        assertEquals(403, call("GET", "/?k=wrong", null, null, null).status);
        login();
        Res page = call("GET", "/", null, cookie, null);
        assertEquals(200, page.status);
        assertTrue(page.body.contains("forms"));
        assertTrue(page.body.contains("存回原檔"));
        assertFalse(page.body.contains("{{CSRF_TOKEN}}"));
    }

    @Test
    public void apiRejectsWithoutCookieOrCsrf() throws Exception {
        assertEquals(401, call("GET", PdfTaggerServer.API + "/list", null, null, null).status);
        login();
        assertEquals(403, call("POST", PdfTaggerServer.API + "/open", "{\"name\":\"b.PDF\"}", cookie, null).status);
        assertEquals(403, call("POST", PdfTaggerServer.API + "/open", "{\"name\":\"b.PDF\"}", cookie, "nope").status);
    }

    @Test
    public void rejectsForeignHostHeader() throws Exception {
        try (Socket s = new Socket("127.0.0.1", server.port())) {
            s.getOutputStream().write(("GET /?k=" + server.key() + " HTTP/1.1\r\nHost: evil.example:" + server.port()
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            String head = new String(s.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
            assertTrue(head, head.startsWith("HTTP/1.1 403"));
        }
        assertTrue(server.hostAllowed("localhost:" + server.port()));
        assertFalse(server.hostAllowed("127.0.0.1:1"));
        assertFalse(server.hostAllowed(null));
    }

    @Test
    public void listsOnlyPdfsInFolder() throws Exception {
        login();
        JSONObject list = new JSONObject(call("GET", PdfTaggerServer.API + "/list", null, cookie, null).body);
        assertEquals("forms", list.getString("folder"));
        JSONArray files = list.getJSONArray("files");
        assertEquals(2, files.length());
        assertEquals("b.PDF", files.getJSONObject(0).getString("name"));
        assertEquals("申請書.pdf", files.getJSONObject(1).getString("name"));
    }

    @Test
    public void rejectsPathTraversal() throws Exception {
        login();
        for (String bad : new String[] {"../outside.pdf", "..\\outside.pdf", "notes.txt", "", "C:x.pdf", "missing.pdf"}) {
            Res r = call("POST", PdfTaggerServer.API + "/open", new JSONObject().put("name", bad).toString(),
                    cookie, server.key());
            assertEquals(bad, 400, r.status);
        }
    }

    @Test
    public void openTagSaveWritesBackToSameFile() throws Exception {
        login();
        String key = server.key();
        JSONObject opened = new JSONObject(call("POST", PdfTaggerServer.API + "/open",
                "{\"name\":\"申請書.pdf\"}", cookie, key).body);
        String token = opened.getString("token");
        assertEquals(1, opened.getJSONArray("pages").length());
        assertEquals(0, opened.getJSONArray("fields").length());

        Res png = call("GET", PdfTaggerServer.API + "/page?token=" + token + "&page=0", null, cookie, null);
        assertEquals(200, png.status);

        JSONObject create = new JSONObject().put("action", "create").put("token", token).put("type", "text")
                .put("name", "#data.name").put("page", 0).put("x", 72).put("y", 600).put("w", 160).put("h", 18);
        JSONObject after = new JSONObject(call("POST", PdfTaggerServer.API + "/fields", create.toString(), cookie, key).body);
        assertEquals(1, after.getJSONArray("fields").length());

        JSONObject saved = new JSONObject(call("POST", PdfTaggerServer.API + "/save",
                new JSONObject().put("token", token).toString(), cookie, key).body);
        assertTrue(saved.getBoolean("saved"));
        try (PDDocument d = Loader.loadPDF(folder.resolve("申請書.pdf").toFile())) {
            PDAcroForm form = d.getDocumentCatalog().getAcroForm();
            assertNotNull(form);
            assertNotNull(form.getField("#data.name"));
        }
        try (var s = Files.list(folder)) {
            assertEquals("no temp files left", 0, s.filter(p -> p.getFileName().toString().endsWith(".tmp")).count());
        }

        // #1536 追加：一般關閉保留這份（切回去比較快），只有放棄未存檔修改時才丟掉
        assertEquals(200, call("POST", PdfTaggerServer.API + "/close",
                new JSONObject().put("token", token).toString(), cookie, key).status);
        assertEquals(200, call("POST", PdfTaggerServer.API + "/save",
                new JSONObject().put("token", token).toString(), cookie, key).status);
        assertEquals(200, call("POST", PdfTaggerServer.API + "/close",
                new JSONObject().put("token", token).put("discard", true).toString(), cookie, key).status);
        assertEquals(400, call("POST", PdfTaggerServer.API + "/save",
                new JSONObject().put("token", token).toString(), cookie, key).status);
    }

    @Test
    public void detectDraftsAndParseDto() throws Exception {
        login();
        Files.write(folder.resolve("detect.pdf"), DetectSamplePdf.bytes());
        String key = server.key();
        JSONObject opened = new JSONObject(call("POST", PdfTaggerServer.API + "/open",
                "{\"name\":\"detect.pdf\"}", cookie, key).body);
        String token = opened.getString("token");

        JSONArray files = new JSONArray();
        files.put(new JSONObject().put("name", "Demo.java").put("text",
                "package demo;\nclass Demo {\n  /** 姓名 */\n  private String fullName;\n}\n"));
        JSONObject parsed = new JSONObject(call("POST", PdfTaggerServer.API + "/parse-dto",
                new JSONObject().put("files", files).toString(), cookie, key).body);
        JSONArray dtoFields = parsed.getJSONArray("fields");
        assertEquals(1, dtoFields.length());

        JSONObject detectBody = new JSONObject()
                .put("token", token)
                .put("dtoFields", dtoFields)
                .put("dictionary", new JSONObject());
        JSONObject detected = new JSONObject(call("POST", PdfTaggerServer.API + "/detect",
                detectBody.toString(), cookie, key).body);
        JSONArray drafts = detected.getJSONArray("drafts");
        assertTrue(drafts.length() >= 4);
    }

    @Test
    public void closedServerRefusesConnections() throws Exception {
        int port = server.port();
        server.close();
        assertFalse(server.isRunning());
        try (Socket s = new Socket("127.0.0.1", port)) {
            ByteArrayOutputStream ignored = new ByteArrayOutputStream();
            ignored.write(1);
            throw new AssertionError("still listening");
        } catch (java.io.IOException expected) {
            // ok
        }
    }
}
