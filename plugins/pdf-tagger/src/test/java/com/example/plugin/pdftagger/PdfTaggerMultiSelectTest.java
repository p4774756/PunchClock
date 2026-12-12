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

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1541：欄位可多選並一次刪除，刪除後可復原。 */
public class PdfTaggerMultiSelectTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private PdfTaggerServer server;
    private Path folder;
    private String cookie;

    @Before
    public void setUp() throws Exception {
        folder = tmp.newFolder("forms").toPath();
        try (PDDocument d = new PDDocument()) {
            d.addPage(new PDPage());
            d.save(folder.resolve("申請書.pdf").toFile());
        }
        server = new PdfTaggerServer(folder);
        server.start();
    }

    @After
    public void tearDown() {
        server.close();
    }

    private Res call(String method, String path, String json) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + server.port() + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookie != null) {
            c.setRequestProperty("Cookie", cookie);
        }
        c.setRequestProperty("X-Csrf-Token", server.key());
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
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        r.body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return r;
    }

    private static final class Res {
        int status;
        String body;
        String setCookie;
    }

    private void login() throws Exception {
        Res r = call("GET", "/?k=" + server.key(), null);
        cookie = r.setCookie.split(";")[0];
    }

    private JSONObject fields(JSONObject body) throws Exception {
        Res r = call("POST", PdfTaggerServer.API + "/fields", body.toString());
        assertEquals(r.body, 200, r.status);
        return new JSONObject(r.body);
    }

    private static JSONObject create(String token, String type, String name, double y, String on) {
        return new JSONObject().put("action", "create").put("token", token).put("type", type).put("name", name)
                .put("page", 0).put("x", 72).put("y", y).put("w", 160).put("h", 18).put("onValue", on);
    }

    /** 比對用：去掉每次重建都會變的 id，其餘（類型、名稱、頁、位置、匯出值）都要一樣。 */
    private static List<String> signature(JSONArray fields) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < fields.length(); i++) {
            JSONObject f = fields.getJSONObject(i);
            out.add(f.getString("type") + "|" + f.getString("name") + "|" + f.getInt("page") + "|"
                    + f.getDouble("x") + "|" + f.getDouble("y") + "|" + f.getDouble("w") + "|" + f.getDouble("h")
                    + "|" + f.optString("onValue", ""));
        }
        Collections.sort(out);
        return out;
    }

    private static List<String> idsOf(JSONArray fields, String name) {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < fields.length(); i++) {
            if (name.equals(fields.getJSONObject(i).getString("name"))) {
                ids.add(fields.getJSONObject(i).getString("id"));
            }
        }
        return ids;
    }

    @Test
    public void deleteManyThenRestoreKeepsEveryPropertyAndSavesOnlyOnSave() throws Exception {
        login();
        JSONObject opened = new JSONObject(call("POST", PdfTaggerServer.API + "/open", "{\"name\":\"申請書.pdf\"}").body);
        String token = opened.getString("token");
        fields(create(token, "text", "#data.name", 700, ""));
        fields(create(token, "text", "#data.idNo", 660, ""));
        fields(create(token, "text", "#data.phone", 620, ""));
        fields(create(token, "checkbox", "#data.agree", 580, "Y"));
        fields(create(token, "radio", "#data.gender", 540, "M"));
        JSONObject all = fields(create(token, "radio", "#data.gender", 500, "F"));
        JSONArray before = all.getJSONArray("fields");
        assertEquals(6, before.length());
        List<String> beforeSig = signature(before);

        JSONArray ids = new JSONArray();
        idsOf(before, "#data.name").forEach(ids::put);
        idsOf(before, "#data.agree").forEach(ids::put);
        idsOf(before, "#data.gender").forEach(ids::put); // 單選的兩個選項
        assertEquals(4, ids.length());
        JSONArray snapshot = new JSONArray();
        for (int i = 0; i < before.length(); i++) {
            JSONObject f = before.getJSONObject(i);
            for (int k = 0; k < ids.length(); k++) {
                if (ids.getString(k).equals(f.getString("id"))) {
                    snapshot.put(f);
                }
            }
        }

        JSONObject deleted = fields(new JSONObject().put("action", "deleteMany").put("token", token).put("ids", ids));
        assertEquals(2, deleted.getJSONArray("fields").length());

        // 還沒存檔：磁碟上的檔案沒有任何欄位
        try (PDDocument d = Loader.loadPDF(folder.resolve("申請書.pdf").toFile())) {
            PDAcroForm form = d.getDocumentCatalog().getAcroForm();
            assertTrue(form == null || form.getFields().isEmpty());
        }

        JSONObject restored = fields(new JSONObject().put("action", "restore").put("token", token).put("fields", snapshot));
        assertEquals(beforeSig, signature(restored.getJSONArray("fields")));

        // 再刪 3 個並存檔，重開後仍是刪除後的狀態
        JSONArray again = restored.getJSONArray("fields");
        JSONArray ids2 = new JSONArray();
        idsOf(again, "#data.name").forEach(ids2::put);
        idsOf(again, "#data.idNo").forEach(ids2::put);
        idsOf(again, "#data.phone").forEach(ids2::put);
        JSONObject deleted2 = fields(new JSONObject().put("action", "deleteMany").put("token", token).put("ids", ids2));
        assertEquals(3, deleted2.getJSONArray("fields").length());
        call("POST", PdfTaggerServer.API + "/save", new JSONObject().put("token", token).toString());
        call("POST", PdfTaggerServer.API + "/close", new JSONObject().put("token", token).put("discard", true).toString());
        JSONObject reopened = new JSONObject(call("POST", PdfTaggerServer.API + "/open", "{\"name\":\"申請書.pdf\"}").body);
        assertEquals(signature(deleted2.getJSONArray("fields")), signature(reopened.getJSONArray("fields")));
    }

    @Test
    public void deleteManyIgnoresAlreadyRemovedIds() throws Exception {
        login();
        JSONObject opened = new JSONObject(call("POST", PdfTaggerServer.API + "/open", "{\"name\":\"申請書.pdf\"}").body);
        String token = opened.getString("token");
        JSONArray f = fields(create(token, "text", "#data.name", 700, "")).getJSONArray("fields");
        JSONArray ids = new JSONArray().put(f.getJSONObject(0).getString("id")).put("nope");
        assertEquals(0, fields(new JSONObject().put("action", "deleteMany").put("token", token).put("ids", ids))
                .getJSONArray("fields").length());
    }

    private static String html() throws Exception {
        try (InputStream in = PdfTaggerMultiSelectTest.class.getResourceAsStream(PdfTaggerServer.PAGE_RESOURCE)) {
            assertNotNull(in);
            // #1603 Windows 簽出時資源可能是 CRLF，測試裡用 "\n" 找位置，統一成 LF。
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    public void editorSupportsModifierClicksMarqueeAndListButtons() throws Exception {
        String html = html();
        assertTrue(html.contains("id=\"selPage\""));
        assertTrue(html.contains("全選本頁"));
        assertTrue(html.contains("全選（篩選結果）"));
        assertTrue(html.contains("id=\"selNone\""));
        assertTrue("Alt 或 Shift 在空白處拖曳＝框選", html.contains("const marquee = e.altKey || e.shiftKey;"));
        assertTrue(html.contains("if (e.metaKey || e.ctrlKey) { toggleSelection(field.id); return; }"));
        assertTrue(html.contains("if (e.shiftKey) { rangeSelection(field.id, pageFieldIds()); return; }"));
        assertTrue(html.contains("if (e.shiftKey) { rangeSelection(field.id, listedFieldIds()); return; }"));
        assertTrue("篩選結果同時看文字篩選與 #1536 型態篩選",
                html.contains("doc.fields.filter(f => (!q || f.name.toLowerCase().includes(q)) && (!focusType || f.type === focusType));\n  return doc.fields")
                        || html.contains("function listedFields()"));
        assertTrue(html.contains("已選 \" + n + \" 個"));
        assertTrue(html.contains("\"刪除選取（\" + n + \"）\""));
    }

    @Test
    public void deleteUsesInlineConfirmAndKeyboardSkipsInputs() throws Exception {
        String html = html();
        assertFalse("刪除欄位不再用瀏覽器 confirm 彈窗", html.contains("confirm(\"刪除這個欄位？\")"));
        assertTrue(html.contains("id=\"deleteConfirm\""));
        assertTrue(html.contains("id=\"undoBar\""));
        int key = html.indexOf("document.addEventListener(\"keydown\", (e) => {\n  if (typingTarget(e.target)) return;");
        assertTrue("輸入框內按鍵不觸發刪除", key >= 0);
        assertTrue(html.contains("tag === \"INPUT\" || tag === \"TEXTAREA\" || tag === \"SELECT\" || el.isContentEditable"));
        assertFalse("#1790 已移除自動偵測草稿", html.contains("btnDetect") || html.contains("自動偵測"));
        assertTrue("#1790 保留匯入 DTO 供手動選 key", html.contains("id=\"btnDtoImport\""));
        assertFalse("文案中性", html.contains("打卡"));
    }
}
