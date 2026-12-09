package com.example.plugin.quote;

import org.junit.Test;

import java.awt.Color;
import java.awt.Component;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 選取列漲跌色對比（#1556）：選取與未選取，所有欄位前景對背景都 ≥ 4.5。 */
public class ContrastTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void ratioMatchesWcag() {
        assertEquals(21.0, Contrast.ratio(Color.BLACK, Color.WHITE), 0.01);
        assertEquals(1.0, Contrast.ratio(Color.RED, Color.RED), 0.0001);
    }

    @Test
    public void ensureDarkensOnLightBackgroundAndKeepsHue() {
        Color bg = QuotePanel.SELECT_BG;
        Color fixed = Contrast.ensure(new Color(0, 160, 0), bg, Contrast.AA);
        assertTrue(Contrast.ratio(fixed, bg) >= Contrast.AA);
        assertTrue(fixed.getGreen() > fixed.getRed() && fixed.getGreen() > fixed.getBlue());
        Color ok = new Color(10, 10, 10);
        assertEquals(ok, Contrast.ensure(ok, bg, Contrast.AA));
        // 深色背景改往白色調
        Color onDark = Contrast.ensure(new Color(60, 60, 200), new Color(0, 0, 128), Contrast.AA);
        assertTrue(Contrast.ratio(onDark, new Color(0, 0, 128)) >= Contrast.AA);
    }

    @Test
    public void tableCellsReadableSelectedOrNot() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        java.util.concurrent.atomic.AtomicReference<String> store = new java.util.concurrent.atomic.AtomicReference<>("6488.TWO\n2330.TW\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, () -> 0L);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(1, 3)));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                for (int row = 0; row < 3; row++) {
                    for (int col = 0; col < 6; col++) {
                        for (boolean sel : new boolean[] {false, true}) {
                            Component c = panel.rendererForTest(row, col, sel);
                            double r = Contrast.ratio(c.getForeground(), c.getBackground());
                            assertTrue("row " + row + " col " + col + " sel=" + sel + " ratio=" + r, r >= Contrast.AA);
                        }
                    }
                }
                // 上漲與下跌在選取時仍然是紅與綠（不是統一變白）
                Color up = panel.rendererForTest(0, 3, true).getForeground();
                Color down = panel.rendererForTest(1, 3, true).getForeground();
                assertTrue(up.getRed() > up.getGreen());
                assertTrue(down.getGreen() > down.getRed());
            });
        } finally {
            panel.stop();
        }
    }
}
