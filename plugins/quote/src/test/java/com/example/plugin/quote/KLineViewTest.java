package com.example.plugin.quote;

import org.junit.Test;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1699：縮放邊界、平移鉗制、可視區間 Y 軸、右側標籤內距。 */
public class KLineViewTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void visibleCountIsClampedBetweenTwentyAndTotal() {
        assertEquals(20, KLineView.clampVisible(5, 100));
        assertEquals(100, KLineView.clampVisible(500, 100));
        assertEquals(55, KLineView.clampVisible(55, 100));
        // 資料少於 20 根：最少看全部
        assertEquals(12, KLineView.clampVisible(3, 12));
        assertEquals(12, KLineView.clampVisible(50, 12));
        assertEquals(0, KLineView.clampVisible(10, 0));
    }

    @Test
    public void zoomStepsStopAtBounds() {
        int v = 400;
        int steps = 0;
        while (true) {
            int next = KLineView.zoomVisible(v, 400, true);
            if (next == v) {
                break;
            }
            assertTrue("每格必須變少", next < v);
            v = next;
            steps++;
            assertTrue(steps < 100);
        }
        assertEquals(20, v);
        while (true) {
            int next = KLineView.zoomVisible(v, 400, false);
            if (next == v) {
                break;
            }
            assertTrue("每格必須變多", next > v);
            v = next;
        }
        assertEquals(400, v);
        // 接近邊界時至少動 1 根
        assertEquals(20, KLineView.zoomVisible(21, 400, true));
        assertEquals(400, KLineView.zoomVisible(398, 400, false));
        // 資料不足 20 根時不能再放大
        assertEquals(12, KLineView.zoomVisible(12, 12, true));
    }

    @Test
    public void zoomKeepsAnchorBarInPlace() {
        // 貼著最新端、以右緣為錨點放大：仍貼著最新端
        assertEquals(0, KLineView.zoomEnd(100, 0, 50, 200, 1.0));
        // 以中央放大：中央那根（索引 150）仍在中央
        int end = KLineView.zoomEnd(100, 0, 50, 200, 0.5);
        assertEquals(25, end);
        int first = 200 - end - 50;
        assertEquals(150, first + 25);
        // 以最左為錨點：第一根不變
        int end0 = KLineView.zoomEnd(100, 10, 40, 200, 0.0);
        assertEquals(200 - 10 - 100, 200 - end0 - 40);
        // 縮到全部時 end 回到 0
        assertEquals(0, KLineView.zoomEnd(50, 30, 200, 200, 0.5));
    }

    @Test
    public void panIsClamped() {
        assertEquals(0, KLineView.panEnd(5, -50, 40, 200));
        assertEquals(160, KLineView.panEnd(150, 50, 40, 200));
        assertEquals(17, KLineView.panEnd(10, 7, 40, 200));
        // 沒放大時（可視＝全部）不能平移
        assertEquals(0, KLineView.panEnd(0, 30, 200, 200));
        assertEquals(0, KLineView.clampEnd(-3, 20, 100));
        assertEquals(80, KLineView.clampEnd(999, 20, 100));
    }

    @Test
    public void defaultVisibleKeepsLegacyBarWidth() {
        // 寬 340、100 根：每根 3px → 看 113 根？不超過總數
        assertEquals(100, KLineView.defaultVisible(340, 100));
        // 很多根：每根 3px
        assertEquals(113, KLineView.defaultVisible(340, 1000));
        // 少量根數：每根 14px
        assertEquals(5, KLineView.defaultVisible(700, 5));
    }

    @Test
    public void priceRangeUsesOnlyVisibleSliceAndVisibleMovingAverages() {
        List<Candle> cs = Issue1699Support.series(300, 100, 7);
        double[][] ma = new double[3][];
        for (int i = 0; i < 3; i++) {
            ma[i] = Indicators.movingAverage(cs, Indicators.MA_DAYS[i]);
        }
        boolean[] on = {true, true, true};
        double[] full = KLineView.priceRange(cs, ma, on, 0, 299);
        double[] recent = KLineView.priceRange(cs, ma, on, 240, 299);
        assertTrue("放大近期後上界要比全部歷史低很多", recent[1] < full[1] - 50);
        double hi = -1;
        double lo = 1e18;
        for (int i = 240; i < 300; i++) {
            hi = Math.max(hi, cs.get(i).high);
            lo = Math.min(lo, cs.get(i).low);
            for (int k = 0; k < 3; k++) {
                if (!Double.isNaN(ma[k][i])) {
                    hi = Math.max(hi, ma[k][i]);
                    lo = Math.min(lo, ma[k][i]);
                }
            }
        }
        double pad = (hi - lo) * 0.05;
        assertEquals(lo - pad, recent[0], 1e-9);
        assertEquals(hi + pad, recent[1], 1e-9);
        // 關掉均線後只看 K 棒
        double[] noMa = KLineView.priceRange(cs, ma, new boolean[] {false, false, false}, 240, 299);
        double h2 = -1;
        double l2 = 1e18;
        for (int i = 240; i < 300; i++) {
            h2 = Math.max(h2, cs.get(i).high);
            l2 = Math.min(l2, cs.get(i).low);
        }
        assertEquals(l2 - (h2 - l2) * 0.05, noMa[0], 1e-9);
        // 成交量也只看可視區間
        long vAll = KLineView.volumeMax(cs, 0, 299);
        long vRecent = KLineView.volumeMax(cs, 240, 299);
        assertTrue(vRecent < vAll);
        assertEquals(1, KLineView.volumeMax(new ArrayList<>(), 0, -1));
    }

    @Test
    public void flatSliceStillHasRange() {
        List<Candle> cs = new ArrayList<>();
        cs.add(new Candle(0, 10, 10, 10, 10, 1));
        double[] r = KLineView.priceRange(cs, new double[3][0], new boolean[3], 0, 0);
        assertTrue(r[1] > r[0]);
        assertArrayEquals(new double[] {0, 1}, KLineView.priceRange(cs, new double[3][0], new boolean[3], 5, 4), 0);
    }

    @Test
    public void rightAxisFitsEveryLabel() {
        BufferedImage img = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);
        FontMetrics fm = img.createGraphics().getFontMetrics(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        double[][] ranges = {{118.2, 125.7}, {19800, 23900}, {150000, 190000}, {0.5, 9.9}, {1200000, 1250000}};
        for (double[] r : ranges) {
            int axis = KLineView.rightAxisWidth(fm, r[0], r[1], 1);
            java.text.DecimalFormat pf = KLineChart.priceFormat(r[1]);
            int widest = 0;
            for (int k = 0; k <= 4; k++) {
                widest = Math.max(widest, fm.stringWidth(pf.format(r[1] - (r[1] - r[0]) * k / 4)));
            }
            assertEquals(widest + KLineView.LABEL_GAP + KLineView.RIGHT_MARGIN + 1, axis);
            assertTrue(axis - widest >= 10);
        }
        // 位數越多越寬
        assertTrue(KLineView.rightAxisWidth(fm, 150000, 190000, 1) > KLineView.rightAxisWidth(fm, 118, 125, 1));
    }
}
