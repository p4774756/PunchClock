package com.example.plugin.pdftagger;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1536 追加：頁面預覽快取、ETag、保留最近開過的 PDF。 */
public class PdfTaggerCacheTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path folder;
    private PdfTaggerServer server;
    private String cookie;

    @Before
    public void setUp() throws Exception {
        folder = tmp.newFolder("forms").toPath();
        for (String n : new String[] { "a.pdf", "b.pdf", "c.pdf", "d.pdf", "e.pdf", "f.pdf", "g.pdf" }) {
            writePdf(folder.resolve(n), 2);
        }
        server = new PdfTaggerServer(folder);
        server.start();
        Res r = call("GET", "/?k=" + server.key(), null, null, null);
        cookie = r.setCookie.split(";")[0];
    }

    @After
    public void tearDown() {
        server.close();
    }

    private static void writePdf(Path p, int pages) throws Exception {
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                d.addPage(new PDPage());
            }
            d.save(p.toFile());
        }
    }

    private static final class Res {
        int status;
        byte[] bytes = new byte[0];
        String setCookie;
        String etag;
        String cacheControl;

        String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private Res call(String method, String path, String json, String cookieHeader, String csrf) throws Exception {
        return call(method, path, json, cookieHeader, csrf, null);
    }

    private Res call(String method, String path, String json, String cookieHeader, String csrf, String inm)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + server.port() + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookieHeader != null) {
            c.setRequestProperty("Cookie", cookieHeader);
        }
        if (csrf != null) {
            c.setRequestProperty("X-Csrf-Token", csrf);
        }
        if (inm != null) {
            c.setRequestProperty("If-None-Match", inm);
        }
        if (json != null) {
            c.setDoOutput(true);
            try (OutputStream o = c.getOutputStream()) {
                o.write(json.getBytes(StandardCharsets.UTF_8));
            }
        }
        Res r = new Res();
        r.status = c.getResponseCode();
        r.setCookie = c.getHeaderField("Set-Cookie");
        r.etag = c.getHeaderField("ETag");
        r.cacheControl = c.getHeaderField("Cache-Control");
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in != null && r.status != 304) {
            r.bytes = in.readAllBytes();
        }
        return r;
    }

    private JSONObject open(String name) throws Exception {
        Res r = call("POST", PdfTaggerServer.API + "/open", new JSONObject().put("name", name).toString(),
                cookie, server.key());
        assertEquals(r.text(), 200, r.status);
        return new JSONObject(r.text());
    }

    private Res page(String token, int index, String dpi, String inm) throws Exception {
        String q = PdfTaggerServer.API + "/page?token=" + token + "&page=" + index + (dpi == null ? "" : "&dpi=" + dpi);
        return call("GET", q, null, cookie, null, inm);
    }

    @Test
    public void pageImagesAreCachedAndRevalidatedWithEtag() throws Exception {
        String token = open("a.pdf").getString("token");
        long before = server.renderCount;
        Res first = page(token, 0, null, null);
        assertEquals(200, first.status);
        assertEquals(before + 1, server.renderCount);
        assertTrue(first.etag != null && first.etag.startsWith("\""));
        assertTrue(first.cacheControl.contains("private"));
        assertFalse(first.cacheControl.contains("no-store"));

        Res second = page(token, 0, null, null);
        assertEquals(200, second.status);
        assertArrayEquals(first.bytes, second.bytes);
        assertEquals("第二次直接用快取", before + 1, server.renderCount);

        Res revalidated = page(token, 0, null, first.etag);
        assertEquals(304, revalidated.status);
        assertEquals(0, revalidated.bytes.length);

        // 重新開啟同一份：沿用 session 與預覽快取
        JSONObject again = open("a.pdf");
        assertEquals(token, again.getString("token"));
        assertTrue(again.optBoolean("cached"));
        page(token, 0, null, null);
        assertEquals(before + 1, server.renderCount);
    }

    @Test
    public void higherResolutionIsSeparateCacheEntry() throws Exception {
        String token = open("a.pdf").getString("token");
        long before = server.renderCount;
        Res low = page(token, 0, "110", null);
        Res high = page(token, 0, "300", null);
        assertEquals(before + 2, server.renderCount);
        assertNotEquals(low.etag, high.etag);
        assertTrue("高解析度圖比較大", high.bytes.length > low.bytes.length);
        page(token, 0, "330", null);
        assertEquals("300 會對應到 330 級距", before + 2, server.renderCount);
        assertEquals(110, PdfTaggerServer.pickDpi(null));
        assertEquals(165, PdfTaggerServer.pickDpi("150"));
        assertEquals(330, PdfTaggerServer.pickDpi("9999"));
    }

    @Test
    public void saveInvalidatesCachedPages() throws Exception {
        JSONObject opened = open("a.pdf");
        String token = opened.getString("token");
        page(token, 0, null, null);
        long rendered = server.renderCount;
        JSONObject create = new JSONObject().put("action", "create").put("token", token).put("type", "text")
                .put("name", "#data.name").put("page", 0).put("x", 72).put("y", 600).put("w", 160).put("h", 18);
        assertEquals(200, call("POST", PdfTaggerServer.API + "/fields", create.toString(), cookie, server.key()).status);
        Res saved = call("POST", PdfTaggerServer.API + "/save", new JSONObject().put("token", token).toString(),
                cookie, server.key());
        assertEquals(200, saved.status);
        String version = new JSONObject(saved.text()).getString("version");
        assertNotEquals("存檔後版本改變，瀏覽器網址也會變", opened.getString("version"), version);
        page(token, 0, null, null);
        assertEquals("存檔後重新畫", rendered + 1, server.renderCount);
    }

    @Test
    public void externalFileChangeIsDetected() throws Exception {
        String token = open("b.pdf").getString("token");
        page(token, 0, null, null);
        long rendered = server.renderCount;
        Path f = folder.resolve("b.pdf");
        writePdf(f, 3);
        Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        JSONObject again = open("b.pdf");
        assertNotEquals(token, again.getString("token"));
        assertEquals(3, again.getJSONArray("pages").length());
        page(again.getString("token"), 0, null, null);
        assertEquals(rendered + 1, server.renderCount);
    }

    @Test
    public void switchingBackKeepsSessionUnlessDiscarded() throws Exception {
        String a = open("a.pdf").getString("token");
        JSONObject create = new JSONObject().put("action", "create").put("token", a).put("type", "text")
                .put("name", "#data.keep").put("page", 0).put("x", 72).put("y", 600).put("w", 160).put("h", 18);
        call("POST", PdfTaggerServer.API + "/fields", create.toString(), cookie, server.key());
        open("b.pdf");
        JSONObject back = open("a.pdf");
        assertEquals(a, back.getString("token"));
        assertEquals("未存檔的修改還在", 1, back.getJSONArray("fields").length());

        call("POST", PdfTaggerServer.API + "/close",
                new JSONObject().put("token", a).put("discard", true).toString(), cookie, server.key());
        JSONObject fresh = open("a.pdf");
        assertNotEquals(a, fresh.getString("token"));
        assertEquals(0, fresh.getJSONArray("fields").length());
    }

    @Test
    public void onlyRecentSessionsAreKept() throws Exception {
        String[] names = { "a.pdf", "b.pdf", "c.pdf", "d.pdf", "e.pdf", "f.pdf" };
        String[] tokens = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            tokens[i] = open(names[i]).getString("token");
        }
        assertEquals(400, call("POST", PdfTaggerServer.API + "/fields",
                new JSONObject().put("action", "delete").put("token", tokens[0]).put("id", "x").toString(),
                cookie, server.key()).status);
        for (int i = 1; i < names.length; i++) {
            assertEquals(tokens[i], open(names[i]).getString("token"));
        }
    }

    @Test
    public void pageCacheLruRespectsCountAndBytes() {
        PageImageCache cache = new PageImageCache(2, 1000);
        PageImageCache.Key k1 = new PageImageCache.Key("a", 1, 1, 0, 110);
        PageImageCache.Key k2 = new PageImageCache.Key("a", 1, 1, 1, 110);
        PageImageCache.Key k3 = new PageImageCache.Key("b", 1, 1, 0, 110);
        cache.put(k1, new byte[10]);
        cache.put(k2, new byte[10]);
        cache.get(k1);
        cache.put(k3, new byte[10]);
        assertEquals(2, cache.size());
        assertNull("最久沒用的 k2 被移除", cache.get(k2));
        cache.put(new PageImageCache.Key("c", 1, 1, 0, 110), new byte[995]);
        assertTrue(cache.bytes() <= 1000);
        cache.invalidatePath("a");
        assertNull(cache.get(k1));
    }
}
