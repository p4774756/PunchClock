package com.example.plugin.aquarium;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** 從 classpath 載入網頁版同一份像素精靈（plugins/aquarium/scripts/export-aquarium-sprites.mjs 輸出）。 */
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
                "shell_lamp", "mini_shipwreck"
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
            BufferedImage src = read("sprite-sub-" + f + ".png");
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

    /** 底部中心對齊（擺飾、底棲）。 */
    static void blitFeet(Graphics2D g, BufferedImage img, int cx, int feetY) {
        if (img == null) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(img, cx - img.getWidth() / 2, feetY - img.getHeight() + 1, null);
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
