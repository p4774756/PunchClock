package com.example.plugin.peers;

import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.swing.JCheckBox;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Container;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1298：好友分頁未連線引導、設定文案白話化。 */
public class Issue1298OnboardingTest {

    @Test
    public void peerPanelHasHiddenOfflineGuideAndConnectionButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            PeerPanelFactory.createPeerInteractionPanel(refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            assertNotNull(refs.peerOfflineGuideLabel);
            assertTrue(refs.peerOfflineGuideLabel.getText().contains(PanelFactory.PEER_OFFLINE_GUIDE));
            assertTrue(refs.peerOfflineGuideLabel.getText().contains("未連線不影響本機工具與離線魚缸"));
            assertEquals("前往連線設定", refs.openCloudSettingsButton.getText());
            assertTrue(refs.openCloudSettingsButton.getToolTipText().contains("進階連線"));
            assertFalse(refs.peerOfflineGuideLabel.isVisible());
            assertFalse(refs.openCloudSettingsButton.isVisible());
            Container guideParent = refs.peerOfflineGuideLabel.getParent();
            assertSame(guideParent, refs.openCloudSettingsButton.getParent());
        });
    }

    @Test
    public void settingsUsePlainLanguageLabels() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(refs, UiFonts.chinesePlain(13),
                    UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            JCheckBox enable = refs.enableServerCheckBox;
            assertEquals("啟用連線（選用）", enable.getText());
            assertTrue(enable.getToolTipText().startsWith("選用"));
            assertEquals("信任所有 SSL（僅本機除錯用）", refs.trustAllSslCheckBox.getText());
            assertTrue(refs.relayEnabledCheckBox.getToolTipText().contains("一般不用動"));
            assertEquals("進階連線", tabs.getTitleAt(PanelFactory.SETTINGS_CONNECTION_TAB));
        });
    }
}
