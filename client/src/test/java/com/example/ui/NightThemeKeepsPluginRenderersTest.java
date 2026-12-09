package com.example.ui;

import com.example.plugin.ui.StateColor;
import com.example.plugin.ui.StateColors;
import com.example.plugin.ui.StateTableCellRenderer;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1567 主題套用在外掛之後，不能蓋掉外掛自己設的 renderer 與顏色；一般表格仍照主題。 */
public class NightThemeKeepsPluginRenderersTest {

    @BeforeClass
    public static void headless() {
        System.setProperty("java.awt.headless", "true");
        NightTheme.installLook();
    }

    private static JTable table() {
        DefaultTableModel m = new DefaultTableModel(new Object[][] {{"a", "+5.00"}, {"b", "-10.00"}, {"c", "0"}},
                new Object[] {"名稱", "漲跌"});
        return new JTable(m);
    }

    private static JPanel themed(JTable t) {
        JPanel p = new JPanel();
        p.add(new javax.swing.JScrollPane(t));
        NightTheme.apply(p);
        return p;
    }

    private static Component cell(JTable t, int row, int col) {
        return t.prepareRenderer(t.getCellRenderer(row, col), row, col);
    }

    @Test
    public void customDefaultRendererSurvivesTheme() {
        JTable t = table();
        DefaultTableCellRenderer mine = new DefaultTableCellRenderer() { };
        t.setDefaultRenderer(Object.class, mine);
        themed(t);
        assertSame(mine, t.getDefaultRenderer(Object.class));
    }

    @Test
    public void perColumnAndHeaderRenderersSurviveTheme() {
        JTable t = table();
        TableCellRenderer col = new DefaultTableCellRenderer() { };
        TableCellRenderer head = new DefaultTableCellRenderer() { };
        t.getColumnModel().getColumn(1).setCellRenderer(col);
        t.getTableHeader().setDefaultRenderer(head);
        themed(t);
        assertSame(col, t.getColumnModel().getColumn(1).getCellRenderer());
        assertSame(head, t.getTableHeader().getDefaultRenderer());
    }

    @Test
    public void stateRendererSurvivesAndStaysReadableOnEverySelection() {
        JTable t = table();
        StateTableCellRenderer state = new StateTableCellRenderer(
                (tab, row, col, v) -> col == 1 ? (row == 0 ? StateColor.UP : row == 1 ? StateColor.DOWN : null) : null);
        t.setDefaultRenderer(Object.class, state);
        themed(t);
        assertSame(state, t.getDefaultRenderer(Object.class));
        // 主題的深藍選取底與一般底色都要讀得到
        for (int sel = 0; sel < 3; sel++) {
            t.setRowSelectionInterval(sel, sel);
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 2; col++) {
                    Component c = cell(t, row, col);
                    double r = StateColors.contrast(c.getForeground(), c.getBackground());
                    assertTrue("sel " + sel + " row " + row + " col " + col + " ratio " + r, r >= 4.5);
                }
            }
        }
        t.setRowSelectionInterval(0, 0);
        assertEquals(t.getSelectionBackground(), cell(t, 0, 1).getBackground());
        // 漲色在深藍底上仍是紅系（不是被硬塞成黑字）
        Color fg = cell(t, 0, 1).getForeground();
        assertTrue(fg.toString(), fg.getRed() > fg.getGreen());
    }

    @Test
    public void stateRendererAddedAfterThemeAlsoWorksOnLightSelection() {
        JTable t = table();
        themed(t);
        t.setSelectionBackground(new Color(204, 224, 255));
        t.setDefaultRenderer(Object.class, new StateTableCellRenderer((tab, r, c, v) -> c == 1 ? StateColor.DOWN : null));
        t.setRowSelectionInterval(1, 1);
        Component c = cell(t, 1, 1);
        assertTrue(StateColors.contrast(c.getForeground(), c.getBackground()) >= 4.5);
    }

    @Test
    public void ordinaryTableStillGetsThemeRenderer() {
        JTable t = table();
        TableCellRenderer before = t.getDefaultRenderer(Object.class);
        themed(t);
        TableCellRenderer after = t.getDefaultRenderer(Object.class);
        assertNotSame(before, after);
        assertTrue(after instanceof NightTheme.ThemedTableRenderer);
        assertTrue(t.getTableHeader().getDefaultRenderer() instanceof NightTheme.ThemedHeaderRenderer);
        assertTrue(t.getRowHeight() >= 30);
        assertEquals(CandyTheme.ROW, cell(t, 0, 0).getBackground());
        assertEquals(CandyTheme.ROW_ALT, cell(t, 1, 0).getBackground());
        t.setRowSelectionInterval(0, 0);
        Component sel = cell(t, 0, 0);
        assertEquals(CandyTheme.ROW_SELECT, sel.getBackground());
        // 以前是黑字壓深藍底；現在選取文字對實際底色對比 ≥ 4.5
        assertTrue(StateColors.contrast(sel.getForeground(), sel.getBackground()) >= 4.5);
        // 重複套用不會疊 renderer
        NightTheme.apply(t);
        assertSame(after, t.getDefaultRenderer(Object.class));
    }

    @Test
    public void plainDefaultTableRendererInstanceIsStillThemed() {
        JTable t = table();
        t.setDefaultRenderer(Object.class, new DefaultTableCellRenderer());
        themed(t);
        assertTrue(t.getDefaultRenderer(Object.class) instanceof NightTheme.ThemedTableRenderer);
    }

    @Test
    public void explicitPluginColoursAreKept() {
        JTable t = table();
        Color light = new Color(204, 224, 255);
        Color grid = new Color(1, 2, 3);
        t.setSelectionBackground(light);
        t.setSelectionForeground(new Color(10, 10, 10));
        t.setBackground(new Color(250, 245, 230));
        t.setGridColor(grid);
        themed(t);
        assertEquals(light, t.getSelectionBackground());
        assertEquals(new Color(250, 245, 230), t.getBackground());
        assertEquals(grid, t.getGridColor());
        t.setRowSelectionInterval(0, 0);
        assertEquals(light, cell(t, 0, 0).getBackground());
        assertEquals(new Color(250, 245, 230), cell(t, 1, 0).getBackground());
    }

    @Test
    public void comboAndListRenderersAndColoursKept() {
        JComboBox<String> custom = new JComboBox<>(new String[] {"a", "b"});
        DefaultListCellRenderer mine = new DefaultListCellRenderer() { };
        custom.setRenderer(mine);
        JComboBox<String> ordinary = new JComboBox<>(new String[] {"a", "b"});
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement("x");
        JList<String> list = new JList<>(model);
        DefaultListCellRenderer listRenderer = new DefaultListCellRenderer() { };
        list.setCellRenderer(listRenderer);
        Color bg = new Color(250, 245, 230);
        list.setBackground(bg);
        list.setSelectionBackground(new Color(204, 224, 255));
        JPanel p = new JPanel();
        p.add(custom);
        p.add(ordinary);
        p.add(list);
        NightTheme.apply(p);
        assertSame(mine, custom.getRenderer());
        assertTrue(ordinary.getRenderer() instanceof NightTheme.ThemedComboRenderer);
        assertSame(listRenderer, list.getCellRenderer());
        assertEquals(bg, list.getBackground());
        assertEquals(new Color(204, 224, 255), list.getSelectionBackground());
    }
}
