package com.example.plugin;

import com.example.plugin.builtin.PeerTransferPlugin;
import com.example.plugin.builtin.SchedulePlugin;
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

/** 內建外掛的分頁接線：順序、標題、提示與生命週期掛鉤必須與重構前完全一致。 */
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
            assertEquals("設定目標網址、時間，立即測試", tabs.getToolTipTextAt(0));
            assertEquals("雲端連線與中繼、外觀偏好、版本與程式更新", tabs.getToolTipTextAt(1));
            assertEquals("查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態", tabs.getToolTipTextAt(2));
            assertEquals("查看與清除系統日誌", tabs.getToolTipTextAt(3));

            // AnimeShell 的導覽用固定索引（排程 0、設定 1、好友 2、日誌 3）。
            assertEquals(0, f.tabs.indexOf(SchedulePlugin.ID));
            assertEquals(1, f.tabs.indexOf(PluginTabs.SETTINGS_ID));
            assertEquals(2, f.tabs.indexOf(PeerTransferPlugin.ID));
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
            assertNotNull(f.slotRefs.workIn);
            assertNotNull(f.slotRefs.executeNowButton);
            assertNotNull(f.historyRefs.historyList);
            assertEquals(1, f.bindCalls.get());
        });
    }

    @Test
    public void scheduleHooksRunOnStartAndStop() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            Fixture f = new Fixture();
            assertEquals(0, f.startCalls.get());
            f.manager.startAll(f.context);
            assertEquals(1, f.startCalls.get());
            assertEquals(0, f.stopCalls.get());
            f.manager.stopAll();
            assertEquals(1, f.stopCalls.get());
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
        final PanelFactory.SlotPanelRefs slotRefs = new PanelFactory.SlotPanelRefs();
        final PanelFactory.CheckInHistoryRefs historyRefs = new PanelFactory.CheckInHistoryRefs();
        final PanelFactory.PeerInteractionRefs peerRefs = new PanelFactory.PeerInteractionRefs();
        final AtomicInteger bindCalls = new AtomicInteger();
        final AtomicInteger startCalls = new AtomicInteger();
        final AtomicInteger stopCalls = new AtomicInteger();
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
            manager.register(new SchedulePlugin(slotRefs, historyRefs,
                    startCalls::incrementAndGet, stopCalls::incrementAndGet));
            manager.register(new PeerTransferPlugin(peerRefs, bindCalls::incrementAndGet));
            List<PluginTabs.Entry> entries = new ArrayList<>(manager.createTabs(context));
            entries.add(new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定",
                    "雲端連線與中繼、外觀偏好、版本與程式更新", TabOrder.SETTINGS, false, new JLabel("s")));
            entries.add(new PluginTabs.Entry(PluginTabs.LOG_ID, "系統日誌",
                    "查看與清除系統日誌", TabOrder.LOG, true, new JLabel("l")));
            tabs = PluginTabs.of(entries);
        }
    }
}
