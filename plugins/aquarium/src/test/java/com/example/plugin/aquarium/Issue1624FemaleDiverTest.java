package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1624 潛水員改成女生：長髮往後飄（游動時擺動）、合身潛水衣；尺寸與換色規則照舊。 */
public class Issue1624FemaleDiverTest {

    /** 頭髮的兩個棕色（色相低於換色範圍，換色號時不會被染）。 */
    private static final int HAIR_DARK = 0x603426;
    private static final int HAIR_LIGHT = 0xA05C3E;

    private static int hairPixels(BufferedImage img, int maxRow) {
        int n = 0;
        for (int y = 0; y <= maxRow && y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                int rgb = argb & 0xFFFFFF;
                if ((argb >>> 24) != 0 && (rgb == HAIR_DARK || rgb == HAIR_LIGHT)) {
                    n++;
                }
            }
        }
        return n;
    }

    @Test
    public void spritesKeepSizeAndHaveLongFlowingHair() {
        for (int f = 0; f < 4; f++) {
            BufferedImage img = AquariumSprites.sub(f, 1);
            assertNotNull(img);
            assertEquals("寬度不變", (int) AquariumSubmarine.W, img.getWidth());
            assertEquals("高度不變", (int) AquariumSubmarine.H, img.getHeight());
            assertTrue("第 " + f + " 格要有長髮", hairPixels(img, 8) >= 20);
            // 頭髮往後飄：最左邊的髮梢比頭（x≥16）往左超過 8 格
            int leftmost = img.getWidth();
            for (int y = 0; y <= 4; y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y) & 0xFFFFFF;
                    if ((img.getRGB(x, y) >>> 24) != 0 && (rgb == HAIR_DARK || rgb == HAIR_LIGHT)) {
                        leftmost = Math.min(leftmost, x);
                    }
                }
            }
            assertTrue("髮梢往後延伸：" + leftmost, leftmost <= 8);
        }
    }

    @Test
    public void hairSwaysBetweenKickFrames() {
        BufferedImage a = AquariumSprites.sub(0, 1);
        BufferedImage b = AquariumSprites.sub(1, 1);
        boolean differs = false;
        for (int y = 0; y <= 4 && !differs; y++) {
            for (int x = 5; x < 16; x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    differs = true;
                    break;
                }
            }
        }
        assertTrue("游動時頭髮有擺動", differs);
    }

    @Test
    public void slotTintRecolorsSuitButNotHairOrSkin() {
        BufferedImage base = AquariumSprites.sub(0, 1);
        for (int slot = 1; slot < AquariumSubTint.HUES.length; slot++) {
            BufferedImage tinted = AquariumSubTint.sprite(0, 1, slot);
            assertEquals("色號 " + slot + " 頭髮不被染色", hairPixels(base, 12), hairPixels(tinted, 12));
            boolean suitChanged = false;
            for (int y = 0; y < base.getHeight(); y++) {
                for (int x = 0; x < base.getWidth(); x++) {
                    if (base.getRGB(x, y) != tinted.getRGB(x, y)) {
                        suitChanged = true;
                    }
                }
            }
            assertTrue("色號 " + slot + " 潛水衣換色", suitChanged);
        }
        BufferedImage parked = AquariumSubTint.sprite(0, 1, AquariumSubTint.PARKED);
        assertEquals("停泊灰色也不動頭髮", hairPixels(base, 12), hairPixels(parked, 12));
    }

    /** 截圖（帶 -Daq.shots=目錄 才寫）：白天靜止、游動、發射，夜間深色水中。 */
    @Test
    public void screenshots() throws Exception {
        Path shots = AqShots.dir("1624");
        if (shots == null) {
            return;
        }
        for (double hour : new double[] {10.0, 22.5}) {
            String tag = hour < 12 ? "day" : "night";
            Preferences prefs = Preferences.userRoot().node("aq-test-1624-" + UUID.randomUUID());
            try {
                SwingUtilities.invokeAndWait(() -> {
                    AquariumPanel p = AqShots.panel(640, 360, prefs);
                    p.setHourForTests(hour);
                    p.handleKeyForTests(KeyEvent.VK_D, true);
                    p.advance(0.05);
                    p.handleKeyForTests(KeyEvent.VK_D, false);
                    assertTrue(p.isDrivingForTests());
                    for (int i = 0; i < 30; i++) {
                        p.advance(0.05);
                    }
                    AquariumSubmarine me = p.simForTests().sub();
                    AqShots.write(shots, tag + "-idle.png", around(AqShots.paintPanel(p), me, 4));
                    p.handleKeyForTests(KeyEvent.VK_D, true);
                    for (int i = 0; i < 6; i++) {
                        p.advance(0.05);
                    }
                    AqShots.write(shots, tag + "-swim.png", around(AqShots.paintPanel(p), me, 4));
                    p.handleKeyForTests(KeyEvent.VK_D, false);
                    p.fireTorpedo();
                    for (int i = 0; i < 3; i++) {
                        p.advance(0.05);
                    }
                    assertFalse(p.simForTests().torpedoes().isEmpty());
                    AqShots.write(shots, tag + "-fire.png", around(AqShots.paintPanel(p), me, 4));
                    AqShots.write(shots, tag + "-tank.png", AqShots.paintPanel(p));
                    p.dispose();
                });
            } finally {
                prefs.removeNode();
            }
        }
        BufferedImage sheet = new BufferedImage(6 * 26, 4 * 26, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new java.awt.Color(0x0A1E3C));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        for (int slot = 0; slot < 4; slot++) {
            for (int f = 0; f < 4; f++) {
                g.drawImage(AquariumSubTint.sprite(f, 1, slot), f * 26 + 2, slot * 26 + 6, null);
            }
            g.drawImage(AquariumBattleArt.floatingUp(AquariumSubTint.sprite(1, 1, slot), 1), 4 * 26 + 6, slot * 26 + 2, null);
            g.drawImage(AquariumSubTint.sprite(0, -1, slot), 5 * 26 + 2, slot * 26 + 6, null);
        }
        g.dispose();
        AqShots.write(shots, "sheet-dark.png", zoom(sheet, 0, 0, sheet.getWidth(), sheet.getHeight(), 6));
    }

    /** 以自己的潛水員為中心裁一塊放大（畫面座標用整張圖比例換算）。 */
    private static BufferedImage around(BufferedImage full, AquariumSubmarine me, int k) {
        double sx = full.getWidth() / (double) AquariumSim.W;
        double sy = full.getHeight() / (double) AquariumSim.H;
        int cx = (int) (me.x * sx);
        int cy = (int) (me.y * sy);
        int w = 200;
        int h = 120;
        return zoom(full, cx - w / 2, cy - h / 2, w, h, k / 2);
    }

    private static BufferedImage zoom(BufferedImage src, int x, int y, int w, int h, int k) {
        k = Math.max(1, k);
        x = Math.max(0, Math.min(x, src.getWidth() - 1));
        y = Math.max(0, Math.min(y, src.getHeight() - 1));
        w = Math.min(w, src.getWidth() - x);
        h = Math.min(h, src.getHeight() - y);
        BufferedImage out = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(src.getSubimage(x, y, w, h), 0, 0, w * k, h * k, null);
        g.dispose();
        return out;
    }
}
