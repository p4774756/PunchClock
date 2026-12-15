package com.example.plugin.peers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.example.plugin.ui.StateColors;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import org.junit.Test;

/** #1899 聊天視窗右鍵選單：一般、滑過、停用三種狀態的字色與底色都要看得清楚。 */
public class ChatMenuStyleTest {

    private static final double MIN_CONTRAST = 4.5;

    private static BufferedImage paint(JMenuItem item, boolean armed, boolean enabled) {
        item.setEnabled(enabled);
        item.getModel().setArmed(armed);
        item.setSize(item.getPreferredSize());
        BufferedImage image = new BufferedImage(
                Math.max(1, item.getWidth()), Math.max(1, item.getHeight()), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        item.paint(g);
        g.dispose();
        return image;
    }

    /** 實際畫出來：左上角當底色，找出跟底色反差最大的像素當字色。 */
    static double paintedContrast(BufferedImage image, Color expectedBackground) {
        Color bg = new Color(image.getRGB(1, 1));
        assertEquals("底色", expectedBackground.getRGB() & 0xFFFFFF, bg.getRGB() & 0xFFFFFF);
        double best = 1.0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                best = Math.max(best, StateColors.contrast(new Color(image.getRGB(x, y)), bg));
            }
        }
        return best;
    }

    private static void assertReadable(JMenuItem item) {
        assertTrue("不依賴 L&F：" + item.getText(), item.getUI() instanceof BasicMenuItemUI);
        assertTrue("一般狀態對比不足：" + item.getText(),
                paintedContrast(paint(item, false, true), ChatMenuStyle.background()) >= MIN_CONTRAST);
        assertTrue("滑過狀態對比不足：" + item.getText(),
                paintedContrast(paint(item, true, true), ChatMenuStyle.hoverBackground()) >= MIN_CONTRAST);
        BufferedImage disabled = paint(item, false, false);
        double ratio = paintedContrast(disabled, ChatMenuStyle.background());
        assertTrue("停用狀態對比不足：" + item.getText() + " " + ratio, ratio >= MIN_CONTRAST);
        item.setEnabled(true);
    }

    @Test
    public void paletteHasContrastInAllStates() {
        assertTrue(StateColors.contrast(ChatMenuStyle.foreground(), ChatMenuStyle.background()) >= MIN_CONTRAST);
        assertTrue(StateColors.contrast(ChatMenuStyle.hoverForeground(), ChatMenuStyle.hoverBackground())
                >= MIN_CONTRAST);
        assertTrue(StateColors.contrast(ChatMenuStyle.disabledForeground(), ChatMenuStyle.background())
                >= MIN_CONTRAST);
    }

    @Test
    public void styledItemsPaintReadableInEveryState() {
        JPopupMenu menu = ChatMenuStyle.popup();
        JMenuItem a = ChatMenuStyle.item("複製選取文字");
        JMenuItem b = ChatMenuStyle.item("複製整則訊息");
        menu.add(a);
        menu.add(b);
        assertTrue(menu.getUI() instanceof BasicPopupMenuUI);
        assertReadable(a);
        assertReadable(b);
    }

    @Test
    public void lookAndFeelRefreshKeepsTheStyle() {
        JMenuItem item = ChatMenuStyle.item("剪下");
        item.updateUI();
        assertReadable(item);
    }

    @Test
    public void transcriptCopyMenuUsesTheStyledItems() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            PeerChatStore store = new PeerChatStore();
            PeerChatTranscript t = new PeerChatTranscript("alice", "SansSerif", 13);
            t.setSize(480, 400);
            t.append(store.addMessage("alice", false, "git fetch --prune 測試訊息", "", 1_000L));
            JPopupMenu menu = t.messageCopyMenuOf("測試訊息");
            assertNotNull(menu);
            assertTrue(menu.getUI() instanceof BasicPopupMenuUI);
            int items = 0;
            for (Component c : menu.getComponents()) {
                if (c instanceof JMenuItem) {
                    assertReadable((JMenuItem) c);
                    items++;
                }
            }
            assertEquals(2, items);
        });
    }

    @Test
    public void imageMenuUsesTheStyledItems() {
        JPopupMenu menu = PeerImageActions.createMenu("", null);
        for (Component c : menu.getComponents()) {
            if (c instanceof JMenuItem) {
                assertReadable((JMenuItem) c);
            }
        }
        assertTrue(menu.getComponentCount() >= 2);
    }
}
