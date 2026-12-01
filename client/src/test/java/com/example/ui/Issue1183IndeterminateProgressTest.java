package com.example.ui;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1183：不確定進度粉色段上下滿高；同幀只有一隻清晰喵露，沒有殘影。
 */
public class Issue1183IndeterminateProgressTest {

    @Test
    public void indeterminateFillUsesFullTrackHeightAndBounces() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);

            ui.freezeIndeterminateFrame(PetWalkerProgressBarUI.INDET_HALF_CYCLE / 2);
            BufferedImage right = paint(bar);
            assertEquals("INDETERMINATE", ui.motionForTest());
            assertTrue("mid-cycle frame should run rightward", ui.facingRightForTest());
            assertTrue("indet pink box should be visibly wide",
                    ui.lastIndetBoxWForTest() >= 24);
            assertPinkFullHeight(right, ui, "rightward");
            assertPetNearLeadingEdge(ui, true);

            ui.freezeIndeterminateFrame(PetWalkerProgressBarUI.INDET_HALF_CYCLE
                    + PetWalkerProgressBarUI.INDET_HALF_CYCLE / 2);
            BufferedImage left = paint(bar);
            assertFalse("return-trip frame should run leftward", ui.facingRightForTest());
            assertPinkFullHeight(left, ui, "leftward");
            assertPetNearLeadingEdge(ui, false);
        });
    }

    @Test
    public void paintingNextIndeterminateFrameClearsPreviousSprite() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            PetWalkerProgressBarUI ui = ui(bar);

            ui.freezeIndeterminateFrame(2);
            BufferedImage reused = paint(bar);

            int later = PetWalkerProgressBarUI.INDET_HALF_CYCLE / 2 + 4;
            ui.freezeIndeterminateFrame(later);
            Graphics2D g = reused.createGraphics();
            try {
                bar.paint(g);
            } finally {
                g.dispose();
            }

            ui.freezeIndeterminateFrame(later);
            BufferedImage fresh = paint(bar);
            assertTrue("repainting a later frame onto the previous image must fully replace it "
                            + "(leftover pixels would be a ghost trail)",
                    samePixels(reused, fresh));
        });
    }

    @Test
    public void determinateFiftyAndHundredStillFullHeight() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            bar.setIndeterminate(false);
            bar.setStringPainted(true);
            PetWalkerProgressBarUI ui = ui(bar);

            ui.freezeAtValue(500);
            BufferedImage fifty = paint(bar);
            assertPinkColumn(fifty, ui, Math.max(2, ui.lastFillEdgeXForTest() / 2), "50%");

            ui.freezeAtValue(1000);
            BufferedImage hundred = paint(bar);
            int midUnderText = Math.max(2, (ui.lastTextLeftXForTest() + bar.getWidth()) / 2);
            if (midUnderText >= bar.getWidth()) {
                midUnderText = bar.getWidth() - 3;
            }
            assertPinkColumn(hundred, ui, Math.min(midUnderText, ui.lastFillEdgeXForTest() - 2), "100%");
        });
    }

    @Test
    public void exportReviewPngsWhenDirectorySet() throws Exception {
        String dirProperty = System.getProperty("oki324.afterDir");
        if (dirProperty == null || dirProperty.isBlank()) {
            return;
        }
        Path dir = Paths.get(dirProperty);
        Files.createDirectories(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                JProgressBar bar = laidOutBar();
                PetWalkerProgressBarUI ui = ui(bar);

                ui.freezeIndeterminateFrame(PetWalkerProgressBarUI.INDET_HALF_CYCLE / 2);
                ImageIO.write(paint(bar), "png", dir.resolve("indet-right.png").toFile());

                ui.freezeIndeterminateFrame(PetWalkerProgressBarUI.INDET_HALF_CYCLE
                        + PetWalkerProgressBarUI.INDET_HALF_CYCLE / 2);
                ImageIO.write(paint(bar), "png", dir.resolve("indet-left.png").toFile());

                bar.setIndeterminate(false);
                bar.setStringPainted(true);
                ui.freezeAtValue(500);
                ImageIO.write(paint(bar), "png", dir.resolve("determinate-50.png").toFile());

                ui.freezeAtValue(1000);
                ImageIO.write(paint(bar), "png", dir.resolve("determinate-100.png").toFile());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
        assertTrue(Files.exists(dir.resolve("indet-right.png")));
        assertTrue(Files.exists(dir.resolve("indet-left.png")));
        assertTrue(Files.exists(dir.resolve("determinate-50.png")));
        assertTrue(Files.exists(dir.resolve("determinate-100.png")));
    }

    private static void assertPinkFullHeight(BufferedImage image, PetWalkerProgressBarUI ui, String label) {
        int midX = ui.lastIndetBoxXForTest() + Math.max(2, ui.lastIndetBoxWForTest() / 2);
        assertPinkColumn(image, ui, midX, label);
    }

    private static void assertPinkColumn(BufferedImage image, PetWalkerProgressBarUI ui, int midX, String label) {
        int topY = ui.lastTrackYForTest() + 2;
        int midY = ui.lastTrackYForTest() + ui.lastTrackHeightForTest() / 2;
        int botY = ui.lastTrackYForTest() + ui.lastTrackHeightForTest() - 3;
        midX = Math.max(0, Math.min(image.getWidth() - 1, midX));
        assertTrue(label + ": pink should reach the top of the track at x=" + midX
                        + " color=" + Integer.toHexString(image.getRGB(midX, topY)),
                isPinkish(image.getRGB(midX, topY)));
        assertTrue(label + ": pink should fill the vertical middle",
                isPinkish(image.getRGB(midX, midY)));
        assertTrue(label + ": pink should reach the bottom of the track",
                isPinkish(image.getRGB(midX, botY)));
        assertEquals(label + ": track height should be the inner height",
                ui.lastTrackHeightForTest() > 20, true);
        assertEquals(ui.lastTrackYForTest(), 1);
    }

    private static void assertPetNearLeadingEdge(PetWalkerProgressBarUI ui, boolean rightward) {
        int edge = ui.lastFillEdgeXForTest();
        int petMin = ui.lastPetMinXForTest();
        int petMax = ui.lastPetMaxXForTest();
        assertTrue("pet range should be inside the track", petMax > petMin);
        if (rightward) {
            assertTrue("rightward leading edge should sit at or beyond mid-track, edge=" + edge,
                    edge > ui.lastTrackWidthForTest() / 4);
        } else {
            assertTrue("leftward leading edge should sit at or before mid-track, edge=" + edge,
                    edge < ui.lastIndetBoxXForTest() + ui.lastIndetBoxWForTest() + 2);
        }
    }

    private static JProgressBar laidOutBar() {
        JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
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
