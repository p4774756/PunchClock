package com.example.plugin.peers;

import com.example.ui.CandyProgressBarUI;
import com.example.ui.ClassicBevel;
import com.example.ui.TransferProgressDialog;
import com.example.ui.UiFonts;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 直傳進度條改為 Win95 凹陷白軌道＋標題列寶藍填色，
 * 不再使用舊夜色主題的深紫軌道／霓虹粉填色。
 */
public class TransferProgressBarStyleTest {

    private static final int OLD_PINK = new Color(0xFF, 0x78, 0xB5).getRGB();
    private static final int OLD_PURPLE_TRACK = new Color(0x2C, 0x20, 0x4C).getRGB();
    private static final int OLD_PURPLE_BORDER = new Color(0x92, 0x75, 0xBD).getRGB();
    private static final int FILL_RGB = CandyProgressBarUI.FILL.getRGB();
    private static final int TRACK_RGB = CandyProgressBarUI.TRACK.getRGB();
    private static final int FACE_RGB = ClassicBevel.FACE.getRGB();

    @Test
    public void progressColorsMatchClassicRetroTheme() {
        assertEquals("fill should match the title-bar royal blue",
                ClassicBevel.TITLE_TOP, CandyProgressBarUI.FILL);
        assertEquals("track should be a recessed well: white in classic, dark field in BBS",
                com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_FIELD, Color.WHITE), CandyProgressBarUI.TRACK);
        assertFalse("fill must not be the old neon pink", FILL_RGB == OLD_PINK);
        assertFalse("track must not be the old dark purple", TRACK_RGB == OLD_PURPLE_TRACK);
        assertTrue("fill should be a dark royal/navy blue", isRetroBlue(CandyProgressBarUI.FILL));
        if (com.example.ui.UiTheme.bbs()) {
            assertTrue("BBS track should be dark", luminance(CandyProgressBarUI.TRACK) < 60);
        } else {
            assertTrue("track should be light", luminance(CandyProgressBarUI.TRACK) > 200);
        }
    }

    @Test
    public void determinateBarPaintsBlueFillOnWhiteTrack() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            bar.setIndeterminate(false);
            bar.setValue(600);
            bar.setStringPainted(true);
            bar.setString("60%");
            BufferedImage image = paint(bar);
            assertNoLegacyNeon(image, "determinate 60% bar");
            int midY = bar.getHeight() / 2;
            int innerLeft = bar.getInsets().left + 4;
            int innerRight = bar.getWidth() - bar.getInsets().right - 4;
            int fillEnd = firstNonFillAfter(image, midY, innerLeft);
            assertTrue("left side of a 60% bar should be royal blue fill",
                    image.getRGB(innerLeft, midY) == FILL_RGB);
            assertTrue("right side of a 60% bar should be the white track",
                    image.getRGB(innerRight, midY) == TRACK_RGB);
            assertTrue("fill should cover roughly the left 60%",
                    fillEnd > bar.getWidth() * 0.45 && fillEnd < bar.getWidth() * 0.75);
            if (com.example.ui.CandyTheme.PANEL.getRed() > 100) { // #1809 BBS 深黑畫平面細框，不畫立體斜角
                assertTrue("sunken bevel should use a dark top edge",
                        isDarkBevel(image.getRGB(0, 0)) || isDarkBevel(image.getRGB(1, 1)));
            }
        });
    }

    @Test
    public void transferCardsRenderClassicWaitingAndProgressStates() throws Exception {
        Path screenshotDir = Files.createTempDirectory("transfer-bar-screenshots-");
        screenshotDir.toFile().deleteOnExit();
        SwingUtilities.invokeAndWait(() -> {
            PeerChatRelayCard waiting = newCard();
            waiting.showOutboundTransfer("notes.zip", "12 KB");
            waiting.setPreparing("已通知【小貓】，等待對方接收...");
            JProgressBar waitingBar = findBar(waiting);
            ((CandyProgressBarUI) waitingBar.getUI())
                    .freezeIndeterminateFrame(CandyProgressBarUI.INDET_HALF_CYCLE_FOR_TEST / 2);
            layoutCard(waiting, 360);
            BufferedImage waitingImage = paint(waiting);
            writeScreenshot(screenshotDir, waitingImage, "transfer-card-waiting.png");

            PeerChatRelayCard progress = newCard();
            progress.showOutboundTransfer("notes.zip", "12 KB");
            progress.setProgress(600_000L, 1_000_000L, true);
            layoutCard(progress, 360);
            BufferedImage progressImage = paint(progress);
            writeScreenshot(screenshotDir, progressImage, "transfer-card-progress-60.png");

            assertNoLegacyNeon(waitingImage, "waiting transfer card");
            assertNoLegacyNeon(progressImage, "60% transfer card");
            assertTrue("waiting card should show the bouncing blue block",
                    countRgb(waitingImage, FILL_RGB) > 80);
            assertTrue("60% card should show a substantial blue fill",
                    countRgb(progressImage, FILL_RGB) > 200);
            assertTrue("cards should sit on classic gray faces",
                    countRgb(waitingImage, FACE_RGB) > 200
                            && countRgb(progressImage, FACE_RGB) > 200);
            assertTrue("waiting card should keep a light recessed track",
                    countRgb(waitingImage, TRACK_RGB) > 80);
        });
    }

    private static PeerChatRelayCard newCard() {
        Font font = UiFonts.chinesePlain(13);
        if (font == null) {
            font = new Font("SansSerif", Font.PLAIN, 13);
        }
        return new PeerChatRelayCard(font);
    }

    private static void layoutCard(PeerChatRelayCard card, int width) {
        card.setSize(width, Math.max(card.getPreferredSize().height, 90));
        card.doLayout();
        layoutTree(card);
        card.validate();
        // Preferred height can change after the status text is applied.
        int height = Math.max(card.getPreferredSize().height, 90);
        card.setSize(width, height);
        card.doLayout();
        layoutTree(card);
        card.validate();
    }

    private static void layoutTree(Component component) {
        component.doLayout();
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                layoutTree(child);
            }
        }
    }

    private static JProgressBar findBar(Component root) {
        JProgressBar found = locateBar(root);
        if (found == null) {
            throw new IllegalStateException("missing progress bar");
        }
        return found;
    }

    private static JProgressBar locateBar(Component root) {
        if (root instanceof JProgressBar) {
            return (JProgressBar) root;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                JProgressBar found = locateBar(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JProgressBar laidOutBar() {
        JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
        bar.setSize(380, 40);
        bar.doLayout();
        return bar;
    }

    private static BufferedImage paint(Component component) {
        int w = Math.max(1, component.getWidth());
        int h = Math.max(1, component.getHeight());
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            component.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static void assertNoLegacyNeon(BufferedImage image, String label) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                assertFalse(label + " still has neon pink at " + x + "," + y, rgb == OLD_PINK);
                assertFalse(label + " still has dark purple track at " + x + "," + y, rgb == OLD_PURPLE_TRACK);
                assertFalse(label + " still has purple border at " + x + "," + y, rgb == OLD_PURPLE_BORDER);
            }
        }
    }

    private static int firstNonFillAfter(BufferedImage image, int y, int startX) {
        boolean seenFill = false;
        for (int x = startX; x < image.getWidth(); x++) {
            int rgb = image.getRGB(x, y);
            if (rgb == FILL_RGB) {
                seenFill = true;
            } else if (seenFill) {
                return x;
            }
        }
        return image.getWidth();
    }

    private static int countRgb(BufferedImage image, int rgb) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (image.getRGB(x, y) == rgb) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean isRetroBlue(Color color) {
        return color.getBlue() > color.getRed() + 80
                && color.getBlue() > color.getGreen()
                && color.getRed() < 40
                && luminance(color) < 120;
    }

    private static boolean isDarkBevel(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return r == g && g == b && r <= 80;
    }

    private static int luminance(Color color) {
        return (color.getRed() * 3 + color.getGreen() * 4 + color.getBlue()) / 8;
    }

    private static void writeScreenshot(Path dir, BufferedImage image, String name) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(name);
            ImageIO.write(image, "png", file.toFile());
            file.toFile().deleteOnExit();
        } catch (IOException ex) {
            throw new RuntimeException("failed to write review screenshot " + name, ex);
        }
    }
}
