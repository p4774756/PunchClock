package com.example.plugin.peers;

import com.example.PeerFileRules;
import org.junit.Test;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 同事直傳：聊天視窗晚開時，接收倒數要扣掉等待期間已過的時間。 */
public class RelayOfferCountdownTest {

    private static final long TIMEOUT = PeerFileRules.RELAY_ACCEPT_TIMEOUT_MS;

    @Test
    public void remainingTimeDeductsDelayBeforeWindowOpened() {
        long received = 1_000_000L;
        assertEquals(TIMEOUT, FriendsController.remainingRelayAcceptMs(received, received));
        assertEquals(TIMEOUT - 90_000L, FriendsController.remainingRelayAcceptMs(received, received + 90_000L));
        assertEquals(0L, FriendsController.remainingRelayAcceptMs(received, received + TIMEOUT));
        assertTrue(FriendsController.remainingRelayAcceptMs(received, received + TIMEOUT + 5_000L) < 0L);
    }

    @Test
    public void delayedOpenStartsCountdownFromRemainingTime() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            long received = 5_000_000L;
            long remaining = FriendsController.remainingRelayAcceptMs(received, received + 90_000L);
            PeerChatRelayCard card = new PeerChatRelayCard(new Font("SansSerif", Font.PLAIN, 13));
            card.showInboundOffer("alice", "notes.pdf", "12 KB", false, remaining, () -> {
            }, () -> {
            });
            assertEquals("1:30", card.countdownTextForTest());
            assertNotNull(findButton(card, "接收"));
            assertNotNull(findButton(card, "拒收"));
            assertTrue(card.countdownActiveForTest());
            card.setOfferClosed("已關閉");
        });
    }

    @Test
    public void immediateOpenStillStartsFromThreeMinutes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            long received = 5_000_000L;
            long remaining = FriendsController.remainingRelayAcceptMs(received, received);
            PeerChatRelayCard card = new PeerChatRelayCard(new Font("SansSerif", Font.PLAIN, 13));
            card.showInboundOffer("alice", "notes.pdf", "12 KB", false, remaining, () -> {
            }, () -> {
            });
            assertEquals("3:00", card.countdownTextForTest());
            assertNotNull(findButton(card, "接收"));
            assertNotNull(findButton(card, "拒收"));
            assertTrue(card.countdownActiveForTest());
            card.setOfferClosed("已關閉");
        });
    }

    @Test
    public void expiredPendingOfferShowsExpiredWithoutButtons() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            long received = 5_000_000L;
            long remaining = FriendsController.remainingRelayAcceptMs(received, received + TIMEOUT + 1_000L);
            assertTrue(remaining < 0L);
            PeerChatRelayCard card = new PeerChatRelayCard(new Font("SansSerif", Font.PLAIN, 13));
            card.showInboundOffer("alice", "notes.pdf", "12 KB", false, remaining, () -> {
            }, () -> {
            });
            assertEquals("已逾時（視為拒收）", card.statusTextForTest());
            assertNull("逾時後不應有接收按鈕", findButton(card, "接收"));
            assertNull("逾時後不應有拒收按鈕", findButton(card, "拒收"));
            assertFalse(card.countdownActiveForTest());
        });
    }

    @Test
    public void countdownFormatRoundsUpToWholeSeconds() {
        assertEquals("3:00", PeerChatRelayCard.formatCountdown(TIMEOUT));
        assertEquals("1:30", PeerChatRelayCard.formatCountdown(90_000L));
        assertEquals("0:01", PeerChatRelayCard.formatCountdown(1L));
        assertEquals("0:00", PeerChatRelayCard.formatCountdown(-5L));
    }

    private static JButton findButton(Component root, String text) {
        if (root instanceof JButton && text.equals(((JButton) root).getText())) {
            return (JButton) root;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                JButton found = findButton(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
