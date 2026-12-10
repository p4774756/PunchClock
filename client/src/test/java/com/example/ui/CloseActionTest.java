package com.example.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import org.junit.Assume;
import org.junit.Test;

/** #1304：按 ✕ 先問「結束」或「最小化」（#1640 取代收成桌鐘），可記住選擇。 */
public class CloseActionTest {

    @Test
    public void unknownOrBlankIdsFallBackToAsk() {
        assertEquals(CloseAction.ASK, CloseAction.fromId(null));
        assertEquals(CloseAction.ASK, CloseAction.fromId(""));
        assertEquals(CloseAction.ASK, CloseAction.fromId("whatever"));
        assertEquals(CloseAction.EXIT, CloseAction.fromId("exit"));
        assertEquals(CloseAction.MINIMIZE, CloseAction.fromId("minimize"));
        assertEquals("舊設定檔的 mini（收成桌鐘）當作最小化", CloseAction.MINIMIZE, CloseAction.fromId(" MINI "));
        assertEquals(CloseAction.MINIMIZE, CloseAction.fromLabel("最小化"));
        assertEquals("舊標籤不再認得", CloseAction.ASK, CloseAction.fromLabel("收成桌鐘"));
        for (CloseAction a : CloseAction.values()) {
            assertFalse(a.label().contains("桌鐘"));
        }
        assertEquals(CloseAction.ASK, CloseAction.fromLabel("不存在"));
    }

    @Test
    public void dialogReturnsChoiceAndRemember() throws Exception {
        Assume.assumeFalse("headless JVM cannot create dialogs", GraphicsEnvironment.isHeadless());
        CloseChoiceDialog.Result[][] holder = new CloseChoiceDialog.Result[1][];
        SwingUtilities.invokeAndWait(() -> {
            holder[0] = new CloseChoiceDialog.Result[1];
            JDialog dialog = CloseChoiceDialog.build(null, holder[0]);
            assertEquals("關閉視窗", dialog.getTitle());
            assertFalse(dialog.isAlwaysOnTop());
            AbstractButton remember = find(dialog, "closeChoice.remember");
            assertNotNull(remember);
            assertFalse(remember.isSelected());
            remember.setSelected(true);
            assertFalse(CloseChoiceDialog.MESSAGE.contains("桌鐘"));
            find(dialog, "closeChoice.minimize").doClick();
            assertEquals(CloseAction.MINIMIZE, holder[0][0].action);
            assertTrue(holder[0][0].remember);

            holder[0] = new CloseChoiceDialog.Result[1];
            JDialog second = CloseChoiceDialog.build(null, holder[0]);
            find(second, "closeChoice.exit").doClick();
            assertEquals(CloseAction.EXIT, holder[0][0].action);
            assertFalse("沒勾記住就不記", holder[0][0].remember);

            holder[0] = new CloseChoiceDialog.Result[1];
            JDialog third = CloseChoiceDialog.build(null, holder[0]);
            find(third, "closeChoice.remember").setSelected(true);
            find(third, "closeChoice.cancel").doClick();
            assertNull("取消什麼都不做", holder[0][0].action);
            assertFalse("取消不記", holder[0][0].remember);
        });
    }

    private static AbstractButton find(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (child instanceof AbstractButton && name.equals(child.getName())) {
                return (AbstractButton) child;
            }
            if (child instanceof javax.swing.JRootPane || child instanceof Container) {
                AbstractButton found = find((Container) child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        if (root instanceof JDialog) {
            return find(((JDialog) root).getContentPane(), name);
        }
        return null;
    }
}
