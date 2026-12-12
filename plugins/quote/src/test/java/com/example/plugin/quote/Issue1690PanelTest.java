package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1690：下半部「K 線／指標與說明」子分頁、均線勾選、指標格內容與窄寬度排版；離線。 */
public class Issue1690PanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    /** 離線基本面：Yahoo 用固定 JSON，台股公開資料用固定表。 */
    static FundamentalsSource offlineFundamentals() {
        FundamentalsSource yahoo = s -> {
            if (s.equals("2330.TW")) {
                return YahooFundamentals.parse(Fixtures.read("yahoo-summary-2330.json"));
            }
            if (s.equals("AAPL")) {
                return YahooFundamentals.parse(Fixtures.read("yahoo-summary-aapl.json"));
            }
            return Fundamentals.EMPTY.copy();
        };
        TwOpenData tw = new TwOpenData(Issue1690IndicatorsTest.fixtureFetcher(new AtomicInteger(), false), () -> 1_000_000L);
        return new DefaultFundamentals(yahoo, tw, () -> 1_000_000L);
    }

    /** 離線名稱：台股用內建名單，指數用 #1688 的中文對照。 */
    static NameSearch names() {
        TwStockDirectory dir = new TwStockDirectory(null, u -> {
            throw new java.io.IOException("offline");
        }, () -> 0L, () -> DefaultNameSearch.class.getResourceAsStream(DefaultNameSearch.BUNDLED));
        DefaultNameSearch d = new DefaultNameSearch(dir, new YahooSearch());
        d.local("");
        return new NameSearch() {
            @Override
            public java.util.List<StockEntry> local(String q) {
                return d.local(q);
            }

            @Override
            public String nameOf(String symbol) {
                return d.nameOf(symbol);
            }
        };
    }

    static Fixtures.FakeSource source() throws Exception {
        return new Fixtures.FakeSource().put("^TWII", "twii-1d-1y.json").put("^SOX", "sox-5d.json")
                .put("^N225", "n225-5d.json").put("^KS11", "ks11-5d.json").put("2330.TW", "tsmc-1d-1y.json")
                .put("AAPL", "aapl-1d-1y.json");
    }

    static QuotePanel panel(String list) throws Exception {
        AtomicReference<String> store = new AtomicReference<>(list);
        QuotePanel p = new QuotePanel(new Watchlist(store::get, store::set), source(), names(), offlineFundamentals(), () -> 0L);
        p.setRequireFocusForTest(false);
        return p;
    }

    static void selectAndWait(QuotePanel p, int row) throws Exception {
        SwingUtilities.invokeAndWait(() -> p.selectRowForTest(row));
        QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0 && !p.infoLoadingForTest());
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    public void subTabsAndMovingAverageToggles() throws Exception {
        QuotePanel p = panel("2330.TW\nAAPL");
        try {
            assertEquals(3, p.detailTabsForTest().getTabCount());
            assertEquals("自選", p.detailTabsForTest().getTitleAt(0));
            assertEquals("K 線", p.detailTabsForTest().getTitleAt(1));
            assertEquals("指標與說明", p.detailTabsForTest().getTitleAt(2));
            assertEquals(IndicatorPanel.EMPTY_MESSAGE, p.indicatorsForTest().allTextForTest().trim());
            selectAndWait(p, 0);
            String stats = p.statsTextForTest();
            assertTrue(stats, stats.contains("今高 ") && stats.contains("52週高 2,590.00") && stats.contains("52週低 1,415.00")
                    && stats.contains(" 張"));
            for (int i = 0; i < 3; i++) {
                assertTrue(p.maBoxForTest(i).isSelected());
                assertTrue(p.chartForTest().maVisible(i));
                assertFalse(Double.isNaN(p.chartForTest().lastMaForTest(i)));
            }
            SwingUtilities.invokeAndWait(() -> p.maBoxForTest(2).doClick());
            assertFalse(p.chartForTest().maVisible(2));
            SwingUtilities.invokeAndWait(() -> p.maBoxForTest(2).doClick());
            assertTrue(p.chartForTest().maVisible(2));
            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(2));
            IndicatorPanel ind = p.indicatorsForTest();
            assertEquals("21.48 倍", ind.valueForTest(MetricText.PE.name));
            assertEquals("7.82 倍", ind.valueForTest(MetricText.PB.name));
            assertEquals("1.04%", ind.valueForTest(MetricText.YIELD.name));
            assertEquals("97.01 台幣", ind.valueForTest(MetricText.EPS.name));
            assertTrue(ind.valueForTest(MetricText.MARKET_CAP.name).endsWith("兆 台幣"));
            assertTrue(ind.valueForTest(MetricText.INSTITUTIONAL.name).startsWith("賣超 "));
            assertTrue(ind.valueForTest(MetricText.REVENUE.name).endsWith("%"));
            assertTrue(ind.briefForTest(MetricText.REVENUE.name).startsWith("資料月份 2026/10。"));
            // 白話說明不再畫在格子上，改在滑鼠提示裡（見 CompactIndicatorCardsTest）
            assertTrue(ind.tooltipForTest(MetricText.PE.name).contains("越低通常越便宜"));
            assertFalse(ind.allTextForTest().contains("越低通常越便宜"));
            assertTrue(ind.valueForTest(MetricText.POSITION_52.name).endsWith("%"));
            assertNotNull(ind.valueForTest(MetricText.MA60.name));
            assertFalse(ind.valueForTest(MetricText.MA60.name).equals(MetricText.DASH));
            assertClean(ind.allTextForTest());

            // 美股：籌碼顯示「—」並說明只提供台股
            selectAndWait(p, 1);
            assertEquals("38.23 倍", ind.valueForTest(MetricText.PE.name));
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.INSTITUTIONAL.name));
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.REVENUE.name));
            assertTrue(ind.allTextForTest().contains(IndicatorPanel.CHIPS_NOTE));
            assertClean(ind.allTextForTest());
        } finally {
            p.stop();
        }
    }

    @Test
    public void indexShowsDashesWithNotes() throws Exception {
        QuotePanel p = panel("^TWII\n^SOX");
        try {
            selectAndWait(p, 1);
            IndicatorPanel ind = p.indicatorsForTest();
            String all = ind.allTextForTest();
            assertTrue(all, all.contains("^SOX  費城半導體（指數）"));
            assertTrue(all.contains(IndicatorPanel.INDEX_NOTE));
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.PE.name));
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.YIELD.name));
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.EX_DIVIDEND.name));
            // 5 天的資料：MA20／MA60 算不出來就顯示「—」
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.MA60.name));
            assertFalse(ind.valueForTest(MetricText.RANGE_52.name).equals(MetricText.DASH));
            assertClean(all);
            selectAndWait(p, 0);
            assertFalse(ind.valueForTest(MetricText.MA60.name).equals(MetricText.DASH));
            assertEquals("台股加權指數", p.valueForTest(0, 1));
        } finally {
            p.stop();
        }
    }

    @Test
    public void indicatorsWithoutFundamentalsSourceStillWork() throws Exception {
        AtomicReference<String> store = new AtomicReference<>("2330.TW");
        QuotePanel p = new QuotePanel(new Watchlist(store::get, store::set), source(), () -> 0L);
        try {
            SwingUtilities.invokeAndWait(() -> p.selectRowForTest(0));
            QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> { });
            IndicatorPanel ind = p.indicatorsForTest();
            assertEquals(MetricText.DASH, ind.valueForTest(MetricText.PE.name));
            assertFalse(ind.valueForTest(MetricText.MA5.name).equals(MetricText.DASH));
            assertClean(ind.allTextForTest());
        } finally {
            p.stop();
        }
    }

    @Test
    public void narrowAndWideLayoutsDoNotClipOrOverlap() throws Exception {
        QuotePanel p = panel("2330.TW\n^TWII");
        try {
            selectAndWait(p, 0);
            for (int w : new int[] {860, 340}) {
                SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(2));
                SwingUtilities.invokeAndWait(() -> {
                    WindowChrome.renderOffscreen(p, w, 640, ClassicBevel.FACE);
                    WindowChrome.renderOffscreen(p, w, 640, ClassicBevel.FACE);
                });
                IndicatorPanel ind = p.indicatorsForTest();
                assertEquals(w >= 600 ? 2 : 1, ind.columnsForTest());
                checkCards(ind);
                SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(1));
                SwingUtilities.invokeAndWait(() -> {
                    WindowChrome.renderOffscreen(p, w, 640, ClassicBevel.FACE);
                    WindowChrome.renderOffscreen(p, w, 640, ClassicBevel.FACE);
                });
                for (int i = 0; i < 3; i++) {
                    JComponent cb = p.maBoxForTest(i);
                    assertTrue("均線勾選要看得到 @" + w, cb.getWidth() >= cb.getPreferredSize().width && cb.getHeight() > 0);
                    Rectangle r = SwingUtilities.convertRectangle(cb.getParent(), cb.getBounds(), p);
                    assertTrue("均線勾選不超出面板 @" + w + " " + r, r.x >= 0 && r.x + r.width <= w);
                }
            }
        } finally {
            p.stop();
        }
    }

    /** 每格：數值完整顯示、說明的高度足夠顯示全部文字、格子彼此不重疊。 */
    static void checkCards(IndicatorPanel ind) {
        java.util.List<JComponent> cards = ind.cardsForTest();
        assertFalse(cards.isEmpty());
        for (int i = 0; i < cards.size(); i++) {
            JComponent c = cards.get(i);
            // 精簡後格子只有一行（名稱＋「?」＋數值），高度約 26～28
            assertTrue("格子有排版 " + c.getBounds() + " ind=" + ind.getBounds(), c.getWidth() > 50 && c.getHeight() > 16);
            assertTrue("格子不超出頁面寬度", c.getX() + c.getWidth() <= ind.getWidth());
            for (Component k : c.getComponents()) {
                Rectangle b = k.getBounds();
                assertTrue("子元件在格子內", b.x >= 0 && b.y >= 0 && b.x + b.width <= c.getWidth() && b.y + b.height <= c.getHeight());
                if (k instanceof JLabel) {
                    assertTrue("數值不截字：" + ((JLabel) k).getText(), b.width >= k.getPreferredSize().width);
                } else if (k instanceof JTextArea) {
                    JTextArea t = (JTextArea) k;
                    javax.swing.JTextArea probe = new javax.swing.JTextArea(t.getText());
                    probe.setFont(t.getFont());
                    probe.setLineWrap(true);
                    probe.setBorder(t.getBorder());
                    probe.setSize(b.width, Short.MAX_VALUE);
                    assertTrue("說明不截字：" + t.getText(), b.height >= probe.getPreferredSize().height);
                }
            }
            for (int j = i + 1; j < cards.size(); j++) {
                assertFalse("格子重疊", c.getBounds().intersects(cards.get(j).getBounds()));
            }
        }
    }

    static void assertClean(String text) {
        assertFalse(text, text.contains("null"));
        assertFalse(text, text.contains("NaN"));
        assertFalse(text, text.contains("Infinity"));
        assertFalse(text, text.contains("打卡"));
        assertFalse(text, text.contains("出勤"));
    }
}
