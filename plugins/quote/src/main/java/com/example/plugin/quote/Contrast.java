package com.example.plugin.quote;

import java.awt.Color;

/** WCAG 對比度計算，並在需要時把前景色調到對比足夠（#1556：選取列的漲跌色）。 */
final class Contrast {

    static final double AA = 4.5;

    private Contrast() {
    }

    static double luminance(Color c) {
        return 0.2126 * lin(c.getRed()) + 0.7152 * lin(c.getGreen()) + 0.0722 * lin(c.getBlue());
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static double ratio(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** 保持色相，往黑（背景較亮）或白（背景較暗）逐步調整，直到對比 ≥ min；調不到就回黑或白。 */
    static Color ensure(Color fg, Color bg, double min) {
        if (ratio(fg, bg) >= min) {
            return fg;
        }
        boolean darken = luminance(bg) > 0.5;
        Color target = darken ? Color.BLACK : Color.WHITE;
        for (int i = 1; i <= 20; i++) {
            float t = i / 20f;
            Color c = new Color(
                    Math.round(fg.getRed() + (target.getRed() - fg.getRed()) * t),
                    Math.round(fg.getGreen() + (target.getGreen() - fg.getGreen()) * t),
                    Math.round(fg.getBlue() + (target.getBlue() - fg.getBlue()) * t));
            if (ratio(c, bg) >= min) {
                return c;
            }
        }
        return target;
    }
}
