package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.ui.hud.ShellDimensions;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.util.Map;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1785 「設定 → 外掛」不再有「釘選」按鈕（釘選改在「工具」頁卡片）；長名稱列仍不被截斷、不重疊。 */
public class Issue1676PluginPinSettingsTest {

    private static SysHelperPlugin backgroundPlugin(String id, String name) {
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
            public boolean hasTab() {
                return false;
            }

            @Override
            public int tabOrder() {
                return 100;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return new JLabel(id);
            }
        };
    }

    private static PluginSettingsPanel panel(SysHelperPlugin... plugins) {
        PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        panel.setPlugins(Arrays.asList(plugins), (id, on) -> { });
        return panel;
    }

    private static void collectLabels(Component c, List<JLabel> out) {
        if (c instanceof JLabel) {
            out.add((JLabel) c);
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                collectLabels(k, out);
            }
        }
    }

    @Test
    public void pluginRowsHaveNoPinButtonAnymore() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", "說明"),
                    backgroundPlugin("bg", "背景外掛"));
            for (String id : new String[] {"a", "b", "bg"}) {
                assertNull(id, findByName(panel, "pluginPin-" + id));
            }
            assertFalse("設定頁不再有釘選按鈕", containsText(panel, "釘選"));
            assertFalse(containsText(panel, "已釘選"));
            assertNull(findByName(panel, "pluginPinRow-a"));
            assertFalse(containsText(panel, "放底部列"));
        });
    }

    @Test
    public void rowsKeepInstallUpdateEnableAndRemoveControls() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", ""));
            panel.setExternalVersions(Map.of("a", "v1.0.0"));
            assertNotNull(panel.switchFor("a"));
            assertNotNull(panel.buttonCellFor("a"));
        });
    }

    private static Component findByName(Component c, String name) {
        if (name.equals(c.getName())) {
            return c;
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                Component found = findByName(k, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean containsText(Component c, String text) {
        if (c instanceof javax.swing.AbstractButton && ((javax.swing.AbstractButton) c).getText().contains(text)) {
            return true;
        }
        if (c instanceof JLabel && ((JLabel) c).getText() != null && ((JLabel) c).getText().contains(text)) {
            return true;
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                if (containsText(k, text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final String[][] LONG_NAMES = {
            {"git-patch", "Git 快捷與 Patch"}, {"json-sql", "JSON/SQL 格式化"},
            {"pdf-tagger", "PDF 標籤"}, {"schedule", "定時工作"}};

    private static PluginSettingsPanel longNamePanel() {
        PluginSettingsPanel panel = panel(
                Issue1368SettingsShotsTest.plugin("git-patch", "Git 快捷與 Patch", "常用 Git 指令與 Patch 小工具"),
                Issue1368SettingsShotsTest.plugin("json-sql", "JSON/SQL 格式化", "貼上 JSON 或 SQL 一鍵排版"),
                Issue1368SettingsShotsTest.plugin("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位"),
                Issue1368SettingsShotsTest.plugin("schedule", "定時工作", "定時開啟指定網址，可立即測試"));
        panel.setExternalVersions(Map.of("git-patch", "v1.2.0", "json-sql", "v1.0.3", "pdf-tagger", "v1.0.0"));
        panel.setExternalSizes(Map.of("git-patch", 291_000L, "json-sql", 284_000L, "pdf-tagger", 3_480_000L));
        return panel;
    }

    private static javax.swing.JTabbedPane tabsWith(PluginSettingsPanel panel, int w, int h) {
        javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
        javax.swing.JPanel host = new javax.swing.JPanel(new java.awt.BorderLayout());
        host.setBorder(new javax.swing.border.EmptyBorder(12, 12, 12, 12));
        host.add(panel, java.awt.BorderLayout.NORTH);
        tabs.addTab("外掛", host);
        tabs.setSize(w, h);
        tabs.addNotify();
        Issue1368SettingsShotsTest.settle(tabs);
        return tabs;
    }

    @Test
    public void longPluginNamesAreNotTruncatedAtTypicalAndNarrowWidths() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int w : new int[] {600, 520, ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                PluginSettingsPanel panel = longNamePanel();
                tabsWith(panel, w, 640);
                for (String[] n : LONG_NAMES) {
                    JLabel label = panel.nameLabelFor(n[0]);
                    assertEquals("w=" + w + " 名稱不可被截斷", n[1], label.getText());
                    assertTrue("w=" + w + " 名稱寬度夠 " + n[1],
                            label.getWidth() >= label.getPreferredSize().width);
                }
                // 版本／大小在名稱下方的小字行，不在標題列
                JLabel nameLabel = panel.nameLabelFor("git-patch");
                JComponent status = panel.statusCellFor("git-patch");
                Rectangle nameR = javax.swing.SwingUtilities.convertRectangle(nameLabel.getParent(),
                        nameLabel.getBounds(), panel);
                Rectangle statusR = javax.swing.SwingUtilities.convertRectangle(status.getParent(),
                        status.getBounds(), panel);
                assertTrue("版本行在名稱下方", statusR.y >= nameR.y + nameR.height - 2);
                assertTrue(panel.versionTextFor("git-patch").contains("v1.2.0"));
            }
        });
    }

    @Test
    public void settingsPageWithoutPinButtonsFitsAndWritesShots() throws Exception {
        String dir = System.getenv("ISSUE1676_SHOTS");
        Path out = dir == null || dir.isBlank() ? Paths.get("target", "shots-1706") : Paths.get(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Files.createDirectories(out);
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 640);
                    PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
                    panel.setPluginEnabled("demo-widget", false);
                    shot.tabs.setSelectedIndex(Issue1368SettingsShotsTest.PLUGINS_SHOT_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertNull(findByName(shot.tabs, "pluginPin-peers"));
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "nopin w=" + w);
                    String suffix = w == ShellDimensions.DEFAULT_WIDTH ? "" : "-narrow";
                    ImageIO.write(WindowChrome.renderOffscreen(shot.tabs, w, 640, ClassicBevel.FACE), "png",
                            out.resolve("nav-settings-pin" + suffix + ".png").toFile());
                }
                // 長名稱（Git 快捷與 Patch、JSON/SQL 格式化）
                for (int w : new int[] {600, ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    PluginSettingsPanel panel = longNamePanel();
                    javax.swing.JTabbedPane tabs = tabsWith(panel, w, 420);
                    Issue1368SettingsShotsTest.assertNothingClipped(tabs, "long w=" + w);
                    ImageIO.write(WindowChrome.renderOffscreen(tabs, w, 420, ClassicBevel.FACE), "png",
                            out.resolve("long-names-" + w + ".png").toFile());
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
