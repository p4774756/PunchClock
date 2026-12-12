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
    /** 自動登入帳號（代號）；空字串代表不自動登入（#1780）。 */
    final String loginUser;
    /** 自動登入密碼（選填，只存在本機設定檔，絕不寫入日誌）。 */
    final String loginPass;

    Site(String id, String name, String url, AnsiParser.Encoding encoding, boolean builtIn) {
        this(id, name, url, encoding, builtIn, "", "");
    }

    Site(String id, String name, String url, AnsiParser.Encoding encoding, boolean builtIn,
            String loginUser, String loginPass) {
        this.loginUser = loginUser == null ? "" : loginUser.trim();
        this.loginPass = loginPass == null ? "" : loginPass;
        this.id = id;
        this.name = name;
        this.url = url;
        this.encoding = encoding == null ? AnsiParser.Encoding.UTF8 : encoding;
        this.builtIn = builtIn;
    }

    boolean isTelnet() {
        return url.toLowerCase(Locale.ROOT).startsWith("telnet://");
    }

    boolean hasAutoLogin() {
        return !loginUser.isEmpty();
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
    static final int MAX_LOGIN_LEN = 64;

    /** 檢查自動登入欄位：長度上限、不可含換行（避免一次送出多行）。 */
    static String validateLogin(String user, String pass) {
        String u = user == null ? "" : user.trim();
        String p = pass == null ? "" : pass;
        if (u.length() > MAX_LOGIN_LEN || p.length() > MAX_LOGIN_LEN) {
            return "自動登入帳號與密碼最多 " + MAX_LOGIN_LEN + " 個字";
        }
        if (hasLineBreak(u) || hasLineBreak(p)) {
            return "自動登入帳號與密碼不能換行";
        }
        return null;
    }

    private static boolean hasLineBreak(String s) {
        return s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0;
    }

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
