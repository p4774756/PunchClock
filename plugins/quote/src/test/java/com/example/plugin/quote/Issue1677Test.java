package com.example.plugin.quote;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import static org.junit.Assert.assertEquals;

/** #1677 日股、韓股：日圓韓元整數不顯示 .00、名稱搜尋保留 .T／.KS／.KQ、表格顯示。 */
public class Issue1677Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void wholeYenAndWonHaveNoDecimals() {
        assertEquals("178,000", QuotePanel.priceText(178000, "KRW"));
        assertEquals("3,382", QuotePanel.priceText(3382, "JPY"));
        assertEquals("2,345.50", QuotePanel.priceText(2345.5, "JPY"));
        assertEquals("349.46", QuotePanel.priceText(349.46, "USD"));
        assertEquals("1,000.00", QuotePanel.priceText(1000, "TWD"));
        assertEquals("—", QuotePanel.priceText(Double.NaN, "KRW"));
        assertEquals("-12,300", QuotePanel.changeText(-12300, "KRW"));
        assertEquals("+102", QuotePanel.changeText(102, "JPY"));
        assertEquals("+0.50", QuotePanel.changeText(0.5, "JPY"));
        assertEquals("0", QuotePanel.changeText(0, "KRW"));
        assertEquals("-10.00", QuotePanel.changeText(-10, "TWD"));
        assertEquals("+1.50", QuotePanel.changeText(1.5));
    }

    @Test
    public void chartAxisDropsDecimalsForHugePrices() {
        assertEquals("178,000", KLineChart.priceFormat(178000).format(178000));
        assertEquals("3,382.0", KLineChart.priceFormat(3382).format(3382));
    }

    @Test
    public void remoteSearchKeepsJapanAndKoreaListings() {
        List<StockEntry> found = Arrays.asList(new StockEntry("7203.T", "Toyota Motor Corporation", "Tokyo"),
                new StockEntry("005930.KS", "Samsung Electronics", "KSE"),
                new StockEntry("247540.KQ", "EcoPro BM", "KOSDAQ"),
                new StockEntry("TM", "Toyota Motor Corporation", "NYSE"),
                new StockEntry("TOYOF", "Toyota OTC", "OTC"),
                new StockEntry("7203.F", "Toyota Frankfurt", "Frankfurt"));
        TwStockDirectory dir = new TwStockDirectory(null, u -> {
            throw new java.io.IOException("offline");
        }, () -> 0L, () -> DefaultNameSearch.class.getResourceAsStream(DefaultNameSearch.BUNDLED));
        List<StockEntry> out = DefaultNameSearch.filterRemote(found, dir);
        StringBuilder syms = new StringBuilder();
        for (StockEntry e : out) {
            syms.append(e.symbol).append(' ');
        }
        assertEquals("7203.T 005930.KS 247540.KQ TM TOYOF ", syms.toString());
    }

    @Test
    public void tableShowsSuffixAndWholeNumbers() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("7203.T", "toyota-5d.json")
                .put("005930.KS", "samsung-5d.json");
        AtomicReference<String> store = new AtomicReference<>("7203.T\n005930.KS");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, new Issue1556ShotsTest.ShotNames(),
                () -> 0L);
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "176,500".equals(panel.valueForTest(1, 2)));
            assertEquals("7203.T", panel.valueForTest(0, 0));
            assertEquals("3,382", panel.valueForTest(0, 2));
            assertEquals("+9", panel.valueForTest(0, 3));
            assertEquals("005930.KS", panel.valueForTest(1, 0));
            assertEquals("-10,400", panel.valueForTest(1, 3));
        } finally {
            panel.stop();
        }
    }
}
