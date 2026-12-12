package com.example.plugin.calculator;

/**
 * 程式進位模式的計算狀態（64 位元有號整數，和畫面無關）。
 * 運算由左到右逐步執行（沒有優先順序），和一般程式設計師計算機一致。
 */
final class ProgrammerCalc {

    enum Op {
        ADD("+"), SUB("−"), MUL("×"), DIV("÷"), AND("AND"), OR("OR"), XOR("XOR"), SHL("<<"), SHR(">>");

        final String symbol;

        Op(String symbol) {
            this.symbol = symbol;
        }
    }

    private int base = 10;
    private long current;
    private long acc;
    private Op pending;
    private boolean entering;
    private String error;
    private String eqLine = "";

    // ---- 狀態 ----

    int base() {
        return base;
    }

    void setBase(int base) {
        if (base != 2 && base != 8 && base != 10 && base != 16) {
            throw new IllegalArgumentException("不支援的進位：" + base);
        }
        this.base = base;
    }

    long value() {
        return current;
    }

    void setValue(long v) {
        current = v;
        entering = false;
        pending = null;
        error = null;
        eqLine = "";
    }

    String error() {
        return error;
    }

    /** 算式列：「255 AND」、「255 AND 15 =」。 */
    String expressionLine() {
        if (error != null) {
            return "";
        }
        if (pending != null) {
            return format(acc, base, false) + " " + pending.symbol;
        }
        return eqLine;
    }

    /** 大字結果（目前進位，群組分隔）。 */
    String resultLine(boolean group) {
        return error != null ? "錯誤" : format(current, base, group);
    }

    String statusLine() {
        return error == null ? "" : error;
    }

    /** 複製用：目前進位、不含分隔。 */
    String copyText() {
        return error != null ? null : format(current, base, false);
    }

    static boolean digitAllowed(int digit, int base) {
        return digit >= 0 && digit < base;
    }

    // ---- 格式 ----

    static String format(long v, int base, boolean group) {
        switch (base) {
            case 16:
                return group ? NumFmt.groupDigits(Long.toHexString(v).toUpperCase(), " ", 4) : Long.toHexString(v).toUpperCase();
            case 2:
                return group ? NumFmt.groupDigits(Long.toBinaryString(v), " ", 4) : Long.toBinaryString(v);
            case 8:
                return group ? NumFmt.groupDigits(Long.toOctalString(v), " ", 3) : Long.toOctalString(v);
            default:
                if (!group) {
                    return Long.toString(v);
                }
                String s = Long.toString(v);
                return v < 0 ? "-" + NumFmt.groupDigits(s.substring(1), ",", 3) : NumFmt.groupDigits(s, ",", 3);
        }
    }

    // ---- 按鍵 ----

    /** 0-9 A-F + − × ÷ AND OR XOR NOT &lt;&lt; &gt;&gt; = AC C ⌫ ±（也接受 - * /）。 */
    void press(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        if (error != null) {
            resetAll();
            if ("AC".equals(key) || "C".equals(key) || "CE".equals(key)) {
                return;
            }
        }
        switch (key) {
            case "+":
                op(Op.ADD);
                return;
            case "−":
            case "-":
                op(Op.SUB);
                return;
            case "×":
            case "*":
                op(Op.MUL);
                return;
            case "÷":
            case "/":
                op(Op.DIV);
                return;
            case "AND":
                op(Op.AND);
                return;
            case "OR":
                op(Op.OR);
                return;
            case "XOR":
                op(Op.XOR);
                return;
            case "<<":
                op(Op.SHL);
                return;
            case ">>":
                op(Op.SHR);
                return;
            case "NOT":
                eqLine = "NOT " + format(current, base, false);
                current = ~current;
                entering = false;
                return;
            case "=":
                equalsKey();
                return;
            case "AC":
            case "C":
            case "CE":
                resetAll();
                return;
            case "⌫":
                backspace();
                return;
            case "±":
                negate();
                return;
            default:
                if (key.length() == 1) {
                    int d = Character.digit(key.charAt(0), 16);
                    if (d >= 0) {
                        digit(d);
                    }
                }
        }
    }

    void resetAll() {
        current = 0;
        acc = 0;
        pending = null;
        entering = false;
        error = null;
        eqLine = "";
    }

    /** 輸入一個數字；超出目前進位、或會超過 64 位元就忽略並回傳 false。 */
    boolean digit(int d) {
        if (!digitAllowed(d, base)) {
            return false;
        }
        long start = entering ? current : 0;
        long next;
        if (base == 10) {
            if (start >= 0) {
                if (start > (Long.MAX_VALUE - d) / 10) {
                    return false;
                }
                next = start * 10 + d;
            } else {
                if (start < (Long.MIN_VALUE + d) / 10) {
                    return false;
                }
                next = start * 10 - d;
            }
        } else {
            long limit = Long.divideUnsigned(-1L - d, base);
            if (Long.compareUnsigned(start, limit) > 0) {
                return false;
            }
            next = start * base + d;
        }
        current = next;
        entering = true;
        eqLine = "";
        return true;
    }

    private void backspace() {
        if (!entering) {
            return;
        }
        if (base == 10) {
            current = current / 10;
        } else {
            int bits = base == 16 ? 4 : base == 8 ? 3 : 1;
            current = current >>> bits;
        }
    }

    private void negate() {
        if (current == Long.MIN_VALUE) {
            fail("溢位（超出 64 位元範圍）");
            return;
        }
        current = -current;
    }

    private void op(Op next) {
        try {
            if (pending != null && entering) {
                acc = apply(acc, pending, current);
            } else if (pending == null) {
                acc = current;
            }
        } catch (CalcException e) {
            fail(e.getMessage());
            return;
        }
        pending = next;
        current = acc;
        entering = false;
        eqLine = "";
    }

    private void equalsKey() {
        if (pending == null) {
            entering = false;
            return;
        }
        long rhs = current;
        try {
            long result = apply(acc, pending, rhs);
            eqLine = format(acc, base, false) + " " + pending.symbol + " " + format(rhs, base, false) + " =";
            current = result;
            pending = null;
            entering = false;
        } catch (CalcException e) {
            fail(e.getMessage());
        }
    }

    private void fail(String message) {
        error = message;
        pending = null;
        entering = false;
        eqLine = "";
    }

    static long apply(long a, Op op, long b) {
        try {
            switch (op) {
                case ADD:
                    return Math.addExact(a, b);
                case SUB:
                    return Math.subtractExact(a, b);
                case MUL:
                    return Math.multiplyExact(a, b);
                case DIV:
                    if (b == 0) {
                        throw new CalcException("除數不可為零");
                    }
                    if (a == Long.MIN_VALUE && b == -1) {
                        throw new ArithmeticException();
                    }
                    return a / b;
                case AND:
                    return a & b;
                case OR:
                    return a | b;
                case XOR:
                    return a ^ b;
                case SHL:
                    return a << shiftCount(b);
                case SHR:
                    return a >> shiftCount(b);
                default:
                    throw new IllegalStateException();
            }
        } catch (ArithmeticException e) {
            throw new CalcException("溢位（超出 64 位元範圍）");
        }
    }

    private static int shiftCount(long n) {
        if (n < 0 || n > 63) {
            throw new CalcException("位移量需介於 0 到 63");
        }
        return (int) n;
    }
}
