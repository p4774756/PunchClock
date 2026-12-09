package com.example.plugin.quote;

import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1565 時間欄標籤：盤中只給「還在進行中的交易時段」的資料，過期資料一律寫日期＋收盤。 */
public class SessionLabelTest {

    static long tpe(int month, int day, int h, int m) {
        return LocalDateTime.of(2026, month, day, h, m).toEpochSecond(ZoneOffset.ofHours(8));
    }

    /** 台股：regular 時段是「現在這一場」（開盤日 month/day 09:00–13:30），marketTime 為資料自己的成交時間。 */
    static ChartData tw(int sessionMonth, int sessionDay, long marketTime) {
        return new ChartData("2327.TW", "x", "TWD", 358, 360.5, marketTime, 28800,
                tpe(sessionMonth, sessionDay, 9, 0), tpe(sessionMonth, sessionDay, 13, 30), new ArrayList<Candle>());
    }

    @Test
    public void yesterdaysCloseDuringTodaysSessionIsNotIntraday() {
        // 使用者實際遇到的：12/09 09:11，資料是 12/08 13:30
        ChartData d = tw(12, 9, tpe(12, 8, 13, 30));
        long now = tpe(12, 9, 9, 11);
        assertTrue("交易時段仍在進行，輪詢要繼續", d.isOpen(now));
        assertFalse(d.isIntraday(now));
        assertEquals("12/08 13:30 收盤", QuotePanel.timeText(d, now));
    }

    @Test
    public void todaysDataInsideSessionIsIntraday() {
        ChartData d = tw(12, 9, tpe(12, 9, 9, 3));
        long now = tpe(12, 9, 9, 25);
        assertTrue(d.isIntraday(now));
        assertEquals("盤中 09:03", QuotePanel.timeText(d, now));
        // 午盤
        ChartData noon = tw(12, 9, tpe(12, 9, 12, 59));
        assertEquals("盤中 12:59", QuotePanel.timeText(noon, tpe(12, 9, 13, 10)));
    }

    @Test
    public void afterCloseIsCloseWithDate() {
        ChartData d = tw(12, 9, tpe(12, 9, 13, 30));
        assertFalse(d.isIntraday(tpe(12, 9, 13, 31)));
        assertEquals("12/09 13:30 收盤", QuotePanel.timeText(d, tpe(12, 9, 14, 0)));
        assertEquals("12/09 13:30 收盤", QuotePanel.timeText(d, tpe(12, 9, 21, 0)));
        // 收盤集合競價的最後一筆略晚於 13:30，仍屬當天時段的資料
        ChartData late = tw(12, 9, tpe(12, 9, 13, 33));
        assertEquals("12/09 13:33 收盤", QuotePanel.timeText(late, tpe(12, 9, 13, 40)));
    }

    @Test
    public void weekendShowsFridayClose() {
        // 週六：Yahoo 的 currentTradingPeriod 是下週一，資料是週五收盤
        ChartData d = tw(12, 7, tpe(12, 4, 13, 30));
        long saturday = tpe(12, 5, 10, 0);
        assertFalse(d.isOpen(saturday));
        assertFalse(d.isIntraday(saturday));
        assertEquals("12/04 13:30 收盤", QuotePanel.timeText(d, saturday));
        // 週一開盤前
        assertEquals("12/04 13:30 收盤", QuotePanel.timeText(d, tpe(12, 7, 8, 30)));
        // 週一 09:05：週五資料仍是收盤
        assertEquals("12/04 13:30 收盤", QuotePanel.timeText(d, tpe(12, 7, 9, 5)));
    }

    @Test
    public void missingSessionOrTimeFallsBackToClose() {
        ChartData noSession = new ChartData("^GSPC", "x", "USD", 1, 1, tpe(12, 8, 13, 30), 28800, 0, 0,
                new ArrayList<Candle>());
        assertFalse(noSession.isIntraday(tpe(12, 8, 13, 31)));
        assertEquals("12/08 13:30 收盤", QuotePanel.timeText(noSession, tpe(12, 9, 9, 0)));
        ChartData noTime = new ChartData("X", "x", "USD", 1, 1, 0, 28800, 1, 2, new ArrayList<Candle>());
        assertEquals("", QuotePanel.timeText(noTime, 5));
        assertEquals("", QuotePanel.timeText(null, 5));
    }

    @Test
    public void usSessionUsesItsOwnOffsetAndDay() {
        // 美東 UTC-5：09:30–16:00，資料是前一天收盤，現在是今天 10:00（美東）
        int off = -5 * 3600;
        long open = LocalDateTime.of(2026, 12, 9, 9, 30).toEpochSecond(ZoneOffset.ofTotalSeconds(off));
        long close = LocalDateTime.of(2026, 12, 9, 16, 0).toEpochSecond(ZoneOffset.ofTotalSeconds(off));
        long yClose = LocalDateTime.of(2026, 12, 8, 16, 0).toEpochSecond(ZoneOffset.ofTotalSeconds(off));
        long now = LocalDateTime.of(2026, 12, 9, 10, 0).toEpochSecond(ZoneOffset.ofTotalSeconds(off));
        ChartData stale = new ChartData("AAPL", "x", "USD", 1, 1, yClose, off, open, close, new ArrayList<Candle>());
        assertEquals("12/08 16:00 收盤", QuotePanel.timeText(stale, now));
        long t = LocalDateTime.of(2026, 12, 9, 9, 45).toEpochSecond(ZoneOffset.ofTotalSeconds(off));
        ChartData live = new ChartData("AAPL", "x", "USD", 1, 1, t, off, open, close, new ArrayList<Candle>());
        assertEquals("盤中 09:45", QuotePanel.timeText(live, now));
    }

    @Test
    public void statusLineDoesNotClaimLiveForStaleData() throws Exception {
        // 用假來源跑一次面板：開盤中但 Yahoo 還沒有當天資料
        long now = tpe(12, 9, 9, 11);
        ChartData stale = tw(12, 9, tpe(12, 8, 13, 30));
        QuoteSource src = (s, r) -> stale;
        java.util.concurrent.atomic.AtomicReference<String> store = new java.util.concurrent.atomic.AtomicReference<>("2327.TW");
        QuotePanel p = new QuotePanel(new Watchlist(store::get, store::set), src, () -> now);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> p.statusForTest().startsWith("更新於"));
            List<String> bad = new ArrayList<>();
            if (p.statusForTest().contains("盤中")) {
                bad.add(p.statusForTest());
            }
            assertTrue(bad.toString(), bad.isEmpty());
            assertTrue(p.statusForTest(), p.statusForTest().contains("資料可能延遲"));
            assertEquals("12/08 13:30 收盤", p.valueForTest(0, 5));
        } finally {
            p.stop();
        }
    }
}
