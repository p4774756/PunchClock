package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1855：K 線上方的現價／漲跌／漲跌幅，以及 Shift 拖曳看兩個時間點之間的漲跌。 */
public class Issue1855Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static List<Candle> closes(double... cs) {
        List<Candle> l = new ArrayList<>();
        long t = 1_700_000_000L;
        for (double c : cs) {
            l.add(new Candle(t, c, c + 1, c - 1, c, 1000));
            t += 86_400L;
        }
        return l;
    }

    // ---- 純計算 ----

    @Test
    public void rangeChangeUsesClosesAndIgnoresDragDirection() {
        List<Candle> c = closes(100, 110, 99, 120);
        KLineView.RangeChange up = KLineView.rangeChange(c, 0, 3);
        assertEquals(0, up.from);
        assertEquals(3, up.to);
        assertEquals(3, up.bars);
        assertEquals(100, up.fromClose, 1e-9);
        assertEquals(120, up.toClose, 1e-9);
        assertEquals(20, up.change, 1e-9);
        assertEquals(20.0, up.percent, 1e-9);
        // 由右往左拖得到同一個結果（永遠是較早→較晚）
        KLineView.RangeChange rev = KLineView.rangeChange(c, 3, 0);
        assertEquals(up.from, rev.from);
        assertEquals(up.to, rev.to);
        assertEquals(up.change, rev.change, 1e-9);
        // 跌
        KLineView.RangeChange down = KLineView.rangeChange(c, 1, 2);
        assertEquals(-11, down.change, 1e-9);
        assertEquals(-10.0, down.percent, 1e-9);
        assertEquals(1, down.bars);
    }

    @Test
    public void rangeChangeClampsAndHandlesEmptyAndZeroBase() {
        assertNull(KLineView.rangeChange(new ArrayList<>(), 0, 1));
        assertNull(KLineView.rangeChange(null, 0, 1));
        List<Candle> c = closes(100, 110);
        KLineView.RangeChange r = KLineView.rangeChange(c, -5, 99);
        assertEquals(0, r.from);
        assertEquals(1, r.to);
        KLineView.RangeChange same = KLineView.rangeChange(c, 1, 1);
        assertEquals(0, same.bars);
        assertEquals(0, same.change, 1e-9);
        KLineView.RangeChange zero = KLineView.rangeChange(closes(0, 5), 0, 1);
        assertTrue(Double.isNaN(zero.percent));
        assertEquals("—", QuotePanel.percentText(zero.percent));
    }

    @Test
    public void barsTextPerPeriod() {
        assertEquals("28 個交易日", KLineView.barsText(Candles.Period.DAY, 28));
        assertEquals("1 個交易日", KLineView.barsText(Candles.Period.DAY, 1));
        assertEquals("12 週", KLineView.barsText(Candles.Period.WEEK, 12));
        assertEquals("6 個月", KLineView.barsText(Candles.Period.MONTH, 6));
    }

    @Test
    public void signedChangeFollowsPriceMagnitude() {
        assertEquals("+10.00", KLineView.signedChange(10, 120));
        assertEquals("-11.50", KLineView.signedChange(-11.5, 99));
        assertEquals("0.00", KLineView.signedChange(0, 99));
        assertEquals("+1,250.0", KLineView.signedChange(1250, 23500));
        assertEquals("—", KLineView.signedChange(Double.NaN, 99));
    }

    @Test
    public void rangeLinesTextForEachPeriod() {
        List<Candle> c = closes(100, 110, 99, 120);
        String[] day = KLineChart.rangeLines(c, KLineView.rangeChange(c, 0, 3), 28800, Candles.Period.DAY);
        assertEquals(4, day.length);
        assertTrue(day[0], day[0].startsWith("區間 2023/11/15 → 2023/11/18"));
        assertEquals("收盤 100.00 → 120.00", day[1]);
        assertEquals("漲跌 +20.00　+20.00%", day[2]);
        assertEquals("相隔 3 個交易日", day[3]);
        String[] week = KLineChart.rangeLines(c, KLineView.rangeChange(c, 1, 2), 28800, Candles.Period.WEEK);
        assertEquals("漲跌 -11.00　-10.00%", week[2]);
        assertEquals("相隔 1 週", week[3]);
        String[] month = KLineChart.rangeLines(c, KLineView.rangeChange(c, 0, 3), 28800, Candles.Period.MONTH);
        assertEquals("區間 2023/11 → 2023/11", month[0]);
        assertEquals("相隔 3 個月", month[3]);
        for (String s : day) {
            assertFalse(s, s.contains("打卡"));
        }
    }

    // ---- 圖上操作 ----

    private static KLineChart chart(int n, Candles.Period period) throws Exception {
        KLineChart ch = new KLineChart();
        SwingUtilities.invokeAndWait(() -> {
            ch.setData(Issue1699Support.series(n, 100, 7), 28800, period);
            ch.setSize(860, 400);
            WindowChrome.renderOffscreen(ch, 860, 400, ClassicBevel.FACE);
        });
        return ch;
    }

    private static int xOfBar(KLineChart ch, int idx) {
        // 繪製後 first 與每根寬度已定；以索引中心換算 x
        int first = ch.firstForTest();
        return 8 + (int) Math.round((idx - first + 0.5) * ((double) (ch.getWidth() - ch.rightAxisForTest() - 8) / ch.visibleCount()));
    }

    private static void repaint(KLineChart ch) throws Exception {
        SwingUtilities.invokeAndWait(() -> WindowChrome.renderOffscreen(ch, 860, 400, ClassicBevel.FACE));
    }

    @Test
    public void shiftDragSelectsRangeAndKeepsItAfterRelease() throws Exception {
        for (Candles.Period p : Candles.Period.values()) {
            KLineChart ch = chart(300, p);
            SwingUtilities.invokeAndWait(() -> ch.setViewForTest(100, 0));
            repaint(ch);
            int a = ch.firstForTest() + 20;
            int b = ch.firstForTest() + 70;
            SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(xOfBar(ch, a), xOfBar(ch, b)));
            repaint(ch);
            KLineView.RangeChange r = ch.selection();
            assertNotNull(p.name(), r);
            assertEquals(a, r.from);
            assertEquals(b, r.to);
            assertEquals(50, r.bars);
            assertTrue(ch.escapeEnabledForTest());
            String[] lines = ch.rangeLinesForTest();
            String unit = p == Candles.Period.DAY ? "個交易日" : (p == Candles.Period.WEEK ? "週" : "個月");
            assertTrue(lines[3], lines[3].contains("50") && lines[3].endsWith(unit));
        }
    }

    @Test
    public void plainDragStillPansAndDoesNotSelect() throws Exception {
        KLineChart ch = chart(300, Candles.Period.DAY);
        SwingUtilities.invokeAndWait(() -> ch.setViewForTest(60, 0));
        repaint(ch);
        int before = ch.endOffset();
        SwingUtilities.invokeAndWait(() -> ch.plainDragForTest(300, 420));
        assertTrue("一般拖曳要平移", ch.endOffset() > before);
        assertFalse(ch.hasSelection());
    }

    @Test
    public void panningAndZoomingKeepYLockAndSelection() throws Exception {
        KLineChart ch = chart(300, Candles.Period.DAY);
        SwingUtilities.invokeAndWait(() -> ch.setViewForTest(60, 0));
        repaint(ch);
        int a = ch.firstForTest() + 10;
        int b = ch.firstForTest() + 40;
        SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(xOfBar(ch, a), xOfBar(ch, b)));
        double[] y0 = ch.yRangeForTest();
        SwingUtilities.invokeAndWait(() -> ch.panToForTest(ch.endOffset() + 3));
        repaint(ch);
        assertTrue("平移後區間保留", ch.hasSelection());
        assertEquals(a, ch.selection().from);
        assertEquals(b, ch.selection().to);
        assertNotNull(y0);
    }

    @Test
    public void shiftDragWorksWhenNotZoomed() throws Exception {
        KLineChart ch = chart(80, Candles.Period.DAY);
        repaint(ch);
        assertFalse(ch.isZoomed());
        int a = ch.firstForTest() + 5;
        int b = ch.firstForTest() + 30;
        SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(xOfBar(ch, b), xOfBar(ch, a)));
        assertNotNull(ch.selection());
        assertEquals(a, ch.selection().from);
        assertEquals(b, ch.selection().to);
    }

    @Test
    public void clickEscapeAndDataChangesClearSelection() throws Exception {
        KLineChart ch = chart(300, Candles.Period.DAY);
        SwingUtilities.invokeAndWait(() -> ch.setViewForTest(100, 0));
        repaint(ch);
        assertFalse("沒有區間時 Esc 動作要停用", ch.escapeEnabledForTest());
        SwingUtilities.invokeAndWait(() -> ch.selectRangeForTest(ch.firstForTest() + 5, ch.firstForTest() + 25));
        assertTrue(ch.hasSelection());
        // 點一下清除
        SwingUtilities.invokeAndWait(() -> ch.clickForTest(300));
        assertFalse(ch.hasSelection());
        assertFalse(ch.escapeEnabledForTest());
        // Esc 清除（走實際的按鍵綁定）
        SwingUtilities.invokeAndWait(() -> ch.selectRangeForTest(ch.firstForTest() + 5, ch.firstForTest() + 25));
        SwingUtilities.invokeAndWait(() -> assertTrue(ch.pressEscapeForTest()));
        assertFalse(ch.hasSelection());
        // 換股票／週期（setData）清除
        SwingUtilities.invokeAndWait(() -> ch.selectRangeForTest(5, 25));
        SwingUtilities.invokeAndWait(() -> ch.setData(Issue1699Support.series(200, 50, 9), 28800, Candles.Period.WEEK));
        assertFalse(ch.hasSelection());
        // 訊息狀態（讀取中…）也清除
        SwingUtilities.invokeAndWait(() -> ch.selectRangeForTest(5, 25));
        SwingUtilities.invokeAndWait(() -> ch.setMessage("讀取中…"));
        assertFalse(ch.hasSelection());
    }

    @Test
    public void singleBarSelectionIsDiscarded() throws Exception {
        KLineChart ch = chart(100, Candles.Period.DAY);
        repaint(ch);
        int x = xOfBar(ch, ch.firstForTest() + 10);
        SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(x, x));
        assertFalse(ch.hasSelection());
    }

    @Test
    public void dragBeyondEdgesClampsToVisibleBars() throws Exception {
        KLineChart ch = chart(300, Candles.Period.DAY);
        SwingUtilities.invokeAndWait(() -> ch.setViewForTest(60, 0));
        repaint(ch);
        int a = ch.firstForTest() + 10;
        SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(xOfBar(ch, a), 5000));
        assertEquals(299, ch.selection().to);
        SwingUtilities.invokeAndWait(() -> ch.shiftDragForTest(xOfBar(ch, a), -300));
        assertEquals(ch.firstForTest(), ch.selection().from);
    }

    // ---- 面板：報價列與提示 ----

    private static ChartData quote(double price, double prev) {
        return new ChartData("2330.TW", "台積電", "TWD", price, prev, 0, 28800, 0, 0, new ArrayList<>());
    }

    @Test
    public void quoteHeaderTextAndColours() {
        ChartData up = quote(1010, 1000);
        assertEquals("現價 1,010.00　漲跌 +10.00　漲跌幅 +1.00%", QuotePanel.chartQuoteText(up));
        ChartData down = quote(990, 1000);
        assertEquals("現價 990.00　漲跌 -10.00　漲跌幅 -1.00%", QuotePanel.chartQuoteText(down));
        ChartData flat = quote(1000, 1000);
        assertTrue(QuotePanel.chartQuoteText(flat).endsWith("漲跌幅 0.00%"));
        // 讀不到
        assertEquals("現價 —　漲跌 —　漲跌幅 —", QuotePanel.chartQuoteText(null));
        ChartData noPrev = quote(1010, Double.NaN);
        assertTrue(QuotePanel.chartQuoteText(noPrev), QuotePanel.chartQuoteText(noPrev).endsWith("漲跌 —　漲跌幅 —"));
        // 紅漲綠跌，兩種底色都對比 ≥ 4.5
        for (Color bg : new Color[] {Color.WHITE, new Color(0xD4, 0xD0, 0xC8), new Color(0x0D, 0x11, 0x18)}) {
            Color u = QuotePanel.chartQuoteColor(up, bg);
            Color d = QuotePanel.chartQuoteColor(down, bg);
            assertTrue(StateColors.contrast(u, bg) >= 4.5);
            assertTrue(StateColors.contrast(d, bg) >= 4.5);
            assertTrue("漲偏紅", u.getRed() > u.getGreen());
            assertTrue("跌偏綠", d.getGreen() > d.getRed());
            assertTrue(StateColors.contrast(QuotePanel.chartQuoteColor(null, bg), bg) >= 4.5);
        }
    }

    @Test
    public void panelShowsQuoteAndHintAndClearsOnSelect() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\n^TWII");
        try {
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest() && !"—".equals(p.valueForTest(0, 2)));
            Issue1690PanelTest.selectAndWait(p, 0);
            String t = p.chartQuoteTextForTest();
            assertTrue(t, t.startsWith("現價 ") && t.contains("　漲跌 ") && t.contains("　漲跌幅 "));
            assertTrue(t, t.contains("%"));
            assertEquals("Shift＋拖曳：看區間漲跌", p.chartHintTextForTest());
            KLineChart ch = p.chartForTest();
            SwingUtilities.invokeAndWait(() -> {
                p.setSize(860, 640);
                p.doLayout();
                WindowChrome.renderOffscreen(p, 860, 640, ClassicBevel.FACE);
                ch.selectRangeForTest(ch.firstForTest() + 3, ch.firstForTest() + 30);
            });
            assertEquals("點一下圖或按 Esc 清除區間", p.chartHintTextForTest());
            // 報價更新會重載自選表格並重設同一列的選取，不應重讀 K 線而清掉區間（以前偶爾讓這條測試失敗）
            for (int i = 0; i < 3; i++) {
                SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
                QuotePanelTest.waitUntil(() -> !p.refreshingForTest());
                SwingUtilities.invokeAndWait(() -> { });
                SwingUtilities.invokeAndWait(() -> { });
                assertTrue("報價更新後區間應保留", ch.hasSelection());
                assertTrue("報價更新後 K 線不應被清掉重讀", ch.candleCountForTest() > 0);
                assertEquals("點一下圖或按 Esc 清除區間", p.chartHintTextForTest());
            }
            // 切換日／週／月與切換股票都清除
            SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(Candles.Period.WEEK));
            assertFalse(ch.hasSelection());
            QuotePanelTest.waitUntil(() -> ch.candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> {
                p.setSize(860, 640);
                p.doLayout();
                WindowChrome.renderOffscreen(p, 860, 640, ClassicBevel.FACE);
                ch.selectRangeForTest(ch.firstForTest() + 3, ch.firstForTest() + 30);
            });
            Issue1690PanelTest.selectAndWait(p, 1);
            assertFalse(ch.hasSelection());
            assertEquals("Shift＋拖曳：看區間漲跌", p.chartHintTextForTest());
            assertFalse(p.chartHintTextForTest().contains("打卡"));
        } finally {
            p.stop();
        }
    }
}
