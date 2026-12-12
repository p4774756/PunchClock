package com.example.plugin.quote;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.MouseEvent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1782：自選｜K 線｜指標與說明三分頁、標的下拉選單同步，以及 K 線底部捲動條的左右方向。 */
public class Issue1782Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static void click(javax.swing.JTable t, int row, int count) {
        int y = row * t.getRowHeight() + t.getRowHeight() / 2;
        t.dispatchEvent(new MouseEvent(t, MouseEvent.MOUSE_CLICKED, 0, 0, 20, y, count, false, MouseEvent.BUTTON1));
    }

    @Test
    public void threeTabsStartOnWatchlist() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        try {
            javax.swing.JTabbedPane tabs = p.detailTabsForTest();
            assertEquals(3, tabs.getTabCount());
            assertEquals("自選", tabs.getTitleAt(0));
            assertEquals("K 線", tabs.getTitleAt(1));
            assertEquals("指標與說明", tabs.getTitleAt(2));
            assertEquals(0, tabs.getSelectedIndex());
        } finally {
            p.stop();
        }
    }

    @Test
    public void singleClickOnlySelectsDoubleClickOpensChart() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        try {
            javax.swing.JTable table = p.tableForTest();
            SwingUtilities.invokeAndWait(() -> {
                table.setRowSelectionInterval(0, 0);
                click(table, 1, 1);
            });
            assertEquals("單擊不切分頁", 0, p.detailTabsForTest().getSelectedIndex());
            SwingUtilities.invokeAndWait(() -> {
                table.setRowSelectionInterval(1, 1);
                click(table, 1, 2);
            });
            assertEquals("雙擊切到 K 線", 1, p.detailTabsForTest().getSelectedIndex());
            assertEquals(1, table.getSelectedRow());
            assertEquals("AAPL", p.chartPickerForTest().getSelectedItem());
            assertEquals("AAPL", p.indicatorPickerForTest().getSelectedItem());
        } finally {
            p.stop();
        }
    }

    @Test
    public void enterOnTableOpensChartTab() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        try {
            javax.swing.JTable table = p.tableForTest();
            SwingUtilities.invokeAndWait(() -> table.setRowSelectionInterval(0, 0));
            assertEquals(0, p.detailTabsForTest().getSelectedIndex());
            SwingUtilities.invokeAndWait(() -> table.getActionMap().get("openChart")
                    .actionPerformed(new java.awt.event.ActionEvent(table, 0, "openChart")));
            assertEquals(1, p.detailTabsForTest().getSelectedIndex());
        } finally {
            p.stop();
        }
    }

    @Test
    public void pickersListWatchlistAndStayInSyncBothWays() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL\n0050.TW");
        try {
            javax.swing.JComboBox<String> cp = p.chartPickerForTest();
            javax.swing.JComboBox<String> ip = p.indicatorPickerForTest();
            assertEquals(3, cp.getItemCount());
            assertEquals(3, ip.getItemCount());
            assertEquals("2330.TW", cp.getItemAt(0));
            // 下拉選單顯示代號＋名稱
            Object shown = ((javax.swing.JLabel) cp.getRenderer().getListCellRendererComponent(
                    new javax.swing.JList<>(), "AAPL", 1, false, false)).getText();
            assertTrue(shown.toString(), shown.toString().startsWith("AAPL"));
            // 表格選取 → 兩個下拉跟著變
            SwingUtilities.invokeAndWait(() -> p.selectRowForTest(2));
            assertEquals("0050.TW", cp.getSelectedItem());
            assertEquals("0050.TW", ip.getSelectedItem());
            // 下拉選取 → 表格與另一個下拉跟著變，不切分頁
            SwingUtilities.invokeAndWait(() -> cp.setSelectedIndex(1));
            assertEquals(1, p.tableForTest().getSelectedRow());
            assertEquals("AAPL", ip.getSelectedItem());
            SwingUtilities.invokeAndWait(() -> ip.setSelectedIndex(0));
            assertEquals(0, p.tableForTest().getSelectedRow());
            assertEquals("2330.TW", cp.getSelectedItem());
        } finally {
            p.stop();
        }
    }

    // ---- 捲動條方向 ----

    @Test
    public void thumbDragFollowsTheMouseLikeAScrollbar() {
        // 400 根、看 100 根、軌道 600 px：滑塊寬 150，可移動 450 px 對應 300 根
        int[] t = KLineView.thumb(600, 300, 100, 400);
        assertEquals(150, t[1]);
        assertEquals("貼著最新端時滑塊在最右", 450, t[0]);
        // 往左拖 → 看較早（end 變大）
        assertEquals(150, KLineView.scrollEndByThumb(0, -225, 600, 100, 400));
        // 往右拖 → 看較新（end 變小，鉗在 0）
        assertEquals(50, KLineView.scrollEndByThumb(200, 225, 600, 100, 400));
        assertEquals(0, KLineView.scrollEndByThumb(20, 300, 600, 100, 400));
        // 往左拖過頭：鉗在最早
        assertEquals(300, KLineView.scrollEndByThumb(0, -5000, 600, 100, 400));
        // 翻頁：點左側往較早、點右側往較新
        assertTrue(KLineView.pageEnd(0, 100, 400, true) > 0);
        assertEquals(0, KLineView.pageEnd(10, 100, 400, false));
        assertEquals(300, KLineView.pageEnd(290, 100, 400, true));
    }

    private static void bar(KLineChart c, int id, int x, int h) {
        c.dispatchEvent(new MouseEvent(c, id, 0, id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.BUTTON1_DOWN_MASK : 0,
                x, h - 5, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void draggingTheBottomBarThumbMovesTheViewTheSameWay() {
        KLineChart c = Issue1699ChartTest.chart(400, 100, 700, 300);
        c.setViewForTest(100, 0);
        Issue1699ChartTest.paint(c, 700, 300);
        int[] th = c.thumbForTest();
        int x0 = 8 + th[0] + th[1] / 2;
        // 在滑塊上按下、往左拖 100 px：看較早的資料
        bar(c, MouseEvent.MOUSE_PRESSED, x0, 300);
        bar(c, MouseEvent.MOUSE_DRAGGED, x0 - 100, 300);
        assertTrue("往左拖 → 看較早（end 變大）：" + c.endOffset(), c.endOffset() > 0);
        int older = c.endOffset();
        int[] moved = c.thumbForTest();
        assertTrue("滑塊跟著滑鼠往左", moved[0] < th[0]);
        // 再往右拖回去：看較新
        bar(c, MouseEvent.MOUSE_DRAGGED, x0 - 20, 300);
        assertTrue("往右拖 → 看較新", c.endOffset() < older);
        bar(c, MouseEvent.MOUSE_DRAGGED, x0 + 300, 300);
        assertEquals("拖到最右端 = 最新資料", 0, c.endOffset());
        bar(c, MouseEvent.MOUSE_RELEASED, x0 + 300, 300);
    }

    @Test
    public void clickingTrackSidesPagesOlderOrNewer() {
        KLineChart c = Issue1699ChartTest.chart(400, 100, 700, 300);
        c.setViewForTest(100, 150);
        Issue1699ChartTest.paint(c, 700, 300);
        int[] th = c.thumbForTest();
        // 點滑塊左側的軌道：往較早翻
        bar(c, MouseEvent.MOUSE_PRESSED, 8 + 3, 300);
        bar(c, MouseEvent.MOUSE_RELEASED, 8 + 3, 300);
        assertTrue(c.endOffset() > 150);
        // 點滑塊右側的軌道：往較新翻
        int before = c.endOffset();
        Issue1699ChartTest.paint(c, 700, 300);
        int[] t2 = c.thumbForTest();
        int rightX = 8 + t2[0] + t2[1] + 5;
        bar(c, MouseEvent.MOUSE_PRESSED, rightX, 300);
        bar(c, MouseEvent.MOUSE_RELEASED, rightX, 300);
        assertTrue(c.endOffset() < before);
        assertTrue(th[1] > 0);
    }

    @Test
    public void draggingTheChartBodyStillGrabsTheData() {
        KLineChart c = Issue1699ChartTest.chart(400, 100, 700, 300);
        c.setViewForTest(100, 0);
        Issue1699ChartTest.paint(c, 700, 300);
        // 圖上按住往右拖＝把畫面往右抓，看到較早的資料（#1699 行為不變）
        Issue1699ChartTest.mouse(c, MouseEvent.MOUSE_PRESSED, 300, 0);
        Issue1699ChartTest.mouse(c, MouseEvent.MOUSE_DRAGGED, 380, MouseEvent.BUTTON1_DOWN_MASK);
        assertTrue(c.endOffset() > 0);
        Issue1699ChartTest.mouse(c, MouseEvent.MOUSE_RELEASED, 380, 0);
    }
}
