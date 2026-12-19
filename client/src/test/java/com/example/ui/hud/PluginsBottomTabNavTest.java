package com.example.ui.hud;

import com.example.plugin.PluginTabAssembly;
import com.example.plugin.PluginTabs;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛管理頁從「設定」子分頁搬到底部列，位於「工具」與「日誌」之間。 */
public class PluginsBottomTabNavTest {

    @Test
    public void settingsNoLongerHasPluginsSubTab() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            assertEquals(4, tabs.getTabCount());
            StringBuilder titles = new StringBuilder();
            for (int i = 0; i < tabs.getTabCount(); i++) {
                titles.append(i == 0 ? "" : "|").append(tabs.getTitleAt(i));
            }
            assertEquals("外觀|進階連線|版本|關於", titles.toString());
            assertEquals("打開設定預設停在外觀", PanelFactory.SETTINGS_APPEARANCE_TAB, tabs.getSelectedIndex());
            assertNotNull(refs.pluginSettingsPanel);
            assertNotNull("外掛管理頁另外提供給底部列「外掛」分頁", refs.pluginSettingsPage);
            assertTrue(SwingUtilities.isDescendingFrom(refs.pluginSettingsPanel, refs.pluginSettingsPage));
        });
    }

    @Test
    public void pluginsPageIsACoreTabRightAfterLog() {
        PluginTabs tabs = PluginTabAssembly.assemble(new com.example.plugin.PluginManager(msg -> { }), null, java.util.Set.of(),
                new JPanel(), new JLabel(), new JPanel());
        int log = tabs.indexOf(PluginTabs.LOG_ID);
        int plugins = tabs.indexOf(PluginTabs.PLUGINS_ID);
        assertTrue(log >= 0);
        assertEquals(log + 1, plugins);
        assertTrue(com.example.PluginNavBinder.isCoreTab(PluginTabs.PLUGINS_ID));
        assertEquals("外掛", tabs.entries().get(plugins).title());
    }

    @Test
    public void bottomBarShowsPluginsBetweenToolsAndLog() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            shell.setExtraNavItems(java.util.List.of(new AnimeShell.ExtraNavItem(
                    "taiwan-id", "身分證", "", "plugin", 4)));
            assertEquals("沒有外掛管理頁時維持原樣", "首頁,工具,日誌,設定", shell.navLabelsForTests());
            shell.setPluginsTabIndex(tabs.getTabCount() - 1);
            assertEquals("首頁,工具,外掛,日誌,設定", shell.navLabelsForTests());
            shell.openTab(tabs.getTabCount() - 1);
            assertEquals(tabs.getTabCount() - 1, tabs.getSelectedIndex());
            assertTrue(TabNavIcon.load("puzzle").ready());
            assertTrue(TabNavIcon.loadActive("puzzle").ready());
        });
    }
}
