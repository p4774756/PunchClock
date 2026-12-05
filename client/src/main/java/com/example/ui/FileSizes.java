package com.example.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 檔案大小的白話顯示（「69 KB」「2.8 MB」），設定頁的外掛清單與版本卡片共用。 */
public final class FileSizes {

    private FileSizes() {
    }

    public static String format(long bytes) {
        if (bytes < 0) {
            return "";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024) {
            return Math.max(1, Math.round(bytes / 1024.0)) + " KB";
        }
        return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    /** 讀不到（檔案不存在、不是 jar 啟動）回傳 -1。 */
    public static long sizeOf(Path file) {
        if (file == null) {
            return -1;
        }
        try {
            return Files.isRegularFile(file) ? Files.size(file) : -1;
        } catch (IOException | SecurityException e) {
            return -1;
        }
    }
}
