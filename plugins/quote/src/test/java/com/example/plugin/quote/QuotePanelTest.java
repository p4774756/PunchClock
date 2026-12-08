package com.example.plugin.quote;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 自選清單、代號自動判斷上市／上櫃、K 線切換；用假來源，不連網。 */
public class QuotePanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void watchlistPersistsAndMoves() {
        AtomicReference<String> store = new AtomicReference<>("2330.TW\nAAPL\n\nAAPL\n");
        Watchlist w = new Watchlist(store::get, store::set);
        assertEquals(java.util.Arrays.asList("2330.TW", "AAPL"), w.list());
        assertTrue(w.add("6488.TWO"));
        assertFalse(w.add("AAPL"));
        assertEquals(0, w.move("AAPL", -1));
        assertEquals("AAPL\n2330.TW\n6488.TWO", store.get());
        w.remove("2330.TW");
        assertEquals(java.util.Arrays.asList("AAPL", "6488.TWO"), new Watchlist(store::get, store::set).list());
        assertEquals(0, w.move("AAPL", -1));
    }

    @Test
    public void addFallsBackToOtcAndShowsColours() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, () -> 0L);
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("6488");
                panel.addSymbol();
            });
            waitUntil(() -> panel.rowCountForTest() == 1);
            assertEquals("6488.TWO", store.get());
            assertTrue(src.calls.contains("6488.TW@5d"));
            assertTrue(src.calls.contains("6488.TWO@5d"));
            assertEquals("6488", panel.valueForTest(0, 0));
            assertEquals("GLOBALWAFERS CO LTD", panel.valueForTest(0, 1));
            assertEquals("541.00", panel.valueForTest(0, 2));

            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("2330");
                panel.addSymbol();
            });
            waitUntil(() -> panel.rowCountForTest() == 2);
            assertEquals("-10.00", panel.valueForTest(1, 3));
            assertEquals("-0.47%", panel.valueForTest(1, 4));

            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("ZZZZ");
                panel.addSymbol();
            });
            waitUntil(() -> panel.statusForTest().contains("查無此代號"));
            assertEquals(2, panel.rowCountForTest());

            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("台積電");
                panel.addSymbol();
            });
            assertTrue(panel.statusForTest().contains("看不懂"));

            // K 線：日線用 1y 日 K；切週線改抓 5y 再合併
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            waitUntil(() -> panel.chartForTest().candleCountForTest() > 0);
            assertTrue(src.calls.contains("2330.TW@1y"));
            SwingUtilities.invokeAndWait(() -> panel.setPeriodForTest(Candles.Period.WEEK));
            waitUntil(() -> src.calls.contains("2330.TW@5y") && panel.chartForTest().candleCountForTest() > 0);
        } finally {
            panel.stop();
        }
    }

    @Test
    public void offlineIsQuietAndDoesNotPollWhenHidden() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("AAPL", "aapl-5d.json");
        src.offline = true;
        AtomicReference<String> store = new AtomicReference<>("AAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, () -> 0L);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            waitUntil(() -> panel.statusForTest().contains("行情來源暫時無法連線"));
            assertEquals("行情來源暫時無法連線", panel.valueForTest(0, 1));
            // 沒顯示在畫面上：不會排下一次輪詢
            assertFalse(panel.timerRunningForTest());
        } finally {
            panel.stop();
        }
    }

    @Test
    public void textHelpers() {
        assertEquals("+1.50", QuotePanel.changeText(1.5));
        assertEquals("-2.00", QuotePanel.changeText(-2));
        assertEquals("0.00", QuotePanel.changeText(0));
        assertEquals("—", QuotePanel.changeText(Double.NaN));
        assertEquals("+3.21%", QuotePanel.percentText(3.2104));
        assertEquals(1, QuotePanel.direction(0.01));
        assertEquals(-1, QuotePanel.direction(-0.01));
        assertEquals(0, QuotePanel.direction(Double.NaN));
        assertEquals("3.85 億", KLineChart.volumeText(385_000_000L));
        assertEquals("3,847 萬", KLineChart.volumeText(38_474_708L));
        assertEquals("999", KLineChart.volumeText(999));
    }

    static void waitUntil(Check c) throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            AtomicReference<Boolean> ok = new AtomicReference<>(false);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ok.set(c.ok());
                } catch (Exception e) {
                    ok.set(false);
                }
            });
            if (ok.get()) {
                return;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("timeout");
    }

    interface Check {
        boolean ok() throws Exception;
    }
}
