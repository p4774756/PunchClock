package com.example.plugin.calculator;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 標準模式的計算狀態（和畫面無關）：算式字串、計算結果、記憶、歷史紀錄。
 * 所有按鍵（畫面按鈕與鍵盤）都走 {@link #press(String)}。
 */
final class CalcSession {

    static final int MAX_HISTORY = 50;
    static final int MAX_NUMBER_DIGITS = 30;

    /** 一筆歷史紀錄。 */
    static final class Entry {
        final String expression;
        final String resultText;
        final BigDecimal value;

        Entry(String expression, String resultText, BigDecimal value) {
            this.expression = expression;
            this.resultText = resultText;
            this.value = value;
        }

        @Override
        public String toString() {
            return expression + " = " + resultText;
        }
    }

    private final StringBuilder expr = new StringBuilder();
    private final List<Entry> history = new ArrayList<>();
    private BigDecimal lastResult;
    private boolean done;
    private String error;
    private String notice = "";
    private BigDecimal memory;
    private boolean group = true;

    // ---- 狀態 ----

    boolean group() {
        return group;
    }

    void setGroup(boolean group) {
        this.group = group;
    }

    boolean hasMemory() {
        return memory != null;
    }

    BigDecimal memory() {
        return memory;
    }

    String error() {
        return error;
    }

    String notice() {
        return notice;
    }

    boolean isDone() {
        return done;
    }

    List<Entry> history() {
        return Collections.unmodifiableList(history);
    }

    void clearHistory() {
        history.clear();
    }

    /** 算式列顯示的文字（算完會加上「 =」）。 */
    String expressionLine() {
        String e = pretty(expr.toString());
        return done ? e + " =" : e;
    }

    /** 大字結果顯示。 */
    String resultLine() {
        if (error != null) {
            return "錯誤";
        }
        if (done) {
            return NumFmt.display(lastResult, group);
        }
        String e = expr.toString();
        if (e.isEmpty()) {
            return "0";
        }
        String n = trailingNumber(e);
        if (!n.isEmpty()) {
            return NumFmt.groupTyped(n, group);
        }
        BigDecimal p = Expression.preview(e);
        return p == null ? "0" : NumFmt.display(p, group);
    }

    /** 狀態列文字：錯誤訊息優先，其次是提示。 */
    String statusLine() {
        return error != null ? error : notice;
    }

    /** 複製用的結果（不含千分位）；沒有可複製的回傳 {@code null}。 */
    String copyText() {
        if (error != null) {
            return null;
        }
        if (done) {
            return NumFmt.plain(lastResult);
        }
        String e = expr.toString();
        if (e.isEmpty()) {
            return "0";
        }
        String n = trailingNumber(e);
        if (!n.isEmpty()) {
            return n;
        }
        BigDecimal p = Expression.preview(e);
        return p == null ? null : NumFmt.plain(p);
    }

    /** 目前的數值（算完是結果，否則是即時預覽）；沒有回傳 {@code null}。 */
    BigDecimal currentValue() {
        if (done) {
            return lastResult;
        }
        if (expr.length() == 0) {
            return BigDecimal.ZERO;
        }
        return Expression.preview(expr.toString());
    }

    // ---- 歷史 ----

    /** 把第 index 筆的結果帶回來（算式列顯示那筆算式，接著可以繼續算）。 */
    boolean loadHistory(int index) {
        if (index < 0 || index >= history.size()) {
            return false;
        }
        Entry e = history.get(index);
        error = null;
        notice = "";
        expr.setLength(0);
        expr.append(e.expression);
        lastResult = e.value;
        done = true;
        return true;
    }

    String historyResultText(int index) {
        return index >= 0 && index < history.size() ? history.get(index).resultText : null;
    }

    // ---- 按鍵 ----

    /** 處理一個按鍵：0-9 . + − × ÷ ( ) √ x² 1/x % ± CE C ⌫ = MC MR M+ M-（也接受 - * /）。 */
    void press(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        error = null;
        notice = "";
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
            case "(":
                openParen();
                return;
            case ")":
                closeParen();
                return;
            case "√":
                sqrt();
                return;
            case "x²":
                square();
                return;
            case "1/x":
                reciprocal();
                return;
            case "%":
                percent();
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
            case "MC":
                memory = null;
                return;
            case "MR":
                memoryRecall();
                return;
            case "M+":
                memoryAdd(false);
                return;
            case "M-":
            case "M−":
                memoryAdd(true);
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
        expr.setLength(0);
        done = false;
        error = null;
        notice = "";
        lastResult = null;
    }

    /** 算完後再按運算符號、函數：把結果帶進算式接著算。 */
    private void continueFromResult() {
        if (done) {
            expr.setLength(0);
            expr.append(NumFmt.plain(lastResult));
            done = false;
        }
    }

    /** 算完後直接打數字或左括號：重新開始。 */
    private void freshIfDone() {
        if (done) {
            expr.setLength(0);
            done = false;
        }
    }

    private char last() {
        return expr.length() == 0 ? '\0' : expr.charAt(expr.length() - 1);
    }

    private static boolean isOp(char c) {
        return c == '+' || c == '−' || c == '×' || c == '÷';
    }

    private static boolean endsOperand(char c) {
        return (c >= '0' && c <= '9') || c == '.' || c == ')' || c == '²' || c == '%';
    }

    private void digit(char d) {
        freshIfDone();
        char c = last();
        if (c == ')' || c == '²' || c == '%') {
            expr.append('×');
        } else if (c >= '0' && c <= '9' || c == '.') {
            String n = trailingNumber(expr.toString());
            if (n.equals("0")) {
                expr.setLength(expr.length() - 1);
            } else if (n.length() >= MAX_NUMBER_DIGITS) {
                notice = "數字太長了";
                return;
            }
        }
        expr.append(d);
    }

    private void dot() {
        freshIfDone();
        char c = last();
        if (c >= '0' && c <= '9') {
            if (trailingNumber(expr.toString()).indexOf('.') < 0) {
                expr.append('.');
            }
        } else if (c == '.') {
            return;
        } else if (c == ')' || c == '²' || c == '%') {
            expr.append("×0.");
        } else {
            expr.append("0.");
        }
    }

    private void operator(char op) {
        continueFromResult();
        if (expr.length() == 0) {
            if (op == '−') {
                expr.append('−');
            } else {
                expr.append('0').append(op);
            }
            return;
        }
        char c = last();
        if (c == '(') {
            if (op == '−') {
                expr.append(op);
            }
            return;
        }
        if (c == '√') {
            return;
        }
        if (isOp(c)) {
            if (op == '−' && (c == '×' || c == '÷')) {
                expr.append(op);
                return;
            }
            // 「×−」這種一元負號後面再按運算符號：整段換掉
            expr.setLength(expr.length() - 1);
            if (isOp(last()) && (last() == '×' || last() == '÷') && c == '−') {
                expr.setLength(expr.length() - 1);
            }
            if (expr.length() == 0 && op != '−') {
                expr.append('0');
            }
            expr.append(op);
            return;
        }
        expr.append(op);
    }

    private int openCount() {
        int open = 0;
        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '(') {
                open++;
            } else if (c == ')') {
                open--;
            }
        }
        return open;
    }

    private void openParen() {
        freshIfDone();
        if (endsOperand(last())) {
            expr.append('×');
        }
        expr.append('(');
    }

    private void closeParen() {
        continueFromResult();
        if (openCount() > 0 && endsOperand(last())) {
            expr.append(')');
        }
    }

    private void sqrt() {
        continueFromResult();
        String e = expr.toString();
        int s = operandStart(e);
        if (s < 0) {
            char c = last();
            if (expr.length() == 0 || isOp(c) || c == '(' || c == '√') {
                expr.append('√');
            }
            return;
        }
        expr.insert(s, '√');
    }

    private void square() {
        continueFromResult();
        if (operandStart(expr.toString()) >= 0) {
            expr.append('²');
        }
    }

    private void reciprocal() {
        continueFromResult();
        String e = expr.toString();
        int s = operandStart(e);
        if (s < 0) {
            return;
        }
        expr.setLength(s);
        expr.append("(1÷").append(e.substring(s)).append(')');
    }

    private void percent() {
        continueFromResult();
        if (operandStart(expr.toString()) >= 0) {
            expr.append('%');
        }
    }

    private void negate() {
        continueFromResult();
        String e = expr.toString();
        int s = operandStart(e);
        if (s < 0) {
            return;
        }
        String operand = e.substring(s);
        if (operand.startsWith("(−") && operand.endsWith(")")) {
            String inner = operand.substring(2, operand.length() - 1);
            if (!inner.isEmpty() && operandStart(inner) == 0) {
                expr.setLength(s);
                expr.append(inner);
                return;
            }
        }
        expr.setLength(s);
        expr.append("(−").append(operand).append(')');
    }

    private void clearEntry() {
        if (done) {
            clearAll();
            return;
        }
        int s = operandStart(expr.toString());
        if (s >= 0) {
            expr.setLength(s);
        }
    }

    private void backspace() {
        if (done) {
            continueFromResult();
        }
        if (expr.length() > 0) {
            expr.setLength(expr.length() - 1);
        }
    }

    private void evaluate() {
        if (done || expr.length() == 0) {
            return;
        }
        String closed = Expression.autoClose(expr.toString());
        try {
            BigDecimal v = NumFmt.rounded(Expression.evaluate(closed));
            lastResult = v;
            String text = NumFmt.plain(v);
            history.add(0, new Entry(pretty(closed), text, v));
            while (history.size() > MAX_HISTORY) {
                history.remove(history.size() - 1);
            }
            expr.setLength(0);
            expr.append(closed);
            done = true;
        } catch (CalcException ex) {
            error = ex.getMessage();
        }
    }

    // ---- 記憶 ----

    private void memoryAdd(boolean subtract) {
        BigDecimal v = currentValue();
        if (v == null) {
            notice = "目前沒有可加入記憶的數值";
            return;
        }
        BigDecimal m = memory == null ? BigDecimal.ZERO : memory;
        memory = NumFmt.rounded(subtract ? m.subtract(v, Expression.MC) : m.add(v, Expression.MC));
    }

    private void memoryRecall() {
        if (memory == null) {
            notice = "記憶是空的";
            return;
        }
        freshIfDone();
        char c = last();
        if (c >= '0' && c <= '9' || c == '.') {
            expr.setLength(expr.length() - trailingNumber(expr.toString()).length());
        } else if (c == ')' || c == '²' || c == '%') {
            expr.append('×');
        }
        expr.append(NumFmt.plain(memory));
    }

    // ---- 算式字串工具 ----

    static String pretty(String e) {
        return e.replace('-', '−').replace('*', '×').replace('/', '÷');
    }

    /** 算式結尾正在打的數字（沒有則空字串）。 */
    static String trailingNumber(String e) {
        int i = e.length();
        while (i > 0 && (e.charAt(i - 1) >= '0' && e.charAt(i - 1) <= '9' || e.charAt(i - 1) == '.')) {
            i--;
        }
        return e.substring(i);
    }

    /**
     * 算式結尾那個運算元（含前置 √、後置 ² %）的起點；結尾是運算符號、左括號或算式是空的回傳 -1。
     * 括號群組整個算一個運算元，科學記號的數字（1.5E+15）也算一個。
     */
    static int operandStart(String e) {
        int i = e.length();
        while (i > 0 && (e.charAt(i - 1) == '²' || e.charAt(i - 1) == '%')) {
            i--;
        }
        if (i == 0) {
            return -1;
        }
        char c = e.charAt(i - 1);
        int start;
        if (c == ')') {
            int depth = 0;
            int j = i - 1;
            for (; j >= 0; j--) {
                char x = e.charAt(j);
                if (x == ')') {
                    depth++;
                } else if (x == '(') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
            }
            if (j < 0) {
                return -1;
            }
            start = j;
        } else if (c >= '0' && c <= '9' || c == '.') {
            int j = i;
            while (j > 0 && (e.charAt(j - 1) >= '0' && e.charAt(j - 1) <= '9' || e.charAt(j - 1) == '.')) {
                j--;
            }
            if (j >= 3 && "+-−".indexOf(e.charAt(j - 1)) >= 0 && e.charAt(j - 2) == 'E') {
                int k = j - 2;
                while (k > 0 && (e.charAt(k - 1) >= '0' && e.charAt(k - 1) <= '9' || e.charAt(k - 1) == '.')) {
                    k--;
                }
                if (k < j - 2) {
                    j = k;
                }
            }
            start = j;
        } else {
            return -1;
        }
        while (start > 0 && e.charAt(start - 1) == '√') {
            start--;
        }
        return start;
    }
}
