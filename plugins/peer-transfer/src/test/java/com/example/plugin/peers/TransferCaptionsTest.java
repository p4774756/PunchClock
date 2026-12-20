package com.example.plugin.peers;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 直傳比較久時的「遊戲讀條＋吐槽」小語：5 秒門檻、三段進度、30 秒彩蛋、輪播不重複。 */
public class TransferCaptionsTest {

    @Test
    public void hiddenBeforeFiveSeconds() {
        TransferCaptions.Rotation r = new TransferCaptions.Rotation();
        assertEquals("", TransferCaptions.next(r, 0, 0));
        assertEquals("", TransferCaptions.next(r, 50, 4_999));
        assertFalse(TransferCaptions.next(r, 10, 5_000).isEmpty());
    }

    @Test
    public void stagesFollowPercent() {
        assertEquals("early", TransferCaptions.stage(-1));
        assertEquals("early", TransferCaptions.stage(0));
        assertEquals("early", TransferCaptions.stage(39));
        assertEquals("mid", TransferCaptions.stage(40));
        assertEquals("mid", TransferCaptions.stage(79));
        assertEquals("late", TransferCaptions.stage(80));
        assertEquals("late", TransferCaptions.stage(99));

        TransferCaptions.Rotation r = new TransferCaptions.Rotation();
        assertTrue(TransferCaptions.EARLY.contains(TransferCaptions.next(r, 20, 6_000)));
        assertTrue(TransferCaptions.MID.contains(TransferCaptions.next(r, 55, 6_500)));
        assertTrue(TransferCaptions.LATE.contains(TransferCaptions.next(r, 90, 7_000)));
    }

    @Test
    public void sameSlotKeepsSameLineAndRotationDoesNotRepeatPrevious() {
        TransferCaptions.Rotation r = new TransferCaptions.Rotation();
        String first = TransferCaptions.next(r, 10, 5_000);
        assertEquals(first, TransferCaptions.next(r, 12, 8_000));
        assertEquals(first, TransferCaptions.next(r, 15, 13_999));
        String prev = first;
        List<String> seen = new ArrayList<>();
        seen.add(first);
        for (long t = 14_000; t < 120_000; t += 500) {
            String cur = TransferCaptions.next(r, 20, t);
            if (!cur.equals(prev)) {
                prev = cur;
                seen.add(cur);
            }
        }
        assertTrue(seen.containsAll(TransferCaptions.EARLY));
        assertTrue("滿 30 秒後應出現彩蛋", seen.stream().anyMatch(TransferCaptions.LONG::contains));
        TransferCaptions.Rotation r2 = new TransferCaptions.Rotation();
        for (long t = 5_000; t < 30_000; t += 250) {
            assertFalse("未滿 30 秒不出現彩蛋 @" + t, TransferCaptions.LONG.contains(TransferCaptions.next(r2, 20, t)));
        }
    }

    @Test
    public void longTransferMixesEasterEggsIntoEveryStage() {
        for (int p : new int[]{10, 50, 90}) {
            List<String> pool = TransferCaptions.pool(p, 30_000);
            assertTrue(pool.containsAll(TransferCaptions.LONG));
            assertFalse(TransferCaptions.pool(p, 29_999).containsAll(TransferCaptions.LONG));
        }
    }

    @Test
    public void cardShowsCaptionOnlyAfterFiveSecondsAndClearsWhenDone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatRelayCard card = new PeerChatRelayCard(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            card.showOutboundTransfer("big.zip", "500 MB");
            card.setProgress(10, 100, true);
            assertFalse("剛開始不顯示", card.captionVisibleForTest());
            card.updateCaption(4_000);
            assertFalse(card.captionVisibleForTest());
            card.updateCaption(6_000);
            assertTrue(card.captionVisibleForTest());
            assertTrue(TransferCaptions.EARLY.contains(card.captionTextForTest()));
            assertTrue("進度文字仍在", card.statusTextForTest().contains("10%"));
            card.setProgress(85, 100, true);
            card.updateCaption(7_000);
            assertTrue(TransferCaptions.LATE.contains(card.captionTextForTest()));
            card.finishSuccess(true, "big.zip");
        });
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    public void cardClearsCaptionOnSuccessFailureAndCancel() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            final int m = mode;
            final PeerChatRelayCard[] holder = new PeerChatRelayCard[1];
            SwingUtilities.invokeAndWait(() -> {
                PeerChatRelayCard card = new PeerChatRelayCard(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
                holder[0] = card;
                card.showInboundTransfer("big.zip", "500 MB");
                card.setProgress(50, 100, false);
                card.updateCaption(35_000);
                assertTrue(card.captionVisibleForTest());
                assertTrue(card.captionTimerRunningForTest());
                if (m == 0) {
                    card.showSaved(null);
                } else if (m == 1) {
                    card.finishFailure("直傳失敗");
                } else {
                    card.finishCancelled();
                }
            });
            SwingUtilities.invokeAndWait(() -> { });
            SwingUtilities.invokeAndWait(() -> {
                assertFalse("結束後收起小語 mode=" + m, holder[0].captionVisibleForTest());
                assertFalse("結束後停止計時 mode=" + m, holder[0].captionTimerRunningForTest());
            });
        }
    }
}
