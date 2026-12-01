package com.example.ui.hud;

import com.example.ui.AppBranding;
import org.junit.After;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.util.Calendar;
import java.util.GregorianCalendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1207 離屏渲染收合指針桌鐘（置頂開／關），不跳出 GUI 視窗。
 * 截圖寫到 {@code /tmp/oki-335-collapsed-clock-unpinned.png} 與
 * {@code /tmp/oki-335-collapsed-clock-pinned.png}。
 */
public class Issue1207CollapsedClockTest {

    private static final File UNPINNED = new File("/tmp/oki-335-collapsed-clock-unpinned.png");
    private static final File PINNED = new File("/tmp/oki-335-collapsed-clock-pinned.png");
    private static final int W = ShellDimensions.MINI_WIDTH;
    private static final int H = ShellDimensions.MINI_HEIGHT;

    @After
    public void tearDownShell() throws Exception {
        // 測試裡若啟動了 AnimeShell 計時器，確保在 dispose／removeNotify 後停下。
    }

    @Test
    public void renderPinnedAndUnpinnedOffscreenPngs() throws Exception {
        Calendar time = new GregorianCalendar(2026, Calendar.DECEMBER, 1, 10, 10, 35);
        BufferedImage girl = BabyAssets.load().prone();

        CollapsedDesktopClock.View unpinned = baseView(time, girl, false);
        CollapsedDesktopClock.View pinned = baseView(time, girl, true);

        BufferedImage unpinnedImage = CollapsedDesktopClock.render(W, H, unpinned);
        BufferedImage pinnedImage = CollapsedDesktopClock.render(W, H, pinned);

        assertEquals(W, unpinnedImage.getWidth());
        assertEquals(H, unpinnedImage.getHeight());
        assertEquals(W, pinnedImage.getWidth());
        assertEquals(H, pinnedImage.getHeight());

        assertTrue("title bar should be dark navy", isDarkNavy(unpinnedImage, W / 2, 8 + CollapsedDesktopClock.FRAME));
        Rectangle clock = CollapsedDesktopClock.clockBounds(W, H);
        int cx = clock.x + clock.width / 2;
        int cy = clock.y + clock.height / 2;
        assertTrue("clock face should be cream-white", isCream(unpinnedImage, cx, cy - clock.height / 5));
        assertTrue("bottom status strip should be classic gray", isClassicGray(
                unpinnedImage, 24, H - CollapsedDesktopClock.STATUS_HEIGHT / 2 - 1));

        Rectangle pin = CollapsedDesktopClock.pinButtonBounds(W, H);
        int pinDiff = regionDiff(unpinnedImage, pinnedImage, pin);
        assertTrue("pinned pin button should look pressed/highlighted, diff=" + pinDiff, pinDiff > 80);

        // 未置頂／置頂時鐘面應幾乎相同（只有圖釘區不同）
        int faceDiff = regionDiff(unpinnedImage, pinnedImage, new Rectangle(
                clock.x + 8, clock.y + 8, clock.width - 16, clock.height - 16));
        assertTrue("clock face should stay the same when toggling pin, diff=" + faceDiff, faceDiff < 10);

        ImageIO.write(unpinnedImage, "png", UNPINNED);
        ImageIO.write(pinnedImage, "png", PINNED);
        assertTrue(UNPINNED.isFile() && UNPINNED.length() > 1000);
        assertTrue(PINNED.isFile() && PINNED.length() > 1000);
    }

    @Test
    public void secondHandMovesWhenTimeChanges() {
        Calendar t1 = new GregorianCalendar(2026, Calendar.DECEMBER, 1, 10, 10, 10);
        Calendar t2 = new GregorianCalendar(2026, Calendar.DECEMBER, 1, 10, 10, 40);
        CollapsedDesktopClock.View a = baseView(t1, null, false);
        CollapsedDesktopClock.View b = baseView(t2, null, false);
        BufferedImage imgA = CollapsedDesktopClock.render(W, H, a);
        BufferedImage imgB = CollapsedDesktopClock.render(W, H, b);
        Rectangle clock = CollapsedDesktopClock.clockBounds(W, H);
        int diff = regionDiff(imgA, imgB, clock);
        assertTrue("second hand should move between 10s and 40s, diff=" + diff, diff > 40);
    }

