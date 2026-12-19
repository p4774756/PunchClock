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
import static org.junit.Assert.assertTrue;

/** #1559 外掛清單：已安裝舊版 jar 顯示自己的版本（v1.7.0）加上「有新版 v1.8.0」，更新失敗附原因；順便輸出截圖。 */
public class Issue1559PluginVersionShotTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void olderInstalledPluginShowsOwnVersionAndNewerHint() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins");
        PluginFolder folder = new PluginFolder(dir, s -> { });
        PluginJarsAccess.write(folder.jarFor("demo-widget"), "demo-widget", "示範小工具", "1.7.0", "4.0.0", PluginApi.VERSION);
        PluginJarsAccess.write(folder.jarFor("acupoints"), "acupoints", "穴位圖", "1.2.0", "4.0.0", PluginApi.VERSION);
        folder.ensureApprovalBaseline();
        PluginsManifest manifest = PluginsManifest.parse("{\"schema\":1,\"core\":{\"version\":\"4.4.33\","
                + "\"sourceDigest\":\"" + "a".repeat(64) + "\"},\"plugins\":["
                + entry("demo-widget", "示範小工具", "1.8.0") + "," + entry("acupoints", "穴位圖", "1.3.0") + "]}");
        SysHelperPlugin aq = Issue1368SettingsShotsTest.plugin("demo-widget", "示範小工具", "示範用的外掛說明");
        SysHelperPlugin ac = Issue1368SettingsShotsTest.plugin("acupoints", "穴位圖", "經絡穴位圖");
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(manifest,
                Map.of("demo-widget", folder.jarFor("demo-widget"), "acupoints", folder.jarFor("acupoints")),
                folder.state(), Map.of("demo-widget", aq, "acupoints", ac)));

        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, 360}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 520);
                    shot.refs.pluginSettingsPanel.setCatalog(rows, null);
                    shot.refs.pluginSettingsPanel.setPluginUpdates(Map.of("demo-widget", "1.8.0", "acupoints", "1.3.0"));
                    shot.refs.pluginSettingsPanel.setCatalogStatus("更新失敗：示範小工具（檔案校驗失敗）");
                    shot.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    String text = shot.refs.pluginSettingsPanel.versionTextFor("demo-widget");
                    assertTrue(text, text.contains("v1.7.0 · 有新版 v1.8.0"));
                    assertEquals("更新失敗：示範小工具（檔案校驗失敗）", shot.refs.pluginSettingsPanel.catalogStatusText());
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "plugins w=" + w);
                    BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, 520, ClassicBevel.FACE);
                    Path out = Paths.get("target", "shots-1559");
                    Files.createDirectories(out);
                    ImageIO.write(img, "png", out.resolve("plugins-" + w + ".png").toFile());
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static String entry(String id, String name, String version) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"version\":\"" + version
                + "\",\"minCoreVersion\":\"4.0.0\",\"apiVersion\":2,\"url\":\"https://github.com/p4774756/PunchClock/"
                + "releases/download/v4.4.33/syshelper-plugin-" + id + ".jar\",\"sha256\":\"" + "b".repeat(64)
                + "\",\"size\":100}";
    }
}
