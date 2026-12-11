package com.example.plugin;

import com.example.PluginNavBinder;
import com.example.plugin.host.PluginIds;
import com.example.ui.hud.AnimeShell;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1676 哪些外掛能在「設定 → 外掛」勾「放底部列」，以及底部列／工具頁用的項目資料。 */
public class PluginNavBinderPinnableTest {

    private static SysHelperPlugin plugin(String id, String navLabel, String icon) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return id + " 全名";
            }

            @Override
            public String navLabel() {
                return navLabel;
            }

            @Override
            public String navIconId() {
                return icon;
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

    private static PluginTabs.Entry entry(String id, int order) {
        return new PluginTabs.Entry(id, id, "tip-" + id, order, false, new JLabel(id));
    }

    @Test
    public void pinnableIdsAreLoadedPluginsWithATabIncludingScheduleAndPeer() {
        PluginManager manager = new PluginManager(s -> { });
        manager.register(plugin(PluginIds.SCHEDULE, "定時", "calendar-clock"));
        manager.register(plugin("quote", "行情", "plugin"));
        List<PluginTabs.Entry> entries = new ArrayList<>();
        entries.add(entry(PluginIds.SCHEDULE, 0));
        entries.add(entry(PluginTabs.SETTINGS_ID, 1));
        // 好友傳檔沒裝：只有佔位分頁，不能釘
        entries.add(entry(PluginIds.PEER_TRANSFER, 2));
        entries.add(entry(PluginTabs.LOG_ID, 3));
        entries.add(entry("quote", 10));
        PluginTabs tabs = PluginTabs.of(entries);

        Set<String> pinnable = PluginNavBinder.pinnableIds(tabs, manager);
        assertEquals(Set.of(PluginIds.SCHEDULE, "quote"), pinnable);
        assertFalse(pinnable.contains(PluginTabs.SETTINGS_ID));
        assertFalse(pinnable.contains(PluginTabs.LOG_ID));
        assertFalse(pinnable.contains(PluginIds.PEER_TRANSFER));
    }

    @Test
    public void pinnableIdsAreEmptyWithoutTabsOrManager() {
        assertTrue(PluginNavBinder.pinnableIds(null, null).isEmpty());
        PluginTabs tabs = PluginTabs.of(List.of(entry("quote", 1)));
        assertTrue(PluginNavBinder.pinnableIds(tabs, null).isEmpty());
    }

    @Test
    public void bindKeepsCoreTabsOutAndUsesShortLabelAndIcon() {
        PluginManager manager = new PluginManager(s -> { });
        manager.register(plugin("git-tools", "Git", "git-branch"));
        manager.register(plugin(PluginIds.PEER_TRANSFER, "好友傳檔", "folder-up"));
        PluginTabs tabs = PluginTabs.of(List.of(
                entry(PluginIds.PEER_TRANSFER, 2), entry(PluginTabs.LOG_ID, 3), entry("git-tools", 10)));
        List<AnimeShell.ExtraNavItem> items = PluginNavBinder.bind(tabs, manager);
        assertEquals(1, items.size());
        assertEquals("git-tools", items.get(0).id());
        assertEquals("Git", items.get(0).label());
        assertEquals("git-branch", items.get(0).iconId());
        assertEquals(tabs.indexOf("git-tools"), items.get(0).tabIndex());
        assertTrue(PluginNavBinder.isCoreTab(PluginIds.PEER_TRANSFER));
        assertFalse(PluginNavBinder.isCoreTab("git-tools"));
    }
}
