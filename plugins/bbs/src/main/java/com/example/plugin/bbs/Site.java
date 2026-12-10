package com.example.plugin.bbs;

import java.net.URI;
import java.util.Locale;

/** 一個 BBS 站台書籤（#1656）：名稱、網址（wss://、ws://、telnet://）與預設編碼。 */
final class Site {

    final String id;
    final String name;
    final String url;
    final AnsiParser.Encoding encoding;
    final boolean builtIn;

    Site(String id, String name, String url, AnsiParser.Encoding encoding, boolean builtIn) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.encoding = encoding == null ? AnsiParser.Encoding.UTF8 : encoding;
        this.builtIn = builtIn;
    }

    boolean isTelnet() {
        return url.toLowerCase(Locale.ROOT).startsWith("telnet://");
    }

    @Override
    public String toString() {
        return name;
    }

    /**
     * 檢查網址：只接受 {@code wss://}、{@code ws://} 與 {@code telnet://host[:port]}。
     *
     * @return 錯誤訊息；沒問題回傳 {@code null}
     */
    static String validate(String name, String url) {
        if (name == null || name.trim().isEmpty()) {
            return "請輸入站台名稱";
        }
        if (name.trim().length() > 30) {
            return "站台名稱最多 30 個字";
        }
        if (url == null || url.trim().isEmpty()) {
            return "請輸入網址";
        }
        String u = url.trim();
        String lower = u.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("wss://") || lower.startsWith("ws://") || lower.startsWith("telnet://"))) {
            return "網址要以 wss://、ws:// 或 telnet:// 開頭";
        }
        try {
            URI uri = new URI(u);
            if (uri.getHost() == null || uri.getHost().isEmpty()) {
                return "網址缺少主機名稱";
            }
            if (uri.getPort() > 65535) {
                return "連接埠不正確";
            }
        } catch (Exception e) {
            return "網址格式不正確";
        }
        return null;
    }
}
