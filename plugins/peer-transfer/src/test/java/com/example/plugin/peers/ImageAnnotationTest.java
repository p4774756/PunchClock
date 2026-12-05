package com.example.plugin.peers;

import org.junit.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

public class ImageAnnotationTest {

    private static BufferedImage blue(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, 0x000080);
            }
        }
        return img;
    }

    @Test
    public void brushStrokeIsRenderedAtOriginalResolution() {
        BufferedImage src = blue(400, 300);
        ImageAnnotation a = new ImageAnnotation();
        ImageAnnotation.Item s = a.begin(ImageAnnotation.Tool.BRUSH, 0, 1, 50, 150);
        a.drag(s, 200, 150);
        a.drag(s, 350, 150);
        a.finish(s);
        BufferedImage out = a.render(src);
        assertEquals(400, out.getWidth());
        assertEquals(300, out.getHeight());
        assertNotSame(src, out);
        Color mid = new Color(out.getRGB(200, 150));
        assertTrue("紅色筆畫應落在原圖座標上", mid.getRed() > 180 && mid.getBlue() < 100);
        assertEquals("原圖不被改動", 0x000080, src.getRGB(200, 150) & 0xFFFFFF);
        assertEquals(0x000080, out.getRGB(200, 20) & 0xFFFFFF);
    }

    @Test
    public void undoClearAndEmpty() {
        ImageAnnotation a = new ImageAnnotation();
        assertTrue(a.isEmpty());
        assertFalse(a.undo());
        a.begin(ImageAnnotation.Tool.BRUSH, 1, 0, 1, 1);
        a.begin(ImageAnnotation.Tool.BRUSH, 2, 0, 5, 5);
        assertEquals(2, a.size());
        assertTrue(a.undo());
        assertEquals(1, a.size());
        a.clear();
        assertTrue(a.isEmpty());
    }

    @Test
    public void tapOnCircleOrArrowIsDiscardedButDraggedOneStays() {
        ImageAnnotation a = new ImageAnnotation();
        ImageAnnotation.Item tap = a.begin(ImageAnnotation.Tool.CIRCLE, 0, 0, 10, 10);
        a.finish(tap);
        assertTrue(a.isEmpty());
        ImageAnnotation.Item arrow = a.begin(ImageAnnotation.Tool.ARROW, 0, 0, 10, 10);
        a.drag(arrow, 120, 90);
        a.finish(arrow);
        assertEquals(1, a.size());
    }

    @Test
    public void textIsCleanedAndCapped() {
        ImageAnnotation a = new ImageAnnotation();
        a.addText("   ", 0, 0, 5, 5);
        assertTrue(a.isEmpty());
        a.addText("這裡\n有問題" + "x".repeat(80), 2, 1, 40, 60);
        assertEquals(1, a.size());
        String t = a.snapshot().get(0).text;
        assertEquals(ImageAnnotation.MAX_TEXT_CHARS, t.length());
        assertFalse(t.contains("\n"));
        BufferedImage out = a.render(blue(300, 200));
        assertEquals(300, out.getWidth());
    }

    @Test
    public void thinLineOnHugeImageStillVisibleAndItemsAreCapped() {
        ImageAnnotation a = new ImageAnnotation();
        for (int i = 0; i < ImageAnnotation.MAX_ITEMS + 20; i++) {
            a.begin(ImageAnnotation.Tool.BRUSH, 0, 0, i % 50, 3);
        }
        assertEquals(ImageAnnotation.MAX_ITEMS, a.size());
        ImageAnnotation b = new ImageAnnotation();
        ImageAnnotation.Item s = b.begin(ImageAnnotation.Tool.BRUSH, 0, 0, 10, 100);
        b.drag(s, 600, 100);
        BufferedImage out = b.render(blue(800, 200));
        Color c = new Color(out.getRGB(300, 100));
        assertTrue(c.getRed() > 150);
    }
}
