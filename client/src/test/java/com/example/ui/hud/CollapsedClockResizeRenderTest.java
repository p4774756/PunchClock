package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Calendar;
import java.util.GregorianCalendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 離屏渲染小／預設／大三種收合時鐘尺寸，確認等比例縮放後標題、錶面與釘選鈕仍清晰且無裁切。
 * PNG 寫到 {@code target/clock-resize-screenshots/}，不跳出 GUI 視窗。
 */
public class CollapsedClockResizeRenderTest {

    private static final File OUT_DIR = new File("target/clock-resize-screenshots");

    @Test
    public void rendersSharpProportionalClocksAtSmallDefaultAndLargeSizes() throws Exception {
        Calendar time = new GregorianCalendar(2026, Calendar.DECEMBER, 2, 15, 10, 35);
        DimensionCase[] cases = {
                new DimensionCase("small", ShellDimensions.MINI_MIN_WIDTH, ShellDimensions.MINI_MIN_HEIGHT),
                new DimensionCase("default", ShellDimensions.MINI_WIDTH, ShellDimensions.MINI_HEIGHT),
                new DimensionCase("large", ShellDimensions.MINI_MAX_WIDTH, ShellDimensions.MINI_MAX_HEIGHT)
        };

        assertTrue(OUT_DIR.mkdirs() || OUT_DIR.isDirectory());

        BufferedImage previous = null;
        int previousWidth = 0;
        for (DimensionCase item : cases) {
            CollapsedDesktopClock.View view = new CollapsedDesktopClock.View();
            view.pinned = false;
            view.heartbeat = CollapsedDesktopClock.Heartbeat.CONNECTED;
            view.time = time;

            BufferedImage image = CollapsedDesktopClock.render(item.width, item.height, view);
            assertEquals(item.width, image.getWidth());
            assertEquals(item.height, image.getHeight());

            CollapsedDesktopClock.Metrics m = CollapsedDesktopClock.Metrics.of(item.width, item.height);
            Rectangle clock = CollapsedDesktopClock.clockBounds(item.width, item.height, m);
            assertEquals("clock face must stay square at " + item.name, clock.width, clock.height);
            assertTrue("clock should have a generous face at " + item.name, clock.width >= 90);
            assertTrue("clock should sit below the title bar", clock.y >= m.frame + m.titleHeight);
            assertTrue("clock should not clip the bottom frame", clock.y + clock.height <= item.height - m.frame);
            assertTrue("clock should not clip the side frames", clock.x >= m.frame
                    && clock.x + clock.width <= item.width - m.frame);

            int titleSampleY = m.frame + Math.max(2, m.titleHeight / 3);
            assertTrue("title bar should be dark navy at " + item.name,
                    isDarkNavy(image, item.width / 2, titleSampleY));
            int cx = clock.x + clock.width / 2;
            int cy = clock.y + clock.height / 2;
            assertTrue("clock face should be cream-white at " + item.name,
                    isCream(image, cx, cy - Math.max(8, clock.height / 6)));
            assertTrue("bottom panel should stay classic gray at " + item.name,
                    isClassicGray(image, Math.max(8, m.frame + 4), item.height - Math.max(8, m.frame + 6)));

            Rectangle pin = CollapsedDesktopClock.pinButtonBounds(item.width, item.height, m);
            assertTrue("pin stays on the title bar at " + item.name,
                    pin.y >= m.frame && pin.y + pin.height <= m.frame + m.titleHeight);
            assertFalse("pin should not sit in the clock face", clock.intersects(pin));
            assertTrue("pin should be inside the window", pin.x >= 0 && pin.x + pin.width <= item.width);

            // 標題列高度應隨寬度等比例變大，三個尺寸彼此不同
            if (previous != null) {
                assertTrue(item.name + " title should be taller than the previous size",
                        m.titleHeight > CollapsedDesktopClock.Metrics.of(previousWidth, previous.getHeight()).titleHeight);
                assertTrue(item.name + " clock should be larger than the previous size",
                        clock.width > CollapsedDesktopClock.clockBounds(previousWidth, previous.getHeight()).width);
            }
            previous = image;
            previousWidth = item.width;

            File png = new File(OUT_DIR, "collapsed-clock-" + item.name + ".png");
            ImageIO.write(image, "png", png);
            assertTrue(png.getName() + " should be written", png.isFile() && png.length() > 1000);
        }
    }

    private static final class DimensionCase {
        final String name;
        final int width;
        final int height;

        DimensionCase(String name, int width, int height) {
            this.name = name;
            this.width = width;
            this.height = height;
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
        return Math.abs(r - 192) < 50 && Math.abs(g - 192) < 50 && Math.abs(b - 192) < 50
                && Math.abs(r - g) < 20 && Math.abs(g - b) < 20;
    }
}
