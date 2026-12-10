package com.example.plugin.peers;

import org.junit.Test;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1637 聊天捲軸換 UI 後，舊的 hover 監聽器要被拿掉，滑鼠事件不再 NPE。 */
public class Issue1637ScrollBarListenerTest {

    private static void onEdt(Runnable r) throws Exception {
        AtomicReference<Throwable> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                err.set(t);
            }
        });
        if (err.get() != null) {
            throw new AssertionError(err.get());
        }
    }

    private static void fireAll(JScrollBar bar) {
        long now = System.currentTimeMillis();
        int[] ids = {MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_PRESSED,
                MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_EXITED};
        for (int id : ids) {
            MouseEvent e = new MouseEvent(bar, id, now, 0, 2, 2, 1, false, MouseEvent.BUTTON1);
            for (MouseListener l : bar.getMouseListeners()) {
                if (id == MouseEvent.MOUSE_ENTERED) {
                    l.mouseEntered(e);
                } else if (id == MouseEvent.MOUSE_PRESSED) {
                    l.mousePressed(e);
                } else if (id == MouseEvent.MOUSE_RELEASED) {
                    l.mouseReleased(e);
                } else {
                    l.mouseExited(e);
                }
            }
        }
    }

    private static long countHover(JScrollBar bar) {
        return Arrays.stream(bar.getMouseListeners())
                .filter(l -> l.getClass().getName().startsWith(PeerChatScrollBar.ThinBarUI.class.getName() + "$"))
                .count();
    }

    @Test
    public void reinstallingUiRemovesOldListenerAndEventsDoNotThrow() throws Exception {
        onEdt(() -> {
            JScrollPane scroll = new JScrollPane(new JTextArea(40, 20));
            PeerChatScrollBar.install(scroll);
            JScrollBar bar = scroll.getVerticalScrollBar();
            PeerChatScrollBar.ThinBarUI first = (PeerChatScrollBar.ThinBarUI) bar.getUI();
            MouseListener firstListener = first.hoverListenerForTest();
            assertNotNull(firstListener);
            assertEquals(1L, countHover(bar));
            fireAll(bar);

            // 換一顆新的 ThinBarUI：舊實例 uninstallUI 後 scrollbar 變 null，舊監聽器必須已拿掉
            bar.setUI(new PeerChatScrollBar.ThinBarUI());
            assertNull(first.hoverListenerForTest());
            assertFalse(Arrays.asList(bar.getMouseListeners()).contains(firstListener));
            assertEquals(1L, countHover(bar));
            fireAll(bar);

            // updateUI() 換成 L&F 預設 UI：ThinBarUI 的監聽器全部消失，事件照樣不拋例外
            bar.updateUI();
            assertEquals(0L, countHover(bar));
            fireAll(bar);

            // 再裝回來也只會有一顆
            PeerChatScrollBar.install(scroll);
            assertEquals(1L, countHover(bar));
            fireAll(bar);
        });
    }

    @Test
    public void staleListenerOnUninstalledUiIsNullSafe() throws Exception {
        onEdt(() -> {
            JScrollBar bar = new JScrollBar(JScrollBar.VERTICAL);
            PeerChatScrollBar.ThinBarUI ui = new PeerChatScrollBar.ThinBarUI();
            bar.setUI(ui);
            MouseListener l = ui.hoverListenerForTest();
            assertNotNull(l);
            ui.uninstallUI(bar);
            // 就算有人還拿著舊監聽器呼叫，也不能 NPE
            MouseEvent e = new MouseEvent(bar, MouseEvent.MOUSE_ENTERED, 0, 0, 1, 1, 1, false);
            l.mouseEntered(e);
            l.mousePressed(e);
            l.mouseReleased(e);
            l.mouseExited(e);
            assertTrue(Arrays.stream(bar.getMouseListeners()).noneMatch(x -> x == l));
        });
    }
}
