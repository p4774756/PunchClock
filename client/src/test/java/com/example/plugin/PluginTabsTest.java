package com.example.plugin;

import com.example.plugin.host.MissingFeaturePanel;
import com.example.plugin.host.PluginIds;
import com.example.ui.PanelFactory;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 核心分頁接線：順序、標題、提示與生命週期掛鉤必須與重構前完全一致。 */
public class PluginTabsTest {

    private static final List<String> EXPECTED_TITLES =
            Arrays.asList("排程任務", "設定", PanelFactory.PEER_TAB_LABEL, "系統日誌");

    @Test
    public void builtInTabsKeepTheLegacyOrderTitlesAndTooltips() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fixture f = new Fixture();
            JTabbedPane tabs = new JTabbedPane();
            f.tabs.installInto(tabs);

            assertEquals(4, tabs.getTabCount());
            List<String> titles = new ArrayList<>();
            for (int i = 0; i < tabs.getTabCount(); i++) {
                titles.add(tabs.getTitleAt(i));
            }
            assertEquals(EXPECTED_TITLES, titles);
            assertEquals("排程任務外掛沒有安裝或沒有載入（設定 → 外掛）", tabs.getToolTipTextAt(0));
            assertEquals("雲端連線與中繼、外觀偏好、版本與程式更新", tabs.getToolTipTextAt(1));
            assertEquals("查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態", tabs.getToolTipTextAt(2));
            assertEquals("查看與清除系統日誌", tabs.getToolTipTextAt(3));

            // AnimeShell 的導覽用固定索引（排程 0、設定 1、好友 2、日誌 3）。
            assertEquals(0, f.tabs.indexOf(PluginIds.SCHEDULE));
            assertEquals(1, f.tabs.indexOf(PluginTabs.SETTINGS_ID));
            assertEquals(2, f.tabs.indexOf(PluginIds.PEER_TRANSFER));
            assertEquals(3, f.tabs.indexOf(PluginTabs.LOG_ID));
            assertEquals(-1, f.tabs.indexOf("nope"));
        });
    }

    @Test
    public void builtInPluginsBuildTheirPanelsIntoTheSharedRefs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fixture f = new Fixture();
            assertNotNull(f.peerRefs.peerTable);
            assertNotNull(f.peerRefs.openChatButton);
        });
    }

    @Test
    public void openingCloudSettingsFromPeerTabUsesTheContext() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fixture f = new Fixture();
            assertNotNull(f.peerRefs.openCloudSettingsButton);
            f.peerRefs.openCloudSettingsButton.doClick();
            assertEquals(1, f.cloudSettingsCalls.get());
        });
    }

    @Test
    public void externalTabsSortAfterBuiltIns() {
        List<PluginTabs.Entry> entries = new ArrayList<>();
        entries.add(entry("ext", TabOrder.EXTERNAL_START));
        entries.add(entry("log", TabOrder.LOG));
        entries.add(entry("sched", TabOrder.SCHEDULE));
        PluginTabs tabs = PluginTabs.of(entries);

        assertEquals(Arrays.asList("sched", "log", "ext"),
                tabs.entries().stream().map(PluginTabs.Entry::id).collect(Collectors.toList()));
        assertTrue(TabOrder.SCHEDULE < TabOrder.SETTINGS && TabOrder.SETTINGS < TabOrder.PEER_TRANSFER
                && TabOrder.PEER_TRANSFER < TabOrder.LOG && TabOrder.LOG < TabOrder.EXTERNAL_START);
    }

    private static PluginTabs.Entry entry(String id, int order) {
        return new PluginTabs.Entry(id, id, "", order, false, new JLabel(id));
    }

    /** 與 App.initUI 相同的組裝方式（核心分頁用空面板代替）。 */
    private static final class Fixture {
        final PanelFactory.PeerInteractionRefs peerRefs = new PanelFactory.PeerInteractionRefs();
        final AtomicInteger cloudSettingsCalls = new AtomicInteger();
        final PluginManager manager = new PluginManager(msg -> { });
        final PluginContext context = new PluginManagerTest.NoopContext() {
            @Override
            public void showCloudSettings() {
                cloudSettingsCalls.incrementAndGet();
            }
        };
        final PluginTabs tabs;

        Fixture() {
            List<PluginTabs.Entry> entries = new ArrayList<>(manager.createTabs(context));
            // #1368 排程是獨立外掛；核心測試裡沒有它，用主程式補上的提示頁佔住同一個位置。
            entries.add(MissingFeaturePanel.entry(PluginIds.SCHEDULE));
            // 好友與傳檔分頁內容由主程式組（外掛只負責把它放進分頁）
            entries.add(new PluginTabs.Entry(PluginIds.PEER_TRANSFER, PanelFactory.PEER_TAB_LABEL,
                    "查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態", TabOrder.PEER_TRANSFER, true,
                    com.example.ui.PeerTabPanel.build(peerRefs, context::showCloudSettings)));
            entries.add(new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定",
                    "雲端連線與中繼、外觀偏好、版本與程式更新", TabOrder.SETTINGS, false, new JLabel("s")));
            entries.add(new PluginTabs.Entry(PluginTabs.LOG_ID, "系統日誌",
                    "查看與清除系統日誌", TabOrder.LOG, true, new JLabel("l")));
            tabs = PluginTabs.of(entries);
        }
    }
}
