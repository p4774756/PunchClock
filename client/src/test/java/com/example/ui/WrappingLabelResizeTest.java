package com.example.ui;

import org.junit.Test;

import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1394：拖曳縮放時，折行標籤不應每一步都重量、重排一大堆。 */
public class WrappingLabelResizeTest {

    private static final String LONG = "這是一段會隨視窗寬度折行的說明文字，用來模擬設定頁裡那些提示與注意事項，"
            + "寬度一變高度就跟著變，所以每次拖曳縮放都會重新排版。https://example.com/some/very/long/path/for/testing";

    static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    private static JPanel page(int labels) {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        for (int i = 0; i < labels; i++) {
            body.add(new CompactShellPanels.WrappingLabel(LONG + i).trackWidth());
        }
        return body;
    }

    /** 模擬拖曳：從寬到窄再回寬，每一步一個事件，之後跑完排隊中的重排。 */
    private static int drag(JPanel body) throws Exception {
        int steps = 0;
        for (int w = 700; w >= 260; w -= 4) {
            steps++;
            step(body, w);
        }
        for (int w = 260; w <= 700; w += 4) {
            steps++;
            step(body, w);
        }
        return steps;
    }

    private static void step(JPanel body, int w) throws Exception {
        // 版面都在事件執行緒上跑，和真的視窗一樣；中間讓排隊的重排先跑完
        SwingUtilities.invokeAndWait(() -> {
            body.setSize(w, Math.max(1, body.getPreferredSize().height));
            layoutAll(body);
        });
        SwingUtilities.invokeAndWait(() -> { });
        SwingUtilities.invokeAndWait(() -> {
            body.setSize(w, Math.max(1, body.getPreferredSize().height));
            layoutAll(body);
        });
    }

    @Test
    public void dragResizeStaysCheap() throws Exception {
        JPanel body = page(12);
        SwingUtilities.invokeAndWait(() -> {
            body.setSize(700, 100);
            layoutAll(body);
        });
        SwingUtilities.invokeAndWait(() -> { });
        CompactShellPanels.WrappingLabel.measures.set(0);
        CompactShellPanels.WrappingLabel.relayoutsScheduled.set(0);

        int steps = drag(body);

        int measures = CompactShellPanels.WrappingLabel.measures.get();
        int relayouts = CompactShellPanels.WrappingLabel.relayoutsScheduled.get();
        System.out.println("#1394 steps=" + steps + " measures=" + measures + " relayouts=" + relayouts);
        // 每個標籤每一步最多量一兩次（寬度變了才要重量），不是每次問大小都量
        assertTrue("量折行次數太多：" + measures, measures <= steps * 12 * 2);
        // 同一輪多個標籤改寬度，只排一次，不是每個標籤各排一次（12 個標籤）
        assertTrue("重排次數太多：" + relayouts, relayouts <= steps);
        assertTrue("應該合併成約 1/12：" + relayouts, relayouts <= 12);
    }

    @Test
    public void cachedSizeFollowsTextWidthAndFont() {
        CompactShellPanels.WrappingLabel label = new CompactShellPanels.WrappingLabel(LONG);
        label.setWrapWidth(200);
        Dimension narrow = label.getPreferredSize();
        assertEquals(narrow, label.getPreferredSize());
        label.setWrapWidth(500);
        Dimension wide = label.getPreferredSize();
        assertTrue(wide.height < narrow.height);
        label.setWrapWidth(200);
        assertEquals(narrow, label.getPreferredSize());
        int before = CompactShellPanels.WrappingLabel.measures.get();
        label.setText(LONG + LONG);
        label.getPreferredSize();
        assertTrue("文字改了要重量", CompactShellPanels.WrappingLabel.measures.get() > before);
        label.setText(LONG);
        label.setFont(label.getFont().deriveFont(30f));
        CompactShellPanels.WrappingLabel fresh = new CompactShellPanels.WrappingLabel(LONG);
        fresh.setFont(label.getFont());
        fresh.setWrapWidth(200);
        assertEquals("字型改變後要跟全新標籤量到一樣", fresh.getPreferredSize(), label.getPreferredSize());
    }
}
