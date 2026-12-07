package com.example.ui;

import org.junit.Test;

import javax.swing.DefaultBoundedRangeModel;
import javax.swing.JLabel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #1148：setValue／applyProgress 要立刻推動畫面上的填色與百分比；完成時對齊 100%。
 */
public class Issue1148UpdateProgressTest {

    /** 對應畫面「4.3 MB / 18.6 MB」；GitHub v4.4.6 SysHelper.jar 大小。 */
    private static final long USER_DONE = 4_508_877L;
    private static final long RELEASE_SIZE = 19_480_081L;

    @Test
    public void applyProgressMovesPaintedPercentWithoutFreeze() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            JLabel detail = new JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            assertFalse(bar.isIndeterminate());
            assertEquals(231, bar.getValue());
            assertEquals("23%", bar.getString());
            assertTrue(bar.isStringPainted());
            paint(bar);

            TransferProgressDialog.applyProgress(bar, detail, RELEASE_SIZE, RELEASE_SIZE);
            assertEquals(1000, bar.getValue());
            assertEquals("100%", bar.getString());
            assertEquals("18.6 MB / 18.6 MB", detail.getText());
            paint(bar);
        });
    }

    @Test
    public void completeProgressSnapsToHundred() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            JLabel detail = new JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            TransferProgressDialog.completeProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            assertEquals(1000, bar.getValue());
            assertEquals("100%", bar.getString());
            assertEquals("18.6 MB / 18.6 MB", detail.getText());
        });
    }

    @Test
    public void rebindsWhenModelIsReplaced() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setIndeterminate(false);
            bar.setSize(380, 40);
            bar.doLayout();
            DefaultBoundedRangeModel replacement = new DefaultBoundedRangeModel(0, 0, 0, 1000);
            bar.setModel(replacement);
            replacement.setValue(400);
            assertEquals(400, bar.getValue());
        });
    }

    @Test
    public void setValueUpdatesBarDirectly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setIndeterminate(false);
            bar.setSize(380, 40);
            bar.doLayout();
            bar.setValue(231);
            assertEquals(231, bar.getValue());
        });
    }

    private static void paint(JProgressBar bar) {
        BufferedImage image = new BufferedImage(
                Math.max(1, bar.getWidth()), Math.max(1, bar.getHeight()),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            bar.paint(g);
        } finally {
            g.dispose();
        }
    }
}
