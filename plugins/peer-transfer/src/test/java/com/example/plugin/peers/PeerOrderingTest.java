package com.example.plugin.peers;

import com.example.plugin.peers.HeartbeatService.PeerInfo;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;

public class PeerOrderingTest {

    @Test
    public void offlinePeersSortBelowOnline() {
        List<PeerInfo> peers = Arrays.asList(
                peer("AA123", "OFFLINE"),
                peer("John Wick", "ONLINE"),
                peer("yes123", "ONLINE"),
                peer("yes123asus", "OFFLINE"),
                peer("筆電", "OFFLINE"));
        Set<String> favorites = new HashSet<>();
        favorites.add("John Wick");
        favorites.add("筆電");

        List<String> ids = PeerOrdering.orderPeers(peers, favorites).stream()
                .map(peer -> peer.clientId)
                .collect(Collectors.toList());

        assertEquals(Arrays.asList("John Wick", "yes123", "筆電", "AA123", "yes123asus"), ids);
    }

    private static PeerInfo peer(String clientId, String status) {
        return new PeerInfo(clientId, status, "4.0.0", 0, 0, "", "");
    }
}
