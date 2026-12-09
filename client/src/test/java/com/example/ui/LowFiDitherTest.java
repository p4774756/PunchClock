package com.example.ui;

import org.junit.Test;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1533：首頁／關於頁插圖固定套用減色抖色。 */
public class LowFiDitherTest {

    private static BufferedImage gradient(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = x * 255 / Math.max(1, w - 1);
                int g = y * 255 / Math.max(1, h - 1);
                int b = (x * 7 + y * 13) & 0xff;
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static int colorCount(BufferedImage img) {
        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                colors.add(img.getRGB(x, y) & 0xffffff);
            }
        }
        return colors.size();
    }

    @Test
    public void outputKeepsDisplaySizeAndAtMostSixteenColors() {
        for (int[] size : new int[][] {{130, 163}, {381, 517}, {1, 1}, {3, 2}}) {
            BufferedImage out = LowFiDither.apply(gradient(size[0], size[1]));
            assertEquals(size[0], out.getWidth());
            assertEquals(size[1], out.getHeight());
            assertTrue("色數 ≤ 16", colorCount(out) <= LowFiDither.COLORS);
        }
        assertTrue("漸層確實被抖色成多色", colorCount(LowFiDither.apply(gradient(200, 200))) > 8);
    }

    @Test
    public void pixelsAreDoubledByNearestNeighbour() {
        BufferedImage out = LowFiDither.apply(gradient(64, 64));
        for (int y = 0; y < 64; y += 2) {
            for (int x = 0; x < 64; x += 2) {
                int p = out.getRGB(x, y);
                assertEquals(p, out.getRGB(x + 1, y));
                assertEquals(p, out.getRGB(x, y + 1));
                assertEquals(p, out.getRGB(x + 1, y + 1));
            }
        }
    }

    @Test
    public void solidImageStaysSolid() {
        BufferedImage red = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 30; y++) {
            for (int x = 0; x < 40; x++) {
                red.setRGB(x, y, 0xff0000);
            }
        }
        BufferedImage out = LowFiDither.apply(red);
        assertEquals(1, colorCount(out));
        assertEquals(0xff0000, out.getRGB(5, 5) & 0xffffff);
    }

    @Test
    public void cacheHitsForSameImageAndSize() {
        LowFiDither.Cache cache = new LowFiDither.Cache(4);
        BufferedImage src = gradient(300, 200);
        Rectangle draw = new Rectangle(-10, 0, 320, 200);
        BufferedImage a = cache.get(src, 200, 200, draw);
        BufferedImage b = cache.get(src, 200, 200, draw);
        assertSame(a, b);
        assertEquals(1, cache.hits());
        assertEquals(1, cache.misses());
        BufferedImage c = cache.get(src, 220, 200, new Rectangle(-5, 0, 330, 200));
        assertNotSame(a, c);
        assertEquals(220, c.getWidth());
        assertEquals(2, cache.misses());
        for (int i = 0; i < 6; i++) {
            cache.get(gradient(10 + i, 10), 10, 10, new Rectangle(0, 0, 10, 10));
        }
        assertEquals("快取有上限", 4, cache.size());
    }

    /** #1394：拖曳縮放時不能每一步都在 EDT 重算；同一張圖有舊結果就先頂著，停頓後才在背景算新尺寸。 */
    @Test
    public void resizingServesStaleResultThenRecomputesOnceAfterSettling() throws Exception {
        BufferedImage img = gradient(120, 160);
        LowFiDither.Cache cache = new LowFiDither.Cache(4);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        Runnable onReady = ready::countDown;

        BufferedImage first = cache.getWhileResizing(img, 100, 100, new Rectangle(0, -20, 100, 133), onReady);
        assertEquals("第一次顯示沒有舊結果，當場算", 1, cache.misses());
        assertEquals(100, first.getWidth());

        for (int w = 101; w <= 160; w++) {
            BufferedImage shown = cache.getWhileResizing(img, w, 100, new Rectangle(0, -20, w, 133), onReady);
            assertSame("縮放中先拿舊結果頂著", first, shown);
        }
        assertEquals("縮放中不重算", 1, cache.misses());
        assertEquals(60, cache.staleServed());

        assertTrue("停頓後背景算完會通知重畫", ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals("只算最後一個尺寸一次", 2, cache.misses());
        BufferedImage settled = cache.getWhileResizing(img, 160, 100, new Rectangle(0, -20, 160, 133), onReady);
        assertEquals(160, settled.getWidth());
        assertNotSame(first, settled);
    }

    @Test
    public void unchangedKeyDoesNotPushTheSettleTimerBack() throws Exception {
        BufferedImage img = gradient(120, 160);
        LowFiDither.Cache cache = new LowFiDither.Cache(4);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        cache.getWhileResizing(img, 100, 100, new Rectangle(0, 0, 100, 133), ready::countDown);
        long deadline = System.currentTimeMillis() + 3000;
        // 其他動畫持續重畫同一個尺寸：計時不能被一直推遲。
        while (ready.getCount() > 0 && System.currentTimeMillis() < deadline) {
            cache.getWhileResizing(img, 140, 100, new Rectangle(0, 0, 140, 133), ready::countDown);
            Thread.sleep(10);
        }
        assertEquals("重畫期間仍然會算出新尺寸", 0, ready.getCount());
    }
}
