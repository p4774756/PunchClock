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

/** #1676／#1706 「設定 → 外掛」每個有分頁的外掛一列都有「釘選」切換鈕（在「移除」旁），預設不釘選。 */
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
    public void everyTabPluginRowHasAnUnpinnedRaisedButtonAndBackgroundPluginsHaveNone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", "說明"),
                    backgroundPlugin("bg", "背景外掛"));
            for (String id : new String[] {"a", "b"}) {
                CandyButton pin = panel.pinButtonFor(id);
                assertNotNull(id, pin);
                assertEquals("釘選", pin.getText());
                assertFalse("預設不釘選、凸起", pin.isSunken());
                assertTrue(pin.isEnabled());
                assertEquals("釘選到底部導覽列（不釘選則收在「工具」頁）", pin.getToolTipText());
                assertFalse(panel.isPinned(id));
            }
            assertNull("沒有分頁的背景外掛不能釘選", panel.pinButtonFor("bg"));
        });
    }

    @Test
    public void oldStandaloneCheckboxRowIsGone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", "說明"));
            List<JLabel> labels = new ArrayList<>();
            collectLabels(panel, labels);
            assertNull(findByName(panel, "pluginPinRow-a"));
            assertFalse(containsText(panel, "放底部列"));
            // 釘選鈕就在「移除」所在的按鈕欄裡
            assertTrue(panel.buttonCellFor("a") == panel.pinButtonFor("a").getParent());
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

    @Test
    public void togglingFlipsTextAndSunkenStateReportsIdAndKeepsItAcrossRebuilds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", ""));
            List<String> calls = new ArrayList<>();
            panel.setPinHandler((id, pinned) -> calls.add(id + "=" + pinned));
            panel.pinButtonFor("b").doClick();
            panel.pinButtonFor("a").doClick();
            panel.pinButtonFor("b").doClick();
            assertEquals(Arrays.asList("b=true", "a=true", "b=false"), calls);
            assertEquals("已釘選", panel.pinButtonFor("a").getText());
            assertTrue("已釘選要凹下去", panel.pinButtonFor("a").isSunken());
            assertEquals("取消釘選底部導覽列（改收在「工具」頁）", panel.pinButtonFor("a").getToolTipText());
            assertEquals("釘選", panel.pinButtonFor("b").getText());
            assertFalse(panel.pinButtonFor("b").isSunken());
            assertEquals("釘選到底部導覽列（不釘選則收在「工具」頁）", panel.pinButtonFor("b").getToolTipText());

            // 重新掃描／檢查更新會整個重建清單，釘選要還在
            panel.setPlugins(Arrays.asList(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", "")), null);
            assertTrue(panel.pinButtonFor("a").isSunken());
            assertEquals("已釘選", panel.pinButtonFor("a").getText());
            assertFalse(panel.pinButtonFor("b").isSunken());
            // 重建後處理器仍在
            panel.pinButtonFor("b").doClick();
            assertEquals("b=true", calls.get(calls.size() - 1));
        });
    }

    @Test
    public void pinButtonKeepsItsWidthWhenTheLabelChanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", ""));
            int before = panel.pinButtonFor("a").getPreferredSize().width;
            panel.pinButtonFor("a").doClick();
            assertEquals(before, panel.pinButtonFor("a").getPreferredSize().width);
        });
    }

    @Test
    public void syncingPinnedIdsFromConfigDoesNotFireTheHandler() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", ""));
            List<String> calls = new ArrayList<>();
            panel.setPinHandler((id, pinned) -> calls.add(id));
            panel.setPinnedPluginIds(Set.of("b", "not-installed"));
            assertTrue(calls.isEmpty());
            assertTrue(panel.pinButtonFor("b").isSunken());
            assertEquals("已釘選", panel.pinButtonFor("b").getText());
            assertFalse(panel.pinButtonFor("a").isSunken());
            panel.setPinnedPluginIds(null);
            assertFalse(panel.pinButtonFor("b").isSunken());
            assertEquals("釘選", panel.pinButtonFor("b").getText());
        });
    }

    @Test
    public void pinButtonGraysOutWhilePluginIsDisabledButKeepsItsState() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", ""));
            panel.pinButtonFor("a").doClick();
            assertTrue(panel.pinButtonFor("a").isEnabled());

            panel.switchFor("a").doClick();
            assertFalse("停用後釘選鈕要灰掉", panel.pinButtonFor("a").isEnabled());
            assertTrue("但釘選記錄保留", panel.pinButtonFor("a").isSunken());
            assertEquals("已釘選", panel.pinButtonFor("a").getText());

            panel.setPluginEnabled("a", true);
            assertTrue(panel.pinButtonFor("a").isEnabled());
            assertTrue(panel.pinButtonFor("a").isSunken());
            panel.setPluginEnabled("a", false);
            assertFalse(panel.pinButtonFor("a").isEnabled());
            panel.setPluginEnabled("a", true);
            panel.switchFor("a").doClick();
            panel.switchFor("a").doClick();
            assertTrue("重新勾選後恢復可按", panel.pinButtonFor("a").isEnabled());
        });
    }

    @Test
    public void disabledPinButtonDoesNotFireTheHandler() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", ""));
            List<String> calls = new ArrayList<>();
            panel.setPinHandler((id, pinned) -> calls.add(id));
            panel.setPluginEnabled("a", false);
            panel.pinButtonFor("a").doClick();
            assertTrue(calls.isEmpty());
            assertFalse(panel.pinButtonFor("a").isSunken());
        });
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
        panel.setPinnedPluginIds(Set.of("json-sql"));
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
                    CandyButton pin = panel.pinButtonFor(n[0]);
                    assertTrue("w=" + w + " 釘選鈕寬度夠", pin.getWidth() >= pin.getPreferredSize().width - 1);
                    // 釘選鈕在名稱右邊，不重疊
                    Rectangle nameR = javax.swing.SwingUtilities.convertRectangle(label.getParent(),
                            label.getBounds(), panel);
                    Rectangle pinR = javax.swing.SwingUtilities.convertRectangle(pin.getParent(), pin.getBounds(), panel);
                    assertTrue("w=" + w + " 名稱與釘選鈕不重疊 " + n[1], nameR.x + nameR.width <= pinR.x);
                    assertTrue("w=" + w + " 釘選鈕在面板內", pinR.x + pinR.width <= panel.getWidth());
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
    public void settingsPageWithPinButtonsFitsAndWritesShots() throws Exception {
        String dir = System.getenv("ISSUE1676_SHOTS");
        Path out = dir == null || dir.isBlank() ? Paths.get("target", "shots-1706") : Paths.get(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Files.createDirectories(out);
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 640);
                    PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
                    panel.setPinnedPluginIds(Set.of("peers", "pdf-tagger"));
                    panel.setPluginEnabled("demo-widget", false);
                    shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_PLUGINS_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertTrue(panel.pinButtonFor("peers").isSunken());
                    assertFalse(panel.pinButtonFor("schedule").isSunken());
                    assertFalse(panel.pinButtonFor("demo-widget").isEnabled());
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "pin w=" + w);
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
