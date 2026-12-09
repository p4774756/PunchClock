package com.example.plugin.gittools;

import java.awt.Color;

/**
 * 對比檢查（#1570）：和核心 StateColors 同一套 WCAG 算法，但放在外掛內，不必要求較新的主程式（API 仍是 v2）。
 * 文字色對底色不到 4.5 就往白或黑調，色相盡量保留；選取列（深藍底）上的狀態字因此會自動變亮。
 */
final class Contrast {

    static final double MIN = 4.5;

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

    /** 不夠對比就混白（深底）或混黑（淺底），直到 ≥ min（再多留一點餘量）。 */
    static Color ensure(Color fg, Color bg) {
        if (fg == null || bg == null || ratio(fg, bg) >= MIN) {
            return fg;
        }
        Color target = luminance(bg) < 0.4 ? Color.WHITE : Color.BLACK;
        for (int i = 1; i <= 20; i++) {
            double t = i / 20.0;
            Color c = mix(fg, target, t);
            if (ratio(c, bg) >= MIN + 0.3) {
                return c;
            }
        }
        return target;
    }

    static Color mix(Color a, Color b, double t) {
        return new Color(
                (int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
