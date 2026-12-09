package com.example.plugin.aquarium;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** 從 classpath 載入預先匯出的像素精靈（plugins/aquarium/scripts/export-aquarium-sprites.mjs 輸出）。 */
final class AquariumSprites {

    private static final Map<String, BufferedImage[][]> CACHE = new HashMap<>();
    private static final BufferedImage[][] SUB = new BufferedImage[4][2];
    private static boolean loaded;

    private AquariumSprites() {
    }

    static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        String[] kinds = {
                "clown", "tang", "tetra", "shrimp", "puffer", "angelfish", "turtle",
                "seahorse", "crab", "hermit", "snail", "treasure_chest", "glowing_coral",
                "shell_lamp", "mini_shipwreck",
                // #1572 清潔生物
                "pleco", "nerite", "amano", "cory"
        };
        for (String kind : kinds) {
            BufferedImage[][] frames = new BufferedImage[2][2];
            for (int f = 0; f < 2; f++) {
                BufferedImage src = read("sprite-" + kind + "-" + f + ".png");
                frames[f][0] = src;
                frames[f][1] = src == null ? null : flipH(src);
            }
            CACHE.put(kind, frames);
        }
        for (int f = 0; f < 4; f++) {
            BufferedImage src = read("sprite-diver-" + f + ".png");
            SUB[f][0] = src;
            SUB[f][1] = src == null ? null : flipH(src);
        }
        loaded = true;
    }

    static BufferedImage sprite(String kind, int frame, int dir) {
        ensureLoaded();
        BufferedImage[][] frames = CACHE.get(kind);
        if (frames == null || frames[0][0] == null) {
            return null;
        }
        int f = Math.floorMod(frame, frames.length);
        return frames[f][dir < 0 ? 1 : 0];
    }

    /** #1440 階段／死亡外觀的精靈：pale 幼魚、dark 長老魚、ghost 翻白肚；look 為 null 原樣。 */
    static BufferedImage sprite(String kind, int frame, int dir, String look) {
        BufferedImage base = sprite(kind, frame, dir);
        if (base == null || look == null) {
            return base;
        }
        String key = kind + ":" + Math.floorMod(frame, 2) + ":" + (dir < 0 ? 1 : 0) + ":" + look;
        synchronized (LOOKED) {
            return LOOKED.computeIfAbsent(key, k -> withLook(base, look));
        }
    }

    private static final Map<String, BufferedImage> LOOKED = new HashMap<>();

    /**
     * 與網頁 lookPixels 同一套規則：輪廓（很暗）與眼白（很亮低彩度）不動。
     * pale 彩度減半、變亮；dark 變暗並加深色小斑點；ghost 幾乎去色的灰白。
     */
    static BufferedImage withLook(BufferedImage src, String look) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = src.getRGB(x, y);
                int a = argb >>> 24;
                if (a == 0) {
                    continue;
                }
                out.setRGB(x, y, lookPixel(argb, look, x, y));
            }
        }
        return out;
    }

    static int lookPixel(int argb, String look, int x, int y) {
        int a = argb >>> 24;
        double[] hsl = rgbToHsl((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF);
        double hue = hsl[0];
        double sat = hsl[1];
        double lum = hsl[2];
        if (lum < 0.12) {
            return argb;
        }
        double ns;
        double nl;
        if ("pale".equals(look)) {
            if (sat < 0.1 && lum > 0.9) {
                return argb;
            }
            ns = sat * 0.5;
            nl = lum + (1 - lum) * 0.3;
        } else if ("ghost".equals(look)) {
            ns = sat * 0.15;
            nl = Math.min(0.92, 0.42 + lum * 0.5);
        } else if ("dark".equals(look)) {
            if (sat < 0.1 && lum > 0.9) {
                return argb;
            }
            boolean spot = ((x * 7 + y * 13 + x * y) % 11) == 0 && lum > 0.2 && lum < 0.85;
            ns = sat * 0.8;
            nl = spot ? lum * 0.5 : lum * 0.76;
        } else {
            return argb;
        }
        int[] rgb = hslToRgb(hue, ns, nl);
        return (a << 24) | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
    }

    static double[] rgbToHsl(int r, int g, int b) {
        double rn = r / 255.0;
        double gn = g / 255.0;
        double bn = b / 255.0;
        double max = Math.max(rn, Math.max(gn, bn));
        double min = Math.min(rn, Math.min(gn, bn));
        double l = (max + min) / 2;
        if (max == min) {
            return new double[] {0, 0, l};
        }
        double d = max - min;
        double s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
        double h;
        if (max == rn) {
            h = (gn - bn) / d + (gn < bn ? 6 : 0);
        } else if (max == gn) {
            h = (bn - rn) / d + 2;
        } else {
            h = (rn - gn) / d + 4;
        }
        return new double[] {h * 60, s, l};
    }

    static int[] hslToRgb(double h, double s, double l) {
        double hh = (((h % 360) + 360) % 360) / 360.0;
        if (s == 0) {
            int v = (int) Math.round(l * 255);
            return new int[] {v, v, v};
        }
        double q = l < 0.5 ? l * (1 + s) : l + s - l * s;
        double p = 2 * l - q;
        return new int[] {
            (int) Math.round(hue2rgb(p, q, hh + 1.0 / 3) * 255),
            (int) Math.round(hue2rgb(p, q, hh) * 255),
            (int) Math.round(hue2rgb(p, q, hh - 1.0 / 3) * 255)
        };
    }

    private static double hue2rgb(double p, double q, double t0) {
        double t = t0;
        if (t < 0) {
            t += 1;
        }
        if (t > 1) {
            t -= 1;
        }
        if (t < 1.0 / 6) {
            return p + (q - p) * 6 * t;
        }
        if (t < 1.0 / 2) {
            return q;
        }
        if (t < 2.0 / 3) {
            return p + (q - p) * (2.0 / 3 - t) * 6;
        }
        return p;
    }

    // ---------------------------------------------------------------- #1472 明暗後製、4 格擺尾、遠霧

    private static final Map<String, BufferedImage> SHADED = new HashMap<>();

    /** 有尾巴的魚 4 格擺尾，其他 2 格。 */
    static int frameCount(String kind) {
        return AquariumShade.TAIL_COLUMNS.containsKey(kind) ? 4 : 2;
    }

    /**
     * 加了明暗、外框、亮邊、眼睛反光的生物精靈；frame 依 {@link #frameCount}；
     * look 為階段外觀（可為 null）；level 為景深 0 近、1 中、2 遠（遠的帶藍霧）。沒有圖回 null。
     */
    static BufferedImage creature(String kind, int frame, int dir, String look, int level) {
        int lv = Math.max(0, Math.min(2, level));
        return creatureFogged(kind, frame, dir, look, AquariumShade.DEPTH_LEVELS[lv][0], "L" + lv);
    }

    /** #1516 依連續深度的霧化階（{@link AquariumZ#fogStep}）取精靈；霧階有限，照樣快取。 */
    static BufferedImage creatureAtFog(String kind, int frame, int dir, String look, int fogStep) {
        int st = Math.max(0, Math.min(AquariumZ.FOG_STEPS, fogStep));
        return creatureFogged(kind, frame, dir, look, AquariumZ.fogAmount(st), "Z" + st);
    }

    private static BufferedImage creatureFogged(String kind, int frame, int dir, String look, double fogK, String fogKey) {
        ensureLoaded();
        BufferedImage[][] raw = CACHE.get(kind);
        if (raw == null || raw[0][0] == null) {
            return null;
        }
        int n = frameCount(kind);
        int f = Math.floorMod(frame, n);
        String key = kind + ":" + f + ":" + (dir < 0 ? 1 : 0) + ":" + look + ":" + fogKey;
        synchronized (SHADED) {
            BufferedImage hit = SHADED.get(key);
            if (hit != null) {
                return hit;
            }
            BufferedImage base;
            Integer tail = AquariumShade.TAIL_COLUMNS.get(kind);
            if (tail != null) {
                BufferedImage src = raw[f < 2 ? 0 : 1][0];
                base = (f & 1) == 0 ? src : AquariumShade.shearTail(src, tail, f < 2 ? 1 : -1);
            } else {
                base = raw[f][0];
            }
            BufferedImage img = AquariumShade.shade(base, AquariumShade.EYES.get(kind));
            if (look != null) {
                img = withLook(img, look);
            }
            if (fogK > 0) {
                img = AquariumShade.fog(img, fogK);
            }
            if (dir < 0) {
                img = flipH(img);
            }
            SHADED.put(key, img);
            return img;
        }
    }

    static BufferedImage sub(int frame, int dir) {
        ensureLoaded();
        return SUB[Math.floorMod(frame, SUB.length)][dir < 0 ? 1 : 0];
    }

    static void blitCentered(Graphics2D g, BufferedImage img, int cx, int cy) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(img, cx - img.getWidth() / 2, cy - img.getHeight() / 2, null);
    }

    /** 依倍率置中繪製（最近鄰，保持像素感）；flipY 為上下顛倒（翻白肚）。 */
    static void blitCenteredScaled(Graphics2D g, BufferedImage img, int cx, int cy, double scale, boolean flipY) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int w = Math.max(1, (int) Math.round(img.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(img.getHeight() * scale));
        if (flipY) {
            g.drawImage(img, cx - w / 2, cy + h / 2, w, -h, null);
        } else {
            g.drawImage(img, cx - w / 2, cy - h / 2, w, h, null);
        }
    }

    /** #1516 依水平／垂直各自的倍率置中繪製（換深度時水平略壓扁）。 */
    static void blitCenteredScaledXY(Graphics2D g, BufferedImage img, int cx, int cy, double sx, double sy) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int w = Math.max(1, (int) Math.round(img.getWidth() * sx));
        int h = Math.max(1, (int) Math.round(img.getHeight() * sy));
        g.drawImage(img, cx - w / 2, cy - h / 2, w, h, null);
    }

    /** 底部中心對齊並依倍率縮放（底棲生物的階段大小）。 */
    static void blitFeetScaled(Graphics2D g, BufferedImage img, int cx, int feetY, double scale) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int w = Math.max(1, (int) Math.round(img.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(img.getHeight() * scale));
        g.drawImage(img, cx - w / 2, feetY - h + 1, w, h, null);
    }

    /** 底部中心對齊（擺飾、底棲）。 */
    static void blitFeet(Graphics2D g, BufferedImage img, int cx, int feetY) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(img, cx - img.getWidth() / 2, feetY - img.getHeight() + 1, null);
    }

    private static final Map<BufferedImage, BufferedImage[]> ROTATED = new java.util.WeakHashMap<>();

    /**
     * #1572 貼在玻璃上的姿勢：頭朝上、肚子貼著玻璃。side -1 左玻璃、1 右玻璃。
     * 精靈原本朝右、肚子朝下：右玻璃逆時針轉 90°；左玻璃先左右翻再順時針轉 90°。
     */
    static BufferedImage onGlass(BufferedImage src, int side) {
        if (src == null) {
            return null;
        }
        synchronized (ROTATED) {
            BufferedImage[] pair = ROTATED.computeIfAbsent(src, k -> new BufferedImage[2]);
            int i = side < 0 ? 0 : 1;
            if (pair[i] == null) {
                int w = src.getWidth();
                int h = src.getHeight();
                BufferedImage out = new BufferedImage(h, w, BufferedImage.TYPE_INT_ARGB);
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int argb = src.getRGB(x, y);
                        if (side > 0) {
                            // 逆時針：(x, y) → (y, w-1-x)
                            out.setRGB(y, w - 1 - x, argb);
                        } else {
                            // 左右翻 (w-1-x, y) 再順時針：(x', y) → (h-1-y, x')
                            out.setRGB(h - 1 - y, w - 1 - x, argb);
                        }
                    }
                }
                pair[i] = out;
            }
            return pair[i];
        }
    }

    private static BufferedImage read(String name) {
        try (InputStream in = AquariumSprites.class.getResourceAsStream("/aquarium/" + name)) {
            return in == null ? null : ImageIO.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    private static BufferedImage flipH(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, src.getWidth(), 0, -src.getWidth(), src.getHeight(), null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
