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
    public void loadsAllSizesOfDefaultIcon() {
        List<Image> icons = AppIconImages.loadAll();
        assertEquals(6, icons.size());
        assertEquals(512, AppIconImages.primary().getWidth(null));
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
