package com.example.plugin.calculator;

import org.junit.Test;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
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
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 計算機分頁（headless，不開視窗）：5×4 按鍵、鍵盤綁定、複製、移除的功能確實不在。 */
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

    private static int countButtons(Container root) {
        int n = 0;
        for (Component c : root.getComponents()) {
            if (c instanceof JButton) {
                n++;
            } else if (c instanceof Container) {
                n += countButtons((Container) c);
            }
        }
        return n;
    }

    @Test
    public void keypadIsCleanFiveByFour() {
        CalculatorPanel p = panel();
        String[][] expect = {{"C", "CE", "⌫", "÷"}, {"7", "8", "9", "×"}, {"4", "5", "6", "−"},
                {"1", "2", "3", "+"}, {"±", "0", ".", "="}};
        for (String[] row : expect) {
            for (String k : row) {
                JButton b = find(p, "key-" + k, JButton.class);
                assertNotNull("缺少按鍵 " + k, b);
                assertEquals(k, b.getText());
            }
        }
        for (String gone : new String[]{"MC", "MR", "M+", "M-", "√", "x²", "1/x", "(", ")", "%", "標準", "程式",
                "歷史紀錄 ▸", "AND"}) {
            assertNull("應該移除 " + gone, find(p, "key-" + gone, JButton.class));
        }
        assertEquals("20 個計算鍵 + 千分位 + 複製", 22, countButtons(p));
    }

    @Test
    public void buttonsAndDisplays() {
        CalculatorPanel p = panel();
        assertEquals("0", p.resultText());
        press(p, "0", ".", "1", "+", "0", ".", "2");
        assertEquals("0.1 +", p.expressionText());
        press(p, "=");
        assertEquals("0.3", p.resultText());
        assertEquals("0.1 + 0.2 =", p.expressionText());
    }

    @Test
    public void keyboardTypingMapsToKeys() {
        CalculatorPanel p = panel();
        type(p, "(1+2)*3-4/2=");
        // 括號已移除，會被忽略：1 + 2 × 3 − 4 ÷ 2 = ((1+2)×3−4)÷2
        assertEquals("2.5", p.resultText());
        press(p, "C");
        type(p, "1,5+2.5=");
        assertEquals("4", p.resultText());
    }

    @Test
    public void keyBindingsCoverDigitsOperatorsEnterBackspaceDeleteEscapeAndCopy() {
        CalculatorPanel p = panel();
        for (char c : "0123456789.+-*/=".toCharArray()) {
            assertNotNull("缺少按鍵 " + c, p.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(Character.valueOf(c))));
        }
        for (char c : "()%".toCharArray()) {
            assertNull("不該再綁定 " + c, p.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(Character.valueOf(c))));
        }
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('7')));
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('*')));
        fire(p, KeyStroke.getKeyStroke(Character.valueOf('6')));
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertEquals("42", p.resultText());
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertEquals("252", p.resultText());
        press(p, "C", "1", "2", "3", "+", "4", "5");
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0));
        assertEquals("4", p.resultText());
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
        assertEquals("0", p.resultText());
        assertEquals("123 +", p.expressionText());
        boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        fire(p, KeyStroke.getKeyStroke(KeyEvent.VK_C, mac ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK));
        assertEquals(List.of("0"), clipboard);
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
}
