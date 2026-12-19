package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1387：設定→外掛與定時工作分頁截圖（用語改為中性工具說明）。 */
public class Issue1387ShotsTest {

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

    private static long size(String rel, long fallback) {
        Path p = Paths.get("..").resolve(rel);
        try {
            return Files.isRegularFile(p) ? Files.size(p) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static Issue1368SettingsShotsTest.Shot pluginsShot(int w, int h) {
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
                "peers", size("plugins/peer-transfer/target/syshelper-plugin-peer-transfer.jar", 342_555L),
                "punch-in", size("plugins/punch-in/target/syshelper-plugin-web-action.jar", 699_024L),
                "pdf-tagger", size("plugins/pdf-tagger/target/syshelper-plugin-pdf-tagger.jar", 3_949_510L),
                "taiwan-id", size("plugins/taiwan-id/target/syshelper-plugin-taiwan-id.jar", 31_911L),
                "demo-widget", size("plugins/demo-widget/target/syshelper-plugin-demo-widget.jar", 71_915L)));
        return shot;
    }

    private static JPanel scheduleTab() {
        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        Font fieldFont = UiFonts.latinPlain(13);
        PanelFactory.SlotPanelRefs slotRefs = new PanelFactory.SlotPanelRefs();
        PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
        JPanel slotPanel = PanelFactory.createSlotPanel(slotRefs, mainFont, boldFont, fieldFont);
        JPanel historyPanel = PanelFactory.createCheckInHistoryPanel(historyRefs, mainFont, boldFont);
        JPanel tasksBody = new JPanel(new BorderLayout(0, 0));
        tasksBody.setOpaque(false);
        tasksBody.add(slotPanel, BorderLayout.NORTH);
        tasksBody.add(historyPanel, BorderLayout.CENTER);
        JPanel tasksTab = new JPanel(new BorderLayout(0, 6));
        tasksTab.setOpaque(false);
        tasksTab.setBorder(new EmptyBorder(8, 8, 8, 8));
        tasksTab.add(tasksBody, BorderLayout.CENTER);
        return tasksTab;
    }

    private static void write(BufferedImage img, String name) throws Exception {
        Path dir = Paths.get("target", "shots-1387");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch3/shots/1387");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }

    @Test
    public void pluginsAndScheduleTabsUseNeutralWording() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                int w = ShellDimensions.DEFAULT_WIDTH;
                Issue1368SettingsShotsTest.Shot s = pluginsShot(w, 820);
                PluginSettingsPanel panel = s.refs.pluginSettingsPanel;
                s.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                Issue1368SettingsShotsTest.settle(s.tabs);
                assertNotNull("定時工作應出現在外掛清單", panel.switchFor("schedule"));
                assertTrue("網頁操作應出現在外掛清單", panel.versionTextFor("punch-in").contains("背景執行"));
                assertTrue(PluginSettingsPanel.FOOTER.contains("背景功能照常"));
                BufferedImage plugins = WindowChrome.renderOffscreen(s.tabs, w, 820, ClassicBevel.FACE);
                write(plugins, "settings-plugins.png");

                JPanel tab = scheduleTab();
                tab.setSize(w, 760);
                if (!tab.isDisplayable()) {
                    tab.addNotify();
                }
                tab.invalidate();
                tab.validate();
                BufferedImage schedule = WindowChrome.renderOffscreen(tab, w, 760, ClassicBevel.FACE);
                write(schedule, "schedule-tab.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
