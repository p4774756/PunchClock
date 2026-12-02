package com.example.ui;

import org.junit.Test;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertTrue;

/**
 * #1157：粉色填色上下貼齊軌道內高。
 */
public class Issue1157FullHeightProgressTest {

    private static final int FILL_RGB = CandyProgressBarUI.FILL.getRGB();

    @Test
    public void fillUsesFullTrackHeight() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            bar.setIndeterminate(false);
            bar.setValue(700);
            bar.setStringPainted(false);
            BufferedImage image = paint(bar);
            int top = bar.getInsets().top;
            int bottom = bar.getHeight() - bar.getInsets().bottom - 1;
            int midX = bar.getWidth() / 3;
            assertTrue("fill should reach the top of the track", hasFillNear(image, midX, top, 2));
            assertTrue("fill should reach the bottom of the track", hasFillNear(image, midX, bottom, 2));
        });
    }

    private static boolean hasFillNear(BufferedImage image, int x, int y, int slop) {
        for (int dy = -slop; dy <= slop; dy++) {
            int yy = y + dy;
            if (yy < 0 || yy >= image.getHeight()) {
                continue;
            }
            if (image.getRGB(x, yy) == FILL_RGB) {
                return true;
            }
        }
        return false;
    }

    private static JProgressBar laidOutBar() {
        JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
        bar.setSize(380, 40);
        bar.doLayout();
        return bar;
    }

    private static BufferedImage paint(JProgressBar bar) {
        BufferedImage image = new BufferedImage(bar.getWidth(), bar.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            bar.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }
}
