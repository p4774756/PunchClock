package com.example.ui;

import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateTableCellRenderer;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1693：全 App 表格有表頭欄位分隔線與內容直向欄線（外掛把格線關掉、裝自訂 renderer 也一樣）。 */
public class Issue1693TableLinesTest {

    @BeforeClass
    public static void headless() {
        System.setProperty("java.awt.headless", "true");
        NightTheme.installLook();
    }

    private static JTable table(boolean gridOff, boolean customRenderer) {
        DefaultTableModel m = new DefaultTableModel(new Object[][] {{"2330", "台積電", "+5.00"}, {"2317", "鴻海", "-10.00"}},
                new Object[] {"代號", "名稱", "漲跌"});
        JTable t = new JTable(m);
        if (gridOff) {
            t.setShowGrid(false);
            t.setIntercellSpacing(new Dimension(0, 0));
        }
        if (customRenderer) {
            t.setDefaultRenderer(Object.class, new StateTableCellRenderer(
                    (tab, row, col, v) -> col == 2 ? (row == 0 ? StateColor.UP : StateColor.DOWN) : null));
        }
        JPanel p = new JPanel();
        p.add(new JScrollPane(t));
        NightTheme.apply(p);
        t.setSize(300, 100);
        t.getColumnModel().getColumn(0).setWidth(100);
        t.getColumnModel().getColumn(1).setWidth(100);
        t.getColumnModel().getColumn(2).setWidth(100);
        return t;
    }

    @Test
    public void verticalLinesOnEvenWhenPluginTurnedGridOff() {
        JTable t = table(true, true);
        assertTrue(t.getShowVerticalLines());
        assertTrue("格線要有 1px 間距才不會被儲存格蓋住", t.getIntercellSpacing().width >= 1);
        assertEquals(CandyTheme.GRID, t.getGridColor());
        assertTrue(t.getTableHeader().getUI() instanceof ClassicTableHeaderUI);
    }

    @Test
    public void bodyDrawsColumnLineAtEachColumnEdge() {
        JTable t = table(true, true);
        BufferedImage img = new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        t.paint(g);
        g.dispose();
        int y = t.getRowHeight() / 2;
        int edge = t.getColumnModel().getColumn(0).getWidth() - 1;
        assertEquals(CandyTheme.GRID.getRGB(), img.getRGB(edge, y));
        assertTrue("欄內不是線", img.getRGB(edge - 10, y) != CandyTheme.GRID.getRGB());
    }

    @Test
    public void headerDrawsDividerBetweenColumns() {
        JTable t = table(false, false);
        JTableHeader h = t.getTableHeader();
        h.setSize(300, h.getPreferredSize().height);
        BufferedImage img = new BufferedImage(300, h.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        h.paint(g);
        g.dispose();
        int y = h.getHeight() / 2;
        int edge = t.getColumnModel().getColumn(0).getWidth();
        assertEquals("欄右緣深色線", ClassicBevel.DARK.getRGB(), img.getRGB(edge - 1, y));
        assertEquals("深色線內側灰線", ClassicBevel.LO.getRGB(), img.getRGB(edge - 2, y));
        assertEquals("下一欄左緣高光", ClassicBevel.HI.getRGB(), img.getRGB(edge, y));
    }
}
