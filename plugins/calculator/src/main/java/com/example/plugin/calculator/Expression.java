package com.example.plugin.calculator;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * 標準模式的算式解析與高精度計算（BigDecimal，沒有浮點數誤差）。
 *
 * <p>語法：數字（可含 E 次方）、{@code + - − × * ÷ /}、括號、前置 {@code √}、後置 {@code ²} 與 {@code %}、前置正負號。
 * 括號沒關的會自動補齊。{@code a + b%}、{@code a − b%} 的百分比是「a 的 b%」（和一般計算機一致），其他地方的 {@code %} 就是除以 100。
 */
final class Expression {

    /** 內部運算精度（34 位有效數字）。 */
    static final MathContext MC = MathContext.DECIMAL128;
    /** 結果（含中間值）的絕對值上限；達到就視為超出範圍。 */
    static final BigDecimal LIMIT = new BigDecimal("1E+100");
    static final String TRAILING_STRIP = "+-−×÷*/(√";

    private static final class Val {
        final BigDecimal v;
        final boolean pct;

        Val(BigDecimal v, boolean pct) {
            this.v = v;
            this.pct = pct;
        }
    }

    private final String s;
    private int pos;

    private Expression(String s) {
        this.s = s;
    }

    /** 算出結果；錯誤丟 {@link CalcException}。 */
    static BigDecimal evaluate(String text) {
        String t = autoClose(text == null ? "" : text.trim());
        if (t.isEmpty()) {
            throw new CalcException("運算式是空的");
        }
        Expression p = new Expression(t);
        Val v = p.parseExpr();
        p.skipSpaces();
        if (p.pos < t.length()) {
            throw new CalcException("運算式格式錯誤");
        }
        return check(v.v);
    }

    /** 即時預覽：去掉結尾還沒打完的運算符號再算；算不出來回傳 {@code null}。 */
    static BigDecimal preview(String text) {
        if (text == null) {
            return null;
        }
        String t = text.trim();
        while (!t.isEmpty() && TRAILING_STRIP.indexOf(t.charAt(t.length() - 1)) >= 0) {
            t = t.substring(0, t.length() - 1);
        }
        if (t.isEmpty()) {
            return null;
        }
        try {
            return evaluate(t);
        } catch (CalcException e) {
            return null;
        }
    }

    /** 沒關的左括號自動補右括號。 */
    static String autoClose(String t) {
        int open = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '(') {
                open++;
            } else if (c == ')' && open > 0) {
                open--;
            }
        }
        StringBuilder sb = new StringBuilder(t);
        for (int i = 0; i < open; i++) {
            sb.append(')');
        }
        return sb.toString();
    }

    static BigDecimal check(BigDecimal v) {
        if (v.abs().compareTo(LIMIT) >= 0) {
            throw new CalcException("結果超出範圍（上限 1E+100）");
        }
        return v;
    }

    private void skipSpaces() {
        while (pos < s.length() && s.charAt(pos) == ' ') {
            pos++;
        }
    }

    private char peek() {
        skipSpaces();
        return pos < s.length() ? s.charAt(pos) : '\0';
    }

    private Val parseExpr() {
        Val left = parseTerm();
        while (true) {
            char c = peek();
            if (c == '+' || c == '-' || c == '−') {
                pos++;
                Val right = parseTerm();
                BigDecimal rv = right.pct ? check(left.v.multiply(right.v, MC)) : right.v;
                BigDecimal r = (c == '+') ? left.v.add(rv, MC) : left.v.subtract(rv, MC);
                left = new Val(check(r), false);
            } else {
                return left;
            }
        }
    }

    private Val parseTerm() {
        Val left = parseUnary();
        while (true) {
            char c = peek();
            if (c == '×' || c == '*') {
                pos++;
                Val right = parseUnary();
                left = new Val(check(left.v.multiply(right.v, MC)), false);
            } else if (c == '÷' || c == '/') {
                pos++;
                Val right = parseUnary();
                if (right.v.signum() == 0) {
                    throw new CalcException("除數不可為零");
                }
                left = new Val(check(left.v.divide(right.v, MC)), false);
            } else {
                return left;
            }
        }
    }

    private Val parseUnary() {
        char c = peek();
        if (c == '-' || c == '−') {
            pos++;
            Val u = parseUnary();
            return new Val(u.v.negate(), u.pct);
        }
        if (c == '+') {
            pos++;
            return parseUnary();
        }
        return parsePostfix();
    }

    private Val parsePostfix() {
        Val v = parsePrimary();
        while (true) {
            char c = peek();
            if (c == '²') {
                pos++;
                v = new Val(check(v.v.multiply(v.v, MC)), false);
            } else if (c == '%') {
                pos++;
                v = new Val(v.v.movePointLeft(2), true);
            } else {
                return v;
            }
        }
    }

    private Val parsePrimary() {
        char c = peek();
        if (c == '\0') {
            throw new CalcException("運算式不完整");
        }
        if (c == '(') {
            pos++;
            Val v = parseExpr();
            if (peek() != ')') {
                throw new CalcException("括號沒有成對");
            }
            pos++;
            return new Val(v.v, false);
        }
        if (c == '√') {
            pos++;
            Val v = parsePrimary();
            if (v.v.signum() < 0) {
                throw new CalcException("負數不能開根號");
            }
            return new Val(check(v.v.sqrt(MC)), false);
        }
        return new Val(parseNumber(), false);
    }

    private BigDecimal parseNumber() {
        int start = pos;
        boolean digits = false;
        while (pos < s.length() && (Character.isDigit(s.charAt(pos)) && s.charAt(pos) < 128 || s.charAt(pos) == '.')) {
            if (s.charAt(pos) != '.') {
                digits = true;
            }
            pos++;
        }
        if (!digits) {
            throw new CalcException("運算式格式錯誤");
        }
        if (pos < s.length() && (s.charAt(pos) == 'E' || s.charAt(pos) == 'e')) {
            int p = pos + 1;
            if (p < s.length() && (s.charAt(p) == '+' || s.charAt(p) == '-' || s.charAt(p) == '−')) {
                p++;
            }
            int ds = p;
            while (p < s.length() && s.charAt(p) >= '0' && s.charAt(p) <= '9') {
                p++;
            }
            if (p > ds) {
                pos = p;
            }
        }
        String num = s.substring(start, pos).replace('−', '-');
        try {
            return check(new BigDecimal(num));
        } catch (NumberFormatException e) {
            throw new CalcException("數字格式錯誤");
        }
    }
}
