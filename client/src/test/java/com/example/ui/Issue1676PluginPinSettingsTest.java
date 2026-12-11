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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1676 「設定 → 外掛」每個有分頁的外掛一列都有「放底部列」勾選框，預設不勾。 */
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

    @Test
    public void everyTabPluginRowHasAnUncheckedPinBoxAndBackgroundPluginsHaveNone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", "說明"),
                    backgroundPlugin("bg", "背景外掛"));
            for (String id : new String[] {"a", "b"}) {
                assertNotNull(id, panel.pinBoxFor(id));
                assertEquals("放底部列", panel.pinBoxFor(id).getText());
                assertFalse("預設不放底部列", panel.pinBoxFor(id).isSelected());
                assertTrue(panel.isPinRowVisible(id));
            }
            assertNull("沒有分頁的背景外掛不能放底部列", panel.pinBoxFor("bg"));
        });
    }

    @Test
    public void togglingReportsIdAndStateAndKeepsItAcrossRebuilds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", ""));
            List<String> calls = new ArrayList<>();
            panel.setPinHandler((id, pinned) -> calls.add(id + "=" + pinned));
            panel.pinBoxFor("b").doClick();
            panel.pinBoxFor("a").doClick();
            panel.pinBoxFor("b").doClick();
            assertEquals(Arrays.asList("b=true", "a=true", "b=false"), calls);
            assertTrue(panel.pinBoxFor("a").isSelected());
            assertFalse(panel.pinBoxFor("b").isSelected());

            // 重新掃描／檢查更新會整個重建清單，勾選要還在
            panel.setPlugins(Arrays.asList(
                    Issue1368SettingsShotsTest.plugin("a", "甲", ""),
                    Issue1368SettingsShotsTest.plugin("b", "乙", "")), null);
            assertTrue(panel.pinBoxFor("a").isSelected());
            assertFalse(panel.pinBoxFor("b").isSelected());
            // 重建後處理器仍在
            panel.pinBoxFor("b").doClick();
            assertEquals("b=true", calls.get(calls.size() - 1));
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
            assertTrue(panel.pinBoxFor("b").isSelected());
            assertFalse(panel.pinBoxFor("a").isSelected());
            panel.setPinnedPluginIds(null);
            assertFalse(panel.pinBoxFor("b").isSelected());
        });
    }

    @Test
    public void pinBoxHidesWhilePluginIsDisabledButKeepsItsState() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(Issue1368SettingsShotsTest.plugin("a", "甲", ""));
            panel.pinBoxFor("a").doClick();
            assertTrue(panel.isPinRowVisible("a"));

            panel.switchFor("a").doClick();
            assertFalse("停用後不能再放底部列", panel.isPinRowVisible("a"));
            assertTrue("但勾選記錄保留", panel.pinBoxFor("a").isSelected());

            panel.setPluginEnabled("a", true);
            assertTrue(panel.isPinRowVisible("a"));
            assertTrue(panel.pinBoxFor("a").isSelected());
            panel.setPluginEnabled("a", false);
            assertFalse(panel.isPinRowVisible("a"));
        });
    }

    @Test
    public void settingsPageWithPinBoxesFitsAndWritesShots() throws Exception {
        String dir = System.getenv("ISSUE1676_SHOTS");
        Path out = dir == null || dir.isBlank() ? Paths.get("target", "shots-1676") : Paths.get(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Files.createDirectories(out);
                for (int w : new int[] {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    Issue1368SettingsShotsTest.Shot shot = Issue1368SettingsShotsTest.settings(w, 640);
                    PluginSettingsPanel panel = shot.refs.pluginSettingsPanel;
                    panel.setPinnedPluginIds(Set.of("peers", "pdf-tagger"));
                    shot.tabs.setSelectedIndex(PanelFactory.SETTINGS_PLUGINS_TAB);
                    Issue1368SettingsShotsTest.settle(shot.tabs);
                    assertTrue(panel.pinBoxFor("peers").isSelected());
                    assertFalse(panel.pinBoxFor("schedule").isSelected());
                    Issue1368SettingsShotsTest.assertNothingClipped(shot.tabs, "pin w=" + w);
                    BufferedImage img = WindowChrome.renderOffscreen(shot.tabs, w, 640, ClassicBevel.FACE);
                    ImageIO.write(img, "png", out.resolve(
                            w == ShellDimensions.DEFAULT_WIDTH ? "nav-settings-pin.png" : "nav-settings-pin-narrow.png")
                            .toFile());
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
