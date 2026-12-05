package com.example.plugin.peers;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Dimension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1282 直傳進度文字：已傳／總大小、速率、剩餘時間，與確認卡收合。 */
public class TransferStatsTest {

    @Test
    public void formatsRateAndEta() {
        assertEquals("", TransferStats.formatRate(0));
        assertEquals("512 B/s", TransferStats.formatRate(512));
        assertEquals("1.5 KB/s", TransferStats.formatRate(1536));
        assertEquals("4.2 MB/s", TransferStats.formatRate(4.2 * 1024 * 1024));
        assertEquals("55 秒", TransferStats.formatEta(55));
        assertEquals("1 分 5 秒", TransferStats.formatEta(65));
        assertEquals("2 時 3 分", TransferStats.formatEta(2 * 3600 + 3 * 60 + 9));
        assertEquals("1 秒", TransferStats.formatEta(0));
    }

    @Test
    public void rateIsAveragedOverTheRecentWindow() {
        TransferStats s = new TransferStats();
        assertEquals(0d, s.record(0, 1_000), 0.0001);
        assertEquals("樣本太短先不顯示速率", 0d, s.record(100, 1_200), 0.0001);
        double r = s.record(4_200_000, 2_000);
        assertEquals(4_200_000d, r, 1d);
        // 超過視窗的舊樣本會被丟掉，速率跟著最近的傳輸走
        s.record(4_200_000, 9_000);
        double slow = s.record(4_200_000 + 1_000_000, 10_000);
        assertTrue(slow < 1_500_000d);
        s.reset();
        assertEquals(0d, s.rate(), 0d);
    }

    @Test
    public void statusLineMatchesTheIssueExample() {
        long total = (long) (243.2 * 1024 * 1024);
        long done = (long) (12.1 * 1024 * 1024);
        double rate = 4.2 * 1024 * 1024;
        String line = TransferStats.statusLine(false, done, total, rate);
        assertTrue(line, line.startsWith("接收中 4% · 12.1 MB / 243.2 MB · 4.2 MB/s · 剩約 "));
        assertTrue(line.endsWith("秒") || line.contains("分"));
        assertTrue(TransferStats.statusLine(true, 1, 2, 0).startsWith("傳送中 50%"));
        assertEquals("計算速度中…", TransferStats.tail(1, 2, 0));
    }

    @Test
    public void cardShowsSizeSpeedAndEtaAndWrapsInNarrowWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatTranscript transcript = new PeerChatTranscript("alice", "SansSerif", 13);
            transcript.setSize(340, 520);
            PeerChatRelayCard card = transcript.addRelayCard();
            card.showInboundTransfer("big.zip", "243.2 MB");
            long total = 243L * 1024 * 1024;
            card.setProgress(0, total, false);
            card.setProgress(12L * 1024 * 1024, total, false);
            String text = card.statusTextForTest();
            assertTrue(text, text.contains("接收中 4%"));
            assertTrue(text, text.contains("12.0 MB / 243.0 MB"));
            transcript.doLayout();
            card.setSize(card.getPreferredSize());
            assertTrue("窄視窗內不撐寬", card.getPreferredSize().width <= 340);
        });
    }

    @Test
    public void collapseHidesTheOfferCardAndItsLine() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PeerChatTranscript transcript = new PeerChatTranscript("alice", "SansSerif", 13);
            transcript.setSize(360, 520);
            PeerChatRelayCard card = transcript.addRelayCard();
            card.showInboundOffer("bob", "a.zip", "1.0 MB", false, 180_000L, () -> { }, () -> { });
            assertTrue(card.isVisible());
            card.collapse();
            assertFalse(card.isVisible());
            assertFalse(card.getParent().isVisible());
            Dimension d = card.getPreferredSize();
            assertTrue(d.height > 0);
        });
    }
}
