package com.example.plugin.calculator;

import org.junit.Test;

import java.math.BigDecimal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1792 標準模式按鍵流程：輸入、運算符號、括號、函數、記憶鍵、歷史紀錄、千分位。 */
public class CalcSessionTest {

    private static CalcSession keys(String... ks) {
        CalcSession s = new CalcSession();
        press(s, ks);
        return s;
    }

    private static void press(CalcSession s, String... ks) {
        for (String k : ks) {
            s.press(k);
        }
    }

    @Test
    public void basicCalculationAndExpressionLine() {
        CalcSession s = keys("1", "2", "+", "3");
        assertEquals("12+3", s.expressionLine());
        assertEquals("3", s.resultLine());
        s.press("=");
        assertEquals("12+3 =", s.expressionLine());
        assertEquals("15", s.resultLine());
        assertEquals("15", s.copyText());
    }

    @Test
    public void noFloatingPointArtifacts() {
        assertEquals("0.3", keys("0", ".", "1", "+", "0", ".", "2", "=").resultLine());
    }

    @Test
    public void continueAfterEqualsAndStartFreshOnDigit() {
        CalcSession s = keys("2", "+", "3", "=", "×", "4", "=");
        assertEquals("20", s.resultLine());
        assertEquals("5×4 =", s.expressionLine());
        press(s, "7");
        assertEquals("7", s.expressionLine());
        assertEquals("7", s.resultLine());
    }

    @Test
    public void leadingZerosAndDecimalPoint() {
        assertEquals("7", keys("0", "0", "7").resultLine());
        assertEquals("0.5", keys(".", "5").resultLine());
        assertEquals("1.23", keys("1", ".", "2", ".", "3").resultLine());
        assertEquals("5×0.5", keys("5", "×", ".", "5").expressionLine());
    }

    @Test
    public void operatorReplacementAndUnaryMinus() {
        assertEquals("15", keys("5", "+", "×", "3", "=").resultLine());
        assertEquals("-15", keys("5", "×", "−", "3", "=").resultLine());
        assertEquals("-2", keys("−", "5", "+", "3", "=").resultLine());
        assertEquals("0+5", keys("+", "5").expressionLine());
        assertEquals("5+3", keys("5", "×", "−", "+", "3").expressionLine());
    }

    @Test
    public void asciiOperatorsAreAccepted() {
        assertEquals("14", keys("2", "+", "3", "*", "4", "=").resultLine());
        assertEquals("2.5", keys("5", "/", "2", "=").resultLine());
        assertEquals("1", keys("3", "-", "2", "=").resultLine());
    }

    @Test
    public void parentheses() {
        assertEquals("9", keys("(", "1", "+", "2", ")", "×", "3", "=").resultLine());
        assertEquals("(1+2)×3 =", keys("(", "1", "+", "2", ")", "×", "3", "=").expressionLine());
        assertEquals("6", keys("2", "(", "3", ")", "=").resultLine()); // 自動補乘號
        assertEquals("3", keys("(", "1", "+", "2", "=").resultLine()); // 自動補右括號
        assertEquals("(1+2)", keys("(", "1", "+", "2", ")", ")").expressionLine()); // 多的右括號忽略
        assertEquals("(", keys(")", "(").expressionLine());
    }

    @Test
    public void divideByZeroShowsErrorAndKeepsExpressionEditable() {
        CalcSession s = keys("5", "÷", "0", "=");
        assertEquals("錯誤", s.resultLine());
        assertEquals("除數不可為零", s.statusLine());
        assertNull(s.copyText());
        press(s, "⌫", "2", "=");
        assertEquals("2.5", s.resultLine());
        assertEquals("", s.statusLine());
        assertEquals("除數不可為零", keys("0", "1/x", "=").statusLine());
    }

    @Test
    public void overflowIsAnError() {
        CalcSession s = keys("9", "9", "9", "9", "9", "9", "9", "9", "9", "9", "x²", "x²", "x²", "x²", "=");
        assertEquals("錯誤", s.resultLine());
        assertTrue(s.statusLine(), s.statusLine().contains("超出範圍"));
        press(s, "C");
        assertEquals("0", s.resultLine());
        assertEquals("", s.statusLine());
    }

    @Test
    public void squareRootSquareReciprocalNegatePercent() {
        assertEquals("√9", keys("9", "√").expressionLine());
        assertEquals("3", keys("9", "√", "=").resultLine());
        assertEquals("√9", keys("√", "9").expressionLine());
        assertEquals("16", keys("4", "x²", "=").resultLine());
        assertEquals("0.25", keys("4", "1/x", "=").resultLine());
        assertEquals("2+(1÷4)", keys("2", "+", "4", "1/x").expressionLine());

        CalcSession neg = keys("5", "±");
        assertEquals("(−5)", neg.expressionLine());
        assertEquals("-5", neg.resultLine());
        press(neg, "±");
        assertEquals("5", neg.expressionLine());
        assertEquals("3+(−4)", keys("3", "+", "4", "±").expressionLine());
        assertEquals("-1", keys("3", "+", "4", "±", "=").resultLine());

        assertEquals("220", keys("2", "0", "0", "+", "1", "0", "%", "=").resultLine());
        assertEquals("0.5", keys("5", "0", "%", "=").resultLine());
    }

