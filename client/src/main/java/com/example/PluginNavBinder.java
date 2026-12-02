package com.example;

import com.example.plugin.PluginManager;
import com.example.plugin.PluginTabs;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.builtin.PeerTransferPlugin;
import com.example.plugin.builtin.SchedulePlugin;
import com.example.ui.hud.AnimeShell;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 把「非內建四個分頁」的外掛轉成 {@link AnimeShell} 底部分頁列項目。
 * 內建的首頁／排程／好友傳檔／日誌／設定順序與索引維持不變，額外外掛接在最後。
 */
public final class PluginNavBinder {

    private static final Set<String> CORE_TAB_IDS = Set.of(
            SchedulePlugin.ID,
            PluginTabs.SETTINGS_ID,
            PeerTransferPlugin.ID,
            PluginTabs.LOG_ID
    );

    private PluginNavBinder() {
    }

    public static boolean isCoreTab(String id) {
        return id != null && CORE_TAB_IDS.contains(id);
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
                    tabs.indexOf(entry.id())));
        }
        return List.copyOf(extras);
    }
}
