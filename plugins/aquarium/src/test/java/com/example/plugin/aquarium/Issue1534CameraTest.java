package com.example.plugin.aquarium;

import org.junit.Test;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1534 潛水艇 Q/E 改成鏡頭跟隨：潛水艇大小與畫面位置不變，場景各層依視差縮放。 */
public class Issue1534CameraTest {

    private static final int W = 320;
    private static final int H = 180;

    private static AquariumCamera settled(double z, double x, double y) {
        AquariumCamera cam = new AquariumCamera();
        for (int i = 0; i < 200; i++) {
            cam.step(0.05, true, z, x, y, W, H);
        }
        return cam;
    }

    @Test
    public void depthIsClampedToLimits() {
        assertEquals(0, AquariumCamera.clampDepth(-3), 1e-9);
        assertEquals(1, AquariumCamera.clampDepth(7), 1e-9);
        assertEquals(0, AquariumCamera.clampDepth(Double.NaN), 1e-9);
        AquariumCamera cam = settled(5, 100, 80);
        assertEquals(AquariumCamera.MAX_DEPTH, cam.depth(), 1e-9);
        assertEquals("最深時剛好抵銷潛水艇縮放", 1 / AquariumZ.MIN_SCALE, AquariumCamera.zoomAt(cam.depth()), 1e-9);
    }

    @Test
    public void layerScalesFollowParallaxWeights() {
        assertEquals(1, AquariumCamera.layerScale(0, AquariumCamera.NEAR), 1e-9);
        double c = 0.6;
        double back = AquariumCamera.layerScale(c, AquariumCamera.BACKDROP);
        double far = AquariumCamera.layerScale(c, AquariumCamera.FAR);
        double mid = AquariumCamera.layerScale(c, AquariumCamera.MID);
        double near = AquariumCamera.layerScale(c, AquariumCamera.NEAR);
        assertTrue(back >= 1 && back < far && far < mid && mid < near);
        assertEquals("中景剛好抵銷潛水艇在 c 深度的縮放", 1.0, mid * AquariumZ.scale(c), 1e-9);
    }

    @Test
    public void ownSubKeepsSizeAndScreenPositionWhileDiving() {
        double sx = 210;
        double sy = 70;
        for (double z : new double[] {0, 0.3, 0.7, 1}) {
            AquariumCamera cam = settled(z, sx, sy);
            AffineTransform t = cam.layer(AquariumCamera.MID, W, H);
            Point2D p = t.transform(new Point2D.Double(sx, sy), null);
            assertEquals(sx, p.getX(), 1e-6);
            assertEquals(sy, p.getY(), 1e-6);
            assertEquals("畫出來的大小固定", 1.0, t.getScaleX() * AquariumZ.scale(z), 1e-6);
        }
    }

    @Test
    public void zoomNeverExposesBlankEdges() {
        for (double[] a : new double[][] {{0, 0}, {W - 1, H - 1}, {5, 170}, {318, 2}, {-50, 400}}) {
            AquariumCamera cam = settled(1, a[0], a[1]);
            for (double w : new double[] {AquariumCamera.BACKDROP, AquariumCamera.FAR, AquariumCamera.MID,
                    AquariumCamera.NEAR}) {
                AffineTransform t = cam.layer(w, W, H);
                Point2D tl = t.transform(new Point2D.Double(0, 0), null);
                Point2D br = t.transform(new Point2D.Double(W, H), null);
                assertTrue(tl.getX() <= 1e-6 && tl.getY() <= 1e-6);
                assertTrue(br.getX() >= W - 1e-6 && br.getY() >= H - 1e-6);
            }
        }
    }

    @Test
    public void returnsSmoothlyWhenLeavingSub() {
        AquariumCamera cam = settled(0.8, 150, 90);
        double prev = cam.depth();
        int steps = 0;
        while (!cam.idle() && steps < 400) {
            cam.step(1 / 30.0, false, 0.8, 0, 0, W, H);
            assertTrue("一路往回縮、不跳", cam.depth() <= prev && prev - cam.depth() < 0.2);
            prev = cam.depth();
            steps++;
        }
        assertTrue("幾秒內回到預設視角", cam.idle() && steps > 5 && steps < 200);
        assertEquals("縮回時錨點停在最後的潛水艇位置", 150, cam.anchorX(), 1e-9);
    }

    @Test
    public void enteringSubEasesInThenLocksToSubDepth() {
        AquariumCamera cam = new AquariumCamera();
        cam.step(1 / 30.0, true, 0.9, 100, 60, W, H);
        assertTrue("不瞬間跳到深處", cam.depth() < 0.3);
        for (int i = 0; i < 120; i++) {
            cam.step(1 / 30.0, true, 0.9, 100, 60, W, H);
        }
        assertEquals(0.9, cam.depth(), 1e-9);
        cam.step(1 / 30.0, true, 0.75, 100, 60, W, H);
        assertEquals("駕駛中鏡頭直接跟著潛水艇深度", 0.75, cam.depth(), 1e-9);
    }

    @Test
    public void clicksMapBackToWorld() {
        AquariumCamera cam = settled(0.7, 90, 120);
        AffineTransform t = cam.layer(AquariumCamera.MID, W, H);
        Point2D world = new Point2D.Double(40, 30);
        Point2D screen = t.transform(world, null);
        double[] back = cam.toWorld(screen.getX(), screen.getY(), W, H);
        assertEquals(40, back[0], 1e-6);
        assertEquals(30, back[1], 1e-6);
    }

    /** 截圖：只有帶 -Daq.shots 時才寫檔。 */
    @Test
    public void shots() {
        Path dir = AqShots.dir("1534");
        if (dir == null) {
            return;
        }
        AquariumState st = AquariumState.parse("{\"success\":true,\"now\":1,\"cap\":14,\"count\":5,"
                + "\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":["
                + c("a", "clown", 1) + "," + c("b", "tang", 2) + "," + c("c", "puffer", 3) + ","
                + c("d", "angelfish", 4) + "," + c("e", "seahorse", 8) + "],\"species\":[]}");
        AquariumSim sim = new AquariumSim(5);
        sim.resize(W, H);
        sim.sync(st);
        for (int i = 0; i < 200; i++) {
            sim.step(0.05);
        }
        AquariumDepth depth = new AquariumDepth(W, H);
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        for (double z : new double[] {0, 0.5, 1}) {
            sim.sub().x = 200;
            sim.sub().y = 80;
            sim.sub().z = z;
            sim.sub().vz = 0;
            AquariumCamera cam = new AquariumCamera();
            for (int i = 0; i < 200; i++) {
                cam.step(0.05, true, z, sim.sub().drawX(), sim.sub().drawY(10), W, H);
            }
            BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            try {
                AquariumArt.paint(g, sim, st, 10, null, depth, cam);
            } finally {
                g.dispose();
            }
            AqShots.write(dir, String.format("camera-z%.1f.png", z), upscale(img));
        }
    }

    private static String c(String id, String species, int seed) {
        return "{\"id\":\"" + id + "\",\"species\":\"" + species + "\",\"stage\":\"adult\",\"age\":0.4,"
                + "\"shiny\":false,\"visitor\":false,\"variantSeed\":" + seed + "}";
    }

    private static BufferedImage upscale(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth() * 3, src.getHeight() * 3, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, 0, 0, out.getWidth(), out.getHeight(), null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
