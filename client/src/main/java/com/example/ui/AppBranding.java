package com.example.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** 使用者看得到的產品名稱（jar／套件名與設定路徑維持 punchclock，不跟這裡走）。 */
public final class AppBranding {

    public static final String DISPLAY_NAME = "SysHelper";
    public static final int TITLE_BAR_ICON_SIZE = 16;

    private AppBranding() {
    }

    /**
     * 選單列、關於與 Dock 顯示名稱。必須在 AWT 工具箱建立前呼叫。
     */
    public static void installPlatformName() {
        System.setProperty("apple.awt.application.name", DISPLAY_NAME);
        System.setProperty("com.apple.mrj.application.apple.menu.about.name", DISPLAY_NAME);
    }

    public static String windowTitle(String versionLabel) {
        return windowTitle(versionLabel, null);
    }

    /**
     * 主視窗標題。裝置 ID 非空白時放在名稱後面、版本前面，窄視窗也不會被建置資訊擠掉。
     * 例如 {@code SysHelper · 小貓  v4.4.6 · 147271c（建置 2026-12-01 10:07）}；
     * 裝置 ID 空白時維持 {@code SysHelper  v4.4.6 · 147271c（建置 ...）}。
     */
    public static String windowTitle(String versionLabel, String deviceId) {
        String version = versionLabel == null ? "" : versionLabel.trim();
        String id = deviceId == null ? "" : deviceId.trim();
        String head = id.isEmpty() ? DISPLAY_NAME : DISPLAY_NAME + " · " + id;
        if (version.isEmpty()) {
            return head;
        }
        return head + "  " + version;
    }

    /**
     * 標題列用的 16×16 Win95 風格終端機／工具小視窗，程式內像素繪製，不依賴外部圖檔。
     */
    public static BufferedImage titleBarIcon() {
        int s = TITLE_BAR_ICON_SIZE;
        BufferedImage image = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            // 外框：經典 3D 斜角
            Color face = new Color(0xC0, 0xC0, 0xC0);
            Color hi = Color.WHITE;
            Color lo = new Color(0x80, 0x80, 0x80);
            Color ink = Color.BLACK;
            Color title = new Color(0x00, 0x00, 0x80);
            Color screen = new Color(0x00, 0x00, 0x00);
            Color glyph = new Color(0xC0, 0xC0, 0xC0);
            g.setColor(face);
            g.fillRect(0, 0, s, s);
            g.setColor(hi);
            g.drawLine(0, 0, s - 2, 0);
            g.drawLine(0, 0, 0, s - 2);
            g.setColor(lo);
            g.drawLine(1, s - 1, s - 1, s - 1);
            g.drawLine(s - 1, 1, s - 1, s - 1);
            g.setColor(ink);
            g.drawRect(1, 1, s - 3, s - 3);
            // 標題列
            g.setColor(title);
            g.fillRect(2, 2, s - 4, 4);
            // 右上角關閉鈕
            g.setColor(face);
            g.fillRect(s - 6, 3, 3, 2);
            g.setColor(ink);
            g.fillRect(s - 5, 3, 1, 2);
            // 終端機畫面與幾列文字、游標
            g.setColor(screen);
            g.fillRect(2, 6, s - 4, s - 8);
            g.setColor(glyph);
            g.fillRect(3, 7, 6, 1);
            g.fillRect(3, 9, 8, 1);
            g.fillRect(3, 11, 5, 1);
            g.fillRect(3, 13, 2, 1);
            g.fillRect(6, 13, 1, 1); // 方塊游標
        } finally {
            g.dispose();
        }
        return image;
    }
}