    @Test
    public void clearEntryClearAllAndBackspace() {
        CalcSession s = keys("1", "2", "+", "3", "4", "CE");
        assertEquals("12+", s.expressionLine());
        press(s, "5", "=");
        assertEquals("17", s.resultLine());
        press(s, "C");
        assertEquals("", s.expressionLine());
        assertEquals("0", s.resultLine());

        assertEquals("12", keys("1", "2", "3", "⌫").expressionLine());
        assertEquals("", keys("2", "+", "3", "=", "⌫").expressionLine());
        assertEquals("", keys("1", "=", "CE").expressionLine());
    }

    @Test
    public void memoryKeys() {
        CalcSession s = keys("5", "M+");
        assertEquals(0, new BigDecimal(5).compareTo(s.memory()));
        assertTrue(s.hasMemory());
        press(s, "C", "MR");
        assertEquals("5", s.expressionLine());
        press(s, "+", "3", "M+"); // 5+3 的預覽 8 加進記憶
        assertEquals(0, new BigDecimal(13).compareTo(s.memory()));
        press(s, "C", "2", "M-");
        assertEquals(0, new BigDecimal(11).compareTo(s.memory()));
        press(s, "C", "MR");
        assertEquals("11", s.resultLine());
        press(s, "MC");
        assertFalse(s.hasMemory());
        press(s, "C", "MR");
        assertEquals("記憶是空的", s.statusLine());
        assertEquals("", s.expressionLine());
    }

    @Test
    public void memoryRecallReplacesTypedNumberAndFeedsExpression() {
        CalcSession s = keys("2", "M+", "C", "7", "×", "9", "MR", "=");
        assertEquals("14", s.resultLine());
        // 算完的結果也能存進記憶
        CalcSession t = keys("3", "×", "3", "=", "M+", "C", "MR", "+", "1", "=");
        assertEquals("10", t.resultLine());
        // 算式錯誤時加不進記憶
        CalcSession u = keys("5", "÷", "0", "M+");
        assertFalse(u.hasMemory());
    }

    @Test
    public void thousandsSeparatorOnlyAffectsDisplay() {
        CalcSession s = keys("1", "2", "3", "4", "5", "6", "7");
        assertEquals("1,234,567", s.resultLine());
        assertEquals("1234567", s.copyText());
        s.setGroup(false);
        assertEquals("1234567", s.resultLine());
        s.setGroup(true);
        press(s, ".", "5", "0");
        assertEquals("1,234,567.50", s.resultLine());
        press(s, "+", "0", "=");
        assertEquals("1,234,567.5", s.resultLine());
        assertEquals("1234567.5", s.copyText());
    }

    @Test
    public void largeAndTinyResultsUseScientificNotation() {
        assertEquals("1E+15", keys("1", "0", "0", "0", "0", "0", "0", "×", "1", "0", "0", "0", "0", "0", "0", "×", "1", "0", "0", "0", "=").resultLine());
        assertEquals("0.33333333333333333333", keys("1", "÷", "3", "=").resultLine());
    }

    @Test
    public void historyRecordsAndLoadsResultBack() {
        CalcSession s = keys("1", "+", "2", "=", "C", "3", "×", "4", "=");
        assertEquals(2, s.history().size());
        assertEquals("3×4 = 12", s.history().get(0).toString());
        assertEquals("1+2 = 3", s.history().get(1).toString());
        assertTrue(s.loadHistory(1));
        assertEquals("1+2 =", s.expressionLine());
        assertEquals("3", s.resultLine());
        press(s, "+", "1", "=");
        assertEquals("4", s.resultLine());
        assertEquals(3, s.history().size());
        assertEquals("3", s.historyResultText(2));
        assertFalse(s.loadHistory(9));
        s.clearHistory();
        assertEquals(0, s.history().size());
    }

    @Test
    public void historyIsCapped() {
        CalcSession s = new CalcSession();
        for (int i = 0; i < CalcSession.MAX_HISTORY + 10; i++) {
            press(s, "C", "1", "+", "1", "=");
        }
        assertEquals(CalcSession.MAX_HISTORY, s.history().size());
    }

    @Test
    public void helpers() {
        assertEquals("", CalcSession.trailingNumber("5+"));
        assertEquals("3.5", CalcSession.trailingNumber("5+3.5"));
        assertEquals(2, CalcSession.operandStart("5+3"));
        assertEquals(-1, CalcSession.operandStart("5+"));
        assertEquals(-1, CalcSession.operandStart(""));
        assertEquals(2, CalcSession.operandStart("5+(1+2)"));
        assertEquals(0, CalcSession.operandStart("√(1+2)²"));
        assertEquals(2, CalcSession.operandStart("5+1.5E+15"));
        assertEquals("5−3×2", CalcSession.pretty("5-3*2"));
    }
}
