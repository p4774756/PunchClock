package com.example.ui;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JList;
import java.awt.Component;

/**
 * 打卡用瀏覽器的選項與顯示名稱（原本放在已不再使用的 TaskEditDialog 裡，#1368 拆排程外掛時獨立出來，
 * 一併拿掉只有那個對話框用到的 LGoodDatePicker）。
 */
public final class BrowserChoices {

    private BrowserChoices() {
    }

    /**
     * 將 UI 瀏覽器顯示名稱轉換為內部代碼
     */
    public static final String[] BROWSER_OPTIONS = {
            "Edge（本機）",
            "Chrome（本機）",
            "Chromium（內建）",
            "Firefox（內建）",
            "WebKit（內建）"
    };

    public static String browserTooltip(String choice) {
        switch (parseBrowserType(choice)) {
            case "chrome":
                return "開啟電腦已安裝的 Google Chrome，可沿用書籤、Cookie 與登入狀態。";
            case "chromium":
                return "由本工具啟動內附的 Chromium，獨立視窗，不影響平常使用的瀏覽器。";
            case "firefox":
                return "由本工具啟動內附的 Firefox，獨立視窗，不影響平常使用的瀏覽器。";
            case "webkit":
                return "由本工具啟動內附的 WebKit（Safari 核心），獨立視窗，主要供 macOS 測試。";
            default:
                return "開啟電腦已安裝的 Microsoft Edge，可沿用書籤、Cookie 與登入狀態。";
        }
    }

    public static void attachBrowserTooltips(JComboBox<String> combo) {
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value != null) {
                    setToolTipText(browserTooltip(value.toString()));
                }
                return this;
            }
        });
        Runnable refreshTooltip = () -> {
            Object selected = combo.getSelectedItem();
            combo.setToolTipText(selected != null ? browserTooltip(selected.toString()) : null);
        };
        combo.addActionListener(e -> refreshTooltip.run());
        refreshTooltip.run();
    }

    public static String normalizeBrowserChoice(String choice) {
        if (choice == null || choice.isBlank()) {
            return BROWSER_OPTIONS[0];
        }
        switch (parseBrowserType(choice)) {
            case "chrome":
                return BROWSER_OPTIONS[1];
            case "chromium":
                return BROWSER_OPTIONS[2];
            case "firefox":
                return BROWSER_OPTIONS[3];
            case "webkit":
                return BROWSER_OPTIONS[4];
            default:
                return BROWSER_OPTIONS[0];
        }
    }

    public static String parseBrowserType(String selectedBrowserStr) {
        if (selectedBrowserStr == null) return "msedge";
        if (selectedBrowserStr.contains("Chrome")) return "chrome";
        if (selectedBrowserStr.contains("Edge")) return "msedge";
        if (selectedBrowserStr.contains("Firefox")) return "firefox";
        if (selectedBrowserStr.contains("WebKit")) return "webkit";
        if (selectedBrowserStr.contains("Chromium")) return "chromium";
        return "msedge";
    }
}
