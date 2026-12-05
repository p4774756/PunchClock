package com.example.plugin;

import com.example.plugin.host.MissingFeaturePanel;
import com.example.plugin.host.PluginIds;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1368 排程／好友與傳檔外掛不在時，原位置只留一行提示，分頁順序不變。 */
public class MissingFeaturePanelTest {

    @Test
    public void placeholdersKeepTheCoreTabSlots() {
        PluginTabs.Entry schedule = MissingFeaturePanel.entry(PluginIds.SCHEDULE);
        PluginTabs.Entry peers = MissingFeaturePanel.entry(PluginIds.PEER_TRANSFER);
        assertEquals(TabOrder.SCHEDULE, schedule.order());
        assertEquals(TabOrder.PEER_TRANSFER, peers.order());
        assertEquals("定時工作", schedule.title());
        assertEquals("好友與傳檔", peers.title());
        assertTrue(schedule.tooltip().contains("設定 → 外掛"));
        PluginTabs tabs = PluginTabs.of(java.util.List.of(peers,
                new PluginTabs.Entry(PluginTabs.LOG_ID, "日誌", "", TabOrder.LOG, true, new javax.swing.JLabel()),
                new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定", "", TabOrder.SETTINGS, false, new javax.swing.JLabel()),
                schedule));
        assertEquals(0, tabs.indexOf(PluginIds.SCHEDULE));
        assertEquals(1, tabs.indexOf(PluginTabs.SETTINGS_ID));
        assertEquals(2, tabs.indexOf(PluginIds.PEER_TRANSFER));
        assertEquals(3, tabs.indexOf(PluginTabs.LOG_ID));
    }
}
