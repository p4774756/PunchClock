package com.example;

import com.example.plugin.PluginCategory;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginTabs;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.host.PluginIds;
import com.example.ui.hud.AnimeShell;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 把「非內建四個分頁」的外掛轉成 {@link AnimeShell} 底部分頁列項目。
 * 內建的首頁／排程／好友傳檔／日誌／設定順序與索引維持不變，額外外掛接在最後。
 */
public final class PluginNavBinder {

    private static final Set<String> CORE_TAB_IDS = Set.of(
            PluginIds.SCHEDULE,
            PluginTabs.SETTINGS_ID,
            PluginIds.PEER_TRANSFER,
            PluginTabs.LOG_ID,
            PluginTabs.PLUGINS_ID
    );

    private PluginNavBinder() {
    }

    public static boolean isCoreTab(String id) {
        return id != null && CORE_TAB_IDS.contains(id);
    }

    /**
     * #1676 可以在在「工具」頁卡片按小釘選鈕的外掛 id：已載入、有分頁畫面的外掛（含定時、好友傳檔），
     * 不含設定與日誌，也不含沒有分頁的背景外掛。
     */
    public static Set<String> pinnableIds(PluginTabs tabs, PluginManager manager) {
        Set<String> ids = new LinkedHashSet<>();
        if (tabs == null) {
            return ids;
        }
        for (PluginTabs.Entry entry : tabs.entries()) {
            if (PluginTabs.SETTINGS_ID.equals(entry.id()) || PluginTabs.LOG_ID.equals(entry.id())
                    || PluginTabs.PLUGINS_ID.equals(entry.id())) {
                continue;
            }
            SysHelperPlugin plugin = manager == null ? null : manager.find(entry.id());
            if (plugin != null && PluginManager.hasTab(plugin)) {
                ids.add(entry.id());
            }
        }
        return ids;
    }

    public static List<AnimeShell.ExtraNavItem> bind(PluginTabs tabs, PluginManager manager) {
        List<AnimeShell.ExtraNavItem> extras = new ArrayList<>();
        if (tabs == null) {
            return List.of();
        }
        for (PluginTabs.Entry entry : tabs.entries()) {
            if (isCoreTab(entry.id())) {
                continue;
            }
            SysHelperPlugin plugin = manager == null ? null : manager.find(entry.id());
            String label = plugin != null ? plugin.navLabel() : entry.title();
            String icon = plugin != null ? plugin.navIconId() : "plugin";
            extras.add(new AnimeShell.ExtraNavItem(
                    entry.id(),
                    label,
                    entry.tooltip(),
                    icon,
                    tabs.indexOf(entry.id()),
                    manager != null ? manager.categoryOf(entry.id()) : PluginCategory.fallbackForId(entry.id())));
        }
        return List.copyOf(extras);
    }
}
