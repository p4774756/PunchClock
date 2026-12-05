package com.example.plugin.peers;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class PeerTabPanelTest {

    @Test
    public void tabBuildsItsPanelIntoTheRefs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            PeerTabPanel.build(refs, () -> { });
            assertNotNull(refs.peerTable);
            assertNotNull(refs.openChatButton);
        });
    }

    @Test
    public void openingCloudSettingsFromPeerTabUsesTheCallback() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicInteger calls = new AtomicInteger();
            PeerPanelFactory.PeerInteractionRefs refs = new PeerPanelFactory.PeerInteractionRefs();
            PeerTabPanel.build(refs, calls::incrementAndGet);
            assertNotNull(refs.openCloudSettingsButton);
            refs.openCloudSettingsButton.doClick();
            assertEquals(1, calls.get());
        });
    }
}
