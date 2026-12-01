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
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1148：setValue 要推動畫面上的填色與百分比；完成時要揮手，不要卡在 0%。
 */
public class Issue1148UpdateProgressTest {

    /** 對應畫面「4.3 MB / 18.6 MB」；GitHub v4.4.6 SKLbaby.jar 大小。 */
    private static final long USER_DONE = 4_508_877L;
    private static final long RELEASE_SIZE = 19_480_081L;

    @Test
    public void applyProgressMovesPaintedPercentWithoutFreeze() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            JLabel detail = new JLabel(" ");
            PetWalkerProgressBarUI ui = (PetWalkerProgressBarUI) bar.getUI();

            TransferProgressDialog.applyProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            assertEquals(231, bar.getValue());
            assertEquals(231, ui.targetValueForTest());
            assertEquals("4.3 MB / 18.6 MB", detail.getText());
            assertFalse(bar.isIndeterminate());

            chase(ui, 23);
            assertEquals(23, ui.displayPercent());
            assertEquals("23%", bar.getString());
            paint(bar);
            assertTrue("fill should have moved off the left edge",
                    ui.lastFillEdgeXForTest() > ui.lastPetMinXForTest());

            TransferProgressDialog.applyProgress(bar, detail, RELEASE_SIZE, RELEASE_SIZE);
            assertEquals(1000, bar.getValue());
            assertEquals(1000, ui.targetValueForTest());
            chaseToTarget(ui);
            assertEquals(100, ui.displayPercent());
            assertEquals("100%", bar.getString());
            assertEquals("WAVE", ui.motionForTest());
            assertFalse("wave sprite must not be a run frame",
                    samePixels(ui.spriteForTest(), ui.runFrame(0)));
        });
    }

    @Test
    public void completeNowSnapsToHundredAndEntersWave() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setSize(380, 40);
            bar.doLayout();
            JLabel detail = new JLabel(" ");
            TransferProgressDialog.applyProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            PetWalkerProgressBarUI ui = (PetWalkerProgressBarUI) bar.getUI();
            TransferProgressDialog.completeProgress(bar, detail, USER_DONE, RELEASE_SIZE);
            assertEquals(1000, bar.getValue());
            assertEquals(100, ui.displayPercent());
            assertEquals("100%", bar.getString());
            assertEquals("WAVE", ui.motionForTest());
            assertEquals("18.6 MB / 18.6 MB", detail.getText());
        });
    }

    @Test
    public void smallDeltaUsesWalkInsteadOfRun() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setIndeterminate(false);
            bar.setStringPainted(true);
            bar.setSize(380, 40);
            bar.doLayout();
            PetWalkerProgressBarUI ui = (PetWalkerProgressBarUI) bar.getUI();
            ui.freezeAtValue(0);
            bar.setValue(30);
            ui.syncMotion();
            assertEquals(30, ui.targetValueForTest());
            assertEquals("WALK", ui.motionForTest());
        });
    }

    @Test
    public void rebindsChangeListenerWhenModelIsReplaced() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setIndeterminate(false);
            bar.setSize(380, 40);
            bar.doLayout();
            PetWalkerProgressBarUI ui = (PetWalkerProgressBarUI) bar.getUI();
            DefaultBoundedRangeModel replacement = new DefaultBoundedRangeModel(0, 0, 0, 1000);
            bar.setModel(replacement);
            replacement.setValue(400);
            assertEquals(400, ui.targetValueForTest());
        });
    }

    @Test
    public void setValueDoesNotNeedValuePropertyChange() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JProgressBar bar = TransferProgressDialog.createRelayProgressBar();
            bar.setIndeterminate(false);
            bar.setSize(380, 40);
            bar.doLayout();
            PetWalkerProgressBarUI ui = (PetWalkerProgressBarUI) bar.getUI();
            bar.setValue(231);
            assertEquals(231, bar.getValue());
            assertEquals(231, ui.targetValueForTest());
        });
    }

    private static void chase(PetWalkerProgressBarUI ui, int percent) {
        int guard = 0;
        while (ui.displayPercent() < percent && guard++ < 200) {
            ui.advanceAnimationTickForTest();
        }
        assertTrue("display should reach " + percent + "% without freezeAtValue (got "
                        + ui.displayPercent() + "% after " + guard + " ticks)",
                ui.displayPercent() >= percent);
    }

    /** 追到 displayValue 對齊 target，讓 100% 能進入 WAVE（四捨五入到 100% 時可能還差半格）。 */
    private static void chaseToTarget(PetWalkerProgressBarUI ui) {
        int guard = 0;
        while (Math.abs(ui.displayValueForTest() - ui.targetValueForTest()) >= 0.5 && guard++ < 200) {
            ui.advanceAnimationTickForTest();
        }
        assertEquals(100, ui.displayPercent());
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
