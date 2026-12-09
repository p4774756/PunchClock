package com.example.plugin.ui;

import java.awt.Color;
import java.util.EnumMap;
import java.util.Map;

/**
 * 狀態語意色與對比計算（#1557，外掛 API v4）。
 *
 * <p>為什麼要有它：表格選取列常是深藍底，外掛自己決定的紅綠字在選取時會看不清楚（#1556）。
 * 這裡的 {@link #resolve(StateColor, Color)} 會依「實際底色」把狀態色調到對比度 ≥ {@link #MIN_CONTRAST}
 * （WCAG AA）：底色亮就調深、底色暗就調亮，色相盡量不變。
 *
 * <p>使用方式：外掛的表格用 {@link StateTableCellRenderer}、清單用 {@link StateListCellRenderer}，
 * 自己畫的元件直接呼叫 {@link #resolve}。用到這些類別的外掛要把 {@code syshelper.plugin.apiVersion} 設成 4，
 * 並把 {@code minCoreVersion} 設成含此 API 的主程式版本。
 */
public final class StateColors {

    /** WCAG AA 一般文字的最低對比度。 */
    public static final double MIN_CONTRAST = 4.5;

    /** 白底上用的基準色。紅漲綠跌，與台股慣例一致。 */
    private static final Map<StateColor, Color> BASE = new EnumMap<>(StateColor.class);

    static {
        BASE.put(StateColor.UP, new Color(200, 0, 0));
        BASE.put(StateColor.DOWN, new Color(0, 128, 0));
        BASE.put(StateColor.SUCCESS, new Color(0x1B, 0x6B, 0x2A));
        BASE.put(StateColor.FAIL, new Color(0xA6, 0x1B, 0x1B));
        BASE.put(StateColor.WARNING, new Color(150, 80, 0));
        BASE.put(StateColor.NEUTRAL, new Color(96, 96, 96));
    }

    private StateColors() {
    }

    /** 狀態在白底上的基準色。 */
    public static Color base(StateColor state) {
        Color c = BASE.get(state == null ? StateColor.NEUTRAL : state);
        return c;
    }

    /** 狀態色在指定底色上的實際顏色：對比 ≥ 4.5，色相盡量保持。 */
    public static Color resolve(StateColor state, Color background) {
        return ensureContrast(base(state), background, MIN_CONTRAST);
    }

    /** 需要調色時多留的對比餘量，讓調過的顏色不只是剛好及格、看起來不會太淡。 */
    private static final double COMFORT_MARGIN = 1.5;

    /** 把前景色調到對背景的對比 ≥ min；本來就夠就原樣回傳，不夠才調（並多留一點餘量）。 */
    public static Color ensureContrast(Color fg, Color bg, double min) {
        if (contrast(fg, bg) >= min) {
            return fg;
        }
        // 黑與白對底色的對比剛好相等的亮度約 0.179：比它亮往黑調，比它暗往白調
        Color target = luminance(bg) > 0.179 ? Color.BLACK : Color.WHITE;
        for (int i = 1; i <= 40; i++) {
            float t = i / 40f;
            Color c = new Color(
                    Math.round(fg.getRed() + (target.getRed() - fg.getRed()) * t),
                    Math.round(fg.getGreen() + (target.getGreen() - fg.getGreen()) * t),
                    Math.round(fg.getBlue() + (target.getBlue() - fg.getBlue()) * t));
            if (contrast(c, bg) >= min + COMFORT_MARGIN) {
                return c;
            }
        }
        // 餘量拿不到（底色亮度在中間）：退而求其次，只要有達標的最後一步就用，否則用黑或白
        return contrast(target, bg) >= min ? stepAtLeast(fg, target, bg, min) : target;
    }

    /** WCAG 對比度（1 到 21）。 */
    public static double contrast(Color a, Color b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** WCAG 相對亮度（0 到 1）。 */
    public static double luminance(Color c) {
        return 0.2126 * channel(c.getRed()) + 0.7152 * channel(c.getGreen()) + 0.0722 * channel(c.getBlue());
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    private static Color stepAtLeast(Color fg, Color target, Color bg, double min) {
        for (int i = 1; i <= 40; i++) {
            float t = i / 40f;
            Color c = new Color(
                    Math.round(fg.getRed() + (target.getRed() - fg.getRed()) * t),
                    Math.round(fg.getGreen() + (target.getGreen() - fg.getGreen()) * t),
                    Math.round(fg.getBlue() + (target.getBlue() - fg.getBlue()) * t));
            if (contrast(c, bg) >= min) {
                return c;
            }
        }
        return target;
    }
}
