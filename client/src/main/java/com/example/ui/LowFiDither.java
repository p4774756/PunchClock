package com.example.ui;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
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

    public static final int DOWN_FACTOR = 2;
    public static final int COLORS = 16;

    private LowFiDither() {
    }

    /** 對已裁切成顯示尺寸的圖套用效果；回傳同尺寸的新圖（TYPE_INT_RGB）。 */
    public static BufferedImage apply(BufferedImage src) {
        if (src == null) {
            return null;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        if (w < 1 || h < 1) {
            return src;
        }
        int sw = Math.max(1, (int) Math.round(w / (double) DOWN_FACTOR));
        int sh = Math.max(1, (int) Math.round(h / (double) DOWN_FACTOR));
        int[] rgb = src.getRGB(0, 0, w, h, null, 0, w);
        int[] small = boxDownscale(rgb, w, h, sw, sh);
        int[] palette = medianCut(small, COLORS);
        int[] dithered = floydSteinberg(small, sw, sh, palette);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            int sy = Math.min(sh - 1, (int) ((long) y * sh / h));
            for (int x = 0; x < w; x++) {
                int sx = Math.min(sw - 1, (int) ((long) x * sw / w));
                row[x] = dithered[sy * sw + sx];
            }
            out.setRGB(0, y, w, 1, row, 0, w);
        }
        return out;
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

    /** 面積平均縮圖（等同 Pillow BOX）。 */
    static int[] boxDownscale(int[] rgb, int w, int h, int sw, int sh) {
        int[] out = new int[sw * sh];
        double fx = w / (double) sw;
        double fy = h / (double) sh;
        for (int ty = 0; ty < sh; ty++) {
            double y0 = ty * fy;
            double y1 = y0 + fy;
            for (int tx = 0; tx < sw; tx++) {
                double x0 = tx * fx;
                double x1 = x0 + fx;
                double r = 0;
                double gg = 0;
                double b = 0;
                double wt = 0;
                for (int y = (int) y0; y < Math.min(h, Math.ceil(y1)); y++) {
                    double wy = Math.min(y1, y + 1) - Math.max(y0, y);
                    if (wy <= 0) {
                        continue;
                    }
                    for (int x = (int) x0; x < Math.min(w, Math.ceil(x1)); x++) {
                        double wx = Math.min(x1, x + 1) - Math.max(x0, x);
                        if (wx <= 0) {
                            continue;
                        }
                        double k = wx * wy;
                        int p = rgb[y * w + x];
                        r += ((p >> 16) & 0xff) * k;
                        gg += ((p >> 8) & 0xff) * k;
                        b += (p & 0xff) * k;
                        wt += k;
                    }
                }
                if (wt <= 0) {
                    wt = 1;
                }
                out[ty * sw + tx] = (clamp((int) Math.round(r / wt)) << 16)
                        | (clamp((int) Math.round(gg / wt)) << 8)
                        | clamp((int) Math.round(b / wt));
            }
        }
        return out;
    }

    /** Median Cut：反覆切開「通道範圍最大」的箱子，取各箱平均色，最多 maxColors 色。 */
    static int[] medianCut(int[] pixels, int maxColors) {
        int n = pixels.length;
        int[] px = new int[n];
        for (int i = 0; i < n; i++) {
            px[i] = pixels[i] & 0xffffff;
        }
        List<int[]> boxes = new ArrayList<>(); // {start, end}
        boxes.add(new int[] {0, n});
        while (boxes.size() < maxColors) {
            int best = -1;
            long bestScore = 0;
            int bestCh = 0;
            for (int i = 0; i < boxes.size(); i++) {
                int[] bx = boxes.get(i);
                if (bx[1] - bx[0] < 2) {
                    continue;
                }
                int[] range = ranges(px, bx[0], bx[1]);
                int ch = 0;
                for (int c = 1; c < 3; c++) {
                    if (range[c] > range[ch]) {
                        ch = c;
                    }
                }
                long score = (long) range[ch] * (bx[1] - bx[0]);
                if (range[ch] > 0 && score > bestScore) {
                    bestScore = score;
                    best = i;
                    bestCh = ch;
                }
            }
            if (best < 0) {
                break;
            }
            int[] bx = boxes.remove(best);
            sortByChannel(px, bx[0], bx[1], bestCh);
            int mid = (bx[0] + bx[1]) >>> 1;
            boxes.add(new int[] {bx[0], mid});
            boxes.add(new int[] {mid, bx[1]});
        }
        int[] palette = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) {
            int[] bx = boxes.get(i);
            long r = 0;
            long g = 0;
            long b = 0;
            int cnt = Math.max(1, bx[1] - bx[0]);
            for (int j = bx[0]; j < bx[1]; j++) {
                r += (px[j] >> 16) & 0xff;
                g += (px[j] >> 8) & 0xff;
                b += px[j] & 0xff;
            }
            palette[i] = (int) ((r / cnt) << 16 | (g / cnt) << 8 | (b / cnt));
        }
        return Arrays.stream(palette).distinct().toArray();
    }

    private static int[] ranges(int[] px, int from, int to) {
        int[] mn = {255, 255, 255};
        int[] mx = {0, 0, 0};
        for (int i = from; i < to; i++) {
            int p = px[i];
            for (int c = 0; c < 3; c++) {
                int v = (p >> (16 - 8 * c)) & 0xff;
                if (v < mn[c]) {
                    mn[c] = v;
                }
                if (v > mx[c]) {
                    mx[c] = v;
                }
            }
        }
        return new int[] {mx[0] - mn[0], mx[1] - mn[1], mx[2] - mn[2]};
    }

    private static void sortByChannel(int[] px, int from, int to, int ch) {
        int shift = 16 - 8 * ch;
        long[] keyed = new long[to - from];
        for (int i = from; i < to; i++) {
            keyed[i - from] = ((long) ((px[i] >> shift) & 0xff) << 32) | (px[i] & 0xffffffffL);
        }
        Arrays.sort(keyed);
        for (int i = from; i < to; i++) {
            px[i] = (int) (keyed[i - from] & 0xffffff);
        }
    }

    /** Floyd–Steinberg 抖色到 palette。 */
    static int[] floydSteinberg(int[] src, int w, int h, int[] palette) {
        float[] r = new float[w * h];
        float[] g = new float[w * h];
        float[] b = new float[w * h];
        for (int i = 0; i < src.length; i++) {
            r[i] = (src[i] >> 16) & 0xff;
            g[i] = (src[i] >> 8) & 0xff;
            b[i] = src[i] & 0xff;
        }
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float cr = clampF(r[i]);
                float cg = clampF(g[i]);
                float cb = clampF(b[i]);
                int best = palette[0];
                float bestD = Float.MAX_VALUE;
                for (int p : palette) {
                    float dr = cr - ((p >> 16) & 0xff);
                    float dg = cg - ((p >> 8) & 0xff);
                    float db = cb - (p & 0xff);
                    float d = dr * dr + dg * dg + db * db;
                    if (d < bestD) {
                        bestD = d;
                        best = p;
                    }
                }
                out[i] = best;
                float er = cr - ((best >> 16) & 0xff);
                float eg = cg - ((best >> 8) & 0xff);
                float eb = cb - (best & 0xff);
                spread(r, g, b, w, h, x + 1, y, er, eg, eb, 7f / 16f);
                spread(r, g, b, w, h, x - 1, y + 1, er, eg, eb, 3f / 16f);
                spread(r, g, b, w, h, x, y + 1, er, eg, eb, 5f / 16f);
                spread(r, g, b, w, h, x + 1, y + 1, er, eg, eb, 1f / 16f);
            }
        }
        return out;
    }

    private static void spread(float[] r, float[] g, float[] b, int w, int h, int x, int y,
                               float er, float eg, float eb, float k) {
        if (x < 0 || x >= w || y >= h) {
            return;
        }
        int i = y * w + x;
        r[i] += er * k;
        g[i] += eg * k;
        b[i] += eb * k;
    }

    private static float clampF(float v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : Math.min(255, v);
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
