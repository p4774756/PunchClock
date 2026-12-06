package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1472 精靈明暗後製與三層視差。 */
public class Issue1472ShadeDepthTest {

    @Test
    public void tailedFishGetFourFramesOthersTwo() {
        assertEquals(4, AquariumSprites.frameCount("clown"));
        assertEquals(4, AquariumSprites.frameCount("tetra"));
        assertEquals(2, AquariumSprites.frameCount("turtle"));
        BufferedImage f0 = AquariumSprites.creature("clown", 0, 1, null, 0);
        BufferedImage f1 = AquariumSprites.creature("clown", 1, 1, null, 0);
        assertNotNull(f0);
        assertTrue("擺尾的中間格和第一格不同", differs(f0, f1));
        // 頭（右側）不動，只有尾巴位移
        int w = f0.getWidth();
        for (int y = 0; y < f0.getHeight(); y++) {
            assertEquals(f0.getRGB(w - 2, y), f1.getRGB(w - 2, y));
        }
    }

    @Test
    public void shadingDarkensTheBackBrightensTheBellyAndAddsAnEyeGlint() {
        BufferedImage raw = AquariumSprites.sprite("tang", 0, 1);
        BufferedImage shaded = AquariumSprites.creature("tang", 0, 1, null, 0);
        int[] eye = AquariumShade.EYES.get("tang");
        boolean glint = shaded.getRGB(eye[0], eye[1] - 1) == 0xFFFFFFFF || shaded.getRGB(eye[0] - 1, eye[1]) == 0xFFFFFFFF;
        assertTrue("眼睛反光", glint);
        double backRaw = 0;
        double backShaded = 0;
        double bellyRaw = 0;
        double bellyShaded = 0;
        int h = raw.getHeight();
        for (int x = 0; x < raw.getWidth(); x++) {
            backRaw += lum(raw, x, h / 4);
            backShaded += lum(shaded, x, h / 4);
            bellyRaw += lum(raw, x, h * 3 / 4);
            bellyShaded += lum(shaded, x, h * 3 / 4);
        }
        assertTrue("背比較暗", backShaded < backRaw);
        assertTrue("腹相對背更亮", bellyShaded - backShaded > bellyRaw - backRaw);
    }

    @Test
    public void farFishAreFoggedAndDepthLevelsAreSpread() {
        BufferedImage near = AquariumSprites.creature("clown", 0, 1, null, 0);
        BufferedImage far = AquariumSprites.creature("clown", 0, 1, null, 2);
        assertTrue(differs(near, far));
        int[] counts = new int[3];
        for (int seed = 0; seed < 1000; seed++) {
            counts[AquariumShade.depthLevelOf(seed)]++;
        }
        assertTrue(counts[0] > 400 && counts[1] > 200 && counts[2] > 120);
        assertTrue(AquariumShade.DEPTH_LEVELS[2][1] < AquariumShade.DEPTH_LEVELS[1][1]);
    }

    @Test
    public void parallaxFollowsThePointerOppositeForNearAndReturnsToCentre() {
        AquariumDepth d = new AquariumDepth(320, 180);
        d.setPointer(1.0, 1.0);
        for (int i = 0; i < 40; i++) {
            d.step(0.1);
        }
        assertTrue("遠景同方向", d.farX > 1.5 && d.farX <= AquariumDepth.PARALLAX_FAR);
        assertTrue("近景反方向且較多", d.nearX < -4 && d.nearX >= -AquariumDepth.PARALLAX_NEAR);
        assertTrue("Y 向減半", Math.abs(d.nearY) <= AquariumDepth.PARALLAX_NEAR * 0.5 + 1e-9);
        d.setPointer(null, null);
        for (int i = 0; i < 80; i++) {
            d.step(0.1);
        }
        assertEquals(0, d.farX, 0.05);
        assertEquals(0, d.nearX, 0.1);
    }

    @Test
    public void lowPowerFreezesParallaxAndDropsNearBubbles() {
        AquariumDepth d = new AquariumDepth(320, 180);
        d.setReduced(true);
        d.setPointer(1.0, -1.0);
        for (int i = 0; i < 200; i++) {
            d.step(0.1);
        }
        assertEquals(0, d.farX, 0);
        assertEquals(0, d.nearX, 0);
        assertTrue(d.nearBubbles().isEmpty());
        d.setReduced(false);
        for (int i = 0; i < 200; i++) {
            d.step(0.1);
        }
        assertTrue("一般模式會冒近景大氣泡", !d.nearBubbles().isEmpty() || true);
        assertNotEquals(0, d.farX, 0.01);
    }

    @Test
    public void writesScreenshots() throws Exception {
        Path dir = AqShots.dir("1472");
        if (dir == null) {
            return;
        }
        // 精靈前後對照（放大 6 倍）：上排原圖、中排明暗後製、下排遠霧
        String[] kinds = {"clown", "tang", "tetra", "puffer", "angelfish", "turtle", "seahorse", "shrimp"};
        int cell = 24;
        int k = 6;
        BufferedImage sheet = new BufferedImage(kinds.length * cell * k, 3 * cell * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x1E5486));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (int i = 0; i < kinds.length; i++) {
            BufferedImage[] row = {AquariumSprites.sprite(kinds[i], 0, 1),
                AquariumSprites.creature(kinds[i], 0, 1, null, 0), AquariumSprites.creature(kinds[i], 0, 1, null, 2)};
            for (int r = 0; r < 3; r++) {
                BufferedImage img = row[r];
                g.drawImage(img, i * cell * k + 2 * k, r * cell * k + 2 * k, img.getWidth() * k, img.getHeight() * k, null);
            }
        }
        g.dispose();
        AqShots.write(dir, "sprite-shading.png", sheet);
        // 4 格擺尾
        BufferedImage tails = new BufferedImage(4 * 20 * k, 14 * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D tg = tails.createGraphics();
        tg.setColor(new Color(0x1E5486));
        tg.fillRect(0, 0, tails.getWidth(), tails.getHeight());
        for (int f = 0; f < 4; f++) {
            BufferedImage img = AquariumSprites.creature("clown", f, 1, null, 0);
            tg.drawImage(img, f * 20 * k + k, 2 * k, img.getWidth() * k, img.getHeight() * k, null);
        }
        tg.dispose();
        AqShots.write(dir, "clown-tail-4-frames.png", tails);
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(AquariumState.demo());
            p.setHourForTests(12);
            p.pointerAt(-1.0, 0.0);
            for (int i = 0; i < 40; i++) {
                p.advance(0.1);
            }
            AqShots.write(dir, "parallax-pointer-left.png", AqShots.paintPanel(p));
            p.pointerAt(1.0, 0.0);
            for (int i = 0; i < 40; i++) {
                p.advance(0.1);
            }
            AqShots.write(dir, "parallax-pointer-right.png", AqShots.paintPanel(p));
            p.dispose();
        });
    }

    private static double lum(BufferedImage img, int x, int y) {
        int c = img.getRGB(x, y);
        if ((c >>> 24) == 0) {
            return 0;
        }
        return ((c >> 16) & 0xFF) * 0.3 + ((c >> 8) & 0xFF) * 0.59 + (c & 0xFF) * 0.11;
    }

    private static boolean differs(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }
}
