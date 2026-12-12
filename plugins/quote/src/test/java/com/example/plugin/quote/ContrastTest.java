package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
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
        assertEquals(21.0, StateColors.contrast(Color.BLACK, Color.WHITE), 0.01);
        assertEquals(1.0, StateColors.contrast(Color.RED, Color.RED), 0.0001);
    }

    @Test
    public void ensureDarkensOnLightBackgroundAndKeepsHue() {
        Color bg = QuotePanel.SELECT_BG;
        Color fixed = StateColors.ensureContrast(new Color(0, 160, 0), bg, StateColors.MIN_CONTRAST);
        assertTrue(StateColors.contrast(fixed, bg) >= StateColors.MIN_CONTRAST);
        assertTrue(fixed.getGreen() > fixed.getRed() && fixed.getGreen() > fixed.getBlue());
        Color ok = new Color(10, 10, 10);
        assertEquals(ok, StateColors.ensureContrast(ok, bg, StateColors.MIN_CONTRAST));
        // 深色背景改往白色調
        Color onDark = StateColors.ensureContrast(new Color(60, 60, 200), new Color(0, 0, 128), StateColors.MIN_CONTRAST);
        assertTrue(StateColors.contrast(onDark, new Color(0, 0, 128)) >= StateColors.MIN_CONTRAST);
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
                            double r = StateColors.contrast(c.getForeground(), c.getBackground());
                            assertTrue("row " + row + " col " + col + " sel=" + sel + " ratio=" + r, r >= StateColors.MIN_CONTRAST);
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

    /** #1565 核心主題（NightTheme）會換掉表格的預設 renderer、把選取底設成深藍；顏色仍要由外掛定案。 */
    @Test
    public void survivesThemeReplacingRendererAndSelectionColours() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        java.util.concurrent.atomic.AtomicReference<String> store = new java.util.concurrent.atomic.AtomicReference<>("6488.TWO\n2330.TW\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, () -> 0L);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(1, 3)));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                javax.swing.JTable t = panel.tableForTest();
                Color navy = new Color(0, 0, 128);
                // 照 NightTheme.styleTable 的做法：換掉預設 renderer，選取固定深藍、字固定黑
                t.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
                    @Override
                    public Component getTableCellRendererComponent(javax.swing.JTable s, Object v, boolean sel, boolean f, int r, int c) {
                        Component cell = super.getTableCellRendererComponent(s, v, sel, f, r, c);
                        cell.setBackground(sel ? navy : Color.WHITE);
                        cell.setForeground(Color.BLACK);
                        return cell;
                    }
                });
                t.setSelectionBackground(navy);
                t.setSelectionForeground(Color.BLACK);
                for (int row = 0; row < 3; row++) {
                    t.setRowSelectionInterval(row, row);
                    for (int col = 0; col < 6; col++) {
                        for (int other = 0; other < 3; other++) {
                            Component c = panel.preparedCellForTest(other, col);
                            double r = StateColors.contrast(c.getForeground(), c.getBackground());
                            assertTrue("sel=" + row + " row " + other + " col " + col + " ratio=" + r, r >= StateColors.MIN_CONTRAST);
                        }
                    }
                    // 選取列不是深藍，漲跌欄仍是紅或綠
                    Component sel = panel.preparedCellForTest(row, 3);
                    assertTrue(!navy.equals(sel.getBackground()));
                    Color fg = sel.getForeground();
                    assertTrue("" + fg, fg.getRed() != fg.getGreen() || fg.getGreen() != fg.getBlue());
                }
            });
        } finally {
            panel.stop();
        }
    }
}
