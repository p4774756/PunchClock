package com.example.server.store;

import org.junit.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1647 首頁照片 16 色抖色：縮到卡片寬、色數 ≤ 16、依來源快取。 */
public class HomePhotoLowFiTest {

    private static byte[] gradient(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, ((x * 255 / w) << 16) | ((y * 255 / h) << 8) | ((x + y) & 0xff));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static int colors(BufferedImage img) {
        Set<Integer> set = new HashSet<>();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                set.add(img.getRGB(x, y) & 0xffffff);
            }
        }
        return set.size();
    }

    @Test
    public void rendersSixteenColorPngAtCardWidth() throws Exception {
        HomePhotoLowFi.Rendered r = HomePhotoLowFi.render(gradient(1000, 1300));
        assertNotNull(r);
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(r.png));
        assertEquals(HomePhotoLowFi.MAX_WIDTH, img.getWidth());
        assertEquals(520, img.getHeight());
        assertTrue("色數 " + colors(img), colors(img) <= 16);
        assertTrue(colors(img) > 4);
    }

    @Test
    public void smallImagesAreNotUpscaledAndDefaultPhotoWorks() throws Exception {
        HomePhotoLowFi.Rendered small = HomePhotoLowFi.render(gradient(120, 90));
        assertEquals(120, ImageIO.read(new ByteArrayInputStream(small.png)).getWidth());
        HomePhotoLowFi.Rendered def = HomePhotoLowFi.render(HomePhotoStore.defaultPhoto());
        assertNotNull("內建預設圖要能處理", def);
        assertTrue(colors(ImageIO.read(new ByteArrayInputStream(def.png))) <= 16);
    }

    @Test
    public void cachesBySourceKeyAndInvalidates() throws Exception {
        HomePhotoLowFi lowFi = new HomePhotoLowFi();
        byte[] a = gradient(300, 300);
        HomePhotoLowFi.Rendered first = lowFi.get("a", a);
        assertSame(first, lowFi.get("a", a));
        HomePhotoLowFi.Rendered other = lowFi.get("b", gradient(200, 100));
        assertTrue(other != first);
        lowFi.invalidate();
        assertNull(lowFi.cachedKey());
        assertTrue(lowFi.get("b", gradient(200, 100)) != other);
        assertNull(lowFi.get("c", "not an image".getBytes()));
    }
}
