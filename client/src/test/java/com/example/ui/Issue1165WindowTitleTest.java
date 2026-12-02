package com.example.ui;

import org.junit.Assume;
import org.junit.Test;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1165：主視窗標題列顯示目前裝置 ID，並在變更時即時更新。 */
public class Issue1165WindowTitleTest {

    private static final String VERSION = "v4.4.6 · 147271c（建置 2026-12-01 10:07）";
    private static final String VERSION_ONLY = "v4.4.6";

    @Test
    public void windowTitleIncludesDeviceIdBeforeVersion() {
        assertEquals("SysHelper · 小貓  v4.4.6 · 147271c（建置 2026-12-01 10:07）",
                AppBranding.windowTitle(VERSION, "小貓"));
        assertEquals("SysHelper · 小貓  v4.4.6",
                AppBranding.windowTitle(VERSION_ONLY, " 小貓 "));
        assertEquals("SysHelper · 小貓",
                AppBranding.windowTitle("  ", "小貓"));
    }

    @Test
    public void windowTitleFallsBackWhenDeviceIdBlank() {
        assertEquals("SysHelper  v4.4.6 · 147271c（建置 2026-12-01 10:07）",
                AppBranding.windowTitle(VERSION, null));
        assertEquals("SysHelper  v4.4.6",
                AppBranding.windowTitle(VERSION_ONLY, "   "));
        assertEquals("SysHelper  v4.4.6",
                AppBranding.windowTitle(VERSION_ONLY, ""));
        assertEquals("SysHelper",
                AppBranding.windowTitle(null, null));
        assertEquals("SysHelper  v4.4.6",
                AppBranding.windowTitle(VERSION_ONLY));
    }

    @Test
    public void mainTitleKeepsDeviceIdAndDropsBuildInfo() {
        String full = AppBranding.windowTitle(VERSION, "小貓");
        assertEquals("SysHelper · 小貓 v4.4.6", WindowChrome.mainTitle(full));
        assertEquals("SysHelper · 小貓 v4.4.6",
                WindowChrome.mainTitle("SysHelper · 小貓 v4.4.6"));
        assertEquals("SysHelper v4.4.6", WindowChrome.mainTitle(
                AppBranding.windowTitle(VERSION, "")));
        assertEquals("SysHelper v4.0.0", WindowChrome.mainTitle(
                "SysHelper  v4.0.0 · a1b2c3d（提交 2026-11-06 14:05）"));
        assertEquals("SysHelper v4.0.0", WindowChrome.mainTitle("SysHelper v4.0.0"));
    }

    @Test
    public void fittedTitlePicksFullOnWideAndMainOnNarrow() {
        FontMetrics metrics = fixedMetrics(10);
        String full = AppBranding.windowTitle(VERSION, "小貓");
        String main = WindowChrome.mainTitle(full);
        assertEquals(full, WindowChrome.fittedTitle(full, metrics, 10_000));
        int mainWidth = metrics.stringWidth(main);
        int fullWidth = metrics.stringWidth(full);
        assertTrue(fullWidth > mainWidth);
        assertEquals(main, WindowChrome.fittedTitle(full, metrics, mainWidth));
        assertEquals(main, WindowChrome.fittedTitle(full, metrics, fullWidth - 10));
    }

    @Test
    public void fittedTitleEllipsizesLongDeviceId() {
        FontMetrics metrics = fixedMetrics(10);
        String longId = "這是一個非常非常非常長的裝置識別名稱用來確認省略";
        String full = AppBranding.windowTitle(VERSION, longId);
        String main = WindowChrome.mainTitle(full);
        int tight = metrics.stringWidth("SysHelper · 這是一個非常...") + metrics.stringWidth(" v4.4.6");
        tight = Math.min(tight, metrics.stringWidth(main) - 40);
        String shown = WindowChrome.fittedTitle(full, metrics, tight);
        assertTrue("應省略長裝置 ID: " + shown, shown.contains("..."));
        assertTrue("應保留開頭「SysHelper · 」: " + shown, shown.startsWith("SysHelper · "));
        assertTrue("盡量保留版本: " + shown, shown.contains("v4.4.6") || shown.startsWith("SysHelper · "));
        assertTrue("省略後不得寬於可用空間", metrics.stringWidth(shown) <= tight);
        assertFalse(shown.contains("147271c"));
        assertFalse(shown.contains("建置"));
    }

