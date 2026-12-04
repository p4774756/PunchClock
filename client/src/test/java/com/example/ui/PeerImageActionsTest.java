package com.example.ui;

import com.example.service.PeerImage;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1283 圖片縮圖：左鍵才預覽，右鍵／popup trigger 不誤開預覽，改出複製／另存選單。 */
public class PeerImageActionsTest {

    private static MouseEvent event(JLabel src, int id, int modifiers, int clicks, boolean popup, int button) {
        return new MouseEvent(src, id, 0L, modifiers, 3, 3, clicks, popup, button);
    }

    @Test
    public void onlyPlainLeftSingleClickOpensPreview() {
        JLabel l = new JLabel();
        assertTrue(PeerImageActions.opensPreview(
                event(l, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON1_DOWN_MASK, 1, false, MouseEvent.BUTTON1)));
        assertFalse("右鍵不開預覽", PeerImageActions.opensPreview(
                event(l, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON3_DOWN_MASK, 1, true, MouseEvent.BUTTON3)));
        assertFalse("macOS popup trigger（Ctrl+左鍵）不開預覽", PeerImageActions.opensPreview(
                event(l, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.CTRL_DOWN_MASK, 1, true, MouseEvent.BUTTON1)));
        assertFalse("中鍵不開預覽", PeerImageActions.opensPreview(
                event(l, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON2_DOWN_MASK, 1, false, MouseEvent.BUTTON2)));
        assertFalse(PeerImageActions.opensPreview(null));
    }

    @Test
    public void rightClickAndPopupTriggerShowMenuLeftDoesNot() {
        JLabel l = new JLabel();
        assertTrue(PeerImageActions.showsMenu(
                event(l, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON3_DOWN_MASK, 1, true, MouseEvent.BUTTON3)));
        assertTrue(PeerImageActions.showsMenu(
                event(l, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1_DOWN_MASK | MouseEvent.CTRL_DOWN_MASK, 1, true, MouseEvent.BUTTON1)));
        assertFalse(PeerImageActions.showsMenu(
                event(l, MouseEvent.MOUSE_PRESSED, MouseEvent.BUTTON1_DOWN_MASK, 1, false, MouseEvent.BUTTON1)));
    }

    @Test
    public void rightClickOnThumbnailDoesNotInvokeViewerButLeftClickDoes() throws Exception {
        BufferedImage img = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        String encoded = PeerImage.encode(img);
        assertNotNull(encoded);
        AtomicInteger opened = new AtomicInteger();
        JLabel thumb = new JLabel();
        PeerImageActions.attach(thumb, encoded, b -> opened.incrementAndGet());
        java.awt.event.MouseListener[] ls = thumb.getMouseListeners();
        MouseEvent right = event(thumb, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON3_DOWN_MASK, 1, true, MouseEvent.BUTTON3);
        for (java.awt.event.MouseListener ml : ls) {
            ml.mouseClicked(right);
        }
        assertEquals(0, opened.get());
        MouseEvent left = event(thumb, MouseEvent.MOUSE_CLICKED, MouseEvent.BUTTON1_DOWN_MASK, 1, false, MouseEvent.BUTTON1);
        for (java.awt.event.MouseListener ml : ls) {
            ml.mouseClicked(left);
        }
        assertEquals(1, opened.get());
    }

    @Test
    public void menuHasCopyAndSaveItems() {
        JPopupMenu menu = PeerImageActions.createMenu("x", new JLabel());
        JMenuItem copy = (JMenuItem) menu.getClientProperty("punchclock.copyImage");
        JMenuItem save = (JMenuItem) menu.getClientProperty("punchclock.saveImage");
        assertEquals("複製圖片", copy.getText());
        assertEquals("另存圖片…", save.getText());
        assertEquals(2, menu.getComponentCount());
    }
}
