package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1471 日夜燈光與光束、浮塵、沙地光紋。 */
public class Issue1471DaylightTest {

    @Test
    public void keyTimesMatchTheWebDaylight() {
        assertEquals("night", AquariumLight.daylightAt(3).phase);
        assertEquals("night", AquariumLight.daylightAt(4.4).phase);
        assertEquals("dawn", AquariumLight.daylightAt(6).phase);
        assertEquals("day", AquariumLight.daylightAt(12).phase);
        assertEquals("dusk", AquariumLight.daylightAt(17.5).phase);
        assertEquals("night", AquariumLight.daylightAt(21).phase);
        AquariumLight.Daylight noon = AquariumLight.daylightAt(12);
        assertEquals(0, noon.tint, 1e-9);
        assertEquals(0, noon.alpha, 1e-9);
        AquariumLight.Daylight night = AquariumLight.daylightAt(23);
        assertTrue("夜晚深藍罩不超過 0.32", night.alpha <= AquariumLight.DAYLIGHT_MAX_ALPHA);
        assertTrue(night.alpha > 0.25);
        assertTrue("黃昏光束略強", AquariumLight.daylightAt(17.5).shaft > 1);
        assertTrue("夜晚光束弱", night.shaft < 0.5);
        // 中間線性內插
        AquariumLight.Daylight mid = AquariumLight.daylightAt(5.25);
        assertTrue(mid.alpha < 0.3 && mid.alpha > 0.04);
    }

    @Test
    public void noonLeavesPixelsAloneAndNightDarkensButStaysVisible() {
        BufferedImage img = new BufferedImage(4, 1, BufferedImage.TYPE_INT_RGB);
        int[] cols = {0xFF8040, 0x2060A0, 0xFFFFFF, 0x404040};
        for (int i = 0; i < 4; i++) {
            img.setRGB(i, 0, cols[i]);
        }
        AquariumLight light = new AquariumLight(320, 180);
        light.setDaylight(AquariumLight.daylightAt(12));
        light.applyDaylight(img, 4, 1, false);
        for (int i = 0; i < 4; i++) {
            assertEquals(cols[i] | 0xFF000000, img.getRGB(i, 0));
        }
        light.setDaylight(AquariumLight.daylightAt(23));
        light.applyDaylight(img, 4, 1, false);
        int white = img.getRGB(2, 0);
        int lum = ((white >> 16) & 0xFF) + ((white >> 8) & 0xFF) + (white & 0xFF);
        assertTrue("夜晚變暗：" + lum, lum < 3 * 255);
        assertTrue("但不會黑到看不見：" + lum, lum > 3 * 150);
        assertTrue("偏藍", (white & 0xFF) > ((white >> 16) & 0xFF));
    }

