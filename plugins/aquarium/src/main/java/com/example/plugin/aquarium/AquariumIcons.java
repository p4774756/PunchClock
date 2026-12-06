package com.example.plugin.aquarium;

import javax.swing.Icon;
import javax.swing.ImageIcon;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * #1459 餵食列與放魚選單的 Q 版像素小圖示。飼料是手繪 8×8 格，生物取水族箱同一份精靈縮進小框；
 * 全部加一圈深色像素外框，在淺色按鈕上也看得清楚，再用最近鄰整數倍放大。
 */
final class AquariumIcons {

    /** 飼料圖示的原生格數。 */
    static final int FOOD_GRID = 8;
    /** 生物圖示的原生框（寬 × 高）。 */
    static final int SPECIES_W = 22;
    static final int SPECIES_H = 16;
    static final int OUTLINE = 0xFF1E2A38;

    private static final Map<String, Integer> PALETTE = new HashMap<>();

    static {
        PALETTE.put("y", 0xFFFFF0B0);
        PALETTE.put("Y", 0xFFF2C45A);
        PALETTE.put("o", 0xFFC98A3C);
        PALETTE.put("p", 0xFFFFC4D0);
        PALETTE.put("P", 0xFFF2788A);
        PALETTE.put("R", 0xFFF25A5A);
        PALETTE.put("r", 0xFFC23A4A);
        PALETTE.put("g", 0xFF8FCB4E);
        PALETTE.put("G", 0xFF4F8A2E);
        PALETTE.put("D", 0xFF2F6A1E);
        PALETTE.put("k", 0xFF1E2A38);
        PALETTE.put("w", 0xFFFFFFFF);
        PALETTE.put("v", 0xFFC4A3FF);
        PALETTE.put("V", 0xFF8A5FD6);
        PALETTE.put("l", 0xFFF2E6FF);
    }

    /** 彩色小薄片三片。 */
    static final String[] FLAKE = {
        "........",
        ".yY.....",
        ".YYo.pP.",
        "..oo.PP.",
        "........",
        "..gG....",
        ".gGG.yY.",
        "..G..Yo.",
    };
    /** 粉紅豐年蝦：彎彎的身體、黑豆眼、小尾巴。 */
    static final String[] SHRIMP = {
        "........",
        "..RRR...",
        ".RkpRR..",
        ".RRRpRR.",
        "..rRRpR.",
        "....rRRr",
        ".....r.r",
        "........",
    };
    /** 圓圓的海藻錠，帶一張小臉。 */
    static final String[] ALGAE = {
        "........",
        "..GGGG..",
        ".GggGGG.",
        ".GkGGkD.",
        ".GGGGGD.",
        ".GGPPDD.",
        "..DDDD..",
        "........",
    };
    /** 水母（沒有精靈，手繪）。 */
    static final String[] JELLY = {
        "..........",
        "...VVVV...",
        "..VllvvV..",
        ".VlvvvvvV.",
        ".VvkvvkvV.",
        ".VvvPPvvV.",
        ".VVVVVVVV.",
        "..v.v.v.v.",
        "..v..v.v..",
        ".v.v.v..v.",
        "..v..v.v..",
        "..........",
    };

    private static final Map<String, ImageIcon> CACHE = new HashMap<>();

    private AquariumIcons() {
    }

    static synchronized Icon food(String type, int scale) {
        String t = AquariumSim.normalizeFoodType(type);
        return CACHE.computeIfAbsent("food:" + t + ":" + scale, k -> {
            String[] grid = AquariumSim.SHRIMP.equals(t) ? SHRIMP : AquariumSim.ALGAE.equals(t) ? ALGAE : FLAKE;
            return new ImageIcon(scaleUp(outline(fromGrid(grid)), scale));
        });
    }

    static synchronized Icon species(String id, int scale) {
        return CACHE.computeIfAbsent("sp:" + id + ":" + scale, k -> new ImageIcon(scaleUp(speciesImage(id), scale)));
    }

    /** 生物圖示原生像素（未放大）：精靈去掉透明邊，整數倍放進 22×16 框置中，再加外框。 */
    static BufferedImage speciesImage(String id) {
        BufferedImage src = "jelly".equals(id) ? fromGrid(JELLY) : AquariumSprites.sprite(id, 0, 1);
        if (src == null) {
            src = AquariumSprites.sprite("tetra", 0, 1);
        }
        BufferedImage out = new BufferedImage(SPECIES_W, SPECIES_H, BufferedImage.TYPE_INT_ARGB);
        if (src == null) {
            return out;
        }
        BufferedImage t = trim(src);
        int iw = SPECIES_W - 2;
        int ih = SPECIES_H - 2;
        int k = Math.max(1, Math.min(iw / t.getWidth(), ih / t.getHeight()));
        int w = t.getWidth() * k;
        int h = t.getHeight() * k;
        if (w > iw || h > ih) {
            // 比框大的精靈（海龜）略縮，仍用最近鄰
            double s = Math.min(iw / (double) t.getWidth(), ih / (double) t.getHeight());
            w = Math.max(1, (int) Math.floor(t.getWidth() * s));
            h = Math.max(1, (int) Math.floor(t.getHeight() * s));
        }
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(t, (SPECIES_W - w) / 2, (SPECIES_H - h) / 2, w, h, null);
        } finally {
            g.dispose();
        }
        return outline(out);
    }

    static BufferedImage fromGrid(String[] grid) {
        int h = grid.length;
        int w = grid[0].length();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w && x < grid[y].length(); x++) {
                Integer c = PALETTE.get(String.valueOf(grid[y].charAt(x)));
                if (c != null) {
                    img.setRGB(x, y, c);
                }
            }
        }
        return img;
    }

    /** 透明像素只要上下左右貼著實心像素，就塗成深色外框（原本已是深色輪廓的精靈不會變胖太多）。 */
    static BufferedImage outline(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = src.getRGB(x, y) >>> 24;
                if (a > 0) {
                    out.setRGB(x, y, src.getRGB(x, y));
                } else if (solid(src, x - 1, y) || solid(src, x + 1, y) || solid(src, x, y - 1) || solid(src, x, y + 1)) {
                    out.setRGB(x, y, OUTLINE);
                }
            }
        }
        return out;
    }

    private static boolean solid(BufferedImage img, int x, int y) {
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) {
            return false;
        }
        int argb = img.getRGB(x, y);
        if ((argb >>> 24) < 128) {
            return false;
        }
        // 已經是很暗的輪廓像素就不再往外描一圈
        int r = (argb >> 16) & 0xFF;
        int gg = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return r + gg + b > 150;
    }

    static BufferedImage trim(BufferedImage src) {
        int minX = src.getWidth();
        int minY = src.getHeight();
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                if ((src.getRGB(x, y) >>> 24) > 0) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (maxX < 0) {
            return src;
        }
        return src.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    static BufferedImage scaleUp(BufferedImage src, int scale) {
        int k = Math.max(1, scale);
        BufferedImage out = new BufferedImage(src.getWidth() * k, src.getHeight() * k, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) {
                out.setRGB(x, y, src.getRGB(x / k, y / k));
            }
        }
        return out;
    }
}
