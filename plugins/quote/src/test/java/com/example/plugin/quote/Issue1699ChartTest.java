package com.example.plugin.quote;

import org.junit.Test;

import javax.swing.BorderFactory;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1699：K 線圖的滾輪縮放、拖曳平移、十字線對應與右側標籤不壓邊框。 */
public class Issue1699ChartTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    static BufferedImage paint(KLineChart c, int w, int h) {
        c.setSize(w, h);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    static KLineChart chart(int n, double base, int w, int h) {
        KLineChart c = new KLineChart();
        c.setBorder(BorderFactory.createLineBorder(new Color(128, 128, 128)));
        c.setData(Issue1699Support.series(n, base, 11), 0, Candles.Period.DAY);
        paint(c, w, h);
        return c;
    }

    static void wheel(KLineChart c, int x, int rotation) {
        c.dispatchEvent(new MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, 0, 0, x, 50, 0, false,
                MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rotation));
    }

    static void mouse(KLineChart c, int id, int x, int buttons) {
        c.dispatchEvent(new MouseEvent(c, id, 0, buttons, x, 80, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void wheelZoomsInAndOutWithinBounds() throws Exception {
        KLineChart c = chart(400, 100, 700, 300);
        int def = c.visibleCount();
        assertTrue(def < 400);
        assertFalse(c.canZoomOut() && def == 400);
        wheel(c, 650, -1);
        paint(c, 700, 300);
        assertTrue(c.visibleCount() < def);
        assertEquals("貼著最新端放大仍看到最新一根", 0, c.endOffset());
        for (int i = 0; i < 40; i++) {
            wheel(c, 650, -1);
        }
        paint(c, 700, 300);
        assertEquals(20, c.visibleCount());
        assertFalse(c.canZoomIn());
        for (int i = 0; i < 60; i++) {
            wheel(c, 300, 1);
        }
        paint(c, 700, 300);
        assertEquals(400, c.visibleCount());
        assertFalse(c.canZoomOut());
        assertEquals(0, c.endOffset());
        assertEquals(0, c.firstForTest());
    }

    @Test
    public void wheelAnchorsAroundCursor() {
        KLineChart c = chart(400, 100, 700, 300);
        c.zoomAll();
        paint(c, 700, 300);
        int x = 300;
        int idxBefore = c.indexAtForTest(x);
        wheel(c, x, -1);
        paint(c, 700, 300);
        int idxAfter = c.indexAtForTest(x);
        assertTrue("游標下的那根大致不變：" + idxBefore + " vs " + idxAfter, Math.abs(idxBefore - idxAfter) <= 3);
        assertTrue(c.endOffset() > 0);
    }

    @Test
    public void buttonsZoomAndReset() {
        KLineChart c = chart(400, 100, 700, 300);
        c.zoomOut();
        paint(c, 700, 300);
        int a = c.visibleCount();
        c.zoomIn();
        paint(c, 700, 300);
        assertTrue(c.visibleCount() < a);
        c.zoomAll();
        paint(c, 700, 300);
        assertEquals(400, c.visibleCount());
        assertEquals(0, c.endOffset());
        assertFalse(c.isZoomed());
    }

    @Test
    public void dragPansOnlyWhenZoomedAndClamps() {
        KLineChart c = chart(400, 100, 700, 300);
        c.zoomAll();
        paint(c, 700, 300);
        mouse(c, MouseEvent.MOUSE_PRESSED, 300, MouseEvent.BUTTON1_DOWN_MASK);
        mouse(c, MouseEvent.MOUSE_DRAGGED, 500, MouseEvent.BUTTON1_DOWN_MASK);
        mouse(c, MouseEvent.MOUSE_RELEASED, 500, 0);
        paint(c, 700, 300);
        assertEquals("沒有放大時不能平移", 0, c.endOffset());

        c.setViewForTest(60, 0);
        paint(c, 700, 300);
        int slot = (700 - c.rightAxisForTest() - 8) / 60;
        mouse(c, MouseEvent.MOUSE_PRESSED, 300, MouseEvent.BUTTON1_DOWN_MASK);
        mouse(c, MouseEvent.MOUSE_DRAGGED, 300 + slot * 10, MouseEvent.BUTTON1_DOWN_MASK);
        paint(c, 700, 300);
        assertTrue("向右拖看更早的資料：" + c.endOffset(), Math.abs(c.endOffset() - 10) <= 1);
        mouse(c, MouseEvent.MOUSE_DRAGGED, 300 + 100000, MouseEvent.BUTTON1_DOWN_MASK);
        paint(c, 700, 300);
        assertEquals(400 - 60, c.endOffset());
        assertEquals(0, c.firstForTest());
        mouse(c, MouseEvent.MOUSE_DRAGGED, 300 - 100000, MouseEvent.BUTTON1_DOWN_MASK);
        paint(c, 700, 300);
        assertEquals(0, c.endOffset());
        mouse(c, MouseEvent.MOUSE_RELEASED, 0, 0);
    }

    @Test
    public void hoverMapsToVisibleSlice() {
        KLineChart c = chart(400, 100, 700, 300);
        c.setViewForTest(40, 100);
        paint(c, 700, 300);
        int first = c.firstForTest();
        assertEquals(400 - 100 - 40, first);
        assertEquals(first, c.indexAtForTest(9));
        int rightEdge = 700 - c.rightAxisForTest() - 1;
        assertEquals(first + 39, c.indexAtForTest(rightEdge));
        assertEquals(-1, c.indexAtForTest(700 - 2));
    }

    @Test
    public void yAxisFollowsVisibleSlice() {
        KLineChart c = chart(300, 100, 700, 300);
        c.zoomAll();
        BufferedImage all = paint(c, 700, 300);
        c.setViewForTest(40, 0);
        BufferedImage recent = paint(c, 700, 300);
        assertFalse("縮放後畫面要不同", same(all, recent));
        // 放大近期後，最上方價格刻度應該比全部歷史低（用 priceRange 驗證數值）
        List<Candle> cs = Issue1699Support.series(300, 100, 11);
        double[][] ma = new double[3][];
        for (int i = 0; i < 3; i++) {
            ma[i] = Indicators.movingAverage(cs, Indicators.MA_DAYS[i]);
        }
        boolean[] on = {true, true, true};
        assertTrue(KLineView.priceRange(cs, ma, on, 260, 299)[1] < KLineView.priceRange(cs, ma, on, 0, 299)[1]);
    }

    @Test
    public void viewResetsWhenDataChanges() {
        KLineChart c = chart(400, 100, 700, 300);
        c.setViewForTest(30, 50);
        paint(c, 700, 300);
        assertEquals(50, c.endOffset());
        c.setData(Issue1699Support.series(25, 100, 3), 0, Candles.Period.WEEK);
        paint(c, 700, 300);
        assertEquals(0, c.endOffset());
        assertEquals(25, c.visibleCount());
        // 資料不足 20 根也不會越界
        c.setViewForTest(500, 500);
        paint(c, 700, 300);
        assertEquals(25, c.visibleCount());
        assertEquals(0, c.endOffset());
        c.setMessage("讀取中…");
        assertEquals(0, c.visibleCount());
        c.zoomIn();
        c.zoomAll();
    }

    @Test
    public void rightLabelsNeverTouchTheBorder() {
        double[] bases = {121.59, 23500, 185000, 7.123, 1_250_000};
        for (double base : bases) {
            for (int w : new int[] {260, 340, 520, 860}) {
                KLineChart c = chart(300, base, w, 280);
                BufferedImage img = paint(c, w, 280);
                int borderRgb = new Color(128, 128, 128).getRGB() & 0xFFFFFF;
                // 右邊框那一欄之外，緊鄰的幾欄必須是純白（沒有價格文字；抗鋸齒最多外溢 1px）
                for (int x = w - 2; x >= w - KLineView.RIGHT_MARGIN + 1; x--) {
                    for (int y = 1; y < 279; y++) {
                        assertEquals("base=" + base + " w=" + w + " x=" + x + " y=" + y, 0xFFFFFF, img.getRGB(x, y) & 0xFFFFFF);
                    }
                }
                assertEquals(borderRgb, img.getRGB(w - 1, 140) & 0xFFFFFF);
                int need = KLineView.RIGHT_MARGIN + KLineView.LABEL_GAP + 1;
                assertTrue(c.rightAxisForTest() >= need + 20);
            }
        }
    }

    private static boolean same(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Test
    public void panelButtonsFollowZoomState() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        try {
            SwingUtilities.invokeAndWait(() -> p.selectRowForTest(0));
            QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> {
                p.setSize(860, 600);
                p.doLayout();
                paint(p.chartForTest(), 700, 300);
            });
            SwingUtilities.invokeAndWait(() -> {
                com.example.ui.CandyButton[] z = p.zoomButtonsForTest();
                assertEquals("−", z[0].getText());
                assertEquals("+", z[1].getText());
                assertEquals("全部", z[2].getText());
                // 預設只顯示約 120 根，所以可以「全部」
                assertTrue(z[2].isEnabled());
                z[2].doClick();
                paint(p.chartForTest(), 700, 300);
            });
            SwingUtilities.invokeAndWait(() -> {
                com.example.ui.CandyButton[] z = p.zoomButtonsForTest();
                assertFalse(z[2].isEnabled());
                assertFalse(z[0].isEnabled());
                assertTrue(z[1].isEnabled());
                z[1].doClick();
                paint(p.chartForTest(), 700, 300);
                assertTrue(z[2].isEnabled());
                assertTrue(z[0].isEnabled());
            });
            // 切週期後恢復預設檢視
            SwingUtilities.invokeAndWait(() -> p.chartForTest().setViewForTest(20, 5));
            SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(Candles.Period.WEEK));
            QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0 && p.chartForTest().endOffset() == 0);
        } finally {
            p.stop();
        }
    }
}
