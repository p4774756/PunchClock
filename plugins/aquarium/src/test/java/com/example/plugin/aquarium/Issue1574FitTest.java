package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1574 魚缸依視窗完整縮放不裁底部、放魚列放不下時加左右箭頭。 */
public class Issue1574FitTest {

    private static final int[][] SIZES = {
        {640, 436}, {640, 360}, {1920, 960}, {1400, 230}, {420, 860}, {300, 120}, {90, 70}, {1366, 600},
    };

    @Test
    public void wholeTankAlwaysFitsInsideTheView() {
        for (int[] s : SIZES) {
            AquariumFit f = AquariumFit.of(s[0], s[1]);
            String tag = s[0] + "x" + s[1];
            assertTrue(tag, f.x >= 0 && f.y >= 0);
            assertTrue(tag + " 寬 " + f.w, f.x + f.w <= s[0]);
            assertTrue(tag + " 高（含底部沙地）" + f.h, f.y + f.h <= s[1]);
            assertTrue(tag, f.gridW >= AquariumFit.MIN_GRID && f.gridH >= AquariumFit.MIN_GRID);
            double aspect = f.gridW / (double) f.gridH;
            assertTrue(tag + " " + aspect, aspect <= AquariumFit.MAX_ASPECT + 0.05);
            assertTrue(tag + " " + aspect, aspect >= AquariumFit.MIN_ASPECT - 0.05 || f.gridH == AquariumFit.MIN_GRID);
        }
    }

    @Test
    public void integerScaleWhenItFitsOtherwiseShrinkSmoothly() {
        AquariumFit a = AquariumFit.of(640, 436);
        assertEquals(3.0, a.scale, 1e-9);
        AquariumFit big = AquariumFit.of(1920, 960);
        assertEquals(Math.rint(big.scale), big.scale, 1e-9);
        // 很小的視窗：連 2 倍都放不下，改用非整數倍，仍完整顯示
        AquariumFit tiny = AquariumFit.of(90, 70);
        assertTrue(tiny.scale < 2);
        assertTrue(tiny.h <= 70 && tiny.w <= 90);
    }

    @Test
    public void wideShortAndNarrowTallAreLetterboxedNotCropped() {
        AquariumFit wide = AquariumFit.of(1400, 230);
        assertTrue("很寬很矮：左右補底色", wide.x > 0);
        assertEquals(230 - wide.h, 2 * wide.y, 1.0);
        AquariumFit tall = AquariumFit.of(420, 860);
        assertTrue("很窄很高：上下補底色", tall.y > 0);
    }

    @Test
    public void screenAndGridCoordinatesRoundTrip() {
        for (int[] s : SIZES) {
            AquariumFit f = AquariumFit.of(s[0], s[1]);
            double gx = f.gridW * 0.37;
            double gy = f.gridH * 0.81;
            double[] back = f.toGrid(f.screenX(gx), f.screenY(gy));
            assertNotNull(back);
            assertEquals(gx, back[0], 1.0);
            assertEquals(gy, back[1], 1.0);
        }
        AquariumFit wide = AquariumFit.of(1400, 230);
        assertNull("點在左右底色上不算", wide.toGrid(wide.x - 2, 100));
        double[] c = wide.toGridClamped(wide.x - 50, 99999);
        assertEquals(0, c[0], 1e-9);
        assertTrue(c[1] < wide.gridH);
    }

    @Test
    public void releaseStripShowsArrowsOnlyWhenCrowdedAndScrollsWholeCells() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel wide = AqShots.panel(1700, 520, null);
            wide.toggleReleaseModeForTests();
            layout(wide);
            AquariumReleaseStrip ws = wide.releaseStripForTests();
            assertFalse("放得下時沒有箭頭", ws.overflowing());
            assertFalse(ws.left.isVisible());
            assertEquals(AquariumPanel.RELEASE_SPECIES.length - 1, ws.lastVisibleIndex());
            wide.dispose();

