package com.example.plugin;

import com.example.plugin.ui.StateColors;

import javax.swing.UIManager;
import java.awt.Color;
import java.util.Objects;

/**
 * 目前主題的基本顏色（#1581，外掛 API v5），由核心從自己的主題提供（{@link PluginContext#theme()}），
 * 外掛不必再自己猜現在是什麼配色。狀態色（漲跌、成功失敗）仍用 {@link StateColors#resolve}，對這裡的底色計算。
 *
 * <p>是否夜間主題由背景亮度推得（WCAG 相對亮度 &lt; 0.179，與 {@link StateColors} 調色的分界一致），不另外定義顏色。
 */
public final class PluginTheme {

    private final Color background;
    private final Color foreground;
    private final Color fieldBackground;
    private final Color selectionBackground;
    private final Color selectionForeground;
    private final Color secondaryForeground;

    public PluginTheme(Color background, Color foreground, Color fieldBackground,
                       Color selectionBackground, Color selectionForeground, Color secondaryForeground) {
        this.background = Objects.requireNonNull(background, "background");
        this.foreground = Objects.requireNonNull(foreground, "foreground");
        this.fieldBackground = Objects.requireNonNull(fieldBackground, "fieldBackground");
        this.selectionBackground = Objects.requireNonNull(selectionBackground, "selectionBackground");
        this.selectionForeground = Objects.requireNonNull(selectionForeground, "selectionForeground");
        this.secondaryForeground = Objects.requireNonNull(secondaryForeground, "secondaryForeground");
    }

    /**
     * 從目前 Swing 的 {@code UIManager} 讀（核心主題裝好後就是核心的顏色）。
     * 給沒有覆寫 {@link PluginContext#theme()} 的情境（例如外掛自己的測試）使用。
     */
    public static PluginTheme fromUIManager() {
        Color bg = color("Panel.background", Color.LIGHT_GRAY);
        Color fg = color("Label.foreground", Color.BLACK);
        Color field = color("TextField.background", Color.WHITE);
        Color selBg = color("Table.selectionBackground", new Color(0, 0, 128));
        Color selFg = color("Table.selectionForeground", Color.WHITE);
        // 次要文字：一般文字往底色淡 35%，再確保對底色仍有 4.5 的對比（L&F 的 disabledForeground 常常太淡）
        Color muted = StateColors.ensureContrast(blend(fg, bg, 0.35f), bg, StateColors.MIN_CONTRAST);
        return new PluginTheme(bg, fg, field, selBg, selFg, muted);
    }

    private static Color color(String key, Color fallback) {
        Color c = UIManager.getColor(key);
        return c == null ? fallback : new Color(c.getRGB(), true);
    }

    private static Color blend(Color a, Color b, float t) {
        return new Color(
                Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** 是否夜間（深色底）主題。 */
    public boolean dark() {
        return StateColors.luminance(background) < 0.179;
    }

    /** 面板底色。 */
    public Color background() {
        return background;
    }

    /** 一般文字色。 */
    public Color foreground() {
        return foreground;
    }

    /** 輸入框、表格與清單的底色。 */
    public Color fieldBackground() {
        return fieldBackground;
    }

    /** 選取列底色。 */
    public Color selectionBackground() {
        return selectionBackground;
    }

    /** 選取列文字色。 */
    public Color selectionForeground() {
        return selectionForeground;
    }

    /** 次要文字（說明、狀態列）色。 */
    public Color secondaryForeground() {
        return secondaryForeground;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof PluginTheme)) {
            return false;
        }
        PluginTheme t = (PluginTheme) o;
        return background.equals(t.background) && foreground.equals(t.foreground)
                && fieldBackground.equals(t.fieldBackground)
                && selectionBackground.equals(t.selectionBackground)
                && selectionForeground.equals(t.selectionForeground)
                && secondaryForeground.equals(t.secondaryForeground);
    }

    @Override
    public int hashCode() {
        return Objects.hash(background, foreground, fieldBackground, selectionBackground,
                selectionForeground, secondaryForeground);
    }

    @Override
    public String toString() {
        return "PluginTheme{" + (dark() ? "dark" : "light") + ", bg=" + hex(background) + ", fg=" + hex(foreground)
                + ", sel=" + hex(selectionBackground) + "/" + hex(selectionForeground) + "}";
    }

    private static String hex(Color c) {
        return String.format("#%06X", c.getRGB() & 0xFFFFFF);
    }
}
