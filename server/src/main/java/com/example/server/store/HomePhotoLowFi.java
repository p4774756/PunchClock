package com.example.server.store;

import com.example.LowFiDitherCore;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * 首頁照片對外版本（#1647）：等比縮到最寬 {@link #MAX_WIDTH}，再套跟 App 插圖同一套
 * {@link LowFiDitherCore}（1/2 BOX → Median Cut 16 色 + Floyd–Steinberg → nearest-neighbor 放大），
 * 輸出 PNG。公開的 {@code GET /api/home-photo} 只回這個版本，原圖留在伺服器上。
 *
 * <p>結果依來源 sha256 快取；站長上傳、從圖庫挑或恢復預設時，路由會呼叫 {@link #invalidate()} 重建。
 */
public final class HomePhotoLowFi {

    /** 首頁卡片最寬大約這麼寬，再大只是多傳。 */
    public static final int MAX_WIDTH = 400;
    /** 回應標頭：告訴 App 這張已經抖色過，不要再套第二次。 */
    public static final String STYLE_HEADER = "X-Photo-Style";
    public static final String STYLE = "lowfi16";

    public static final class Rendered {
        public final byte[] png;
        public final String etag;
        public final int width;
        public final int height;

        Rendered(byte[] png, String etag, int width, int height) {
            this.png = png;
            this.etag = etag;
            this.width = width;
            this.height = height;
        }
    }

    private String cachedKey;
    private Rendered cached;

    /**
     * 取得 {@code source} 的抖色版；{@code key} 相同就直接用快取。來源讀不了回傳 {@code null}
     * （呼叫端回 404，不退回原圖）。
     */
    public synchronized Rendered get(String key, byte[] source) {
        if (source == null || key == null) {
            return null;
        }
        if (key.equals(cachedKey) && cached != null) {
            return cached;
        }
        Rendered r = render(source);
        cachedKey = r == null ? null : key;
        cached = r;
        return r;
    }

    public synchronized void invalidate() {
        cachedKey = null;
        cached = null;
    }

    /** 量測／測試用：目前快取的來源 key。 */
    public synchronized String cachedKey() {
        return cachedKey;
    }

    static Rendered render(byte[] source) {
        try {
            BufferedImage image = HomeIllustrationStore.decode(source);
            if (image == null) {
                return null;
            }
            BufferedImage out = LowFiDitherCore.apply(fit(image));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!ImageIO.write(indexed(out), "png", bytes)) {
                return null;
            }
            byte[] png = bytes.toByteArray();
            String etag = "\"" + STYLE + "-" + HomeIllustrationStore.sha256(png) + "\"";
            return new Rendered(png, etag, out.getWidth(), out.getHeight());
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** 色數不超過 256 時轉成調色盤 PNG（16 色的圖檔案小很多）；超過就原樣輸出。 */
    static BufferedImage indexed(BufferedImage rgbImage) {
        int w = rgbImage.getWidth();
        int h = rgbImage.getHeight();
        int[] px = rgbImage.getRGB(0, 0, w, h, null, 0, w);
        java.util.LinkedHashMap<Integer, Integer> index = new java.util.LinkedHashMap<>();
        for (int p : px) {
            int c = p & 0xffffff;
            if (!index.containsKey(c)) {
                if (index.size() >= 256) {
                    return rgbImage;
                }
                index.put(c, index.size());
            }
        }
        int n = Math.max(2, index.size());
        byte[] r = new byte[n];
        byte[] g = new byte[n];
        byte[] b = new byte[n];
        for (java.util.Map.Entry<Integer, Integer> e : index.entrySet()) {
            int c = e.getKey();
            int i = e.getValue();
            r[i] = (byte) (c >> 16);
            g[i] = (byte) (c >> 8);
            b[i] = (byte) c;
        }
        IndexColorModel cm = new IndexColorModel(8, n, r, g, b);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_INDEXED, cm);
        WritableRaster raster = out.getRaster();
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                row[x] = index.get(px[y * w + x] & 0xffffff);
            }
            raster.setSamples(0, y, w, 1, 0, row);
        }
        return out;
    }

    /** 只縮不放，寬度最多 {@link #MAX_WIDTH}。 */
    static BufferedImage fit(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        if (w <= MAX_WIDTH) {
            return HomeIllustrationStore.resize(image, w, h);
        }
        int nh = Math.max(1, (int) Math.round(h * (MAX_WIDTH / (double) w)));
        return HomeIllustrationStore.resize(image, MAX_WIDTH, nh);
    }
}