    @Test
    public void pinHitRegionIsOnTheTitleBar() {
        Rectangle pin = CollapsedDesktopClock.pinButtonBounds(W, H);
        assertTrue(CollapsedDesktopClock.hitPin(pin.x + pin.width / 2, pin.y + pin.height / 2, W, H));
        assertFalse(CollapsedDesktopClock.hitPin(W / 2, H / 2, W, H));
        assertFalse(CollapsedDesktopClock.hitPin(8, 8, W, H));
        assertEquals("置頂在最上層", CollapsedDesktopClock.pinToolTip(false));
        assertEquals("取消置頂", CollapsedDesktopClock.pinToolTip(true));
    }

    @Test
    public void animeShellPreviewUsesClockChromeAndTimerStops() throws Exception {
        BufferedImage preview = AnimeShell.renderShellPreview(W, H, true);
        assertEquals(W, preview.getWidth());
        assertEquals(H, preview.getHeight());
        assertTrue("shell preview title bar should be dark navy",
                isDarkNavy(preview, W / 2, 8 + CollapsedDesktopClock.FRAME));

        AnimeShell[] holder = new AnimeShell[1];
        runEdt(() -> {
            JTabbedPane pane = new JTabbedPane();
            pane.addTab("", new JPanel());
            AnimeShell shell = new AnimeShell(null, pane);
            shell.setSize(W, H);
            shell.setMiniMode(true);
            shell.setMiniStatusText("正常 HTTP POST 正常");
            shell.addNotify();
            holder[0] = shell;
        });
        try {
            assertTrue(holder[0].miniClockTimerRunningForTests());
        } finally {
            runEdt(() -> holder[0].removeNotify());
        }
        assertFalse(holder[0].miniClockTimerRunningForTests());
    }

    private static CollapsedDesktopClock.View baseView(Calendar time, BufferedImage girl, boolean pinned) {
        CollapsedDesktopClock.View view = new CollapsedDesktopClock.View();
        view.pinned = pinned;
        view.online = true;
        view.statusText = "正常 HTTP POST 正常";
        view.title = AppBranding.DISPLAY_NAME;
        view.girl = girl;
        view.time = time;
        return view;
    }

    private static void runEdt(Runnable action) throws InvocationTargetException, InterruptedException {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeAndWait(action);
        }
    }

    private static boolean isDarkNavy(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return b > r + 10 && b > g && r < 80 && g < 90 && b < 140 && (r + g + b) < 220;
    }

    private static boolean isCream(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y);
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return r > 200 && g > 190 && b > 170 && r >= g && g >= b - 8;
    }

    private static boolean isClassicGray(BufferedImage image, int x, int y) {
        int rgb = image.getRGB(x, y) & 0xFFFFFF;
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        // #C0C0C0 附近，允許立體邊與抗鋸齒偏移
        return Math.abs(r - 192) < 50 && Math.abs(g - 192) < 50 && Math.abs(b - 192) < 50
                && Math.abs(r - g) < 20 && Math.abs(g - b) < 20;
    }

    private static int regionDiff(BufferedImage a, BufferedImage b, Rectangle box) {
        int diff = 0;
        int x0 = Math.max(0, box.x);
        int y0 = Math.max(0, box.y);
        int x1 = Math.min(a.getWidth(), Math.min(b.getWidth(), box.x + box.width));
        int y1 = Math.min(a.getHeight(), Math.min(b.getHeight(), box.y + box.height));
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    diff++;
                }
            }
        }
        return diff;
    }
}