            AquariumPanel p = AqShots.panel(640, 520, null);
            p.toggleReleaseModeForTests();
            layout(p);
            AquariumReleaseStrip s = p.releaseStripForTests();
            assertTrue(s.overflowing());
            assertTrue(s.left.isVisible() && s.right.isVisible());
            assertFalse("在最左邊，左箭頭變灰", s.left.isEnabled());
            assertTrue(s.right.isEnabled());
            assertFullCellsOnly(p, s);
            int guard = 0;
            while (s.scrollBy(1)) {
                assertFullCellsOnly(p, s);
                assertTrue(guard++ < 40);
            }
            assertEquals("捲到最右，最後一格完整露出", AquariumPanel.RELEASE_SPECIES.length - 1, s.lastVisibleIndex());
            assertFalse(s.right.isEnabled());
            assertTrue(s.left.isEnabled());
            // 滾輪往回捲一格
            int before = s.firstIndex();
            s.dispatchEvent(new MouseWheelEvent(s, MouseWheelEvent.MOUSE_WHEEL, 0L, 0, 5, 5, 0, false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
            assertEquals(before - 1, s.firstIndex());
            assertFalse("箭頭不搶焦點", s.left.isFocusable());
            p.dispose();
        });
    }

    @Test
    public void releaseAndFeedClicksLandWhereTheUserClicksAfterScaling() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(1400, 330, null);
            layout(p);
            AquariumFit f = p.fitForTests();
            assertTrue(f.x > 0);
            assertEquals(f.gridW, p.simForTests().width());
            assertEquals(f.gridH, p.simForTests().height());
            p.dispose();
        });
    }

    private static void layout(AquariumPanel p) {
        p.validate();
        p.doLayout();
        layoutTree(p);
        p.fitCanvas();
    }

    private static void layoutTree(java.awt.Container c) {
        c.doLayout();
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof java.awt.Container) {
                layoutTree((java.awt.Container) k);
            }
        }
    }

    private static void assertFullCellsOnly(AquariumPanel p, AquariumReleaseStrip s) {
        Rectangle area = new Rectangle(0, 0, s.getWidth(), s.getHeight());
        for (int i = 0; i < p.releaseSpeciesButtonsForTests().size(); i++) {
            java.awt.Component wrap = p.releaseSpeciesButtonsForTests().get(i).getParent();
            Rectangle b = wrap.getBounds();
            boolean shown = b.x > -1000;
            if (shown) {
                assertTrue("第 " + i + " 格要完整露出 " + b + " in " + area, area.contains(b));
                assertFalse("不能壓到箭頭", b.intersects(s.right.getBounds()) && s.right.isVisible());
                assertFalse(b.intersects(s.left.getBounds()) && s.left.isVisible());
            }
        }
    }

    @Test
    public void writesFitScreenshots() throws Exception {
        Path dir = AqShots.dir("1574");
        if (dir == null) {
            return;
        }
        int[][] shots = {{640, 520}, {760, 520}, {1920, 1040}, {1400, 300}, {480, 900}};
        String[] names = {"small-640x520", "default-760x520", "maximized-1920x1040", "wide-short-1400x300",
            "narrow-tall-480x900"};
        for (int i = 0; i < shots.length; i++) {
            int[] sz = shots[i];
            String name = names[i];
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(sz[0], sz[1], null);
                p.applyStateForTests(Issue1572CleanerTest.tankWithCleaners());
                p.toggleReleaseModeForTests();
                layout(p);
                for (int k = 0; k < 8; k++) {
                    p.advance(0.1);
                }
                AqShots.write(dir, name + ".png", AqShots.paintPanel(p));
                p.dispose();
            });
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel wide = AqShots.panel(1700, 520, null);
            wide.toggleReleaseModeForTests();
            layout(wide);
            AqShots.write(dir, "bar-fits-no-arrows.png", bar(wide));
            wide.dispose();
            AquariumPanel p = AqShots.panel(640, 520, null);
            p.toggleReleaseModeForTests();
            layout(p);
            AqShots.write(dir, "bar-overflow-left-end.png", bar(p));
            p.releaseStripForTests().scrollBy(1);
            p.releaseStripForTests().scrollBy(1);
            AqShots.write(dir, "bar-overflow-middle.png", bar(p));
            while (p.releaseStripForTests().scrollBy(1)) {
                // 捲到最右
            }
            AqShots.write(dir, "bar-overflow-right-end.png", bar(p));
            p.dispose();
        });
    }

    private static BufferedImage bar(AquariumPanel p) {
        BufferedImage full = AqShots.paintPanel(p);
        AquariumReleaseStrip s = p.releaseStripForTests();
        Point o = SwingUtilities.convertPoint(s, 0, 0, p);
        int y = Math.max(0, o.y - 4);
        int h = Math.min(full.getHeight() - y, s.getHeight() + 8);
        BufferedImage crop = full.getSubimage(0, y, full.getWidth(), h);
        BufferedImage out = new BufferedImage(crop.getWidth() * 2, crop.getHeight() * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.BLACK);
        g.drawImage(crop, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }
}
