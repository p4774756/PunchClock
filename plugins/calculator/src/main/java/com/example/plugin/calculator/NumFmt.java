package com.example.plugin.calculator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** 數字顯示格式：最多 20 位有效數字、去掉尾端 0、太大或太小改科學記號、可加千分位。 */
final class NumFmt {

    static final MathContext DISPLAY = new MathContext(20, RoundingMode.HALF_UP);
    private static final BigDecimal BIG = new BigDecimal("1E+15");
    private static final BigDecimal SMALL = new BigDecimal("1E-9");

    private NumFmt() {
    }

    /** 顯示用的值（四捨五入到 20 位有效數字、去尾 0）。 */
    static BigDecimal rounded(BigDecimal v) {
        BigDecimal r = v.round(DISPLAY);
        return r.signum() == 0 ? BigDecimal.ZERO : r.stripTrailingZeros();
    }

    /** 不含千分位、負號用半形 -（可直接複製、貼到別處）。 */
    static String plain(BigDecimal v) {
        return display(v, false);
    }

    static String display(BigDecimal v, boolean group) {
        BigDecimal r = rounded(v);
        BigDecimal a = r.abs();
        if (a.signum() != 0 && (a.compareTo(BIG) >= 0 || a.compareTo(SMALL) < 0)) {
            return r.toString();
        }
        String s = r.toPlainString();
        return group ? groupTyped(s, true) : s;
    }

    /** 對打到一半的數字（可能是 "12."、"-3.50"）加千分位，小數部分不動。 */
    static String groupTyped(String s, boolean group) {
        if (!group || s.isEmpty()) {
            return s;
        }
        int i = 0;
        String sign = "";
        if (s.charAt(0) == '-' || s.charAt(0) == '−') {
            sign = s.substring(0, 1);
            i = 1;
        }
        int dot = s.indexOf('.');
        String intPart = dot < 0 ? s.substring(i) : s.substring(i, dot);
        String frac = dot < 0 ? "" : s.substring(dot);
        return sign + groupDigits(intPart, ",", 3) + frac;
    }

    static String groupDigits(String digits, String sep, int size) {
        StringBuilder sb = new StringBuilder();
        int n = digits.length();
        for (int i = 0; i < n; i++) {
            if (i > 0 && (n - i) % size == 0) {
                sb.append(sep);
            }
            sb.append(digits.charAt(i));
        }
        return sb.toString();
    }
}
