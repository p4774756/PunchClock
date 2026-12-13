package com.example.plugin.ui;

import org.junit.Test;

import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.Color;
import java.awt.Component;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1557 狀態語意色：任何底色（含深藍選取底、淺色選取底）上，六種狀態的對比都 ≥ 4.5。 */
public class StateColorsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    static final Color NAVY = new Color(0, 0, 128);
    static final Color LIGHT_SELECT = new Color(204, 224, 255);
    static final Color[] BACKGROUNDS = {
            Color.WHITE, new Color(248, 248, 248), new Color(240, 240, 240), new Color(0xD6, 0xE0, 0xF5),
            LIGHT_SELECT, NAVY, Color.BLACK, new Color(40, 40, 40), new Color(128, 128, 128),
            new Color(255, 220, 220), new Color(200, 255, 200), new Color(0, 100, 0), new Color(120, 0, 0)};

    @Test
    public void everyStateReadableOnEveryBackground() {
        for (StateColor s : StateColor.values()) {
            for (Color bg : BACKGROUNDS) {
                Color fg = StateColors.resolve(s, bg);
                double r = StateColors.contrast(fg, bg);
                assertTrue(s + " on " + bg + " = " + r, r >= StateColors.MIN_CONTRAST);
            }
        }
    }

    @Test
    public void baseColoursAlreadyPassOnWhiteAndAreKept() {
        for (StateColor s : StateColor.values()) {
            assertTrue(s.name(), StateColors.contrast(StateColors.base(s), Color.WHITE) >= StateColors.MIN_CONTRAST);
            assertEquals("白底不改色：" + s, StateColors.base(s), StateColors.resolve(s, Color.WHITE));
        }
        assertEquals(new Color(200, 0, 0), StateColors.base(StateColor.UP));
        assertEquals(new Color(0, 128, 0), StateColors.base(StateColor.DOWN));
        assertEquals(StateColors.base(StateColor.NEUTRAL), StateColors.base(null));
    }

    @Test
    public void hueSurvivesOnDarkSelectionAndLightSelection() {
        for (Color bg : new Color[] {NAVY, LIGHT_SELECT}) {
            Color up = StateColors.resolve(StateColor.UP, bg);
            Color down = StateColors.resolve(StateColor.DOWN, bg);
            assertTrue("漲仍是紅系 " + up, up.getRed() > up.getGreen() && up.getRed() > up.getBlue() - 1);
            assertTrue("跌仍是綠系 " + down, down.getGreen() > down.getRed() && down.getGreen() > down.getBlue());
        }
        // 深藍底上是調亮、淺藍底上是調深
        assertTrue(StateColors.luminance(StateColors.resolve(StateColor.DOWN, NAVY))
                > StateColors.luminance(StateColors.base(StateColor.DOWN)));
        assertTrue(StateColors.luminance(StateColors.resolve(StateColor.DOWN, LIGHT_SELECT))
                <= StateColors.luminance(StateColors.base(StateColor.DOWN)));
    }

    @Test
    public void ensureContrastKeepsGoodColoursAndMathMatchesWcag() {
        Color ok = new Color(10, 10, 10);
        assertEquals(ok, StateColors.ensureContrast(ok, Color.WHITE, 4.5));
        assertEquals(21.0, StateColors.contrast(Color.BLACK, Color.WHITE), 0.01);
        assertEquals(1.0, StateColors.contrast(Color.GRAY, Color.GRAY), 0.0001);
    }

    @Test
    public void tableRendererKeepsContrastSelectedOrNot() {
        for (Color selBg : new Color[] {NAVY, LIGHT_SELECT}) {
            JTable table = new JTable(new DefaultTableModel(new Object[][] {{"+1", "-1", "ok"}, {"x", "y", "z"}},
                    new Object[] {"a", "b", "c"}));
            table.setSelectionBackground(selBg);
            table.setSelectionForeground(selBg == NAVY ? Color.WHITE : Color.BLACK);
            StateTableCellRenderer r = new StateTableCellRenderer((t, row, col, v) -> {
                if (row != 0) {
                    return null;
                }
                return col == 0 ? StateColor.UP : (col == 1 ? StateColor.DOWN : StateColor.SUCCESS);
            }).stripe(new Color(248, 248, 248));
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 3; col++) {
                    for (boolean sel : new boolean[] {false, true}) {
                        Component c = r.getTableCellRendererComponent(table, table.getValueAt(row, col), sel, true, row, col);
                        double ratio = StateColors.contrast(c.getForeground(), c.getBackground());
                        assertTrue("sel=" + sel + " row=" + row + " col=" + col + " " + ratio,
                                ratio >= StateColors.MIN_CONTRAST);
                        if (sel) {
                            assertEquals(selBg, c.getBackground());
                        }
                    }
                }
            }
            // 未選取的上漲格：亮底就是基準紅；BBS 深黑底（#1809）調亮到可讀
            Component up = r.getTableCellRendererComponent(table, "+1", false, false, 0, 0);
            if (StateColors.luminance(up.getBackground()) > 0.179) {
                assertEquals(StateColors.base(StateColor.UP), up.getForeground());
            } else {
                assertTrue(StateColors.contrast(up.getForeground(), up.getBackground()) >= StateColors.MIN_CONTRAST);
            }
            // 選取時仍是紅系，沒有被洗成白或黑
            Color sel = r.getTableCellRendererComponent(table, "+1", true, false, 0, 0).getForeground();
            assertTrue(sel.getRed() > sel.getGreen());
        }
    }

    @Test
    public void listRendererKeepsContrastSelectedOrNot() {
        DefaultListModel<String> model = new DefaultListModel<>();
        model.addElement("ok");
        model.addElement("bad");
        model.addElement("plain");
        for (Color selBg : new Color[] {NAVY, LIGHT_SELECT}) {
            JList<String> list = new JList<>(model);
            list.setSelectionBackground(selBg);
            list.setSelectionForeground(selBg == NAVY ? Color.WHITE : Color.BLACK);
            StateListCellRenderer<String> r = new StateListCellRenderer<>(
                    v -> v.equals("ok") ? StateColor.SUCCESS : (v.equals("bad") ? StateColor.FAIL : null),
                    v -> v.toUpperCase());
            for (int i = 0; i < 3; i++) {
                for (boolean sel : new boolean[] {false, true}) {
                    javax.swing.JLabel c = (javax.swing.JLabel) r.getListCellRendererComponent(list, model.get(i), i, sel, true);
                    assertEquals(model.get(i).toUpperCase(), c.getText());
                    double ratio = StateColors.contrast(c.getForeground(), c.getBackground());
                    assertTrue("sel=" + sel + " i=" + i + " " + ratio, ratio >= StateColors.MIN_CONTRAST);
                }
            }
        }
    }

    @Test
    public void nullValuesAndProvidersDoNotBreakRendering() {
        JTable table = new JTable(new DefaultTableModel(new Object[][] {{null}}, new Object[] {"a"}));
        StateTableCellRenderer r = new StateTableCellRenderer(null);
        Component c = r.getTableCellRendererComponent(table, null, true, false, 0, 0);
        assertTrue(StateColors.contrast(c.getForeground(), c.getBackground()) >= StateColors.MIN_CONTRAST);
        JList<String> list = new JList<>(new String[] {"a"});
        Component l = new StateListCellRenderer<String>(null).getListCellRendererComponent(list, null, 0, true, false);
        assertTrue(StateColors.contrast(l.getForeground(), l.getBackground()) >= StateColors.MIN_CONTRAST);
    }
}
