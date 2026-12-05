package com.example.plugin.peers;

import com.example.ui.WindowChrome;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.JFrame;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1240 只有註冊迷你切換者的主視窗才有折疊三角，聊天等子視窗點標題列只拖曳、不折疊主程式。
 * 視窗不會顯示出來；點擊用合成滑鼠事件直接送到標題元件。
 */
public class Issue1240TitleBarFoldTest {

    @Test
    public void mainFrameWithToggleShowsGlyphAndFoldsOnTitleClick() {
        Assume.assumeFalse("headless JVM cannot create frames", GraphicsEnvironment.isHeadless());
        AtomicInteger toggles = new AtomicInteger();
        JFrame main = chromeFrame();
        try {
            WindowChrome.setTitleBarMiniToggle(main, toggles::incrementAndGet);
            Container bar = titleBar(main);
            Component glyph = findNamed(bar, "punchclock.titleCollapseGlyph");
            Component name = findNamed(bar, "punchclock.titleName");
            assertNotNull(glyph);
            assertTrue("main window shows the collapse triangle", glyph.isVisible());
            assertEquals(Boolean.TRUE, ((javax.swing.JComponent) name).getClientProperty(WindowChrome.TITLE_MINI_ZONE));
            assertTrue(WindowChrome.hasTitleBarMiniToggle(main));

            click(name, main);
            assertEquals(1, toggles.get());
            click(glyph, main);
            assertEquals(2, toggles.get());
        } finally {
            main.dispose();
        }
    }

    @Test
    public void frameWithoutToggleHidesGlyphAndNeverFolds() {
        Assume.assumeFalse("headless JVM cannot create frames", GraphicsEnvironment.isHeadless());
        AtomicInteger mainToggles = new AtomicInteger();
        JFrame main = chromeFrame();
        JFrame child = chromeFrame();
        try {
            WindowChrome.setTitleBarMiniToggle(main, mainToggles::incrementAndGet);

            Container bar = titleBar(child);
            Component glyph = findNamed(bar, "punchclock.titleCollapseGlyph");
            Component name = findNamed(bar, "punchclock.titleName");
            assertNotNull(glyph);
            assertFalse("child window must not show the collapse triangle", glyph.isVisible());
            assertNull(((javax.swing.JComponent) name).getClientProperty(WindowChrome.TITLE_MINI_ZONE));
            assertFalse(WindowChrome.hasTitleBarMiniToggle(child));
            assertTrue(WindowChrome.hasTitleBarMiniToggle(main));

            click(name, child);
            click(glyph, child);
            assertEquals("clicking a child title bar must never fold the main app", 0, mainToggles.get());
        } finally {
            child.dispose();
            main.dispose();
        }
    }

    @Test
    public void unregisteringToggleHidesGlyphAgain() {
        Assume.assumeFalse("headless JVM cannot create frames", GraphicsEnvironment.isHeadless());
        JFrame frame = chromeFrame();
        try {
            WindowChrome.setTitleBarMiniToggle(frame, () -> { });
            Component glyph = findNamed(titleBar(frame), "punchclock.titleCollapseGlyph");
            assertTrue(glyph.isVisible());
            WindowChrome.setTitleBarMiniToggle(frame, null);
            assertFalse(glyph.isVisible());
            assertFalse(WindowChrome.hasTitleBarMiniToggle(frame));
        } finally {
            frame.dispose();
        }
    }

    @Test
    public void peerChatWindowHasNoCollapseGlyphAndDoesNotFoldTheMainWindow() throws Exception {
        Assume.assumeFalse("headless JVM cannot create the chat window", GraphicsEnvironment.isHeadless());
        AtomicInteger mainToggles = new AtomicInteger();
        JFrame main = chromeFrame();
        PeerChatWindow chat = new PeerChatWindow("bob", new PeerChatWindow.Host() {
            @Override
            public boolean canSend(String peerId) {
                return true;
            }

            @Override
            public void sendMessage(String peerId, String text, String imageEncoded,
                                    java.util.function.Consumer<Boolean> done) {
                done.accept(true);
            }

            @Override
            public boolean sendQueuedFiles(String peerId, Component owner, List<Path> files) {
                return true;
            }

            @Override
            public void chatClosed(PeerChatWindow window) {
            }
        }, null, List.of(), false);
        try {
            WindowChrome.setTitleBarMiniToggle(main, mainToggles::incrementAndGet);
            Container bar = titleBar(chat);
            Component glyph = findNamed(bar, "punchclock.titleCollapseGlyph");
            Component name = findNamed(bar, "punchclock.titleName");
            assertNotNull(glyph);
            assertFalse("chat window title bar must not show ▼", glyph.isVisible());
            assertNull(((javax.swing.JComponent) name).getClientProperty(WindowChrome.TITLE_MINI_ZONE));
            String tip = ((javax.swing.JComponent) name).getToolTipText();
            assertTrue("no fold tooltip on a chat title", tip == null || !tip.contains("迷你"));

            click(name, chat);
            assertEquals(0, mainToggles.get());
        } finally {
            chat.dispose();
            main.dispose();
        }
    }

    private static JFrame chromeFrame() {
        JFrame frame = new JFrame("小測試 v4.0.0");
        WindowChrome.install(frame, frame.getTitle(), null,
                new Font(Font.SANS_SERIF, Font.BOLD, 13),
                new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        frame.setSize(720, 480);
        return frame;
    }

    private static Container titleBar(JFrame frame) {
        Container bar = findMarked(frame.getRootPane(), "punchclock.titleBar");
        assertNotNull(bar);
        return bar;
    }

    /** 在（未顯示的）視窗上送一次沒有位移的左鍵按放。 */
    private static void click(Component target, JFrame frame) {
        Point screen = new Point(frame.getX() + 40, frame.getY() + 10);
        target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0,
                4, 4, screen.x, screen.y, 1, false, MouseEvent.BUTTON1));
        target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                4, 4, screen.x, screen.y, 1, false, MouseEvent.BUTTON1));
    }

    private static Component findNamed(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) {
                return child;
            }
            if (child instanceof Container) {
                Component found = findNamed((Container) child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JPanel findMarked(Component root, String key) {
        if (root instanceof JPanel && Boolean.TRUE.equals(((JPanel) root).getClientProperty(key))) {
            return (JPanel) root;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                JPanel found = findMarked(child, key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
