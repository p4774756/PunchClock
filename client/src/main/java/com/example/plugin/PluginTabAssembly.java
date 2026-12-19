package com.example.plugin;

import com.example.plugin.host.MissingFeaturePanel;
import com.example.plugin.host.PluginIds;

import javax.swing.JComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 組出主視窗外掛分頁清單（啟動與執行中載入共用）。 */
public final class PluginTabAssembly {

    private PluginTabAssembly() {
    }

    public static List<PluginTabs.Entry> buildEntries(PluginManager manager, PluginContext context,
                                                      Set<String> missingFeatureTabIds,
                                                      JComponent settingsTab, JComponent logTab) {
        List<PluginTabs.Entry> tabEntries = new ArrayList<>(manager.createTabs(context));
        for (String id : new String[] {PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER}) {
            boolean present = false;
            for (PluginTabs.Entry entry : tabEntries) {
                present |= entry.id().equals(id);
            }
            if (!present && missingFeatureTabIds != null && missingFeatureTabIds.contains(id)) {
                tabEntries.add(MissingFeaturePanel.entry(id));
            }
        }
        tabEntries.add(new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定",
                "雲端連線與中繼、外觀偏好、版本與程式更新", TabOrder.SETTINGS, false, settingsTab));
        tabEntries.add(new PluginTabs.Entry(PluginTabs.LOG_ID, "系統日誌",
                "查看與清除系統日誌", TabOrder.LOG, true, logTab));
        return tabEntries;
    }

    public static PluginTabs assemble(PluginManager manager, PluginContext context,
                                      Set<String> missingFeatureTabIds,
                                      JComponent settingsTab, JComponent logTab) {
        return PluginTabs.of(buildEntries(manager, context, missingFeatureTabIds, settingsTab, logTab));
    }
}