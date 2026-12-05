package com.example.plugin.peers;

import com.example.plugin.PluginContext;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerFeature;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.model.CheckInTask;
import com.example.service.UpdateNotice;
import com.example.ui.PanelFactory;
import com.example.ui.hud.AnimeShell;
import org.junit.After;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Image;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1368 好友與傳檔外掛：放出主程式組好的分頁、登記傳檔與內網功能、停止時取消登記。 */
public class PeerTransferPluginTest {

    private final List<String> logs = new ArrayList<>();

    @After
    public void reset() {
        CoreServices.resetForTests();
    }

    private PluginContext context() {
        return new PluginContext() {
            @Override
            public java.awt.Window owner() {
                return null;
            }

            @Override
            public void log(String message) {
                logs.add(message);
            }

            @Override
            public void showTab(String tabId) {
            }

            @Override
            public void showCloudSettings() {
            }
        };
    }

    /** 假的主程式服務；cloudChecked 預設沒勾，所以外掛不該去連任何東西。 */
    private final class FakeHost implements PeerHost {
        final PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        final CloudConfig config = new CloudConfig();
        boolean cloudChecked;
        boolean relayActive;
        boolean relayStopped;
        boolean suppress;
        int saves;

        final HeartbeatService heartbeat = new HeartbeatService();

        @Override
        public PanelFactory.ServerConfigRefs serverRefs() {
            return refs;
        }

        @Override
        public HeartbeatService heartbeatService() {
            return heartbeat;
        }

        @Override
        public JFrame window() {
            return null;
        }

        @Override
        public CloudConfig config() {
            return config;
        }

        @Override
        public void saveConfig() {
            saves++;
        }

        @Override
        public boolean suppressConfigSave() {
            return suppress;
        }

        @Override
        public void suppressConfigSave(boolean value) {
            suppress = value;
        }

        @Override
        public java.nio.file.Path configPath() {
            return java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "peer-plugin-test-config.json");
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public boolean cloudChecked() {
            return cloudChecked;
        }

        @Override
        public boolean relayActive() {
            return relayActive;
        }

        @Override
        public void stopRelay() {
            relayStopped = true;
        }

        @Override
        public void log(String line) {
            logs.add(line);
        }

        @Override
        public AnimeShell shell() {
            return null;
        }

        @Override
        public void refreshStatusBar() {
        }

        @Override
        public void showQuietNotice(String text) {
        }

        @Override
        public void setTitleClientId(String clientId) {
        }

        @Override
        public Supplier<List<CheckInTask>> tasks() {
            return List::of;
        }

        @Override
        public void serverUpdateNotice(UpdateNotice notice) {
        }

        @Override
        public Image appIcon() {
            return null;
        }

        @Override
        public List<Image> baseIcons() {
            return List.of();
        }

        @Override
        public void setFrameIcons(List<Image> icons) {
        }
    }

    @Test
    public void buildsItsOwnPanelAndRegistersFeature() throws Exception {
        FakeHost host = new FakeHost();
        CoreServices.registerPeerHost(host);
        PeerTransferPlugin plugin = new PeerTransferPlugin();
        assertTrue("好友表格撐滿高度", plugin.fillsHeight());
        SwingUtilities.invokeAndWait(() -> {
            JComponent panel = plugin.createPanel(context());
            assertNotNull("外掛自己組好友分頁", panel);
            plugin.onStart(context());
            PeerFeature feature = CoreServices.peerFeature();
            assertNotNull(feature);
            assertFalse("心跳在主程式，沒啟動就不連", host.heartbeat.active());
            feature.connectionChanged();
            assertEquals(PeerFeature.HomeFriends.NONE.onlineCount, feature.homeSummary().onlineCount);
            assertFalse("沒有好友時不開聊天", feature.openRecentFriend());
            assertFalse(feature.transferBusy());
            CloudConfig config = new CloudConfig();
            config.lanHubPort = 18000;
            config.lanHubToken = "abcdefgh1234";
            config.clientId = "tester";
            config.favoritePeers = new ArrayList<>(List.of("friend-a"));
            config.statusText = "開會中";
            feature.applyConfig(config);
            assertEquals("tester", plugin.displayedClientIdForTests());
            CloudConfig out = new CloudConfig();
            feature.captureConfig(out);
            assertFalse("沒有設定欄位時不會自己開伺服器", out.lanHubEnabled);
            assertEquals("abcdefgh1234", out.lanHubToken);
            assertEquals(List.of("friend-a"), out.favoritePeers);
            assertEquals("開會中", out.statusText);
            feature.stopLanForRelay();
            feature.shutdown();
            plugin.onStop();
        });
        assertNull(CoreServices.peerFeature());
        assertFalse(plugin.lanHubServiceForTests().isRunning());
    }

    @Test
    public void withoutHostItSkipsQuietly() throws Exception {
        PeerTransferPlugin plugin = new PeerTransferPlugin();
        SwingUtilities.invokeAndWait(() -> {
            assertNull(plugin.createPanel(context()));
            plugin.onStart(context());
            plugin.onStop();
        });
        assertNull(CoreServices.peerFeature());
        assertTrue(logs.stream().anyMatch(l -> l.contains("略過")));
    }
}
