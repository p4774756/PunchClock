package com.example.plugin.peers;

import com.example.plugin.PluginContext;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.model.CheckInTask;
import com.example.service.UpdateNotice;
import com.example.ui.PanelFactory;
import com.example.ui.hud.AnimeShell;
import org.junit.After;
import org.junit.Test;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.Image;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 外掛停止（含免重啟熱更新卸載）時，要停掉內網狀態計時器並拆掉掛在主程式設定元件上的監聽器。 */
public class PeerTransferPluginStopCleanupTest {

    @After
    public void reset() {
        CoreServices.resetForTests();
    }

    private static final class Host implements PeerHost {
        final PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        final CloudConfig config = new CloudConfig();
        final HeartbeatService heartbeat = new HeartbeatService();
        int saves;

        Host() {
            refs.lanHubEnabledCheckBox = new JCheckBox("啟用內網迷你伺服器");
            refs.lanHubPortSpinner = new JSpinner(new SpinnerNumberModel(17380, 1024, 65535, 1));
            refs.lanHubCopyButton = new JButton("複製");
            refs.lanHubRegenerateButton = new JButton("重新產生");
            refs.lanHubRegenerateConfirmButton = new JButton("確認");
            refs.lanHubRegenerateCancelButton = new JButton("取消");
        }

        int listenerCount() {
            return refs.lanHubEnabledCheckBox.getActionListeners().length
                    + refs.lanHubPortSpinner.getChangeListeners().length
                    + refs.lanHubCopyButton.getActionListeners().length
                    + refs.lanHubRegenerateButton.getActionListeners().length
                    + refs.lanHubRegenerateConfirmButton.getActionListeners().length
                    + refs.lanHubRegenerateCancelButton.getActionListeners().length;
        }

        @Override public PanelFactory.ServerConfigRefs serverRefs() { return refs; }
        @Override public HeartbeatService heartbeatService() { return heartbeat; }
        @Override public javax.swing.JFrame window() { return null; }
        @Override public CloudConfig config() { return config; }
        @Override public void saveConfig() { saves++; }
        @Override public boolean suppressConfigSave() { return false; }
        @Override public void suppressConfigSave(boolean value) { }
        @Override public java.nio.file.Path configPath() {
            return java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "peer-plugin-stop-test.json");
        }
        @Override public void showTab(String tabId) { }
        @Override public boolean cloudChecked() { return false; }
        @Override public boolean relayActive() { return false; }
        @Override public void stopRelay() { }
        @Override public void log(String line) { }
        @Override public AnimeShell shell() { return null; }
        @Override public void refreshStatusBar() { }
        @Override public void showQuietNotice(String text) { }
        @Override public void setTitleClientId(String clientId) { }
        @Override public Supplier<List<CheckInTask>> tasks() { return List::of; }
        @Override public void serverUpdateNotice(UpdateNotice notice) { }
        @Override public Image appIcon() { return null; }
        @Override public List<Image> baseIcons() { return List.of(); }
        @Override public void setFrameIcons(List<Image> icons) { }
    }

    private static PluginContext context() {
        return new PluginContext() {
            @Override public java.awt.Window owner() { return null; }
            @Override public void log(String message) { }
            @Override public void showTab(String tabId) { }
            @Override public void showCloudSettings() { }
        };
    }

    private static PeerTransferPlugin startPlugin(Host host) throws Exception {
        PeerTransferPlugin plugin = new PeerTransferPlugin();
        SwingUtilities.invokeAndWait(() -> {
            plugin.createPanel(context());
            plugin.onStart(context());
        });
        return plugin;
    }

    @Test
    public void onStopStopsStatusTimerAndDetachesSettingsListeners() throws Exception {
        Host host = new Host();
        CoreServices.registerPeerHost(host);
        int baseline = host.listenerCount();
        PeerTransferPlugin plugin = startPlugin(host);
        LanHubController lan = plugin.lanForTests();
        assertNotNull(lan);
        assertEquals("啟動後掛上 6 個監聽器", baseline + 6, host.listenerCount());
        SwingUtilities.invokeAndWait(lan::startStatusTimerForTests);
        assertTrue("狀態計時器應在跑", lan.statusTimerRunningForTests());

        SwingUtilities.invokeAndWait(plugin::onStop);
        assertFalse("onStop 應停掉狀態計時器", lan.statusTimerRunningForTests());
        assertEquals("onStop 應拆掉所有監聽器", baseline, host.listenerCount());
        assertEquals(0, lan.boundListenerCountForTests());
    }

    @Test
    public void reloadingAfterStopDoesNotDuplicateListenerInvocations() throws Exception {
        Host host = new Host();
        CoreServices.registerPeerHost(host);
        int baseline = host.listenerCount();

        PeerTransferPlugin first = startPlugin(host);
        SwingUtilities.invokeAndWait(first::onStop);

        PeerTransferPlugin second = startPlugin(host);
        assertEquals("重載後只剩新外掛的監聽器", baseline + 6, host.listenerCount());
        int savesBefore = host.saves;
        SwingUtilities.invokeAndWait(() -> host.refs.lanHubCopyButton.doClick());
        // 複製按鈕不存設定；改按「取消」確認列與勾選框來計算呼叫次數
        SwingUtilities.invokeAndWait(() -> host.refs.lanHubRegenerateCancelButton.doClick());
        SwingUtilities.invokeAndWait(() -> {
            host.refs.lanHubEnabledCheckBox.setSelected(true);
            host.refs.lanHubEnabledCheckBox.doClick();
        });
        assertEquals("勾選框切一次只應儲存一次設定", savesBefore + 1, host.saves);
        SwingUtilities.invokeAndWait(second::onStop);
        assertEquals(baseline, host.listenerCount());
        assertFalse(second.lanHubServiceForTests().isRunning());
    }

    @Test
    public void disablingLanHubKeepsListenersSoItCanBeEnabledAgain() throws Exception {
        Host host = new Host();
        CoreServices.registerPeerHost(host);
        PeerTransferPlugin plugin = startPlugin(host);
        LanHubController lan = plugin.lanForTests();
        SwingUtilities.invokeAndWait(lan::stop);
        assertEquals("使用者只是關閉內網伺服器時，監聽器要保留", 6, lan.boundListenerCountForTests());
        SwingUtilities.invokeAndWait(plugin::onStop);
    }
}
