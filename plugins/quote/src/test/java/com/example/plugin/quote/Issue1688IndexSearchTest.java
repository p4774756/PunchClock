package com.example.plugin.quote;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1688：常用大盤指數中文／英文別名搜尋與中文名稱；離線。 */
public class Issue1688IndexSearchTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static String first(String q) {
        List<StockEntry> r = MarketIndices.search(q, 8);
        return r.isEmpty() ? null : r.get(0).symbol;
    }

    @Test
    public void chineseAliasesFindIndices() {
        assertEquals("^TWII", first("加權"));
        assertEquals("^TWII", first("大盤"));
        assertEquals("^TWII", first("台股"));
        assertEquals("^TWII", first("臺灣加權"));
        assertEquals("^TWII", first("台灣加權"));
        assertEquals("^TWOII", first("櫃買"));
        assertEquals("^GSPC", first("標普"));
        assertEquals("^IXIC", first("那指"));
        assertEquals("^DJI", first("道瓊"));
        assertEquals("^SOX", first("費半"));
        assertEquals("^N225", first("日經"));
        assertEquals("^N225", first("日股大盤"));
        assertEquals("^KS11", first("韓股大盤"));
        assertEquals("^KS11", first("韓國"));
        assertEquals("^HSI", first("恒生"));
        assertEquals("^HSI", first("恆生"));
        assertEquals("^HSI", first("港股"));
    }

    @Test
    public void englishAliasesAndCodes() {
        assertEquals("^SOX", first("sox"));
        assertEquals("^SOX", first("SOX"));
        assertEquals("^KS11", first("KOSPI"));
        assertEquals("^IXIC", first("nasdaq"));
        assertEquals("^GSPC", first("S&P500"));
        assertEquals("^GSPC", first("sp500"));
        assertEquals("^DJI", first("Dow"));
        assertEquals("^N225", first("nikkei"));
        assertEquals("^TWOII", first("OTC"));
        assertEquals("^TWII", first("^TWII"));
        assertEquals("^N225", first("n225"));
        // 單一英文字母不列，避免一打字就跳一堆
        assertTrue(MarketIndices.search("s", 8).isEmpty());
        assertTrue(MarketIndices.search("", 8).isEmpty());
        assertTrue(MarketIndices.search(null, 8).isEmpty());
        assertTrue(MarketIndices.search("台積電", 8).isEmpty());
    }

    @Test
    public void entriesAreLabelledAsIndex() {
        StockEntry e = MarketIndices.search("費半", 8).get(0);
        assertEquals("指數", e.market);
        assertEquals("費城半導體", e.name);
        assertEquals("費城半導體  ^SOX  指數", e.label());
        assertEquals(Symbols.market("^SOX"), e.market);
    }

    @Test
    public void namesAreChinese() {
        assertEquals("台股加權指數", MarketIndices.nameOf("^TWII"));
        assertEquals("台股加權指數", MarketIndices.nameOf("^twii"));
        assertEquals("台股櫃買指數", MarketIndices.nameOf("^TWOII"));
        assertEquals("標普 500", MarketIndices.nameOf("^GSPC"));
        assertEquals("那斯達克", MarketIndices.nameOf("^IXIC"));
        assertEquals("道瓊工業", MarketIndices.nameOf("^DJI"));
        assertEquals("費城半導體", MarketIndices.nameOf("^SOX"));
        assertEquals("日經 225", MarketIndices.nameOf("^N225"));
        assertEquals("韓國 KOSPI", MarketIndices.nameOf("^KS11"));
        assertEquals("恒生指數", MarketIndices.nameOf("^HSI"));
        assertNull(MarketIndices.nameOf("2330.TW"));
        assertNull(MarketIndices.nameOf(null));
        for (MarketIndices.Index i : MarketIndices.all()) {
            assertTrue(i.symbol, i.symbol.startsWith("^"));
            assertFalse(i.name.contains("打卡"));
            // 代號本身要被 Symbols 接受，才能直接加入自選
            assertEquals(i.symbol, Symbols.candidates(i.symbol).get(0));
        }
    }

    private static DefaultNameSearch offlineSearch() {
        TwStockDirectory dir = new TwStockDirectory(null, u -> {
            throw new java.io.IOException("offline");
        }, () -> 0L, () -> DefaultNameSearch.class.getResourceAsStream(DefaultNameSearch.BUNDLED));
        return new DefaultNameSearch(dir, new YahooSearch());
    }

    @Test
    public void defaultSearchPutsIndicesFirstAndKeepsStocks() {
        DefaultNameSearch s = offlineSearch();
        List<StockEntry> r = s.local("加權");
        assertEquals("^TWII", r.get(0).symbol);
        assertEquals("指數", r.get(0).market);
        assertEquals("台股加權指數", s.nameOf("^TWII"));
        assertEquals("費城半導體", s.nameOf("^SOX"));
        // 台股個股照舊
        List<StockEntry> tw = s.local("台積");
        assertTrue(tw.stream().anyMatch(e -> e.symbol.equals("2330.TW")));
        assertEquals("台積電", s.nameOf("2330.TW"));
        assertTrue(r.size() <= 8);
    }

    @Test
    public void mergeDedupesAndLimits() {
        List<StockEntry> a = java.util.Arrays.asList(new StockEntry("^TWII", "台股加權指數", "指數"));
        List<StockEntry> b = java.util.Arrays.asList(new StockEntry("^TWII", "x", "指數"), new StockEntry("2330.TW", "台積電", "上市"),
                new StockEntry("2317.TW", "鴻海", "上市"));
        List<StockEntry> m = DefaultNameSearch.merge(a, b, 2);
        assertEquals(2, m.size());
        assertEquals("台股加權指數", m.get(0).name);
        assertEquals("2330.TW", m.get(1).symbol);
    }

    @Test
    public void typingChineseIndexNameAddsItWithChineseName() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("^SOX", "sox-5d.json").put("^TWII", "twii-1d-1y.json");
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, offlineSearch(), () -> 0L);
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("費半");
                panel.addSymbol();
            });
            QuotePanelTest.waitUntil(() -> panel.rowCountForTest() == 1);
            assertEquals("^SOX", store.get());
            assertEquals("^SOX", panel.valueForTest(0, 0));
            assertEquals("費城半導體", panel.valueForTest(0, 1));

            SwingUtilities.invokeAndWait(() -> panel.setInputForTest("加權"));
            SwingUtilities.invokeAndWait(panel::searchNowForTest);
            QuotePanelTest.waitUntil(() -> !panel.candidatesForTest().isEmpty()
                    && panel.candidatesForTest().get(0) instanceof StockEntry);
            StockEntry top = (StockEntry) panel.candidatesForTest().get(0);
            assertEquals("^TWII", top.symbol);
            SwingUtilities.invokeAndWait(() -> panel.pickForTest(0));
            QuotePanelTest.waitUntil(() -> panel.rowCountForTest() == 2);
            assertEquals("台股加權指數", panel.valueForTest(1, 1));
        } finally {
            panel.stop();
        }
    }
}
