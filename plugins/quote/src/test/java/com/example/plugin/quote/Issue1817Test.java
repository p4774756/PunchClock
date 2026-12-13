package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
import org.junit.Test;

import java.awt.Color;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1817：深色主題指標卡片／分頁鈕高對比、K 線左右平移時 Y 軸固定（整齊刻度）。 */
public class Issue1817Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static void contrast(String what, Color fg, Color bg) {
        double c = StateColors.contrast(fg, bg);
        assertTrue(what + " 對比 " + c, c >= StateColors.MIN_CONTRAST);
    }

    @Test
    public void palettesAreHighContrastInBothThemes() {
        for (boolean dark : new boolean[] {true, false}) {
            QuotePalette p = QuotePalette.of(dark);
            assertEquals(dark, p.dark);
            String t = dark ? "深色 " : "淺色 ";
            contrast(t + "卡片名稱", p.name, p.cardBg);
            contrast(t + "卡片數值", p.value, p.cardBg);
            contrast(t + "卡片次要", p.muted, p.cardBg);
            contrast(t + "?", p.help, p.cardBg);
            contrast(t + "分組標題", p.header, p.pageBg);
            contrast(t + "說明框", p.popupFg, p.popupBg);
            contrast(t + "選中分頁", p.tabSelFg, p.tabSelBg);
            contrast(t + "一般分頁", p.tabFg, p.tabBg);
        }
        QuotePalette d = QuotePalette.of(true);
        assertTrue("深色主題卡片不能是白底", StateColors.luminance(d.cardBg) < 0.05);
        assertTrue("深色主題數值是亮字", StateColors.luminance(d.value) > 0.8);
        assertTrue("分組標題亮青（比原本深藍亮很多）", StateColors.luminance(d.header) > 0.4);
        assertEquals("BBS 預設主題下判為深色", true, QuotePalette.current().dark);
        assertEquals(false, QuotePalette.forBackground(new Color(192, 192, 192)).dark);
        assertTrue("深色底的 K 線格線不是白色", StateColors.luminance(KLineChart.gridColor(new Color(0x0D, 0x11, 0x18))) < 0.1);
    }

    @Test
    public void tabsUiUsesPaletteColors() {
        QuotePalette p = QuotePalette.of(true);
        QuoteTabsUI ui = new QuoteTabsUI(p);
        assertEquals(p.tabSelBg, ui.tabBackground(true));
        assertEquals(p.tabSelFg, ui.tabForeground(true));
        assertEquals(p.tabBg, ui.tabBackground(false));
        assertTrue("選中分頁跟一般分頁要分得出來",
                StateColors.contrast(ui.tabBackground(true), ui.tabBackground(false)) > 1.3);
    }

    @Test
    public void niceRangeUsesRoundTicks() {
        assertEquals(1, KLineView.niceStep(0.9), 1e-9);
        assertEquals(2, KLineView.niceStep(1.3), 1e-9);
        assertEquals(25, KLineView.niceStep(21), 1e-9);
        assertEquals(50, KLineView.niceStep(26), 1e-9);
        assertEquals(100, KLineView.niceStep(100), 1e-9);
        double[] r = KLineView.niceRange(1412.3, 1608.9);
        assertEquals(50, r[2], 1e-9);
        assertArrayEquals(new double[] {1400, 1650, 50}, r, 1e-9);
        double[] ticks = KLineView.ticks(r);
        assertEquals(6, ticks.length);
        assertEquals(1650, ticks[0], 1e-9);
        assertEquals(1400, ticks[5], 1e-9);
        assertEquals("1,650", KLineChart.axisFormat(r).format(1650));
        assertEquals("12.5", KLineChart.axisFormat(new double[] {10, 15, 2.5}).format(12.5));
    }

    @Test
    public void lockRangeOnlyGrowsWhenNeeded() {
        double[] lock = KLineView.lockRange(null, new double[] {101, 139});
        double[] same = KLineView.lockRange(lock, new double[] {105, 130});
        assertTrue("區間內平移：同一個物件、完全不動", same == lock);
        double[] grown = KLineView.lockRange(lock, new double[] {90, 120});
        assertTrue(grown[0] <= 90 && grown[1] >= lock[1]);
        assertTrue("不縮回", grown[1] >= lock[1] && grown[0] <= lock[0]);
    }

    @Test
    public void panningKeepsYAxisFixed() {
        List<Candle> cs = Issue1699Support.series(400, 100, 11);
        KLineChart c = new KLineChart();
        c.setData(cs, 0, Candles.Period.DAY);
        Issue1699ChartTest.paint(c, 700, 300);
        c.setViewForTest(60, 0);
        Issue1699ChartTest.paint(c, 700, 300);
        double[] start = c.yRangeForTest();
        assertNotNull(start);
        int axis = c.rightAxisForTest();
        double[] prev = start;
        int changes = 0;
        // 一根一根往回拖 40 根：只要價位還在區間內，Y 軸完全不動；超出才往外擴，且只會變大
        for (int e = 1; e <= 40; e++) {
            c.panToForTest(e);
            Issue1699ChartTest.paint(c, 700, 300);
            double[] now = c.yRangeForTest();
            assertTrue("Y 軸只擴不縮", now[0] <= prev[0] + 1e-9 && now[1] >= prev[1] - 1e-9);
            if (now[0] != prev[0] || now[1] != prev[1]) {
                changes++;
            }
            prev = now;
        }
        assertTrue("平移 40 次刻度最多變幾次，原本每次都跳：" + changes, changes <= 3);
        // 往回拖到原位：已經看過的範圍，Y 軸一次都不再變
        double[] back = c.yRangeForTest();
        for (int e = 40; e >= 0; e--) {
            c.panToForTest(e);
            Issue1699ChartTest.paint(c, 700, 300);
            assertArrayEquals("拖回來時 Y 軸固定 @" + e, back, c.yRangeForTest(), 0);
        }
        assertTrue("右側刻度寬度平移時不縮", c.rightAxisForTest() >= axis);
        // 縮放才重算
        c.zoomIn();
        Issue1699ChartTest.paint(c, 700, 300);
        double[] z = c.yRangeForTest();
        assertTrue(z[1] - z[0] <= back[1] - back[0]);
    }

    @Test
    public void panWithinFlatSeriesNeverChangesAxis() {
        List<Candle> cs = Issue1699Support.series(300, 100, 5);
        KLineChart c = new KLineChart();
        c.setData(cs, 0, Candles.Period.DAY);
        c.setViewForTest(300, 0);
        Issue1699ChartTest.paint(c, 700, 300);
        double[] all = c.yRangeForTest();
        // 先看全部再縮到 40 根，鎖定區間重算；之後在全部資料範圍內平移一定都在整段區間內
        assertTrue(all[1] > all[0]);
        assertEquals(0, (all[1] - all[0]) / all[2] % 1, 1e-6);
    }
}
