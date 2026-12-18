package com.example.plugin.peers;

import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.UiTheme;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Font;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * 好友聊天／直傳畫面的文字對比：BBS 深黑底上不可再有深藍、深灰等看不清的字（WCAG 對比至少 4.5:1）。
 * 測試 JVM 預設就是 BBS 深黑主題。
 */
public class PeerContrastAuditTest {

    private static final double MIN_CONTRAST = 4.5;

    static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < v.length; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    static void assertReadable(String what, Color fg, Color bg) {
        double ratio = contrast(fg, bg);
        assertTrue(what + " 對比只有 " + String.format("%.2f", ratio) + ":1，應至少 " + MIN_CONTRAST + ":1",
                ratio >= MIN_CONTRAST);
    }

    @Test
    public void countdownIsBrightAndReadableOnCard() throws Exception {
        assertTrue("預設應為 BBS 深黑主題", UiTheme.bbs());
        Color card = ClassicBevel.FACE;
        assertNotEquals("倒數不可再用深藍 LAVENDER", CandyTheme.LAVENDER, PeerChatRelayCard.countdownColor(177_000L));
        assertEquals(UiTheme.BBS_CYAN, PeerChatRelayCard.countdownColor(177_000L));
        assertEquals(UiTheme.BBS_YELLOW, PeerChatRelayCard.countdownColor(20_000L));
        assertReadable("倒數（平常）", PeerChatRelayCard.countdownColor(177_000L), card);
        assertReadable("倒數（剩 30 秒內）", PeerChatRelayCard.countdownColor(20_000L), card);

        SwingUtilities.invokeAndWait(() -> {
            PeerChatRelayCard offer = new PeerChatRelayCard(new Font("SansSerif", Font.PLAIN, 13));
            offer.showInboundOffer("言承旭", "notes.pdf", "12 KB", false, 177_000L, () -> {
            }, () -> {
            });
            assertEquals(PeerChatRelayCard.COUNTDOWN_INK, offer.countdownForegroundForTest());
            offer.setOfferClosed("已關閉");

            PeerChatRelayCard late = new PeerChatRelayCard(new Font("SansSerif", Font.PLAIN, 13));
            late.showInboundOffer("言承旭", "notes.pdf", "12 KB", false, 20_000L, () -> {
            }, () -> {
            });
            assertEquals(PeerChatRelayCard.COUNTDOWN_LOW_INK, late.countdownForegroundForTest());
            late.setOfferClosed("已關閉");
        });
    }

    @Test
    public void friendListStatusTextReadableOnDarkRows() {
        assertReadable("好友表未選取列狀態字", PeerFriendNameCell.STATUS_MUTED, CandyTheme.ROW);
        assertReadable("好友表未選取列狀態字（交替列）", PeerFriendNameCell.STATUS_MUTED, CandyTheme.ROW_ALT);
    }

    @Test
    public void chatOnlineStatusReadable() {
        assertReadable("聊天視窗「在線」", PeerChatWindow.ONLINE_STATUS_INK, CandyTheme.NIGHT);
    }

    @Test
    public void transferDialogFriendRowsReadable() {
        assertReadable("傳檔視窗好友名稱", CandyTheme.INK, FriendListItem.IDLE);
        assertReadable("傳檔視窗選取好友名稱", CandyTheme.INK, FriendListItem.SELECTED_FILL);
        assertReadable("傳檔視窗在線狀態", FriendListItem.STATUS_ONLINE, FriendListItem.IDLE);
        assertReadable("傳檔視窗選取列在線狀態", FriendListItem.STATUS_ONLINE, FriendListItem.SELECTED_FILL);
        assertReadable("傳檔視窗離線好友名稱", CandyTheme.MUTED, FriendListItem.OFFLINE_FILL);
        assertReadable("傳檔視窗收件人在線狀態", FriendListItem.STATUS_ONLINE, CandyTheme.NIGHT);
        assertReadable("傳檔視窗提示字", FileTransferDialog.HINT_INK, CandyTheme.FIELD);
    }

    @Test
    public void oldDarkColorsWereIndeedUnreadable() {
        // 記錄修正前的問題：深藍倒數、近黑狀態字在深色底上都遠低於 4.5:1。
        assertTrue(contrast(UiTheme.BBS_BLUE, ClassicBevel.FACE) < 2.0);
        assertTrue(contrast(new Color(0x20, 0x20, 0x20), CandyTheme.ROW) < 1.5);
    }
}
