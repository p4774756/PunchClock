package com.example.ui;

import org.junit.Test;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1157：粉色填色上下滿版；走路／跑步朝右往前。
 */
public class Issue1157FullHeightProgressTest {

    @Test
    public void fillUsesFullTrackHeight() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);
            ui.freezeAtValue(700);
            BufferedImage image = paint(bar);
            assertEquals("track should use the inner height",
                    bar.getHeight() - bar.getInsets().top - bar.getInsets().bottom,
                    ui.lastTrackHeightForTest());
            assertEquals(bar.getInsets().top, ui.lastTrackYForTest());

            int midX = ui.lastFillEdgeXForTest() / 2;
            if (midX < 2) {
                midX = Math.max(2, ui.lastFillEdgeXForTest() - 2);
            }
            int topY = ui.lastTrackYForTest() + 2;
            int midY = ui.lastTrackYForTest() + ui.lastTrackHeightForTest() / 2;
            int botY = ui.lastTrackYForTest() + ui.lastTrackHeightForTest() - 3;
            assertTrue("pink should reach the top of the track, not only the bottom strip",
                    isPinkish(image.getRGB(midX, topY)));
            assertTrue("pink should fill the vertical middle",
                    isPinkish(image.getRGB(midX, midY)));
            assertTrue("pink should reach the bottom of the track",
                    isPinkish(image.getRGB(midX, botY)));
        });
    }

    @Test
    public void percentTextStaysReadableOverFullHeightFill() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);
            ui.freezeAtValue(1000);
            BufferedImage image = paint(bar);
            assertTrue("100% fill should reach the percent text",
                    ui.lastFillEdgeXForTest() >= ui.lastTextLeftXForTest());
            int sx = ui.lastTextLeftXForTest() + 2;
            int sy = ui.lastTrackYForTest() + ui.lastTrackHeightForTest() / 2;
            // 深色字在粉色上：取文字區域附近應有明顯深色像素，且與粉色不同。
            boolean foundDarkInk = false;
            int minX = Math.max(0, ui.lastTextLeftXForTest());
            int maxX = image.getWidth() - 2;
            int minY = Math.max(0, ui.lastTrackYForTest());
            int maxY = Math.min(image.getHeight() - 1,
                    ui.lastTrackYForTest() + ui.lastTrackHeightForTest());
            for (int y = minY; y <= maxY; y++) {
                for (int x = minX; x <= maxX; x++) {
                    int rgb = image.getRGB(x, y);
                    int r = (rgb >> 16) & 0xff;
                    int g = (rgb >> 8) & 0xff;
                    int b = rgb & 0xff;
                    if (r < 80 && g < 70 && b < 100) {
                        foundDarkInk = true;
                    }
                }
            }
            assertTrue("100% label should use dark ink over the pink fill (scanned "
                            + minX + "," + minY + "-" + maxX + "," + maxY + " sample "
                            + Integer.toHexString(image.getRGB(Math.min(sx, maxX), Math.min(sy, maxY))) + ")",
                    foundDarkInk);
        });
    }

    @Test
    public void walkAndRunFaceRightWhenProgressMovesForward() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);
            ui.freezeAtWalkFrame(230, 2);
            assertTrue(ui.facingRightForTest());
            assertEquals("WALK", ui.motionForTest());
            BufferedImage walkRight = ui.spriteForTest();

            ui.setFacingRightForTest(false);
            ui.freezeAtWalkFrame(230, 2);
            ui.setFacingRightForTest(false);
            BufferedImage walkLeft = ui.spriteForTest();
            assertFalse("left-facing walk should use walk/left frames, not a copy of walk/right",
                    samePixels(walkRight, walkLeft));

            ui.freezeAtRunFrame(700, 2);
            assertTrue("run during determinate progress faces right (forward)",
                    ui.facingRightForTest());
            assertEquals("RUN", ui.motionForTest());
        });
    }

    @Test
    public void fillExtendsUnderPercentAtHundred() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);
            ui.freezeAtValue(1000);
            paint(bar);
            assertEquals(ui.lastTrackWidthForTest() + bar.getInsets().left, ui.lastFillEdgeXForTest());
            assertTrue(ui.lastFillEdgeXForTest() > ui.lastTextLeftXForTest());
        });
    }

    private static JProgressBar laidOutBar() {
        JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
        bar.setIndeterminate(false);
        bar.setStringPainted(true);
        bar.setSize(380, 40);
        bar.doLayout();
        return bar;
    }

    private static PetWalkerProgressBarUI ui(JProgressBar bar) {
        return (PetWalkerProgressBarUI) bar.getUI();
    }

    private static BufferedImage paint(JProgressBar bar) {
        BufferedImage image = new BufferedImage(
                Math.max(1, bar.getWidth()), Math.max(1, bar.getHeight()),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            bar.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static boolean isPinkish(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return r > 180 && g < 180 && b > 120 && r > g && r > (b - 20);
    }

    private static boolean samePixels(BufferedImage a, BufferedImage b) {
        if (a == null || b == null) {
            return a == b;
        }
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return false;
        }
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }
}
