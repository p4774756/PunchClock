package com.example.pet;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1199：米嚕精靈圖只解碼一次，之後每次 load() 都命中快取。 */
public class Issue1199SpriteCacheTest {

    @Before
    public void resetCache() {
        DesktopPetSpriteLoader.clearCacheForTest();
    }

    @Test
    public void repeatedLoadReturnsSameFramesWithoutDecodingAgain() {
        int before = DesktopPetSpriteLoader.decodeCountForTest();
        DesktopPetSpriteLoader.Frames first = DesktopPetSpriteLoader.load();
        assertNotNull(first);
        assertEquals(before + 1, DesktopPetSpriteLoader.decodeCountForTest());

        for (int i = 0; i < 20; i++) {
            assertSame(first, DesktopPetSpriteLoader.load());
        }
        assertEquals("快取命中不應再解碼", before + 1, DesktopPetSpriteLoader.decodeCountForTest());
    }

    @Test
    public void cacheHitIsFarFasterThanFirstDecode() {
        long t0 = System.nanoTime();
        DesktopPetSpriteLoader.load();
        long cold = System.nanoTime() - t0;
        long t1 = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            DesktopPetSpriteLoader.load();
        }
        long warmTotal = System.nanoTime() - t1;
        assertTrue("1000 次快取命中 " + warmTotal / 1_000_000 + "ms 應遠小於首次解碼 " + cold / 1_000_000 + "ms",
                warmTotal < cold || warmTotal < 50_000_000L);
    }

    @Test
    public void concurrentFirstLoadsDecodeOnlyOnce() throws Exception {
        int before = DesktopPetSpriteLoader.decodeCountForTest();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<DesktopPetSpriteLoader.Frames>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return DesktopPetSpriteLoader.load();
                }));
            }
            start.countDown();
            DesktopPetSpriteLoader.Frames expected = results.get(0).get();
            assertNotNull(expected);
            for (Future<DesktopPetSpriteLoader.Frames> f : results) {
                assertSame(expected, f.get());
            }
            assertEquals(before + 1, DesktopPetSpriteLoader.decodeCountForTest());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    public void flushingSharedFramesKeepsPixelsUsable() {
        DesktopPetSpriteLoader.Frames frames = DesktopPetSpriteLoader.load();
        assertNotNull(frames);
        int w = frames.breath(0).getWidth();
        frames.flush();
        assertSame(frames, DesktopPetSpriteLoader.load());
        assertEquals(w, DesktopPetSpriteLoader.load().breath(0).getWidth());
    }
}
