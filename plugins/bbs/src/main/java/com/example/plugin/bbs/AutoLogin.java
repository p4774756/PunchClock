package com.example.plugin.bbs;

import java.util.Locale;

/**
 * 站台自動登入（#1780）：看游標所在那一列的畫面文字，偵測到帳號或密碼提示就回傳要送出的內容。
 *
 * <p>防呆：每次連線帳號與密碼各最多送一次（帳密錯誤回到登入畫面也不會重送）；
 * 使用者自己動手輸入過就不再自動送，避免搶輸入。每次連線都用新的實例（重連＝重置旗標）。
 * 密碼不出現在 {@link #toString()}，也不應寫入日誌。
 */
final class AutoLogin {

    enum Prompt { NONE, ACCOUNT, PASSWORD }

    private static final String[] PASSWORD_HINTS = {
        "請輸入密碼", "請輸入您的密碼", "輸入密碼", "管理密碼", "站長密碼", "密碼：", "密碼:", "password:", "password：", "passwd:",
    };
    private static final String[] ACCOUNT_HINTS = {
        "請輸入代號", "請輸入帳號", "輸入代號", "輸入帳號", "帳號：", "帳號:", "代號：", "代號:", "login:", "login：",
        "username:", "username：", "user name:", "userid:", "user id:",
    };

    private final String user;
    private final String pass;
    private boolean userSent;
    private boolean passSent;
    private boolean manual;

    AutoLogin(String user, String pass) {
        this.user = user == null ? "" : user.trim();
        this.pass = pass == null ? "" : pass;
    }

    static AutoLogin forSite(Site site) {
        return site == null || !site.hasAutoLogin() ? null : new AutoLogin(site.loginUser, site.loginPass);
    }

    /** 這一列文字是哪一種提示（密碼優先，因為「帳號密碼：」之類以密碼為準）。 */
    static Prompt detect(String row) {
        if (row == null) {
            return Prompt.NONE;
        }
        String t = row.toLowerCase(Locale.ROOT).replace(" ", "");
        for (String h : PASSWORD_HINTS) {
            if (t.contains(h.replace(" ", ""))) {
                return Prompt.PASSWORD;
            }
        }
        for (String h : ACCOUNT_HINTS) {
            if (t.contains(h.replace(" ", ""))) {
                return Prompt.ACCOUNT;
            }
        }
        return Prompt.NONE;
    }

    /** 使用者自己打了字（或貼上、滾輪翻頁等）：這次連線不再自動輸入。 */
    synchronized void userInput() {
        manual = true;
    }

    /**
     * 目前游標列的文字；回傳要送出的內容（已含結尾換行，由呼叫者依編碼轉位元組），沒有要送就回傳 {@code null}。
     * 送出後同一種提示本次連線不再送。
     */
    synchronized String next(String cursorRow) {
        if (manual || user.isEmpty()) {
            return null;
        }
        switch (detect(cursorRow)) {
            case ACCOUNT:
                if (!userSent && !user.isEmpty()) {
                    userSent = true;
                    return user + "\n";
                }
                return null;
            case PASSWORD:
                // 密碼要排在帳號之後；沒設密碼就留給使用者自己輸入
                if (!passSent && !pass.isEmpty() && userSent) {
                    passSent = true;
                    return pass + "\n";
                }
                return null;
            default:
                return null;
        }
    }

    @Override
    public String toString() {
        return "AutoLogin[user=" + user + ", pass=" + (pass.isEmpty() ? "(none)" : "***") + "]";
    }
}
