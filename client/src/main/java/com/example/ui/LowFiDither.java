package com.example.ui;

import com.example.LowFiDitherCore;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 插圖固定的「減色抖色（重）」效果（#1533）：
 * 縮到 1/2（BOX 平均）→ Median Cut 16 色 + Floyd–Steinberg 抖色 → nearest-neighbor 拉回原尺寸。
 * 只在顯示時處理，原圖不動。
 */
public final class LowFiDither {

    public static final int DOWN_FACTOR = LowFiDitherCore.DOWN_FACTOR;
    public static final int COLORS = LowFiDitherCore.COLORS;

    private LowFiDither() {
    }

    /** 對已裁切成顯示尺寸的圖套用效果；回傳同尺寸的新圖（TYPE_INT_RGB）。演算法在 shared，伺服器共用（#1647）。 */
    public static BufferedImage apply(BufferedImage src) {
        return LowFiDitherCore.apply(src);
    }

    /** 把 img 以 cover 方式畫進 content 大小（drawRect 為相對 content 的 cover 位置），再套效果。 */
    public static BufferedImage coverThenApply(BufferedImage img, int width, int height, Rectangle drawRect) {
        BufferedImage cropped = new BufferedImage(Math.max(1, width), Math.max(1, height), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = cropped.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, drawRect.x, drawRect.y, drawRect.width, drawRect.height, null);
        } finally {
            g.dispose();
        }
        return apply(cropped);
    }

    static int[] boxDownscale(int[] rgb, int w, int h, int sw, int sh) {
        return LowFiDitherCore.boxDownscale(rgb, w, h, sw, sh);
    }

    static int[] medianCut(int[] pixels, int maxColors) {
        return LowFiDitherCore.medianCut(pixels, maxColors);
    }

    static int[] floydSteinberg(int[] src, int w, int h, int[] palette) {
        return LowFiDitherCore.floydSteinberg(src, w, h, palette);
    }

    /** 依（圖片、顯示尺寸）快取處理結果；只在尺寸或圖片換了才重算。 */
    public static final class Cache {
        /** 縮放停頓這麼久才重算（#1394）。 */
        public static final int SETTLE_MS = 120;

        private final int capacity;
        private final Map<Key, BufferedImage> map;
        private int hits;
        private int misses;
        private int staleServed;
        private ScheduledExecutorService worker;
        /** 每張圖各自最多一個等待中的重算，新尺寸來了就取代舊的。 */
        private final Map<BufferedImage, Pending> pending = new java.util.IdentityHashMap<>();

        public Cache(int capacity) {
            this.capacity = Math.max(1, capacity);
            this.map = new LinkedHashMap<>(8, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Key, BufferedImage> eldest) {
                    return size() > Cache.this.capacity;
                }
            };
        }

        /** 取得 img 以 cover 裁到 width×height 並套效果後的圖；沒有快取就當場算。 */
        public BufferedImage get(BufferedImage img, int width, int height, Rectangle drawRect) {
            Key key = new Key(img, width, height, drawRect.x, drawRect.y, drawRect.width, drawRect.height);
            BufferedImage cached = lookup(key);
            if (cached != null) {
                return cached;
            }
            BufferedImage out = coverThenApply(img, width, height, drawRect);
            store(key, out);
            return out;
        }

        /**
         * 拖曳縮放用（#1394）：尺寸變了、但同一張圖有舊尺寸的結果時，先回傳舊結果（呼叫端拉伸去畫），
         * 停頓 {@link #SETTLE_MS} 後才在背景執行緒算新尺寸，算完在 EDT 呼叫 {@code onReady} 重畫。
         * 這張圖第一次顯示（沒有舊結果可用）仍然當場算，才不會空白。
         */
        public BufferedImage getWhileResizing(
                BufferedImage img, int width, int height, Rectangle drawRect, Runnable onReady) {
            Key key = new Key(img, width, height, drawRect.x, drawRect.y, drawRect.width, drawRect.height);
            BufferedImage cached = lookup(key);
            if (cached != null) {
                return cached;
            }
            BufferedImage stale = latestFor(img);
            if (stale == null) {
                BufferedImage out = coverThenApply(img, width, height, drawRect);
                store(key, out);
                return out;
            }
            schedule(key, img, width, height, drawRect, onReady);
            synchronized (this) {
                staleServed++;
            }
            return stale;
        }

        private synchronized BufferedImage lookup(Key key) {
            BufferedImage cached = map.get(key);
            if (cached != null) {
                hits++;
            }
            return cached;
        }

        private synchronized void store(Key key, BufferedImage out) {
            misses++;
            map.put(key, out);
        }

        /** 同一張圖最近用過的結果（LinkedHashMap 依存取順序，最後一筆最新）。 */
        private synchronized BufferedImage latestFor(BufferedImage img) {
            BufferedImage found = null;
            for (Map.Entry<Key, BufferedImage> e : map.entrySet()) {
                if (e.getKey().img == img) {
                    found = e.getValue();
                }
            }
            return found;
        }

        private synchronized void schedule(
                Key key, BufferedImage img, int width, int height, Rectangle drawRect, Runnable onReady) {
            if (worker == null) {
                worker = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "lowfi-dither");
                    t.setDaemon(true);
                    return t;
                });
            }
            Pending old = pending.get(img);
            if (old != null && old.key.equals(key)) {
                // 同一個尺寸已經排好了（其他動畫一直在重畫也不能把計時推遲，否則永遠算不出來）。
                return;
            }
            if (old != null) {
                old.future.cancel(false);
            }
            final Rectangle draw = new Rectangle(drawRect);
            ScheduledFuture<?> future = worker.schedule(() -> {
                synchronized (Cache.this) {
                    pending.remove(img);
                    if (map.containsKey(key)) {
                        return;
                    }
                }
                BufferedImage out;
                try {
                    out = coverThenApply(img, width, height, draw);
                } catch (RuntimeException | OutOfMemoryError ex) {
                    System.err.println("1394 dither failed " + ex);
                    return;
                }
                store(key, out);
                if (onReady != null) {
                    javax.swing.SwingUtilities.invokeLater(onReady);
                }
            }, SETTLE_MS, TimeUnit.MILLISECONDS);
            pending.put(img, new Pending(key, future));
        }

        private static final class Pending {
            final Key key;
            final ScheduledFuture<?> future;

            Pending(Key key, ScheduledFuture<?> future) {
                this.key = key;
                this.future = future;
            }
        }

        public synchronized int hits() {
            return hits;
        }

        public synchronized int misses() {
            return misses;
        }

        public synchronized int size() {
            return map.size();
        }

        /** 縮放中先拿舊結果頂著的次數（量測用）。 */
        public synchronized int staleServed() {
            return staleServed;
        }

        private static final class Key {
            private final BufferedImage img;
            private final int[] dims;

            Key(BufferedImage img, int... dims) {
                this.img = img;
                this.dims = dims;
            }

            @Override
            public boolean equals(Object o) {
                if (!(o instanceof Key)) {
                    return false;
                }
                Key k = (Key) o;
                return k.img == img && Arrays.equals(k.dims, dims);
            }

            @Override
            public int hashCode() {
                return 31 * System.identityHashCode(img) + Arrays.hashCode(dims);
            }
        }
    }
}
