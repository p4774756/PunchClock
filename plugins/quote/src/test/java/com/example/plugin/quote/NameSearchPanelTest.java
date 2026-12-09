package com.example.plugin.quote;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 名稱查詢下拉與中文名稱（#1556）：用假的名單與假的報價來源，不連網。 */
public class NameSearchPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    static final StockEntry GUOJU = new StockEntry("2327.TW", "國巨", "上市");
    static final StockEntry TSMC = new StockEntry("2330.TW", "台積電", "上市");
    static final StockEntry GWC = new StockEntry("6488.TWO", "環球晶", "上櫃");
    static final StockEntry AAPL = new StockEntry("AAPL", "Apple Inc.", "NASDAQ");

    static final class FakeNames implements NameSearch {
        final AtomicInteger localCalls = new AtomicInteger();
        final AtomicInteger remoteCalls = new AtomicInteger();
        volatile boolean remoteFails;
        volatile boolean warmChanged;

        @Override
        public List<StockEntry> local(String q) {
            localCalls.incrementAndGet();
            List<StockEntry> out = new ArrayList<>();
            for (StockEntry e : Arrays.asList(GUOJU, TSMC, GWC)) {
                if (e.name.contains(q) || e.code().startsWith(q)) {
                    out.add(e);
                }
            }
            return out;
        }

        @Override
        public boolean needsRemote(String q) {
            return q.chars().anyMatch(Character::isLetter) && q.chars().allMatch(c -> c < 128);
        }

        @Override
        public List<StockEntry> remote(String q) throws IOException {
            remoteCalls.incrementAndGet();
            if (remoteFails) {
                throw new java.net.ConnectException();
            }
            return q.toLowerCase().startsWith("app") ? Arrays.asList(AAPL) : new ArrayList<>();
        }

        @Override
        public String nameOf(String symbol) {
            for (StockEntry e : Arrays.asList(GUOJU, TSMC, GWC)) {
                if (e.symbol.equals(symbol)) {
                    return e.name;
                }
            }
            return null;
        }

        @Override
        public boolean warmUp() {
            return warmChanged;
        }
    }

    private static Fixtures.FakeSource quotes() throws IOException {
        return new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("2327.TW", "6488two.json").put("AAPL", "aapl-5d.json");
    }

    private static QuotePanel panel(FakeNames names, AtomicReference<String> store) throws IOException {
        QuotePanel p = new QuotePanel(new Watchlist(store::get, store::set), quotes(), names, () -> 0L);
        p.setRequireFocusForTest(false);
        return p;
    }

    private static void type(QuotePanel p, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            p.setInputForTest(text);
            p.searchNowForTest();
        });
    }

    @Test
    public void taiwanNameShowsCandidatesAndPickAddsChineseName() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel p = panel(names, store);
        try {
            type(p, "環球");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().size() == 1);
            assertEquals(GWC, p.candidatesForTest().get(0));
            assertEquals("環球晶  6488  上櫃", p.candidatesForTest().get(0).toString());
            assertEquals("中文名稱查詢不必連網", 0, names.remoteCalls.get());

            SwingUtilities.invokeAndWait(() -> p.pickForTest(0));
            QuotePanelTest.waitUntil(() -> p.rowCountForTest() == 1);
            assertEquals("6488.TWO", store.get());
            assertEquals("6488", p.valueForTest(0, 0));
            // 表格用中文簡稱，不用報價來源的英文名（GLOBALWAFERS CO LTD）
            assertEquals("環球晶", p.valueForTest(0, 1));
            assertTrue(p.statusForTest().contains("環球晶"));
            assertFalse(p.popupVisibleForTest());
        } finally {
            p.stop();
        }
    }

    @Test
    public void usNameQueriesRemoteAndPicksTicker() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel p = panel(names, store);
        try {
            type(p, "apple");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().contains(AAPL));
            assertEquals(1, names.remoteCalls.get());
            SwingUtilities.invokeAndWait(() -> p.pickForTest(0));
            QuotePanelTest.waitUntil(() -> p.rowCountForTest() == 1);
            assertEquals("AAPL", store.get());
            assertEquals("Apple Inc.", p.valueForTest(0, 1));
        } finally {
            p.stop();
        }
    }

    @Test
    public void noMatchShowsNotFoundAndOfflineStaysQuiet() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel p = panel(names, store);
        try {
            type(p, "不存在的公司");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().size() == 1);
            assertEquals(QuotePanel.NOT_FOUND, p.candidatesForTest().get(0));
            assertEquals("找不到符合的股票", QuotePanel.NOT_FOUND);

            names.remoteFails = true;
            type(p, "zzzz");
            QuotePanelTest.waitUntil(() -> QuotePanel.NOT_FOUND.equals(first(p)) && p.statusForTest().contains("無法連線"));
            assertEquals(0, p.rowCountForTest());
        } finally {
            p.stop();
        }
    }

    private static Object first(QuotePanel p) {
        List<Object> l = p.candidatesForTest();
        return l.isEmpty() ? null : l.get(0);
    }

    @Test
    public void typingCodeStillWorksAndEnterUsesHighlightedCandidate() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel p = panel(names, store);
        try {
            // 直接輸入代號：下拉有候選，但沒選就按 Enter 仍照原本方式加入
            type(p, "2330");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().contains(TSMC));
            SwingUtilities.invokeAndWait(p::enterForTest);
            QuotePanelTest.waitUntil(() -> p.rowCountForTest() == 1);
            assertEquals("2330.TW", store.get());
            assertEquals("台積電", p.valueForTest(0, 1));

            // 打名稱、用方向鍵選到第一筆、Enter
            type(p, "環球");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().contains(GWC));
            SwingUtilities.invokeAndWait(() -> {
                p.downForTest();
                p.enterForTest();
            });
            QuotePanelTest.waitUntil(() -> p.rowCountForTest() == 2);
            assertEquals("2330.TW\n6488.TWO", store.get());
        } finally {
            p.stop();
        }
    }

    @Test
    public void enterWithNameAndNoHighlightTakesBestMatch() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("");
        QuotePanel p = panel(names, store);
        try {
            SwingUtilities.invokeAndWait(() -> {
                p.setInputForTest("台積電");
                p.addSymbol();
            });
            QuotePanelTest.waitUntil(() -> p.rowCountForTest() == 1);
            assertEquals("2330.TW", store.get());

            SwingUtilities.invokeAndWait(() -> {
                p.setInputForTest("沒有這家公司");
                p.addSymbol();
            });
            assertTrue(p.statusForTest().contains("找不到符合的股票"));
            assertEquals(1, p.rowCountForTest());
        } finally {
            p.stop();
        }
    }

    @Test
    public void debounceCollapsesQuickTyping() throws Exception {
        FakeNames names = new FakeNames();
        QuotePanel p = panel(names, new AtomicReference<>(""));
        try {
            SwingUtilities.invokeAndWait(() -> {
                p.setInputForTest("國");
                p.setInputForTest("國巨");
            });
            // 250ms 內連續輸入，還沒開始查
            assertEquals(0, names.localCalls.get());
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().contains(GUOJU));
            assertEquals(1, names.localCalls.get());
        } finally {
            p.stop();
        }
    }

    @Test
    public void popupOnlyWhenInputHasFocus() throws Exception {
        FakeNames names = new FakeNames();
        QuotePanel p = new QuotePanel(new Watchlist(new AtomicReference<>("")::get, v -> { }), quotes(), names, () -> 0L);
        try {
            type(p, "國巨");
            QuotePanelTest.waitUntil(() -> p.candidatesForTest().contains(GUOJU));
            // 離屏、沒有焦點：不會彈出
            assertFalse(p.popupVisibleForTest());
        } finally {
            p.stop();
        }
    }

    @Test
    public void existingWatchlistGetsChineseNameBeforeQuotesArrive() throws Exception {
        FakeNames names = new FakeNames();
        AtomicReference<String> store = new AtomicReference<>("2330.TW");
        QuotePanel p = panel(names, store);
        try {
            assertEquals("台積電", p.valueForTest(0, 1));
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest());
            assertEquals("台積電", p.valueForTest(0, 1));
        } finally {
            p.stop();
        }
    }
}