    @Test
    public void setWindowTitleUpdatesLiveWhenDeviceIdChanges() throws Exception {
        Assume.assumeFalse("headless JVM cannot create frames", GraphicsEnvironment.isHeadless());
        JFrame[] holder = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            holder[0] = frame;
            String initial = AppBranding.windowTitle(VERSION, "公司電腦");
            WindowChrome.install(frame, initial, null,
                    new Font(Font.SANS_SERIF, Font.BOLD, 13),
                    new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            frame.setSize(1100, 200);
            frame.doLayout();
            assertEquals(initial, frame.getTitle());
            WindowChrome.setWindowTitle(frame, AppBranding.windowTitle(VERSION, "小貓"));
            assertEquals(AppBranding.windowTitle(VERSION, "小貓"), frame.getTitle());
            String shown = WindowChrome.shownTitle(frame);
            assertNotNull(shown);
            assertTrue("即時更新後應看到新裝置 ID: " + shown, shown.contains("小貓"));
            assertFalse("不應再留下舊裝置 ID: " + shown, shown.contains("公司電腦"));
        });
        SwingUtilities.invokeAndWait(() -> holder[0].dispose());
    }

    @Test
    public void longDeviceIdDoesNotPushControlsOffTheTitleBar() throws Exception {
        Assume.assumeFalse("headless JVM cannot create frames", GraphicsEnvironment.isHeadless());
        JFrame[] holder = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            holder[0] = frame;
            String full = AppBranding.windowTitle(VERSION,
                    "這是一個超級超級超級長到會把按鈕擠出去的裝置識別名稱");
            WindowChrome.install(frame, full, null,
                    new Font(Font.SANS_SERIF, Font.BOLD, 13),
                    new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            frame.setSize(420, 160);
            frame.doLayout();
            JPanel bar = findMarked(frame.getContentPane(), "punchclock.titleBar");
            assertNotNull(bar);
            bar.doLayout();
            Component titleName = findNamed(bar, "punchclock.titleName");
            Component collapse = findNamed(bar, "punchclock.titleCollapseGlyph");
            JButton close = findButton(frame, "關閉");
            JButton min = findButton(frame, "最小化");
            assertNotNull(titleName);
            assertNotNull(collapse);
            assertNotNull(close);
            assertNotNull(min);
            Rectangle barBounds = new Rectangle(0, 0, bar.getWidth(), bar.getHeight());
            assertTrue("省略三角應留在標題列內", barBounds.contains(collapse.getBounds()));
            assertTrue("關閉按鈕應留在標題列內",
                    collapse.getX() + collapse.getWidth() <= close.getX()
                            || barBounds.intersects(close.getBounds()));
            assertTrue("最小化按鈕不可超出標題列右側",
                    min.getX() + min.getWidth() <= bar.getWidth() + 2);
            assertTrue("關閉按鈕不可超出標題列右側",
                    close.getX() + close.getWidth() <= bar.getWidth() + 2);
            String shown = WindowChrome.shownTitle(frame);
            assertNotNull(shown);
            assertTrue("長 ID 應省略或縮成主標題: " + shown,
                    shown.contains("...") || shown.equals(WindowChrome.mainTitle(full)));
            assertTrue(shown.startsWith("SysHelper"));
        });
        SwingUtilities.invokeAndWait(() -> holder[0].dispose());
    }

    private static FontMetrics fixedMetrics(int unit) {
        Font font = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        return new FontMetrics(font) {
            @Override
            public int stringWidth(String str) {
                return str == null ? 0 : str.length() * unit;
            }

            @Override
            public int charsWidth(char[] data, int off, int len) {
                return Math.max(0, len) * unit;
            }
        };
    }

    private static JButton findButton(Container root, String tooltip) {
        for (Component child : root.getComponents()) {
            if (child instanceof JButton && tooltip.equals(((JButton) child).getToolTipText())) {
                return (JButton) child;
            }
            if (child instanceof Container) {
                JButton found = findButton((Container) child, tooltip);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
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
