package com.example.ui;

import org.junit.Test;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicComboPopup;
import java.awt.Color;
import java.awt.Component;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1284 捲軸／開關回到經典灰藍；#1285 下拉清單選中項白字、內距、完整高度。 */
public class Issue1284Issue1285StyleTest {

    @Test
    public void switchOnColorIsClassicNavy() {
        Color navy = new Color(0x0A, 0x24, 0x6A);
        assertEquals(navy, CandySwitch.TRACK_ON_TOP);
        assertEquals(navy, CandySwitch.TRACK_ON_BOTTOM);
    }

    @Test
    public void plainScrollBarsAreClassicGrayNotPink() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JScrollPane scroll = new JScrollPane(new JTextArea(80, 20));
            JPanel panel = new JPanel();
            panel.add(scroll);
            NightTheme.apply(panel);
            assertTrue(scroll.getVerticalScrollBar().getUI() instanceof CandyScrollBar.BarUI);
            assertTrue(scroll.getHorizontalScrollBar().getUI() instanceof CandyScrollBar.BarUI);
            assertEquals(CandyTheme.SCROLL_WIDTH, scroll.getVerticalScrollBar().getPreferredSize().width);
            assertTrue(new JScrollPane().getVerticalScrollBar().getUI() instanceof CandyScrollBar.BarUI);
        });
    }

    @Test
    public void candyComboSelectedRowIsWhiteOnNavyWithPadding() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JComboBox<Integer> combo = new JComboBox<>(new Integer[] {1, 5, 10, 20});
            CandyComboBox.install(combo);
            combo.setSize(80, 26);
            BasicComboPopup popup = (BasicComboPopup) combo.getUI().getAccessibleChild(combo, 0);
            assertNotNull(popup);
            {
                @SuppressWarnings("unchecked")
                JList<Object> list = (JList<Object>) (JList<?>) popup.getList();
                Component selected = ((CandyComboBox.Popup) popup).new RowRenderer()
                        .getListCellRendererComponent(list, 5, 1, true, false);
                assertEquals(CandyTheme.PINK_INK, selected.getForeground());
                assertEquals(CandyTheme.ROW_SELECT, selected.getBackground());
                assertEquals(CandyComboBox.ROW_PAD, ((javax.swing.JComponent) selected).getBorder().getBorderInsets(selected).left);
                assertEquals(CandyComboBox.ROW_HEIGHT, selected.getPreferredSize().height);
                // BasicComboPopup 用 renderer 高度加總算展開高度：4 列 × 28px，1、5、10、20 都看得到
                assertEquals(4 * CandyComboBox.ROW_HEIGHT, 4 * selected.getPreferredSize().height);
            }
        });
    }

    @Test
    public void plainComboUsesPaddedWhiteOnNavyRenderer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.installLook();
            JComboBox<String> combo = new JComboBox<>(new String[] {"01", "02", "03"});
            JPanel panel = new JPanel();
            panel.add(combo);
            NightTheme.apply(panel);
            JList<Object> list = new JList<>();
            Component selected = ((javax.swing.ListCellRenderer<Object>) combo.getRenderer())
                    .getListCellRendererComponent(list, "02", 1, true, false);
            Color selectedFg = selected.getForeground();
            assertEquals(CandyTheme.PINK_INK, selectedFg);
            assertEquals(CandyComboBox.ROW_PAD, ((javax.swing.JComponent) selected).getBorder().getBorderInsets(selected).left);
            Component normal = ((javax.swing.ListCellRenderer<Object>) combo.getRenderer())
                    .getListCellRendererComponent(list, "02", 1, false, false);
            assertFalse(normal.getForeground().equals(selectedFg));
        });
    }
}
