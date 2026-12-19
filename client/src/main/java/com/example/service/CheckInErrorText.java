package com.example.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 把自動執行失敗的原始例外整理成看得懂的中文（#1421）。
 * 畫面只顯示 {@link Result#friendly()}；原始內容放在 {@link Result#technical()}，在詳細資料的「技術細節」。
 */
public final class CheckInErrorText {

    static final int MAX_TECHNICAL = 1500;

    private CheckInErrorText() {
    }

    /** 一次失敗的兩種說法。 */
    public static final class Result {
        private final String friendly;
        private final String technical;

        Result(String friendly, String technical) {
            this.friendly = friendly;
            this.technical = technical;
        }

        /** 給使用者看的中文提示（一句話）。 */
        public String friendly() {
            return friendly;
        }

        /** 原始錯誤文字，可能多行；沒有時為空字串。 */
        public String technical() {
            return technical;
        }
    }

    /** 例外（含 cause 鏈）轉成中文提示與技術細節。 */
    public static Result describe(Throwable ex) {
        if (ex == null) {
            return new Result("執行時發生未知的錯誤", "");
        }
        List<String> parts = new ArrayList<>();
        Throwable cur = ex;
        for (int depth = 0; cur != null && depth < 8; depth++, cur = cur.getCause()) {
            String message = cur.getMessage();
            if (message == null || message.isBlank()) {
                message = cur.getClass().getSimpleName();
            }
            message = message.trim();
            // 外層訊息常是內層訊息被截短的版本：留下較完整的那一份
            boolean covered = false;
            for (int i = 0; i < parts.size(); i++) {
                if (stem(parts.get(i)).contains(stem(message))) {
                    covered = true;
                    break;
                }
                if (stem(message).contains(stem(parts.get(i)))) {
                    parts.set(i, message);
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                parts.add(message);
            }
        }
        String all = String.join("\n", parts);
        return new Result(friendly(all), technical(all));
    }

    /** 比對兩段訊息是不是同一件事：去掉「[失敗]」「執行過程中發生錯誤：」開頭和被截短的「…」結尾。 */
    private static String stem(String message) {
        String s = message.replaceFirst("^\\s*\\[[^\\]]{1,4}\\]\\s*", "").trim();
        if (s.startsWith("執行過程中發生錯誤：")) {
            s = s.substring("執行過程中發生錯誤：".length());
        }
        while (s.endsWith("...") || s.endsWith("…")) {
            s = s.endsWith("…") ? s.substring(0, s.length() - 1) : s.substring(0, s.length() - 3);
        }
        return s.trim();
    }

    /** 引擎只回傳「沒成功」時，從最後一行失敗日誌推出原因。 */
    public static Result describeLog(String lastFailureLog) {
        if (lastFailureLog == null || lastFailureLog.isBlank()) {
            return new Result("這次沒有完成，詳情請看系統日誌", "");
        }
        String friendly = friendly(lastFailureLog);
        return new Result(friendly, technical(lastFailureLog));
    }

    static String friendly(String raw) {
        String text = raw == null ? "" : raw;
        String lower = text.toLowerCase(Locale.ROOT);

        boolean missingBrowser = lower.contains("is not found")
                || lower.contains("executable doesn't exist")
                || lower.contains("playwright install")
                || lower.contains("找不到瀏覽器");
        if (missingBrowser && lower.contains("msedge")) {
            return "找不到 Microsoft Edge，請安裝 Edge，或到排程設定改用其他瀏覽器";
        }
        if (missingBrowser && lower.contains("'chrome'")) {
            return "找不到 Google Chrome，請安裝 Chrome，或到排程設定改用其他瀏覽器";
        }
        if (missingBrowser && lower.contains("distribution")) {
            return "找不到指定的瀏覽器，請安裝後再試，或到排程設定改用其他瀏覽器";
        }
        if (missingBrowser && (lower.contains("chromium") || lower.contains("firefox") || lower.contains("webkit"))) {
            return "瀏覽器尚未準備好，請到排程設定改用 Edge 或 Chrome，或稍後再試";
        }
        if (text.contains("未設定目標按鈕")) {
            return "尚未設定目標按鈕 ID，請到排程設定補上";
        }
        if (text.contains("找不到可見的目標按鈕") || lower.contains("waiting for selector")
                || lower.contains("no element matches") || lower.contains("strict mode violation")) {
            return "在網頁上找不到目標按鈕，請確認網址與按鈕 ID 是否正確";
        }
        if (text.contains("網頁載入逾時")) {
            return "網頁載入逾時，請確認網路正常後再試";
        }
        if (lower.contains("net::err_")) {
            String code = netCode(text);
            return "無法連線到目標網站" + (code.isEmpty() ? "" : "（" + code + "）") + "，請檢查網路或 Proxy 後再試";
        }
        if (lower.contains("timeout") && lower.contains("exceeded")) {
            return "網頁操作逾時，請確認網路與網址正常後再試";
        }
        if (text.contains("外掛沒有載入")) {
            return "網頁操作外掛沒有載入，無法自動執行（底部「外掛」分頁）";
        }
        String shortText = cleanForSentence(text);
        if (shortText.isEmpty()) {
            return "執行時發生未知的錯誤，詳情請看技術細節";
        }
        return "執行時發生錯誤：" + shortText;
    }

    private static String netCode(String text) {
        int start = text.indexOf("net::ERR_");
        if (start < 0) {
            start = text.toLowerCase(Locale.ROOT).indexOf("net::err_");
        }
        if (start < 0) {
            return "";
        }
        int end = start;
        while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end))
                || text.charAt(end) == '_' || text.charAt(end) == ':')) {
            end++;
        }
        return text.substring(start, end);
    }

    private static String cleanForSentence(String text) {
        String s = hideUrls(text);
        int log = s.indexOf("Call log:");
        if (log >= 0) {
            s = s.substring(0, log);
        }
        s = s.replaceAll("^\\s*\\[[^\\]]{1,4}\\]\\s*", "").replaceAll("\\s+", " ").trim();
        if (s.startsWith("執行過程中發生錯誤：")) {
            s = s.substring("執行過程中發生錯誤：".length()).trim();
        }
        if (s.length() > 60) {
            s = s.substring(0, 60) + "…";
        }
        return s;
    }

    static String technical(String raw) {
        if (raw == null) {
            return "";
        }
        String s = hideUrls(raw).replace("\r\n", "\n").trim();
        if (s.length() > MAX_TECHNICAL) {
            s = s.substring(0, MAX_TECHNICAL) + "…";
        }
        return s;
    }

    private static String hideUrls(String text) {
        return text.replaceAll("https?://[^\\s\"'>]+", "[隱私保護網址]");
    }
}
