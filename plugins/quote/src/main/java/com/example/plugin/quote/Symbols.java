package com.example.plugin.quote;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 股票代號解析（#1546）：使用者輸入 → Yahoo 代號候選。
 * <ul>
 *   <li>純數字（可帶一個英文字尾，例如 2330、00878、2881A）：台股，先試上市 {@code .TW} 再試上櫃 {@code .TWO}。</li>
 *   <li>已帶 {@code .TW}／{@code .TWO}：照用。</li>
 *   <li>英文代號（AAPL、BRK.B、^GSPC）：美股或指數；類股的點換成 Yahoo 用的減號（BRK-B）。</li>
 *   <li>日股（#1677）：要帶 {@code .T}，4 碼數字或新制英數代號（7203.T、130A.T）。</li>
 *   <li>韓股（#1677）：要帶 {@code .KS}（KOSPI）或 {@code .KQ}（KOSDAQ），6 碼數字（005930.KS、247540.KQ）。</li>
 * </ul>
 * 不帶後綴的純數字一律當台股，日韓股要自己加後綴，避免跟台股撞號。
 */
public final class Symbols {

    /** 日股：4 碼，第 1、3 碼是數字，第 2、4 碼可為英文（新制代號，例如 130A）。 */
    static final String JAPAN = "^[0-9][0-9A-Z][0-9][0-9A-Z]\\.T$";
    /** 韓股：6 碼數字加 .KS（KOSPI）或 .KQ（KOSDAQ）。 */
    static final String KOREA = "^[0-9]{6}\\.(KS|KQ)$";

    private Symbols() {
    }

    /** 回傳要依序嘗試的 Yahoo 代號；看不懂的輸入回空清單。 */
    public static List<String> candidates(String input) {
        if (input == null) {
            return Collections.emptyList();
        }
        String s = input.trim().toUpperCase(Locale.ROOT).replace('．', '.').replace(" ", "");
        if (s.isEmpty() || s.length() > 16) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (s.matches("^[0-9]{4,6}[A-Z]?$")) {
            out.add(s + ".TW");
            out.add(s + ".TWO");
            return out;
        }
        if (s.matches("^[0-9]{4,6}[A-Z]?\\.(TW|TWO)$")) {
            out.add(s);
            return out;
        }
        if (s.matches(JAPAN) || s.matches(KOREA)) {
            out.add(s);
            return out;
        }
        if (s.matches("^\\^[A-Z0-9]{2,10}$")) {
            out.add(s);
            return out;
        }
        if (s.matches("^[A-Z][A-Z0-9]{0,5}([.\\-][A-Z]{1,2})?$")) {
            out.add(s.replace('.', '-'));
            return out;
        }
        return out;
    }

    /** 是否為台股代號（決定市場說明文字）。 */
    public static boolean isTaiwan(String yahooSymbol) {
        return yahooSymbol != null && (yahooSymbol.endsWith(".TW") || yahooSymbol.endsWith(".TWO"));
    }

    /** 是否為日股或韓股（#1677）：價格通常沒有小數。 */
    public static boolean isJapanOrKorea(String yahooSymbol) {
        return yahooSymbol != null && (yahooSymbol.endsWith(".T") || yahooSymbol.endsWith(".KS") || yahooSymbol.endsWith(".KQ"));
    }

    /** 清單上顯示的代號：台股去掉 .TW／.TWO 後綴；日韓股保留 .T／.KS／.KQ，才不會跟台股撞號。 */
    public static String display(String yahooSymbol) {
        if (yahooSymbol == null) {
            return "";
        }
        if (yahooSymbol.endsWith(".TWO")) {
            return yahooSymbol.substring(0, yahooSymbol.length() - 4);
        }
        if (yahooSymbol.endsWith(".TW")) {
            return yahooSymbol.substring(0, yahooSymbol.length() - 3);
        }
        return yahooSymbol;
    }

    /** 市場說明：上市／上櫃／日股／韓股／指數／美股。 */
    public static String market(String yahooSymbol) {
        if (yahooSymbol == null) {
            return "";
        }
        if (yahooSymbol.endsWith(".TWO")) {
            return "上櫃";
        }
        if (yahooSymbol.endsWith(".TW")) {
            return "上市";
        }
        if (yahooSymbol.endsWith(".T")) {
            return "日股";
        }
        if (yahooSymbol.endsWith(".KS") || yahooSymbol.endsWith(".KQ")) {
            return "韓股";
        }
        return yahooSymbol.startsWith("^") ? "指數" : "美股";
    }
}
