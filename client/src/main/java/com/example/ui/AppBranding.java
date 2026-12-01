package com.example.ui;

/** 使用者看得到的產品名稱（jar／套件名可維持 punchclock）。 */
public final class AppBranding {

    public static final String DISPLAY_NAME = "小寶貝";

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
     * 例如 {@code 小寶貝 · 小貓  v4.4.6 · 147271c（建置 2026-12-01 10:07）}；
     * 裝置 ID 空白時維持 {@code 小寶貝  v4.4.6 · 147271c（建置 ...）}。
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
}
