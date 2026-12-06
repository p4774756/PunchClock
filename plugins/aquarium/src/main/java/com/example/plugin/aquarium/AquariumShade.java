package com.example.plugin.aquarium;

import java.awt.image.BufferedImage;
import java.util.Map;

/**
 * #1472 生物像素後製（對齊網頁 pixel-aquarium-shade.js）：背暗腹亮、統一深色外框、上緣亮邊、眼睛反光，
 * 有尾巴的魚用擺尾位移把 2 格擴成 4 格；遠處的魚往水色混一點霧並略縮小。
 * 全部在第一次用到時算好並快取，繪製時不再逐格計算。
 */
final class AquariumShade {

    static final int[] UNIFY_TINT = {92, 128, 168};
    static final double UNIFY_AMOUNT = 0.04;
    static final double VIVID = 1.18;
    static final int[] OUTLINE_COLOR = {8, 14, 28};
    static final int[] FOG = {30, 84, 140};

    /** 面向右時的眼睛位置（格座標）。 */
    static final Map<String, int[]> EYES = Map.of(
            "clown", new int[] {14, 3}, "tang", new int[] {12, 5}, "tetra", new int[] {8, 1},
            "shrimp", new int[] {6, 2}, "puffer", new int[] {11, 5}, "angelfish", new int[] {10, 7},
            "turtle", new int[] {16, 4}, "seahorse", new int[] {6, 2});

    /** 有尾巴、做四格擺尾的魚（尾巴在左）；值為尾巴寬度。 */
    static final Map<String, Integer> TAIL_COLUMNS = Map.of(
            "clown", 4, "tang", 4, "tetra", 3, "puffer", 3, "angelfish", 3);

    /** 景深等級 0 近、1 中、2 遠：{霧濃度, 縮放}。 */
    static final double[][] DEPTH_LEVELS = {{0, 1.0}, {0.24, 0.9}, {0.5, 0.78}};

    private AquariumShade() {
    }

    /** 與網頁 depthLevelOf 同一雜湊：一半近、三成中、兩成遠。 */
    static int depthLevelOf(int seed) {
        long h = Integer.toUnsignedLong((seed ^ 0x2f1b3a5d) * 0x9e3779b1);
        double u = h / 4294967296.0;
        return u < 0.5 ? 0 : u < 0.8 ? 1 : 2;
    }

    private static boolean in(BufferedImage g, int x, int y) {
        return x >= 0 && y >= 0 && x < g.getWidth() && y < g.getHeight() && (g.getRGB(x, y) >>> 24) > 0;
    }

    private static boolean edge(BufferedImage g, int x, int y) {
        return in(g, x, y) && (!in(g, x - 1, y) || !in(g, x + 1, y) || !in(g, x, y - 1) || !in(g, x, y + 1));
    }

    private static double[] mix(double[] a, int[] b, double t) {
        return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** 明暗、外框、亮邊、眼睛反光。eye 為 null 時不加反光。 */
    static BufferedImage shade(BufferedImage src, int[] eye) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int[] dark = {0, 8, 30};
        int[] belly = {255, 248, 228};
        int[] white = {255, 255, 255};
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                if ((argb >>> 24) == 0) {
                    continue;
                }
                double r = (argb >> 16) & 0xFF;
                double gg = (argb >> 8) & 0xFF;
                double b = argb & 0xFF;
                double l = r * 0.3 + gg * 0.59 + b * 0.11;
                double[] c = {l + (r - l) * VIVID, l + (gg - l) * VIVID, l + (b - l) * VIVID};
                double t = (y + 0.5) / h;
                if (!edge(src, x, y)) {
                    if (t < 0.46) {
                        c = mix(c, dark, (0.46 - t) / 0.46 * 0.36);
                    } else if (t > 0.58) {
                        c = mix(c, belly, (t - 0.58) / 0.42 * 0.3);
                    }
                    if (edge(src, x, y - 1) && !in(src, x, y - 2)) {
                        c = mix(c, white, 0.5);
                    } else if (edge(src, x, y + 1) && !in(src, x, y + 2)) {
                        c = mix(c, dark, 0.18);
                    }
                } else {
                    c = mix(c, OUTLINE_COLOR, 0.82);
                }
                c = mix(c, UNIFY_TINT, UNIFY_AMOUNT);
                out.setRGB(x, y, (argb & 0xFF000000) | (clamp(c[0]) << 16) | (clamp(c[1]) << 8) | clamp(c[2]));
            }
        }
        if (eye != null) {
            int[][] spots = {{eye[0], eye[1] - 1}, {eye[0] - 1, eye[1]}};
            for (int[] s : spots) {
                if (in(src, s[0], s[1]) && !edge(src, s[0], s[1])) {
                    out.setRGB(s[0], s[1], 0xFFFFFFFF);
                    break;
                }
            }
        }
        return out;
    }

    /** 擺尾：尾巴區每一欄上下位移，越靠尾端越多。 */
    static BufferedImage shearTail(BufferedImage src, int tailW, int dy) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < w; x++) {
            int k = x < tailW ? (int) Math.round(dy * ((tailW - x) / (double) tailW) * 2.2) : 0;
            for (int y = 0; y < h; y++) {
                int c = src.getRGB(x, y);
                if ((c >>> 24) == 0) {
                    continue;
                }
                int ny = y + k;
                if (ny >= 0 && ny < h) {
                    out.setRGB(x, ny, c);
                }
            }
        }
        return out;
    }

    /** 遠處的霧：往水色混 k。 */
    static BufferedImage fog(BufferedImage src, double k) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = src.getRGB(x, y);
                if ((c >>> 24) == 0) {
                    continue;
                }
                int r = (int) Math.round(((c >> 16) & 0xFF) + (FOG[0] - ((c >> 16) & 0xFF)) * k);
                int g = (int) Math.round(((c >> 8) & 0xFF) + (FOG[1] - ((c >> 8) & 0xFF)) * k);
                int b = (int) Math.round((c & 0xFF) + (FOG[2] - (c & 0xFF)) * k);
                out.setRGB(x, y, (c & 0xFF000000) | (r << 16) | (g << 8) | b);
            }
        }
        return out;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
