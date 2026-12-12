package com.example.plugin.calculator;

import com.example.plugin.ui.StateColors;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.KeyStroke;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1792 計算機分頁（headless，不開視窗）：按鍵、鍵盤綁定、複製、歷史紀錄、模式切換。 */
public class CalculatorPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private final List<String> clipboard = new ArrayList<>();

    private CalculatorPanel panel() {
        return new CalculatorPanel(clipboard::add);
    }

    private static void press(CalculatorPanel p, String... ks) {
        for (String k : ks) {
            p.press(k);
        }
    }

    private static void type(CalculatorPanel p, String text) {
        for (char c : text.toCharArray()) {
            p.typed(c);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Component> T find(Container root, String name, Class<T> type) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName()) && type.isInstance(c)) {
                return (T) c;
            }
            if (c instanceof Container) {
                T t = find((Container) c, name, type);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static void fire(CalculatorPanel p, KeyStroke ks) {
        Object name = p.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(ks);
        assertNotNull("沒有綁定 " + ks, name);
        Action a = p.getActionMap().get(name);
        assertNotNull(a);
        a.actionPerformed(null);
    }

    @Test
    public void buttonsAndDisplays() {
        CalculatorPanel p = panel();
        assertEquals(CalculatorPanel.Mode.STANDARD, p.mode());
        assertEquals("0", p.resultText());
        press(p, "0", ".", "1", "+", "0", ".", "2");
        assertEquals("0.1+0.2", p.expressionText());
        press(p, "=");
        assertEquals("0.3", p.resultText());
        assertEquals("0.1+0.2 =", p.expressionText());
    }

    @Test
    public void keyboardTypingMapsToKeys() {
        CalculatorPanel p = panel();
        type(p, "(1+2)*3-4/2=");
        assertEquals("7", p.resultText());
        assertEquals("(1+2)×3−4÷2 =", p.expressionText());
        press(p, "C");
        type(p, "1,5+2.5%");
        assertEquals("1.5+2.5%", p.expressionText());
    }

    @Test
    public void keyBindingsCoverDigitsOperatorsEnterBackspaceEscapeAndCopy() {
        CalculatorPanel p = panel();
        for (char c : "0123456789.+-*/()=%".toCharArray()) {
            assertNotNull("缺少按鍵 " + c, p.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(Character.valueOf(c))));
        }
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('7')));
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('*')));
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('6')));
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertEquals("42", p.resultText());
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0));
        assertEquals("4", p.resultText());
        boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_C, mac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK));
        assertEquals(List.of("4"), clipboard);
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
        assertEquals("0", p.resultText());
        assertEquals("", p.expressionText());
    }

    @Test
    public void copyResultHasNoSeparatorsAndErrorsCopyNothing() {
        CalculatorPanel p = panel();
        press(p, "1", "2", "3", "4", "5", "6", "7", "=");
        assertEquals("1,234,567", p.resultText());
        p.copyResult();
        assertEquals(List.of("1234567"), clipboard);
        assertEquals(CalculatorPanel.COPIED, p.statusText());

        p.setGroupEnabled(false);
        assertFalse(p.groupEnabled());
        assertEquals("1234567", p.resultText());

        press(p, "C", "5", "÷", "0", "=");
        assertEquals("錯誤", p.resultText());
        assertEquals("除數不可為零", p.statusText());
        clipboard.clear();
        p.copyResult();
        assertTrue(clipboard.isEmpty());
        assertEquals("錯誤時狀態列仍顯示原因", "除數不可為零", p.statusText());
    }

    @Test
    public void memoryIndicator() {
        CalculatorPanel p = panel();
        assertFalse(p.memoryActive());
        press(p, "5", "M+");
        assertTrue(p.memoryActive());
        press(p, "MC");
        assertFalse(p.memoryActive());
    }

    @Test
    public void historyListLoadsAndCopies() {
        CalculatorPanel p = panel();
        press(p, "1", "+", "2", "=", "C", "3", "×", "4", "=", "C", "9", "√", "=");
        assertEquals(3, p.historyCount());
        assertFalse(p.historyVisible());
        p.setHistoryVisible(true);
        assertTrue(p.historyVisible());

        @SuppressWarnings("unchecked")
        JList<CalcSession.Entry> list = find(p, "calc-history", JList.class);
        assertNotNull(list);
        assertEquals(3, list.getModel().getSize());
        assertEquals("√9 = 3", list.getModel().getElementAt(0).toString());

        p.selectHistory(2);
        assertEquals(2, list.getSelectedIndex());
        assertEquals("3", p.resultText());
        assertEquals("1+2 =", p.expressionText());
        p.copySelectedHistory();
        assertEquals(List.of("3"), clipboard);

        press(p, "+", "1", "=");
        assertEquals("4", p.resultText());
        assertEquals(4, p.historyCount());
        p.clearHistory();
        assertEquals(0, p.historyCount());
    }

    @Test
    public void selectedHistoryRowKeepsReadableContrast() {
        CalculatorPanel p = panel();
        press(p, "1", "+", "2", "=");
        p.setHistoryVisible(true);
        p.selectHistory(0);
        @SuppressWarnings("unchecked")
        JList<CalcSession.Entry> list = find(p, "calc-history", JList.class);
        Component c = list.getCellRenderer().getListCellRendererComponent(list, list.getModel().getElementAt(0), 0, true, false);
        java.awt.Color selFg = c.getForeground();
        java.awt.Color selBg = c.getBackground();
        c = list.getCellRenderer().getListCellRendererComponent(list, list.getModel().getElementAt(0), 0, false, false);
        java.awt.Color fg = c.getForeground();
        java.awt.Color bg = c.getBackground();
        assertTrue("選取列對比 " + StateColors.contrast(selFg, selBg), StateColors.contrast(selFg, selBg) >= StateColors.MIN_CONTRAST);
        assertTrue(StateColors.contrast(fg, bg) >= StateColors.MIN_CONTRAST);
        assertFalse("選取與未選取要看得出差別", selBg.equals(bg));
    }

    @Test
    public void programmerModeConvertsAndAppliesBitwiseOps() {
        CalculatorPanel p = panel();
        p.setMode(CalculatorPanel.Mode.PROGRAMMER);
        assertEquals(CalculatorPanel.Mode.PROGRAMMER, p.mode());
        press(p, "2", "5", "5");
        assertEquals("255", p.resultText());
        assertEquals("FF", p.baseText(16));
        assertEquals("1111 1111", p.baseText(2));
        assertEquals("377", p.baseText(8));
        p.setProgrammerBase(16);
        assertEquals("FF", p.resultText());
        type(p, "&");
        type(p, "f");
        assertEquals("FF AND", p.expressionText());
        type(p, "0=");
        assertEquals("F0", p.resultText()); // FF AND F0
        press(p, "AC");
        type(p, "ff&f0=");
        assertEquals("F0", p.resultText());
        assertEquals("FF AND F0 =", p.expressionText());
        type(p, "~");
        assertEquals("FFFF FFFF FFFF FF0F", p.resultText());
        assertEquals("-241", p.baseText(10));
        p.copyResult();
        assertEquals(List.of("FFFFFFFFFFFFFF0F"), clipboard);
        p.setMode(CalculatorPanel.Mode.STANDARD);
        assertEquals("0", p.resultText());
    }

    @Test
    public void programmerDigitButtonsFollowBase() {
        CalculatorPanel p = panel();
        p.setMode(CalculatorPanel.Mode.PROGRAMMER);
        javax.swing.JButton a = find(p, "pkey-A", javax.swing.JButton.class);
        javax.swing.JButton nine = find(p, "pkey-9", javax.swing.JButton.class);
        javax.swing.JButton two = find(p, "pkey-2", javax.swing.JButton.class);
        assertNotNull(a);
        assertFalse("十進位不能打 A", a.isEnabled());
        assertTrue(nine.isEnabled());
        p.setProgrammerBase(16);
        assertTrue(a.isEnabled());
        p.setProgrammerBase(8);
        assertFalse(nine.isEnabled());
        assertTrue(two.isEnabled());
        p.setProgrammerBase(2);
        assertFalse(two.isEnabled());
    }

    @Test
    public void programmerOverflowShowsError() {
        CalculatorPanel p = panel();
        p.setMode(CalculatorPanel.Mode.PROGRAMMER);
        type(p, "9223372036854775807+1=");
        assertEquals("錯誤", p.resultText());
        assertTrue(p.statusText().contains("溢位"));
        clipboard.clear();
        p.copyResult();
        assertTrue(clipboard.isEmpty());
    }
}