    @Test
    public void nightLampTakesOverFromDaylight() {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, 0xFFFFFF);
        AquariumLight light = new AquariumLight(320, 180);
        light.setDaylight(AquariumLight.daylightAt(23));
        light.applyDaylight(img, 1, 1, true);
        assertEquals(0xFFFFFFFF, img.getRGB(0, 0));
    }

    @Test
    public void duskIsWarmerThanDawn() {
        int[][] dusk = AquariumLight.buildLut(AquariumLight.daylightAt(17.5));
        int[][] dawn = AquariumLight.buildLut(AquariumLight.daylightAt(6));
        assertTrue(dusk[0][128] - dusk[2][128] > dawn[0][128] - dawn[2][128]);
    }

    @Test
    public void liteAndLowPowerCutParticlesAndFreezeMotion() {
        AquariumLight wide = new AquariumLight(320, 180);
        assertFalse(wide.lite());
        assertEquals(AquariumLight.RAY_COUNT, wide.rayCount());
        assertEquals(AquariumLight.DUST_COUNT, wide.dustCount());
        AquariumLight narrow = new AquariumLight(150, 100);
        assertTrue("窄畫布自動減料", narrow.lite());
        assertEquals(AquariumLight.RAY_COUNT - 1, narrow.rayCount());
        assertEquals(AquariumLight.DUST_COUNT_LITE, narrow.dustCount());
        wide.setLowPower(true);
        assertTrue(wide.lite());
        assertTrue(wide.reduced());
        assertEquals(AquariumLight.DUST_COUNT_LITE, wide.dustCount());
        // 省電時光影靜止：連畫兩次結果一樣
        BufferedImage a = render(wide);
        wide.step(0.5);
        BufferedImage b = render(wide);
        assertTrue(same(a, b));
        wide.setLowPower(false);
        BufferedImage c = render(wide);
        wide.step(0.5);
        BufferedImage d = render(wide);
        assertFalse("一般模式會動", same(c, d));
    }

    @Test
    public void lowPowerIsRememberedAndSlowsTheFrameRate() throws Exception {
        Preferences prefs = Preferences.userRoot().node("com/example/punchclock/aquarium-test-1471/" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(640, 400, prefs);
                assertFalse(p.isLowPower());
                assertEquals(AquariumPanel.FRAME_MS, p.frameDelayForTests());
                p.setLowPower(true);
                assertEquals(AquariumPanel.LOW_POWER_FRAME_MS, p.frameDelayForTests());
                assertTrue(p.lightForTests().reduced());
                p.dispose();
                AquariumPanel q = AqShots.panel(640, 400, prefs);
                assertTrue(q.isLowPower());
                assertTrue(q.lightForTests().reduced());
                assertEquals(AquariumPanel.lowPowerText(true), q.lowPowerTextForTests());
                // 關掉要真的關掉（按鈕外觀切換不能又觸發一次點擊）
                q.setLowPower(false);
                assertFalse(q.isLowPower());
                assertFalse(prefs.getBoolean(AquariumPanel.PREF_LOW_POWER, true));
                assertEquals(AquariumPanel.FRAME_MS, q.frameDelayForTests());
                assertEquals(AquariumPanel.lowPowerText(false), q.lowPowerTextForTests());
                q.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void headlightNightFollowsTheDaylightPhase() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(640, 400, null);
            p.setHourForTests(12);
            assertFalse("白天頭燈用白天強度", p.simForTests().headlightNight());
            p.setHourForTests(22);
            assertTrue("日夜燈光是夜晚時，頭燈也用夜間強度", p.simForTests().headlightNight());
            p.setHourForTests(17.0);
            assertFalse(p.simForTests().headlightNight());
            p.setHourForTests(5.5);
            assertFalse("清晨已轉 dawn", p.simForTests().headlightNight());
            p.dispose();
        });
    }

    @Test
    public void writesDayDuskNightScreenshots() throws Exception {
        Path dir = AqShots.dir("1471");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            double[] hours = {12, 6.4, 17.5, 22};
            String[] names = {"day-12h", "dawn-6h", "dusk-17h30", "night-22h"};
            for (int i = 0; i < hours.length; i++) {
                AquariumPanel p = AqShots.panel(760, 460, null);
                p.applyStateForTests(AquariumState.demo());
                p.setHourForTests(hours[i]);
                for (int k = 0; k < 12; k++) {
                    p.advance(0.1);
                }
                AqShots.write(dir, names[i] + ".png", AqShots.paintPanel(p));
                p.dispose();
            }
            AquariumPanel lite = AqShots.panel(760, 460, null);
            lite.applyStateForTests(AquariumState.demo());
            lite.setHourForTests(12);
            lite.setLowPower(true);
            for (int k = 0; k < 6; k++) {
                lite.advance(0.1);
            }
            AqShots.write(dir, "low-power-12h.png", AqShots.paintPanel(lite));
            lite.dispose();
        });
    }

    private static BufferedImage render(AquariumLight light) {
        BufferedImage img = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        light.drawCaustics(g, false);
        light.drawRays(g, false);
        light.drawDust(g, false);
        g.dispose();
        return img;
    }

    private static boolean same(BufferedImage a, BufferedImage b) {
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
