package com.example.plugin.peers;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OutboundRelayFailureLabelTest {

    @Test
    public void mapsDeclinedAndRecipientCancelledMessages() {
        assertEquals("對方拒絕接收", FriendsController.outboundRelayFailureLabel(
                "[失敗] [檔案] 直傳「a.txt」失敗：對方拒絕接收"));
        assertEquals("對方已取消接收", FriendsController.outboundRelayFailureLabel(
                "[失敗] [檔案] 直傳「a.txt」失敗：對方已取消接收"));
    }
}