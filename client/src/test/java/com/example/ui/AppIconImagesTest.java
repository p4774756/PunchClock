package com.example.ui;

import org.junit.Test;

import java.awt.Image;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

public class AppIconImagesTest {

    @Test
    public void loadsIconsHeadless() {
        List<Image> icons = AppIconImages.loadAll();
        assertFalse(icons.isEmpty());
        assertNotNull(AppIconImages.primary());
    }

    @Test
    public void loadsSwimsuitDockIcons() {
        List<Image> icons = AppIconImages.loadAll(true);
        assertFalse(icons.isEmpty());
        assertNotNull(AppIconImages.primary(true));
        assertEquals(512, AppIconImages.primary(true).getWidth(null));
    }

    @Test
    public void swimsuitDiffersFromDefaultAt128() {
        Image def = AppIconImages.scaleNearest(
                readMaster("/app-icon.png"), 128);
        Image swim = AppIconImages.scaleNearest(
                readMaster("/dock-icon-b.png"), 128);
        assertNotNull(def);
        assertNotNull(swim);
        org.junit.Assert.assertNotEquals(
                ((java.awt.image.BufferedImage) def).getRGB(64, 64),
                ((java.awt.image.BufferedImage) swim).getRGB(64, 64));
    }

    @Test
    public void defaultIconHasTransparentMacGridMargin() {
        java.awt.image.BufferedImage icon = readMaster("/app-icon.png");
        assertNotNull(icon);
        assertEquals(512, icon.getWidth());
        assertEquals(512, icon.getHeight());
        // macOS 824/1024 grid: corners and mid-edges stay transparent
        // so the Dock icon matches neighboring app sizes.
        assertEquals(0, alpha(icon, 0, 0));
        assertEquals(0, alpha(icon, 511, 0));
        assertEquals(0, alpha(icon, 0, 511));
        assertEquals(0, alpha(icon, 511, 511));
        assertEquals(0, alpha(icon, 256, 0));
        assertEquals(0, alpha(icon, 0, 256));
        assertEquals(0, alpha(icon, 511, 256));
        assertEquals(0, alpha(icon, 256, 511));
        org.junit.Assert.assertTrue(alpha(icon, 256, 256) > 200);
    }

    @Test
    public void macSwimsuitIconHasTransparentMacGridMargin() {
        java.awt.image.BufferedImage icon = readMaster("/dock-icon-b-mac.png");
        assertNotNull(icon);
        assertEquals(1024, icon.getWidth());
        assertEquals(1024, icon.getHeight());
        // macOS 824/1024 grid: corners and mid-edges stay transparent
        assertEquals(0, alpha(icon, 0, 0));
        assertEquals(0, alpha(icon, 1023, 0));
        assertEquals(0, alpha(icon, 0, 1023));
        assertEquals(0, alpha(icon, 1023, 1023));
        assertEquals(0, alpha(icon, 512, 0));
        assertEquals(0, alpha(icon, 0, 512));
        assertEquals(0, alpha(icon, 1023, 512));
        assertEquals(0, alpha(icon, 512, 1023));
        org.junit.Assert.assertTrue(alpha(icon, 512, 512) > 200);
        // solid artwork is the 824px squircle, not the full canvas
        org.junit.Assert.assertTrue(alpha(icon, 512, 80) < 30);
        org.junit.Assert.assertTrue(alpha(icon, 512, 200) > 200);
        org.junit.Assert.assertTrue(firstSolidRow(icon, 128) >= 90);
        org.junit.Assert.assertTrue(firstSolidRow(icon, 128) <= 110);
    }

    @Test
    public void windowsSwimsuitIconStaysFullBleed() {
        java.awt.image.BufferedImage icon = readMaster("/dock-icon-b.png");
        assertNotNull(icon);
        assertEquals(1024, icon.getWidth());
        assertEquals(1024, icon.getHeight());
        org.junit.Assert.assertTrue(alpha(icon, 0, 0) > 200);
        org.junit.Assert.assertTrue(alpha(icon, 1023, 0) > 200);
        org.junit.Assert.assertTrue(alpha(icon, 0, 1023) > 200);
        org.junit.Assert.assertTrue(alpha(icon, 1023, 1023) > 200);
        org.junit.Assert.assertTrue(alpha(icon, 512, 0) > 200);
        org.junit.Assert.assertTrue(alpha(icon, 0, 512) > 200);
    }

    @Test
    public void loadAllSwimsuitHonorsMacTemplateFlag() {
        java.awt.Image mac = AppIconImages.primary(true, true);
        java.awt.Image win = AppIconImages.primary(true, false);
        assertNotNull(mac);
        assertNotNull(win);
        assertEquals(512, mac.getWidth(null));
        assertEquals(512, win.getWidth(null));
        java.awt.image.BufferedImage macBuf = (java.awt.image.BufferedImage) mac;
        java.awt.image.BufferedImage winBuf = (java.awt.image.BufferedImage) win;
        assertEquals(0, alpha(macBuf, 0, 0));
        assertEquals(0, alpha(macBuf, 511, 0));
        assertEquals(0, alpha(macBuf, 256, 0));
        org.junit.Assert.assertTrue(alpha(macBuf, 256, 256) > 200);
        org.junit.Assert.assertTrue(alpha(winBuf, 0, 0) > 200);
        org.junit.Assert.assertTrue(alpha(winBuf, 511, 0) > 200);
        org.junit.Assert.assertTrue(alpha(winBuf, 256, 0) > 200);
    }

    @Test
    public void sizedMacSwimsuitIconsHaveTransparentMargin() {
        int[] sizes = {16, 32, 64, 128, 256, 512};
        for (int size : sizes) {
            java.awt.image.BufferedImage icon = readMaster("/icons/dock-icon-b-mac-" + size + ".png");
            assertNotNull("missing mac swimsuit icon " + size, icon);
            assertEquals(size, icon.getWidth());
            assertEquals(size, icon.getHeight());
            assertEquals("corner " + size, 0, alpha(icon, 0, 0));
            assertEquals(0, alpha(icon, size - 1, 0));
            assertEquals(0, alpha(icon, 0, size - 1));
            assertEquals(0, alpha(icon, size - 1, size - 1));
            org.junit.Assert.assertTrue(alpha(icon, size / 2, size / 2) > 200);
        }
    }

    private static int firstSolidRow(java.awt.image.BufferedImage image, int threshold) {
        int width = image.getWidth();
        int height = image.getHeight();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (alpha(image, x, y) > threshold) {
                    return y;
                }
            }
        }
        return -1;
    }

    private static int alpha(java.awt.image.BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) >>> 24) & 0xff;
    }

    private static java.awt.image.BufferedImage readMaster(String path) {
        try (java.io.InputStream in = AppIconImagesTest.class.getResourceAsStream(path)) {
            if (in == null) {
                // 1024 原圖已移出 jar（#1368），改讀打包用的原始檔。
                java.nio.file.Path src = java.nio.file.Paths.get("packaging/icon-src" + path);
                return java.nio.file.Files.isRegularFile(src) ? javax.imageio.ImageIO.read(src.toFile()) : null;
            }
            return javax.imageio.ImageIO.read(in);
        } catch (Exception ex) {
            return null;
        }
    }
}