package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1368 PR4：好友與傳檔也拆成外部外掛（可移除）；版本頁顯示主程式大小。 */
public class Issue1368Pr4ShotsTest {

    private static SysHelperPlugin plugin(String id, String name, String tip, boolean tab) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return name;
            }

            @Override
            public String tooltip() {
                return tip;
            }

            @Override
            public int tabOrder() {
                return 1;
            }

            @Override
            public boolean hasTab() {
                return tab;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return tab ? new javax.swing.JLabel(id) : null;
            }
        };
    }

    /** 有真的建置出來的 jar 就用真大小，否則用接近的數字。 */
    private static long size(String rel, long fallback) {
        Path p = Paths.get("..").resolve(rel);
        try {
            return Files.isRegularFile(p) ? Files.size(p) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Issue1368SettingsShotsTest.Shot shot(int w, int h) {
        Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, h);
        PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
        panel.setPlugins(List.of(
                plugin("schedule", "定時工作", "定時開啟指定網址，可立即測試", true),
                plugin("peers", "好友與傳檔", "查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態", true),
                plugin("punch-in", "網頁操作", "時間到時自動開啟指定網址並操作頁面；時間在「定時工作」設定", false),
                plugin("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）", true),
                plugin("taiwan-id", "身分證產生器", "產生與驗證臺灣身分證字號（僅供開發測試）", true),
                plugin("demo-widget", "示範小工具", "示範用的外掛說明", true)), null);
        Map<String, String> versions = new LinkedHashMap<>();
        versions.put("schedule", "v1.0.0");
        versions.put("peers", "v1.0.0");
        versions.put("punch-in", "v1.0.0");
        versions.put("pdf-tagger", "v1.0.0");
        versions.put("taiwan-id", "v1.0.0");
        versions.put("demo-widget", "v1.0.1");
        panel.setExternalVersions(versions);
        panel.setExternalSizes(Map.of(
                "schedule", size("plugins/schedule/target/syshelper-plugin-timer.jar", 36_886L),
                "peers", size("plugins/peer-transfer/target/syshelper-plugin-peer-transfer.jar", 80_248L),
                "punch-in", size("plugins/punch-in/target/syshelper-plugin-web-action.jar", 699_024L),
                "pdf-tagger", size("plugins/pdf-tagger/target/syshelper-plugin-pdf-tagger.jar", 3_949_510L),
                "taiwan-id", size("plugins/taiwan-id/target/syshelper-plugin-taiwan-id.jar", 31_911L),
                "demo-widget", size("plugins/demo-widget/target/syshelper-plugin-demo-widget.jar", 71_915L)));
        panel.setRemoveHandler((id, remove) -> true);
        shot.refs.coreBuildLabel.setText(PanelFactory.coreBuildLine(
                size("client/target/SysHelper-core.jar", 1_770_403L), "pr4", "2026-12-05 14:18"));
        return shot;
    }

    private static void write(Issue1368SettingsShotsTest.Shot shot, int tab, int w, int h, String name) throws Exception {
        shot.tabs.setSelectedIndex(tab);
        shot.tabs.setSize(w, h);
        Issue1368SettingsShotsTest.settle(shot.tabs);
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-1368-pr4");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch3/shots/1368-pr3");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }

    @Test
    public void pluginListShowsPeerTransferAsRemovablePlugin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {300, ShellDimensions.DEFAULT_WIDTH}) {
                    Issue1368SettingsShotsTest.Shot s = shot(w, 860);
                    PluginSettingsPanel panel = s.refs.pluginSettingsPanel;
                    s.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(s.tabs);
                    assertTrue(panel.versionTextFor("punch-in"), panel.versionTextFor("punch-in").contains("背景執行"));
                    assertTrue(panel.removeButtonFor("punch-in").isVisible());
                    assertTrue("排程現在是外部外掛，可以移除", panel.removeButtonFor("schedule").isVisible());
                    assertTrue("好友與傳檔也是外部外掛", panel.removeButtonFor("peers").isVisible());
                    Issue1368SettingsShotsTest.assertNothingClipped(s.tabs, "pr2 plugins w=" + w);
                }
                write(shot(ShellDimensions.DEFAULT_WIDTH, 760), Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB,
                        ShellDimensions.DEFAULT_WIDTH, 760, "pr4-plugins-default.png");
                write(shot(300, 860), Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB, 300, 860, "pr4-plugins-narrow.png");

                Issue1368SettingsShotsTest.Shot pending = shot(ShellDimensions.DEFAULT_WIDTH, 760);
                pending.refs.pluginSettingsPanel.removeButtonFor("peers").doClick();
                assertTrue(pending.refs.pluginSettingsPanel.isRemovalPending("peers"));
                write(pending, Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB, ShellDimensions.DEFAULT_WIDTH, 760,
                        "pr4-plugins-remove-pending.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void versionTabShowsSlimCoreSize() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Issue1368SettingsShotsTest.Shot s = shot(ShellDimensions.DEFAULT_WIDTH, 600);
                assertTrue(s.refs.coreBuildLabel.getText(), s.refs.coreBuildLabel.getText().startsWith("主程式 "));
                assertEquals("版本", s.tabs.getTitleAt(PanelFactory.SETTINGS_VERSION_TAB));
                write(s, PanelFactory.SETTINGS_VERSION_TAB, ShellDimensions.DEFAULT_WIDTH, 420, "pr4-version-default.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
