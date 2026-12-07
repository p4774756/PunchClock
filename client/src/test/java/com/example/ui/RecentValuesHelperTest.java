package com.example.ui;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class RecentValuesHelperTest {

    @Test
    public void createComboUsesHeavyweightPopup() throws Exception {
        AtomicReference<JComboBox<String>> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> combo = RecentValuesHelper.createCombo(
                    new Font(Font.SANS_SERIF, Font.PLAIN, 13),
                    "https://example.com/path",
                    "test");
            combo.addItem("https://another-long-url.example.com/abc");
            ref.set(combo);
        });

        JComboBox<String> combo = ref.get();
        assertNotNull(combo);
        assertFalse(combo.isLightWeightPopupEnabled());
        assertTrue(combo.isEditable());
    }

    @Test
    public void popupCanOpenWithoutHorizontalOverflow() throws Exception {
        Assume.assumeFalse("Headless JVM cannot show combo popup", GraphicsEnvironment.isHeadless());

        AtomicReference<JComboBox<String>> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            JComboBox<String> combo = RecentValuesHelper.createCombo(
                    new Font(Font.SANS_SERIF, Font.PLAIN, 13),
                    "https://example.com/path",
                    "test");
            combo.addItem("https://very-long-url.example.com/segment/one/two/three");
            frame.add(combo);
            frame.pack();
            frame.setLocation(80, 80);
            frame.setVisible(true);
            ref.set(combo);
        });

        JComboBox<String> combo = ref.get();
        SwingUtilities.invokeAndWait(() -> {
            combo.showPopup();
            combo.hidePopup();
        });
    }

    @Test
    public void snapshotHistoryReflectsComboItems() throws Exception {
        AtomicReference<JComboBox<String>> ref = new AtomicReference<>();
        List<String> history = new ArrayList<>();
        history.add("https://a.example.com");
        history.add("https://b.example.com");

        SwingUtilities.invokeAndWait(() -> {
            JComboBox<String> combo = RecentValuesHelper.createCombo(
                    new Font(Font.SANS_SERIF, Font.PLAIN, 13), "", "test");
            RecentValuesHelper.applyHistory(combo, history, "https://a.example.com");
            ref.set(combo);
        });

        List<String> snapshot = RecentValuesHelper.snapshotHistory(ref.get());
        assertEquals(2, snapshot.size());
        assertTrue(snapshot.contains("https://a.example.com"));
        assertTrue(snapshot.contains("https://b.example.com"));
    }

    // ===== #1458：選取色對比、× 刪除歷史、目前值不可刪 =====

    private static final class DeleteFixture {
        JComboBox<String> combo;
        JList<Object> list;
        final List<String> history = new ArrayList<>(List.of("尹到怡3", "尹到怡", "辦公室筆電"));
        int changed;
    }

    private static DeleteFixture deleteFixture() throws Exception {
        DeleteFixture fx = new DeleteFixture();
        SwingUtilities.invokeAndWait(() -> {
            fx.combo = RecentValuesHelper.createCombo(new Font(Font.SANS_SERIF, Font.PLAIN, 13), "", "ID");
            CandyComboBox.dress(fx.combo);
            RecentValuesHelper.bindHistoryMenu(fx.combo, fx.history, () -> fx.changed++);
            RecentValuesHelper.applyHistory(fx.combo, fx.history, "尹到怡3");
            fx.combo.setSize(340, 28);
            javax.swing.plaf.basic.ComboPopup popup =
                    (javax.swing.plaf.basic.ComboPopup) fx.combo.getUI().getAccessibleChild(fx.combo, 0);
            @SuppressWarnings("unchecked") JList<Object> l = (JList<Object>) popup.getList();
            fx.list = l;
            fx.list.setFixedCellWidth(340);
            fx.list.setSize(340, 28 * 3);
        });
        return fx;
    }

    private static double luminance(Color c) {
        double[] v = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
        for (int i = 0; i < 3; i++) {
            v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
    }

    private static double contrast(Color a, Color b) {
        double l1 = luminance(a);
        double l2 = luminance(b);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    @Test
    public void popupKeepsDeleteRendererAndSelectedRowHasReadableContrast() throws Exception {
        DeleteFixture fx = deleteFixture();
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("popup 的 list 沿用 combo 的 renderer，不會被換回系統預設",
                    fx.combo.getRenderer().getClass(), fx.list.getCellRenderer().getClass());
            assertTrue(fx.list.getCellRenderer().getClass().getName().contains("DeleteHistoryListCellRenderer"));
            Component selected = fx.list.getCellRenderer().getListCellRendererComponent(
                    fx.list, "尹到怡", 1, true, false);
            assertTrue("選取列文字與底色對比至少 4.5：1",
                    contrast(selected.getForeground(), selected.getBackground()) >= 4.5);
            Component plain = fx.list.getCellRenderer().getListCellRendererComponent(
                    fx.list, "辦公室筆電", 2, false, false);
            assertTrue(contrast(plain.getForeground(), plain.getBackground()) >= 4.5);
        });
    }

    /**
     * 只直接呼叫 RecentValuesHelper 自己掛在清單上的滑鼠監聽（headless 下 JList 的
     * processMouseEvent 會因 BasicComboPopup 取 menu 快捷鍵遮罩而丟 HeadlessException）。
     */
    private static void press(JList<Object> list, int x, int y) {
        for (int id : new int[] {java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED}) {
            java.awt.event.MouseEvent e = new java.awt.event.MouseEvent(list, id, System.currentTimeMillis(),
                    id == java.awt.event.MouseEvent.MOUSE_PRESSED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0,
                    x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
            for (java.awt.event.MouseListener l : list.getMouseListeners()) {
                if (!l.getClass().getName().startsWith(RecentValuesHelper.class.getName())) {
                    continue;
                }
                if (id == java.awt.event.MouseEvent.MOUSE_PRESSED) {
                    l.mousePressed(e);
                } else {
                    l.mouseReleased(e);
                }
            }
        }
    }

    @Test
    public void clickingCrossRemovesOnlyThatHistoryEntryAndKeepsCurrentId() throws Exception {
        DeleteFixture fx = deleteFixture();
        SwingUtilities.invokeAndWait(() -> {
            // 第 1 列「尹到怡」的 ×（最右側 36px 內）
            press(fx.list, 340 - 12, 28 + 14);
            assertEquals(List.of("尹到怡3", "辦公室筆電"), fx.history);
            assertEquals(1, fx.changed);
            assertEquals("目前 ID 不變、沒有被點到的那列選走", "尹到怡3", RecentValuesHelper.getValue(fx.combo));
            assertEquals(2, fx.combo.getItemCount());
        });
    }

    @Test
    public void currentIdHasNoCrossAndCannotBeDeleted() throws Exception {
        DeleteFixture fx = deleteFixture();
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(RecentValuesHelper.isDeletable(fx.combo, "尹到怡3"));
            assertTrue(RecentValuesHelper.isDeletable(fx.combo, "尹到怡"));
            Component current = fx.list.getCellRenderer().getListCellRendererComponent(
                    fx.list, "尹到怡3", 0, false, false);
            assertEquals(Boolean.FALSE, ((JComponent) current).getClientProperty("recentValues.deletable"));
            press(fx.list, 340 - 12, 14);
            assertEquals(3, fx.history.size());
            assertEquals(3, fx.combo.getItemCount());
            assertEquals(0, fx.changed);
            assertEquals("尹到怡3", RecentValuesHelper.getValue(fx.combo));
        });
    }
}
