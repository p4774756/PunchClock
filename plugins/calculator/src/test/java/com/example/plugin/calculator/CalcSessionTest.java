package com.example.plugin.calculator;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 純四則運算按鍵流程：輸入、連續運算、重複 =、除以零、超出範圍、清除與千分位。 */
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
        assertEquals("12 +", s.expressionLine());
        assertEquals("3", s.resultLine());
        s.press("=");
        assertEquals("12 + 3 =", s.expressionLine());
        assertEquals("15", s.resultLine());
        assertEquals("15", s.copyText());
    }

    @Test
    public void fourOperations() {
        assertEquals("7", keys("1", "0", "−", "3", "=").resultLine());
        assertEquals("42", keys("6", "×", "7", "=").resultLine());
        assertEquals("2.5", keys("5", "÷", "2", "=").resultLine());
        assertEquals("-4", keys("3", "−", "7", "=").resultLine());
    }

    @Test
    public void noFloatingPointArtifacts() {
        assertEquals("0.3", keys("0", ".", "1", "+", "0", ".", "2", "=").resultLine());
        assertEquals("0.1", keys("0", ".", "3", "−", "0", ".", "2", "=").resultLine());
        assertEquals("0.06", keys("0", ".", "2", "×", "0", ".", "3", "=").resultLine());
        // 11 位數相乘是精確的 22 位數 9999999999800000000001；顯示只取 20 位有效數字
        assertEquals("9.9999999998E+21", keys("9", "9", "9", "9", "9", "9", "9", "9", "9", "9", "9", "×",
                "9", "9", "9", "9", "9", "9", "9", "9", "9", "9", "9", "=").copyText());
    }

    @Test
    public void chainedOperationsRunLeftToRight() {
        // 2 + 3 × 4：按 × 時先算出 5，再 × 4 = 20（一般計算機的逐步計算）
        CalcSession s = keys("2", "+", "3", "×");
        assertEquals("5", s.resultLine());
        assertEquals("5 ×", s.expressionLine());
        press(s, "4", "=");
        assertEquals("20", s.resultLine());
        assertEquals("5 × 4 =", s.expressionLine());
        assertEquals("5", keys("1", "0", "0", "÷", "4", "÷", "5", "=").resultLine());
    }

    @Test
    public void repeatedEqualsRepeatsLastOperation() {
        CalcSession s = keys("5", "+", "3", "=", "=");
        assertEquals("11", s.resultLine());
        assertEquals("8 + 3 =", s.expressionLine());
        s.press("=");
        assertEquals("14", s.resultLine());
        assertEquals("50", keys("2", "×", "5", "=", "=").resultLine());
        assertEquals("2", keys("1", "0", "−", "4", "=", "=").resultLine());
    }

    @Test
    public void continueAfterEqualsWithOperatorAndStartFreshOnDigit() {
        CalcSession s = keys("2", "+", "3", "=", "×", "4", "=");
        assertEquals("20", s.resultLine());
        assertEquals("5×4 =".replace("×", " × "), s.expressionLine());
        press(s, "7");
        assertEquals("7", s.expressionLine() + "7");
        assertEquals("7", s.resultLine());
        assertEquals("", s.expressionLine());
    }

    @Test
    public void equalsWithoutRightOperandUsesLeft() {
        assertEquals("10", keys("5", "+", "=").resultLine());
        assertEquals("25", keys("5", "×", "=").resultLine());
    }

    @Test
    public void leadingZerosAndDecimalPoint() {
        assertEquals("7", keys("0", "0", "7").resultLine());
        assertEquals("0.5", keys(".", "5").resultLine());
        assertEquals("1.23", keys("1", ".", "2", ".", "3").resultLine());
        assertEquals("0.", keys("×", ".").resultLine());
        assertEquals("2.5", keys("5", "×", ".", "5", "=").resultLine());
    }

    @Test
    public void operatorReplacementAndNegativeOperand() {
        assertEquals("15", keys("5", "+", "×", "3", "=").resultLine());
        assertEquals("5 ×", keys("5", "+", "×").expressionLine());
        assertEquals("-15", keys("5", "×", "3", "±", "=").resultLine());
        assertEquals("-2", keys("5", "±", "+", "3", "=").resultLine());
        assertEquals("-5", keys("5", "±").resultLine());
        assertEquals("5", keys("5", "±", "±").resultLine());
        assertEquals("3", keys("1", "0", "−", "1", "3", "=", "±").resultLine());
    }

    @Test
    public void asciiOperatorsAreAccepted() {
        assertEquals("20", keys("2", "+", "3", "*", "4", "=").resultLine());
        assertEquals("2.5", keys("5", "/", "2", "=").resultLine());
        assertEquals("1", keys("3", "-", "2", "=").resultLine());
    }

    @Test
    public void removedKeysAreIgnored() {
        CalcSession s = keys("5", "(", ")", "√", "MC", "M+", "%");
        assertEquals("5", s.resultLine());
        assertEquals("", s.expressionLine());
    }

    @Test
    public void divideByZeroShowsErrorAndNextKeyRestarts() {
        CalcSession s = keys("5", "÷", "0", "=");
        assertEquals("錯誤", s.resultLine());
        assertEquals(CalcSession.DIV_ZERO, s.statusLine());
        assertNull(s.copyText());
        press(s, "2");
        assertEquals("2", s.resultLine());
        assertEquals("", s.statusLine());
        CalcSession c = keys("5", "÷", "0", "=", "C");
        assertEquals("0", c.resultLine());
        assertEquals("錯誤", keys("5", "÷", "0", "×").resultLine());
    }

    @Test
    public void overflowIsAnError() {
        String[] big = new String[30];
        for (int i = 0; i < big.length; i++) {
            big[i] = "9";
        }
        CalcSession s = new CalcSession();
        press(s, big);
        press(s, "×");
        press(s, big);
        press(s, "×");
        press(s, big);
        press(s, "×");
        press(s, big);
        press(s, "×");
        press(s, big);
        press(s, "×");
        press(s, big);
        press(s, "=");
        assertEquals("錯誤", s.resultLine());
        assertTrue(s.statusLine(), s.statusLine().contains("超出範圍"));
        press(s, "C");
        assertEquals("0", s.resultLine());
        assertEquals("", s.statusLine());
    }

    @Test
    public void clearEntryClearAllAndBackspace() {
        CalcSession s = keys("1", "2", "+", "3", "4", "CE");
        assertEquals("12 +", s.expressionLine());
        assertEquals("0", s.resultLine());
        press(s, "5", "=");
        assertEquals("17", s.resultLine());
        press(s, "C");
        assertEquals("", s.expressionLine());
        assertEquals("0", s.resultLine());

        assertEquals("12", keys("1", "2", "3", "⌫").resultLine());
        assertEquals("0", keys("1", "2", "⌫", "⌫", "⌫").resultLine());
        assertEquals("12", keys("1", "2", "=", "⌫").resultLine());
        assertEquals("0", keys("1", "=", "CE").resultLine());
        assertEquals("3", keys("1", "2", "+", "3", "CE", "⌫").expressionLine().equals("12 +") ? "3" : "?");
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
    public void largeResultsUseScientificNotationAndDivisionKeepsPrecision() {
        assertEquals("0.33333333333333333333", keys("1", "÷", "3", "=").resultLine());
        assertEquals("1", keys("1", "÷", "3", "×", "3", "=").resultLine());
        CalcSession s = keys("1", "0", "0", "0", "0", "0", "0", "0", "0", "×", "1", "0", "0", "0", "0", "0", "0", "0", "=");
        assertEquals("1E+15", s.resultLine());
    }

    @Test
    public void typingLengthIsLimited() {
        CalcSession s = new CalcSession();
        for (int i = 0; i < 25; i++) {
            s.press("9");
        }
        assertEquals("數字太長了", s.statusLine());
        assertEquals(CalcSession.MAX_NUMBER_DIGITS, s.copyText().length());
    }

    @Test
    public void displayFormatting() {
        assertEquals("1,234,567.891", NumFmt.display(new java.math.BigDecimal("1234567.891"), true));
        assertEquals("-1,000", NumFmt.display(new java.math.BigDecimal("-1000"), true));
        assertEquals("1,234.", NumFmt.groupTyped("1234.", true));
    }
}
