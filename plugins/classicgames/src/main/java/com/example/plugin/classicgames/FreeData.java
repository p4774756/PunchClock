package com.example.plugin.classicgames;

import java.util.List;

/** 可合法免費下載的遊戲資料（例如《暗黑破壞神 1》官方試玩版 spawn.mpq）：多個網址依序嘗試，下載後比對大小與 sha256。 */
final class FreeData {
    final String label;
    final String fileName;
    final List<String> urls;
    final long size;
    final String sha256;
    /** 畫面上的下載按鈕文字。 */
    final String buttonText;

    FreeData(String label, String fileName, List<String> urls, long size, String sha256) {
        this(label, fileName, urls, size, sha256, "下載免費試玩版資料");
    }

    FreeData(String label, String fileName, List<String> urls, long size, String sha256, String buttonText) {
        this.buttonText = buttonText;
        this.label = label;
        this.fileName = fileName;
        this.urls = List.copyOf(urls);
        this.size = size;
        this.sha256 = sha256;
    }
}
