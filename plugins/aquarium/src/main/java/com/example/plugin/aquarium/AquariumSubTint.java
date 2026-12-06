package com.example.plugin.aquarium;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * #1466 一人一台潛水艇的色號：把黃色艇身換成每台不同的顏色（0 黃、1 珊瑚紅、2 青綠、3 紫），
 * 只改有彩度的黃色像素，窗戶、輪廓與螺旋槳維持原樣。結果快取，不會每格重算。
 */
final class AquariumSubTint {

    /** 各色號的色相（0..1）；0 號維持原本的黃色。 */
    static final float[] HUES = {-1f, 0.015f, 0.47f, 0.76f};
    static final String[] NAMES = {"黃", "紅", "青", "紫"};

    /** 一人一台時，自己沒在開、缸裡又有別人的艇：自己那台畫成灰色「停泊中」，免得跟別人的黃色艇搞混。 */
    static final int PARKED = 99;

    private static final Map<Long, BufferedImage> CACHE = new HashMap<>();

    private AquariumSubTint() {
    }

    /** 色號對應的代表色（提示或標記用）。 */
    static Color color(int slot) {
        int s = Math.floorMod(slot, HUES.length);
        if (HUES[s] < 0) {
            return new Color(0xF2C23A);
        }
        return Color.getHSBColor(HUES[s], 0.62f, 0.95f);
    }

    static String name(int slot) {
        if (slot == PARKED) {
            return "灰";
        }
        return NAMES[Math.floorMod(slot, NAMES.length)];
    }

    /** 依色號換色後的潛水艇精靈；slot ≤ 0 直接回原圖。 */
    static synchronized BufferedImage sprite(int frame, int dir, int slot) {
        BufferedImage base = AquariumSprites.sub(frame, dir);
        if (base == null || slot <= 0) {
            return base;
        }
        if (slot == PARKED) {
            long pk = (99L << 40) | ((long) Math.floorMod(frame, 64) << 8) | (dir < 0 ? 1 : 0);
            BufferedImage hitP = CACHE.get(pk);
            if (hitP == null) {
                hitP = recolor(base, -1f);
                CACHE.put(pk, hitP);
            }
            return hitP;
        }
        int s = Math.floorMod(slot, HUES.length);
        long key = ((long) s << 40) | ((long) Math.floorMod(frame, 64) << 8) | (dir < 0 ? 1 : 0);
        BufferedImage hit = CACHE.get(key);
        if (hit != null) {
            return hit;
        }
        BufferedImage out = recolor(base, HUES[s]);
        CACHE.put(key, out);
        return out;
    }

    static BufferedImage recolor(BufferedImage src, float hue) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        float[] hsb = new float[3];
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int argb = src.getRGB(x, y);
                int a = argb >>> 24;
                if (a == 0) {
                    out.setRGB(x, y, 0);
                    continue;
                }
                Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, hsb);
                // 只換黃～橘的艇身（色相約 0.07..0.19、彩度夠）
                if (hsb[1] > 0.35f && hsb[0] > 0.06f && hsb[0] < 0.2f) {
                    int rgb = hue < 0 ? Color.HSBtoRGB(hsb[0], hsb[1] * 0.18f, hsb[2] * 0.85f)
                            : Color.HSBtoRGB(hue, Math.min(1f, hsb[1] * 0.95f), hsb[2]);
                    out.setRGB(x, y, (a << 24) | (rgb & 0xFFFFFF));
                } else {
                    out.setRGB(x, y, argb);
                }
            }
        }
        return out;
    }
}
