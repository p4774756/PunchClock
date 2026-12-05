package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PluginSettingsPanelTest {

    private static SysHelperPlugin plugin(String id, String name, String tip) {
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
            public JComponent createPanel(PluginContext context) {
                return new JLabel(id);
            }
        };
    }

    private static List<String> allText(Container root) {
        List<String> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Component c, List<String> out) {
        if (c instanceof JLabel && ((JLabel) c).getText() != null) {
            out.add(((JLabel) c).getText());
        }
        if (c instanceof javax.swing.AbstractButton && ((javax.swing.AbstractButton) c).getText() != null) {
            out.add(((javax.swing.AbstractButton) c).getText());
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collect(child, out);
            }
        }
    }

    @Test
    public void listsEveryPluginWithSwitchOnByDefault() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(
                    plugin("a", "定時工作", "設定時間"),
                    plugin("b", "好友與傳檔", ""),
                    plugin("c", "臺灣身分證產生器", "產生字號")), (id, on) -> { });
            assertEquals(Arrays.asList("a", "b", "c"), panel.pluginIds());
            for (String id : panel.pluginIds()) {
                JToggleButton toggle = panel.switchFor(id);
                assertTrue("#1368 改成一般勾選框", toggle instanceof CandyCheckBox);
                assertTrue(id, toggle.isSelected());
            }
            String text = String.join("|", allText(panel));
            assertTrue(text, text.contains("定時工作"));
            assertTrue(text, text.contains("好友與傳檔"));
            assertTrue(text, text.contains("臺灣身分證產生器"));
            assertTrue(text, text.contains("設定時間"));
            assertTrue(text, text.contains("產生字號"));
            assertTrue("有一行底部說明", text.contains("只隱藏分頁"));
        });
    }

    /** #1368 PR2：外部外掛有「移除」，按了變成「重開後移除」可以復原；內建的沒有移除鈕。 */
    @Test
    public void externalPluginsCanBeScheduledForRemovalAndUndone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> calls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("core", "內建", ""), plugin("pdf-tagger", "PDF 標籤", "")),
                    (id, on) -> { });
            panel.setRemoveHandler((id, remove) -> calls.add(id + "=" + remove));
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0"));
            assertFalse(panel.removeButtonFor("core").isVisible());
            assertTrue(panel.removeButtonFor("pdf-tagger").isVisible());

            panel.removeButtonFor("pdf-tagger").doClick();
            assertTrue(panel.isRemovalPending("pdf-tagger"));
            assertTrue(panel.versionTextFor("pdf-tagger").contains("重開後移除"));
            assertEquals("復原", panel.removeButtonFor("pdf-tagger").getText());

            panel.removeButtonFor("pdf-tagger").doClick();
            assertFalse(panel.isRemovalPending("pdf-tagger"));
            assertEquals("移除", panel.removeButtonFor("pdf-tagger").getText());
            assertEquals(Arrays.asList("pdf-tagger=true", "pdf-tagger=false"), calls);
        });
    }

    @Test
    public void statusBarPlainTextDropsHtml() {
        assertEquals("[正常] 已連線 a<b & c", CompactShellPanels.plainText("<html>[正常]&nbsp;已連線<br>a&lt;b &amp; c</html>"));
        assertEquals("", CompactShellPanels.plainText(null));
        assertEquals("純文字", CompactShellPanels.plainText(" 純文字 "));
    }

    /** #1361 外部外掛顯示版本，載入略過與更新提示安靜地放在一行。 */
    @Test
    public void showsExternalVersionsAndQuietNotes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(plugin("schedule", "定時工作", ""), plugin("pdf-tagger", "PDF 標籤", "")),
                    (id, on) -> { });
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0"));
            assertEquals("內建", panel.versionTextFor("schedule"));
            assertEquals("外部外掛 v1.0.0", panel.versionTextFor("pdf-tagger"));
            assertEquals("", panel.noteText());

            panel.setLoadNotes(List.of("bad.jar：缺少外掛清單"));
            assertTrue(panel.noteText(), panel.noteText().contains("已略過 1 個外掛：bad.jar：缺少外掛清單"));
            panel.setLoadNotes(List.of());
            assertEquals("", panel.noteText());

            // 重建列表時保留版本資訊
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", "")), (id, on) -> { });
            assertEquals("外部外掛 v1.0.0", panel.versionTextFor("pdf-tagger"));
        });
    }

    @Test
    public void userToggleFiresCallbackButProgrammaticSyncDoesNot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> calls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("a", "A", ""), plugin("b", "B", "")),
                    (id, on) -> calls.add(id + "=" + on));

            panel.setPluginEnabled("b", false);
            assertFalse(panel.switchFor("b").isSelected());
            assertTrue("程式同步不算使用者操作", calls.isEmpty());

            panel.switchFor("a").doClick();
            panel.switchFor("a").doClick();
            panel.switchFor("b").doClick();
            assertEquals(Arrays.asList("a=false", "a=true", "b=true"), calls);

            panel.setPluginEnabled("missing", false); // 找不到就不動作
            assertNotNull(panel.switchFor("a"));
        });
    }

    @Test
    public void rebuildReplacesRowsAndEmptyListShowsPlaceholder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            assertTrue(panel.pluginIds().isEmpty());
            assertTrue(String.join("|", allText(panel)).contains("目前沒有可設定的外掛"));
            panel.setPlugins(Arrays.asList(plugin("a", "A", "")), null);
            panel.setPlugins(Arrays.asList(plugin("x", "X", ""), plugin("y", "Y", "")), null);
            assertEquals(Arrays.asList("x", "y"), panel.pluginIds());
            assertFalse(String.join("|", allText(panel)).contains("目前沒有可設定的外掛"));
            panel.setPlugins(List.of(), null);
            assertTrue(panel.pluginIds().isEmpty());
        });
    }

    @Test
    public void settingsHasPluginsTabBetweenAppearanceAndVersion() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            assertEquals(4, tabs.getTabCount());
            assertEquals("進階連線", tabs.getTitleAt(PanelFactory.SETTINGS_CONNECTION_TAB));
            assertEquals("外觀", tabs.getTitleAt(PanelFactory.SETTINGS_APPEARANCE_TAB));
            assertEquals("外掛", tabs.getTitleAt(PanelFactory.SETTINGS_PLUGINS_TAB));
            assertEquals("版本", tabs.getTitleAt(PanelFactory.SETTINGS_VERSION_TAB));
            assertNotNull(refs.pluginSettingsPanel);
        });
    }
}
