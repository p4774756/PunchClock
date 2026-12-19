package com.example.ui;

import com.example.plugin.PendingPluginUpdates;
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

/** #1606 外掛頁：先後更新兩個外掛，頂端、下方提示都顯示累計 2 個，每列標示「舊版 → 新版，重啟後套用」；輸出截圖。 */
public class Issue1606PendingRestartShotTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void rowsAndNoteShowAllPendingRestartUpdates() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJarsAccess.write(folder.jarFor("git-tools"), "git-tools", "Git 快捷", "1.5.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("pdf-tagger"), "pdf-tagger", "PDF 標籤", "1.2.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("acupoints"), "acupoints", "穴位查找", "1.3.1", "4.0.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        PluginJarsAccess.write(folder.dir().resolve(PluginFolder.jarFileName("git-tools") + ".new"),
                "git-tools", "Git 快捷", "1.6.0", "4.0.0", PluginApi.VERSION);
        Path pdfNew = folder.dir().resolve(PluginFolder.jarFileName("pdf-tagger") + ".new");
        PluginJarsAccess.write(pdfNew, "pdf-tagger", "PDF 標籤", "1.3.0", "4.0.0", PluginApi.VERSION);
        Files.setLastModifiedTime(pdfNew, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5_000));
        List<PluginFolder.StagedUpdate> pending = folder.stagedUpdates();
        assertEquals(2, pending.size());
        assertEquals("git-tools", pending.get(0).id);
        String summary = PendingPluginUpdates.summary(pending);
        assertEquals("已下載 2 個外掛更新（Git 快捷 v1.6.0、PDF 標籤 v1.3.0），重新啟動 SysHelper 後套用。", summary);

        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.4.36\","
                + "\"sourceDigest\":\"" + "a".repeat(64) + "\"},\"plugins\":["
                + entry("git-tools", "Git 快捷", "1.6.0") + "," + entry("pdf-tagger", "PDF 標籤", "1.3.0") + ","
                + entry("acupoints", "穴位查找", "1.3.1") + "]}");
        SysHelperPlugin g = Issue1368SettingsShotsTest.plugin("git-tools", "Git 快捷", "Git 狀態與 Patch");
        SysHelperPlugin p = Issue1368SettingsShotsTest.plugin("pdf-tagger", "PDF 標籤", "PDF 表單欄位標籤");
        SysHelperPlugin a = Issue1368SettingsShotsTest.plugin("acupoints", "穴位查找", "經絡穴位圖");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest,
                Map.of("git-tools", folder.jarFor("git-tools"), "pdf-tagger", folder.jarFor("pdf-tagger"),
                        "acupoints", folder.jarFor("acupoints")),
                folder.state(), Map.of("git-tools", g, "pdf-tagger", p, "acupoints", a)));

        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, 360}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 520);
                    PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
                    panel.setCatalog(rows, null);
                    panel.setPendingRestart(PendingPluginUpdates.rowTexts(pending), summary);
                    panel.setNoteRelaunchVisible(true);
                    panel.setCatalogStatus("已下載 2 個外掛更新，重新啟動後套用");
                    shot.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertEquals(summary, plain(panel.noteText()));
                    assertTrue(panel.pendingRestartTextFor("git-tools"), "v1.5.0 → v1.6.0，重啟後套用".equals(panel.pendingRestartTextFor("git-tools")));
                    assertEquals("v1.2.0 → v1.3.0，重啟後套用", panel.pendingRestartTextFor("pdf-tagger"));
                    assertEquals("沒有待套用的外掛不標示", "", panel.pendingRestartTextFor("acupoints"));
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "plugins w=" + w);
                    write(shot, w, "pending-" + w + ".png");
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void pendingNoteAndLoadNoteDoNotOverwriteEachOther() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(380, 400);
            PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
            panel.setPendingRestart(Map.of("demo-widget", "v1.0.1 → v1.1.0，重啟後套用"), "已下載 1 個外掛更新（示範小工具 v1.1.0），重新啟動 SysHelper 後套用。");
            panel.setLoadNotes(List.of("壞掉.jar（無法讀取）"));
            assertTrue(panel.noteText(), panel.noteText().contains("已略過 1 個外掛"));
            assertTrue(panel.noteText(), panel.noteText().contains("已下載 1 個外掛更新"));
            panel.setLoadNotes(List.of());
            assertTrue("重掃清掉載入提示後，待重啟提示仍在", plain(panel.noteText()).startsWith("已下載 1 個外掛更新"));
            panel.setPendingRestart(Map.of(), "");
            assertEquals("重啟套用後提示消失", "", plain(panel.noteText()));
            assertEquals("", panel.pendingRestartTextFor("demo-widget"));
        });
    }

    private static String plain(String html) {
        return html.replaceAll("<[^>]*>", "");
    }

    private static void write(Issue1368SettingsShotsTest.Shot shot, int w, String name) throws Exception {
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, 520, ClassicBevel.FACE);
        Path out = Paths.get("target", "shots-1606");
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }

    private static String entry(String id, String name, String version) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/PunchClock/"
                + "releases/download/plugins/syshelper-plugin-" + id + "-" + version + ".jar\",\"sha256\":\""
                + "b".repeat(64) + "\",\"size\":100}";
    }
}
