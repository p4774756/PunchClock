package com.example.plugin.calculator;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * 純四則運算計算機的計算狀態（和畫面無關），行為和一般桌上型計算機一致：由左到右逐步計算。
 * 所有按鍵（畫面按鈕與鍵盤）都走 {@link #press(String)}。
 */
final class CalcSession {

    static final int MAX_NUMBER_DIGITS = 20;
    static final MathContext MC = MathContext.DECIMAL128;
    /** 結果（含中間值）的絕對值上限；達到就視為超出範圍。 */
    static final BigDecimal LIMIT = new BigDecimal("1E+100");
    static final String DIV_ZERO = "除數不可為零";
    static final String OVERFLOW = "結果超出範圍（上限 1E+100）";

    /** 左邊已確認的運算元；null 表示還沒有。 */
    private BigDecimal acc;
    private char pending;
    /** 正在輸入的數字（不含負號）；null 表示目前沒有在輸入。 */
    private StringBuilder typed;
    private boolean typedNegative;
    /** 顯示中的值（結果或右邊運算元）。 */
    private BigDecimal shown = BigDecimal.ZERO;
    private boolean justEvaluated;
    /** 重複按 = 用的上一個運算與右邊運算元。 */
    private char repeatOp;
    private BigDecimal repeatRhs;
    private String expression = "";
    private String error;
    private String notice = "";
    private boolean group = true;

    // ---- 狀態 ----

    void setGroup(boolean group) {
        this.group = group;
    }

    boolean group() {
        return group;
    }

    String error() {
        return error;
    }

    private boolean isTyping() {
        return typed != null;
    }

    private BigDecimal typedValue() {
        String t = typed.toString();
        if (t.isEmpty() || ".".equals(t)) {
            t = "0";
        } else if (t.endsWith(".")) {
            t = t.substring(0, t.length() - 1);
        }
        BigDecimal v = new BigDecimal(t);
        return typedNegative ? v.negate() : v;
    }

    /** 算式列顯示的文字。 */
    String expressionLine() {
        return expression;
    }

    /** 大字顯示。 */
    String resultLine() {
        if (error != null) {
            return "錯誤";
        }
        if (isTyping()) {
            String t = typed.length() == 0 ? "0" : typed.toString();
            return (typedNegative ? "-" : "") + NumFmt.groupTyped(t, group);
        }
        return NumFmt.display(shown, group);
    }

    /** 狀態列文字：錯誤訊息優先，其次是提示。 */
    String statusLine() {
        return error != null ? error : notice;
    }

    /** 複製用的結果（不含千分位）；錯誤時回傳 {@code null}。 */
    String copyText() {
        if (error != null) {
            return null;
        }
        if (isTyping()) {
            BigDecimal v = typedValue();
            return v.signum() == 0 ? "0" : v.stripTrailingZeros().toPlainString();
        }
        return NumFmt.plain(shown);
    }

    // ---- 按鍵 ----

    /** 處理一個按鍵：0-9 . + − × ÷ ± CE C ⌫ =（也接受 - * /）。其他鍵忽略。 */
    void press(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        notice = "";
        if (error != null) {
            if ("C".equals(key) || "CE".equals(key)) {
                clearAll();
                return;
            }
            // 出錯後按其他鍵：重新開始
            clearAll();
        }
        switch (key) {
            case "+":
            case "−":
            case "-":
            case "×":
            case "*":
            case "÷":
            case "/":
                operator(normalizeOp(key));
                return;
            case ".":
                dot();
                return;
            case "±":
                negate();
                return;
            case "CE":
                clearEntry();
                return;
            case "C":
                clearAll();
                return;
            case "⌫":
                backspace();
                return;
            case "=":
                evaluate();
                return;
            default:
                if (key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9') {
                    digit(key.charAt(0));
                }
        }
    }

    private static char normalizeOp(String key) {
        switch (key) {
            case "-":
                return '−';
            case "*":
                return '×';
            case "/":
                return '÷';
            default:
                return key.charAt(0);
        }
    }

    void clearAll() {
        acc = null;
        pending = 0;
        typed = null;
        typedNegative = false;
        shown = BigDecimal.ZERO;
        justEvaluated = false;
        repeatOp = 0;
        repeatRhs = null;
        expression = "";
        error = null;
        notice = "";
    }

    private void startTyping() {
        typed = new StringBuilder();
        typedNegative = false;
    }

    private void digit(char d) {
        if (justEvaluated) {
            clearAll();
        }
        if (!isTyping()) {
            startTyping();
        }
        String t = typed.toString();
        if (t.equals("0")) {
            typed.setLength(0);
        } else if (digitCount(t) >= MAX_NUMBER_DIGITS) {
            notice = "數字太長了";
            return;
        }
        typed.append(d);
    }

    private static int digitCount(String t) {
        int n = 0;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) != '.') {
                n++;
            }
        }
        return n;
    }

    private void dot() {
        if (justEvaluated) {
            clearAll();
        }
        if (!isTyping()) {
            startTyping();
            typed.append('0');
        } else if (typed.length() == 0) {
            typed.append('0');
        }
        if (typed.indexOf(".") < 0) {
            typed.append('.');
        }
    }

    private void negate() {
        if (isTyping()) {
            typedNegative = !typedNegative;
            return;
        }
        shown = shown.negate();
        if (justEvaluated && shown.signum() != 0) {
            expression = NumFmt.plain(shown);
        }
    }

    private void operator(char op) {
        if (isTyping()) {
            BigDecimal v = typedValue();
            typed = null;
            if (pending != 0 && acc != null) {
                BigDecimal r = apply(acc, pending, v);
                if (r == null) {
                    return;
                }
                acc = r;
            } else {
                acc = v;
            }
            shown = acc;
        } else {
            if (acc == null || justEvaluated) {
                acc = shown;
            }
            justEvaluated = false;
        }
        pending = op;
        repeatOp = 0;
        repeatRhs = null;
        expression = NumFmt.plain(acc) + " " + op;
    }

    private void evaluate() {
        if (pending != 0 && acc != null) {
            BigDecimal rhs;
            if (isTyping()) {
                rhs = typedValue();
            } else {
                // 「5 + =」：右邊沿用左邊
                rhs = shown;
            }
            expression = NumFmt.plain(acc) + " " + pending + " " + NumFmt.plain(rhs) + " =";
            BigDecimal r = apply(acc, pending, rhs);
            if (r == null) {
                return;
            }
            repeatOp = pending;
            repeatRhs = rhs;
            shown = r;
            acc = null;
            pending = 0;
        } else if (justEvaluated && repeatOp != 0 && repeatRhs != null) {
            BigDecimal left = shown;
            expression = NumFmt.plain(left) + " " + repeatOp + " " + NumFmt.plain(repeatRhs) + " =";
            BigDecimal r = apply(left, repeatOp, repeatRhs);
            if (r == null) {
                return;
            }
            shown = r;
        } else if (isTyping()) {
            shown = typedValue();
            expression = NumFmt.plain(shown) + " =";
        } else {
            return;
        }
        typed = null;
        typedNegative = false;
        justEvaluated = true;
    }

    private void clearEntry() {
        if (justEvaluated) {
            clearAll();
            return;
        }
        startTyping();
        typedNegative = false;
    }

    private void backspace() {
        if (justEvaluated || !isTyping()) {
            return;
        }
        if (typed.length() > 0) {
            typed.setLength(typed.length() - 1);
        }
        if (typed.length() == 0) {
            typedNegative = false;
        }
    }

    /** 計算；除以零或超出範圍時記下錯誤並回傳 {@code null}。 */
    private BigDecimal apply(BigDecimal a, char op, BigDecimal b) {
        if (a == null || b == null) {
            fail("運算式不完整");
            return null;
        }
        BigDecimal r;
        switch (op) {
            case '+':
                r = a.add(b, MC);
                break;
            case '−':
                r = a.subtract(b, MC);
                break;
            case '×':
                r = a.multiply(b, MC);
                break;
            case '÷':
                if (b.signum() == 0) {
                    fail(DIV_ZERO);
                    return null;
                }
                r = a.divide(b, MC);
                break;
            default:
                r = b;
        }
        if (r.abs().compareTo(LIMIT) >= 0) {
            fail(OVERFLOW);
            return null;
        }
        return r;
    }

    private void fail(String message) {
        error = message;
        typed = null;
        pending = 0;
        acc = null;
        repeatOp = 0;
        repeatRhs = null;
    }
}
