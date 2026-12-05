package com.example.plugin.peers;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class QuietlyIgnoredPeerTextTest {

    @Test
    public void legacyPrefixIsSilentlyIgnored() {
        assertTrue(FriendsController.isQuietlyIgnoredPeerText("GAME|bj|v1|invite|room1|99"));
        assertTrue(FriendsController.isQuietlyIgnoredPeerText("GAME|bj|v1|accept|room1"));
        assertFalse(FriendsController.isQuietlyIgnoredPeerText("GAME|bj|v2|invite|room1|99"));
        assertFalse(FriendsController.isQuietlyIgnoredPeerText("午安"));
        assertFalse(FriendsController.isQuietlyIgnoredPeerText(null));
    }
}
