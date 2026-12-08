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
 * </ul>
 */
public final class Symbols {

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

    /** 清單上顯示的代號：台股去掉 .TW／.TWO 後綴。 */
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

    /** 市場說明：上市／上櫃／美股。 */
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
        return yahooSymbol.startsWith("^") ? "指數" : "美股";
    }
}
