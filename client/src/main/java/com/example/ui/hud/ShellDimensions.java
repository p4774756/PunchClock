package com.example.ui.hud;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;

/** 瑞士刀小方塊視窗尺寸（#274）。 */
public final class ShellDimensions {

    public static final int DEFAULT_WIDTH = 380;
    public static final int DEFAULT_HEIGHT = 520;
    public static final int MIN_WIDTH = 340;
    public static final int MIN_HEIGHT = 440;

    /** B 版方塊指針桌面時鐘（#1207）預設尺寸，寬高比 268:300。 */
    public static final int MINI_WIDTH = 268;
    public static final int MINI_HEIGHT = 300;

    /** 收合時鐘可拖拉縮放的下限（約略可讀的標題與錶面）。160×179 仍維持 268:300。 */
    public static final int MINI_MIN_WIDTH = 160;
    public static final int MINI_MIN_HEIGHT = 179;

    /** 收合時鐘可拖拉縮放的上限（預設的兩倍）。536×600 仍維持 268:300。 */
    public static final int MINI_MAX_WIDTH = 536;
    public static final int MINI_MAX_HEIGHT = 600;

    public static final int TAB_BAR_HEIGHT = 60;

    private ShellDimensions() {
    }

    public static Dimension defaultSize() {
        return fitScreen(DEFAULT_WIDTH, DEFAULT_HEIGHT);
    }

    public static Dimension miniSize() {
        return fitScreen(MINI_WIDTH, MINI_HEIGHT);
    }

    /**
     * 把使用者記下來的收合時鐘尺寸夾回合法範圍並鎖定 268:300。
     * 寬高都未設定時退回預設 {@link #miniSize()}。
     */
    public static Dimension persistedMiniSize(int width, int height) {
        if (width <= 0 && height <= 0) {
            return new Dimension(MINI_WIDTH, MINI_HEIGHT);
        }
        return clampMiniSize(width > 0 ? width : MINI_WIDTH, height > 0 ? height : MINI_HEIGHT);
    }

    /** 鎖定 268:300 並夾在最小／最大尺寸內。 */
    public static Dimension clampMiniSize(int width, int height) {
        double scaleW = Math.max(1, width) / (double) MINI_WIDTH;
        double scaleH = Math.max(1, height) / (double) MINI_HEIGHT;
        int targetWidth = (int) Math.round(MINI_WIDTH * (scaleW + scaleH) / 2.0);
        return miniSizeFromWidth(targetWidth);
    }

    public static Dimension miniSizeFromWidth(int width) {
        int w = clamp(width, MINI_MIN_WIDTH, MINI_MAX_WIDTH);
        int h = (int) Math.round(w * (double) MINI_HEIGHT / MINI_WIDTH);
        if (h < MINI_MIN_HEIGHT) {
            return new Dimension(MINI_MIN_WIDTH, MINI_MIN_HEIGHT);
        }
        if (h > MINI_MAX_HEIGHT) {
            return new Dimension(MINI_MAX_WIDTH, MINI_MAX_HEIGHT);
        }
        return new Dimension(w, h);
    }

    public static Dimension miniSizeFromHeight(int height) {
        int h = clamp(height, MINI_MIN_HEIGHT, MINI_MAX_HEIGHT);
        int w = (int) Math.round(h * (double) MINI_WIDTH / MINI_HEIGHT);
        // 一律再從寬回推高，避免 339×380 與 339×379 這種 1px 往返誤差。
        return miniSizeFromWidth(w);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static Dimension fitScreen(int width, int height) {
        try {
            Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getMaximumWindowBounds();
            int w = Math.min(width, Math.max(MIN_WIDTH, screen.width - 24));
            int h = Math.min(height, Math.max(MIN_HEIGHT, screen.height - 24));
            return new Dimension(w, h);
        } catch (Throwable ignored) {
            return new Dimension(width, height);
        }
    }
}
