package com.example.ui;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginJarsAccess;
import com.example.plugin.PluginsManifest;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.ShellDimensions;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1602 外掛頁：有新版的外掛各自顯示自己的更新說明，沒有說明的列照舊；順便輸出截圖。 */
public class Issue1602PluginNotesShotTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String QUOTE_NOTES = "- 行情：選取列的漲跌文字在深藍底也看得清楚\n- 行情：新增自選清單排序";
    private static final String PDF_NOTES = "- PDF 標籤：支援拖曳調整欄位順序\n- PDF 標籤：修正儲存後欄位位置偏移";

    @Test
    public void eachPluginRowShowsItsOwnNotes() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJarsAccess.write(folder.jarFor("quote"), "quote", "行情", "1.1.2", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("pdf-tagger"), "pdf-tagger", "PDF 標籤", "1.2.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("acupoints"), "acupoints", "穴位查找", "1.2.0", "4.0.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.4.36\","
                + "\"sourceDigest\":\"" + "a".repeat(64) + "\"},\"plugins\":["
                + entry("quote", "行情", "1.2.0", QUOTE_NOTES) + ","
                + entry("pdf-tagger", "PDF 標籤", "1.3.0", PDF_NOTES) + ","
                + entry("acupoints", "穴位查找", "1.3.0", null) + "]}");
        assertEquals(QUOTE_NOTES, manifest.plugins().get(0).notes);
        assertEquals("", manifest.plugins().get(2).notes);
        SysHelperPlugin q = Issue1368SettingsShotsTest.plugin("quote", "行情", "股票行情");
        SysHelperPlugin p = Issue1368SettingsShotsTest.plugin("pdf-tagger", "PDF 標籤", "PDF 表單欄位標籤");
        SysHelperPlugin a = Issue1368SettingsShotsTest.plugin("acupoints", "穴位查找", "經絡穴位圖");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest,
                Map.of("quote", folder.jarFor("quote"), "pdf-tagger", folder.jarFor("pdf-tagger"),
                        "acupoints", folder.jarFor("acupoints")),
                folder.state(), Map.of("quote", q, "pdf-tagger", p, "acupoints", a)));

        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, 360}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 600);
                    PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
                    panel.setCatalog(rows, null);
                    panel.setPluginUpdates(
                            Map.of("quote", "1.2.0", "pdf-tagger", "1.3.0", "acupoints", "1.3.0"),
                            Map.of("quote", QUOTE_NOTES, "pdf-tagger", PDF_NOTES));
                    panel.setCatalogStatus("3 個外掛有新版");
                    shot.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertEquals("v1.2.0 更新內容", panel.updateNotesToggleTextFor("quote"));
                    assertEquals("v1.3.0 更新內容", panel.updateNotesToggleTextFor("pdf-tagger"));
                    assertFalse("預設收合", panel.updateNotesExpandedFor("quote"));
                    panel.clickUpdateNotesToggle("quote");
                    panel.clickUpdateNotesToggle("pdf-tagger");
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    String quote = panel.updateNoteTextFor("quote");
                    assertTrue(quote, quote.contains("自選清單排序"));
                    assertFalse("行情的說明不含別人的", quote.contains("拖曳調整欄位"));
                    String pdf = panel.updateNoteTextFor("pdf-tagger");
                    assertTrue(pdf, pdf.contains("拖曳調整欄位"));
                    assertFalse(pdf.contains("自選清單"));
                    assertEquals("沒有說明的外掛不顯示說明區", "", panel.updateNoteTextFor("acupoints"));
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "plugins w=" + w);
                    write(shot, w, "notes-" + w + ".png");

                    // 已下載後清掉新版標示，說明跟著消失
                    panel.clearPluginUpdates(List.of("quote"));
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertEquals("", panel.updateNoteTextFor("quote"));
                    assertEquals("", panel.updateNotesToggleTextFor("quote"));
                    assertTrue(panel.updateNoteTextFor("pdf-tagger").contains("拖曳調整欄位"));
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void notesHtmlEscapesAndFormatsBullets() {
        String html = PluginSettingsPanel.updateNotesHtml("v1.0.0", "- 修正 <b>&\n\n* 第二條\n\u2022 第三條");
        assertTrue(html, html.startsWith("<html>v1.0.0 更新內容"));
        assertTrue(html, html.contains("<br>\u00b7 修正 &lt;b&gt;&amp;"));
        assertTrue(html, html.contains("<br>\u00b7 第二條"));
        assertTrue(html, html.contains("<br>\u00b7 第三條"));
    }

    private static void write(Issue1368SettingsShotsTest.Shot shot, int w, String name) throws Exception {
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, 600, ClassicBevel.FACE);
        Path out = Paths.get("target", "shots-1602");
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }

    private static String entry(String id, String name, String version, String notes) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/PunchClock/"
                + "releases/download/plugins/syshelper-plugin-" + id + "-" + version + ".jar\",\"sha256\":\""
                + "b".repeat(64) + "\",\"size\":100"
                + (notes == null ? "" : ",\"notes\":" + new com.google.gson.Gson().toJson(notes)) + "}";
    }
}
