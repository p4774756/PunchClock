package com.example.plugin.peers;

import com.example.plugin.PluginContext;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerFeature;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.ui.PanelFactory;
import org.junit.After;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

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

    @Test
    public void exposesCorePanelAndRegistersFeature() throws Exception {
        JPanel panel = new JPanel();
        PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
        CoreServices.registerPeerHost(new PeerHost() {
            @Override
            public JComponent peerPanel() {
                return panel;
            }

            @Override
            public PanelFactory.ServerConfigRefs serverRefs() {
                return refs;
            }

            @Override
            public void saveConfig() {
            }

            @Override
            public boolean relayActive() {
                return false;
            }

            @Override
            public void stopRelay() {
            }

            @Override
            public void log(String line) {
                logs.add(line);
            }
        });
        PeerTransferPlugin plugin = new PeerTransferPlugin();
        assertTrue("好友表格撐滿高度", plugin.fillsHeight());
        SwingUtilities.invokeAndWait(() -> {
            assertSame(panel, plugin.createPanel(context()));
            plugin.onStart(context());
            PeerFeature feature = CoreServices.peerFeature();
            assertNotNull(feature);
            CloudConfig config = new CloudConfig();
            config.lanHubPort = 18000;
            config.lanHubToken = "abcdefgh1234";
            feature.applyLanConfig(config);
            CloudConfig out = new CloudConfig();
            feature.captureLanConfig(out);
            assertFalse("沒有設定欄位時不會自己開伺服器", out.lanHubEnabled);
            assertEquals("abcdefgh1234", out.lanHubToken);
            feature.stopLanForRelay();
            plugin.onStop();
        });
        assertNull(CoreServices.peerFeature());
        assertFalse(plugin.lanHubServiceForTests().isRunning());
    }

    @Test
    public void withoutHostItStaysQuiet() throws Exception {
        PeerTransferPlugin plugin = new PeerTransferPlugin();
        SwingUtilities.invokeAndWait(() -> {
            assertNull(plugin.createPanel(context()));
            plugin.onStart(context());
            plugin.onStop();
        });
        assertNull(CoreServices.peerFeature());
        assertTrue(logs.toString(), logs.stream().anyMatch(l -> l.contains("略過")));
    }
}
