package com.example.ui;

import org.junit.Test;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertTrue;

/**
 * #1183：不確定進度粉色段上下滿高，並會左右來回。
 */
public class Issue1183IndeterminateProgressTest {

    private static final int FILL_RGB = CandyProgressBarUI.FILL.getRGB();

    @Test
    public void indeterminateFillUsesFullTrackHeightAndBounces() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = laidOutBar();
            CandyProgressBarUI ui = (CandyProgressBarUI) bar.getUI();
            int midY = bar.getHeight() / 2;
            int top = bar.getInsets().top;
            int bottom = bar.getHeight() - bar.getInsets().bottom - 1;

            ui.freezeIndeterminateFrame(CandyProgressBarUI.INDET_HALF_CYCLE_FOR_TEST / 2);
            BufferedImage mid = paint(bar);
            ui.freezeIndeterminateFrame(0);
            BufferedImage left = paint(bar);
            ui.freezeIndeterminateFrame(CandyProgressBarUI.INDET_HALF_CYCLE_FOR_TEST);
            BufferedImage right = paint(bar);

            assertTrue("indeterminate fill should use full track height", hasFillNear(mid, firstFillX(mid), top, 2));
            assertTrue("indeterminate fill should reach the bottom", hasFillNear(mid, firstFillX(mid), bottom, 2));
            int leftX = firstFillX(left);
            int midX = firstFillX(mid);
            int rightX = firstFillX(right);
            assertTrue("fill should leave the left edge mid-cycle", midX > leftX + 8);
            assertTrue("fill should travel toward the right edge", rightX > midX + 8);
        });
    }

    private static int firstFillX(BufferedImage image) {
        int y = image.getHeight() / 2;
        for (int x = 0; x < image.getWidth(); x++) {
            if (image.getRGB(x, y) == FILL_RGB) {
                return x;
            }
        }
        return -1;
    }

    private static boolean hasFillNear(BufferedImage image, int x, int y, int slop) {
        if (x < 0) {
            return false;
        }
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
