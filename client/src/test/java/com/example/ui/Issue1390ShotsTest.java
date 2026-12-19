package com.example.ui;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1390：設定 → 外掛頁三欄對齊，寬、窄視窗截圖。 */
public class Issue1390ShotsTest {

    static final String LONG_NAME = "這個名稱特別長的自製小工具用來測試截斷會不會把右側按鈕擠走";

    static SysHelperPlugin plugin(String id, String name, String tip, boolean tab) {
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
                return tab ? new JLabel(id) : null;
            }
        };
    }

    static List<PluginCatalog.Row> catalog() {
        List<PluginCatalog.Row> rows = new ArrayList<>();
        rows.add(active("schedule", "定時工作", "定時開啟指定網址，可立即測試", true, true, "v1.0.0", 51_200L,
                "syshelper-plugin-timer.jar"));
        rows.add(active("peers", "好友與傳檔", "查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態", true, true, "v1.0.0",
                303_000L, "syshelper-plugin-peer-transfer.jar"));
        rows.add(active("web-action", "網頁操作", "時間到時自動開啟指定網址並操作頁面；時間在「定時工作」設定", false, true,
                "v1.0.0", 683_000L, "syshelper-plugin-web-action.jar"));
        rows.add(active("demo-widget", "示範小工具", "示範用的外掛說明", true, true, "v1.0.1",
                70_000L, "syshelper-plugin-demo-widget.jar"));
        rows.add(new PluginCatalog.Row("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）",
                PluginCatalog.RowKind.OFFICIAL_REMOVED, true, "v1.0.0", null, "syshelper-plugin-pdf-tagger.jar",
                null));
        rows.add(new PluginCatalog.Row("my-tool", LONG_NAME, "自製外掛說明",
                PluginCatalog.RowKind.DISCOVERED_NEW, false, "v0.1.0", 12_000L, "my-tool.jar", null));
        return rows;
    }

    private static PluginCatalog.Row active(String id, String name, String tip, boolean tab, boolean official,
            String version, long size, String jar) {
        return new PluginCatalog.Row(id, name, tip, PluginCatalog.RowKind.ACTIVE, official, version, size, jar,
                plugin(id, name, tip, tab));
    }

    static Issue1368SettingsShotsTest.Shot shot(int w, int h) {
        Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, h);
        PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
        panel.setCatalog(catalog(), (id, on) -> { });
        panel.setCheckUpdateHandler(() -> { });
        panel.setInstallHandler(id -> { });
        panel.setSkipHandler(id -> { });
        panel.setDownloadHandler(id -> { });
        panel.setRemoveHandler((id, remove) -> true);
        return shot;
    }

    private static String prefix() {
        return System.getProperty("issue1390.shotPrefix", "after");
    }

    private static void write(Issue1368SettingsShotsTest.Shot shot, int w, int h, String name) throws Exception {
        shot.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
        shot.tabs.setSize(w, h);
        Issue1368SettingsShotsTest.settle(shot.tabs);
        BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-1390");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch3/shots/1390");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }

    @Test
    public void pluginRowsAlignAndFitNarrowWindow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                int normal = 520;
                int narrow = 300;
                int height = 820;
                Issue1368SettingsShotsTest.Shot wide = shot(normal, height);
                wide.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                Issue1368SettingsShotsTest.settle(wide.tabs);
                assertAligned(wide, "wide");
                assertButtonsVisible(wide.tabs, "wide");

                Issue1368SettingsShotsTest.Shot thin = shot(narrow, height);
                thin.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                Issue1368SettingsShotsTest.settle(thin.tabs);
                assertAligned(thin, "narrow");
                assertButtonsVisible(thin.tabs, "narrow");
                assertNameTruncatedWithTooltip(thin.refs.pluginSettingsPanel);

                write(shot(normal, height), normal, height, prefix() + "-normal.png");
                write(shot(narrow, height), narrow, height, prefix() + "-narrow.png");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** #1419：待移除列多一顆「立即重啟」，仍要落在右側按鈕欄、窄視窗不被切掉。 */
    @Test
    public void relaunchButtonFitsButtonColumn() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {520, 300}) {
                    Issue1368SettingsShotsTest.Shot s = shot(w, 820);
                    s.refs.pluginSettingsPanel.setPendingRemoval(java.util.List.of("demo-widget"));
                    s.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(s.tabs);
                    assertAligned(s, "relaunch w=" + w);
                    assertButtonsVisible(s.tabs, "relaunch w=" + w);
                    write(s, w, 820, prefix() + "-relaunch-" + w + ".png");
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    static void assertAligned(Issue1368SettingsShotsTest.Shot shot, String where) {
        PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
        List<String> ids = panel.pluginIds();
        assertTrue(where, ids.size() >= 3);
        Integer statusX = null;
        Integer buttonRight = null;
        Integer buttonW = null;
        for (String id : ids) {
            JComponent status = panel.statusCellFor(id);
            JComponent actions = panel.buttonCellFor(id);
            assertTrue(where + " missing cells " + id, status != null && actions != null);
            if (!status.isVisible()) {
                // #1706 沒有版本／大小的內建外掛不佔版本小字行
                Rectangle b0 = SwingUtilities.convertRectangle(actions.getParent(), actions.getBounds(), panel);
                if (buttonRight != null) {
                    assertEquals(where + " 按鈕右緣 " + id, buttonRight.intValue(), b0.x + b0.width);
                }
                continue;
            }
            Rectangle s = SwingUtilities.convertRectangle(status.getParent(), status.getBounds(), panel);
            Rectangle b = SwingUtilities.convertRectangle(actions.getParent(), actions.getBounds(), panel);
            if (statusX == null) {
                statusX = s.x;
                buttonRight = b.x + b.width;
                buttonW = b.width;
            } else {
                assertEquals(where + " 狀態起點 " + id, statusX.intValue(), s.x);
                assertEquals(where + " 按鈕右緣 " + id, buttonRight.intValue(), b.x + b.width);
                assertEquals(where + " 按鈕欄寬 " + id, buttonW.intValue(), b.width);
            }
        }
    }

    static void assertButtonsVisible(JTabbedPane tabs, String where) {
        List<CandyButton> buttons = new ArrayList<>();
        collectButtons(tabs, buttons);
        Rectangle bounds = new Rectangle(0, 0, tabs.getWidth(), tabs.getHeight());
        int actionButtons = 0;
        for (CandyButton b : buttons) {
            if (!b.isShowing() || !b.isVisible() || CHECK_UPDATE.equals(b.getText())) {
                continue;
            }
            actionButtons++;
            Rectangle r = SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), tabs);
            assertTrue(where + " 按鈕被切掉：" + b.getText() + " " + r, bounds.contains(r));
            assertTrue(where + " 按鈕高度不夠：" + b.getText(), b.getHeight() >= b.getPreferredSize().height - 1);
            assertTrue(where + " 按鈕寬度不夠：" + b.getText(), b.getWidth() >= b.getPreferredSize().width - 1);
        }
        assertTrue(where + " 應有列上的操作按鈕", actionButtons >= 4);
    }

    private static final String CHECK_UPDATE = PluginSettingsPanel.CHECK_UPDATE_LABEL;

    static void assertNameTruncatedWithTooltip(PluginSettingsPanel panel) {
        JLabel name = panel.nameLabelFor("my-tool");
        assertTrue("長名稱應截斷", name != null && name.getText() != null && name.getText().contains("…"));
        assertEquals(LONG_NAME, name.getToolTipText());
        String shown = name.getText().replace("…", "");
        assertTrue("截斷後應保留原文開頭：" + name.getText(),
                shown.isEmpty() || LONG_NAME.startsWith(shown));
    }

    private static void collectButtons(Component c, List<CandyButton> out) {
        if (c instanceof CandyButton) {
            out.add((CandyButton) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectButtons(k, out);
            }
        }
    }
}
