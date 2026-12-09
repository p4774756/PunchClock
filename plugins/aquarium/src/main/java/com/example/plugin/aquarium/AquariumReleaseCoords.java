package com.example.plugin.aquarium;

/**
 * 放魚模式：畫布座標與 0..1 正規化座標互換（與餵食／互動同一套）。
 */
final class AquariumReleaseCoords {

    private AquariumReleaseCoords() {
    }

    static double clampNorm(double v) {
        return Math.max(0, Math.min(1, v));
    }

    /** 畫布格座標 → 0..1（寬高至少 1）。 */
    static double[] normFromWorld(double x, double y, int w, int h) {
        int ww = Math.max(1, w);
        int hh = Math.max(1, h);
        return new double[] {clampNorm(x / ww), clampNorm(y / hh)};
    }

    /**
     * 0..1 → 畫布格座標；物種會調整起始高度（底棲從水中下沉、水母往上飄）。
     */
    static double[] worldFromNorm(double nx, double ny, int w, int h, int floor, int surface, String species) {
        int ww = Math.max(1, w);
        int hh = Math.max(1, h);
        double x = clamp(nx * ww, 3, ww - 4);
        double rawY = ny * hh;
        boolean bottom = "shrimp".equals(species) || "crab".equals(species) || "snail".equals(species)
                || AquariumState.isCleaner(species);
        boolean jelly = "jelly".equals(species);
        double y;
        if (bottom) {
            y = clamp(rawY, surface + 6, floor - 2);
        } else if (jelly) {
            y = clamp(rawY, surface + 4, floor - 8);
        } else {
            y = clamp(rawY, surface + 6, floor - 6);
        }
        return new double[] {x, y};
    }

    /** #1572 只能放在缸底沙地的物種（螺、米蝦）：放置預覽與落點都貼著沙地。 */
    static boolean floorOnly(String species) {
        return "nerite".equals(species) || "amano".equals(species);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}