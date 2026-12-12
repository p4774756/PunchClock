package com.example.plugin.calculator;

import org.junit.Test;

import java.math.BigDecimal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1792 標準模式算式：高精度、括號、百分比、錯誤與超出範圍。 */
public class ExpressionTest {

    private static String calc(String e) {
        return NumFmt.plain(Expression.evaluate(e));
    }

    private static String errorOf(String e) {
        try {
            Expression.evaluate(e);
        } catch (CalcException ex) {
            return ex.getMessage();
        }
        fail("應該要出錯：" + e);
        return null;
    }

    @Test
    public void decimalArithmeticHasNoFloatingPointArtifacts() {
        assertEquals("0.3", calc("0.1+0.2"));
        assertEquals("0.1", calc("0.3-0.2"));
        assertEquals("0.3", calc("0.1+0.2")); // double 會是 0.30000000000000004
        assertEquals("1.1", calc("1.1×1"));
        assertEquals("0.06", calc("0.2×0.3"));
        assertEquals("0.3", calc("0.9÷3"));
        assertEquals(0, new BigDecimal("9999999999800000000001").compareTo(Expression.evaluate("99999999999×99999999999")));
    }

    @Test
    public void divisionKeepsHighPrecisionAndRoundsForDisplay() {
        assertEquals("0.33333333333333333333", calc("1÷3"));
        assertEquals("1", calc("1÷3×3"));
        assertEquals("0.5", calc("1/2"));
        assertEquals("2", calc("6/3"));
    }

    @Test
    public void precedenceAndParentheses() {
        assertEquals("14", calc("2+3×4"));
        assertEquals("20", calc("(2+3)×4"));
        assertEquals("14", calc("2×(3+4)"));
        assertEquals("15", calc("((2+3)×(4−1))"));
        assertEquals("3", calc("(1+2")); // 沒關的括號自動補
        assertEquals("2.5", calc("10÷(2+2)"));
        assertEquals("7", calc("1+2*3"));
        assertEquals("-3", calc("1-4"));
        assertEquals("−3".replace('−', '-'), calc("1−4"));
    }

    @Test
    public void unaryMinusAndPlus() {
        assertEquals("-2", calc("−5+3"));
        assertEquals("-15", calc("5×−3"));
        assertEquals("5", calc("2−−3"));
        assertEquals("3", calc("+3"));
        assertEquals("-4", calc("-2²"));
    }

    @Test
    public void percentSquareRootAndPower() {
        assertEquals("220", calc("200+10%"));
        assertEquals("180", calc("200−10%"));
        assertEquals("0.5", calc("50%"));
        assertEquals("20", calc("200×10%"));
        assertEquals("1.21", calc("1.1²"));
        assertEquals("12", calc("√144"));
        assertEquals("5", calc("√(9+16)"));
        assertEquals("2", calc("√√16"));
        assertEquals("0.25", calc("(1÷4)"));
        assertEquals("1.4142135623730950488", calc("√2"));
    }

    @Test
    public void scientificNotationNumbers() {
        assertEquals("1E+15", calc("1E+15"));
        assertEquals("1.5E+15", calc("1.5E+15"));
        assertEquals("1000000000000001", new BigDecimal(calc("1E+15+1")).toPlainString());
        assertEquals("1E-10", calc("1E-10"));
    }

    @Test
    public void divideByZero() {
        assertEquals("除數不可為零", errorOf("5÷0"));
        assertEquals("除數不可為零", errorOf("1÷(2−2)"));
        assertEquals("除數不可為零", errorOf("0/0"));
    }

    @Test
    public void overflowIsReportedNotThrownRaw() {
        assertTrue(errorOf("1E+99×10").contains("超出範圍"));
        assertTrue(errorOf("9E+99+9E+99").contains("超出範圍"));
        assertTrue(errorOf("1E+101").contains("超出範圍"));
        assertTrue(errorOf("(1E+60)²").contains("超出範圍"));
        assertEquals("1E+99", calc("1E+99"));
    }

    @Test
    public void invalidInput() {
        assertEquals("負數不能開根號", errorOf("√(0−4)"));
        assertEquals("運算式不完整", errorOf("5+"));
        assertEquals("運算式格式錯誤", errorOf("2(3)"));
        assertEquals("運算式格式錯誤", errorOf("2)"));
        assertEquals("數字格式錯誤", errorOf("1.2.3"));
        assertEquals("運算式是空的", errorOf(""));
        assertEquals("運算式格式錯誤", errorOf("abc"));
    }

    @Test
    public void previewIgnoresTrailingOperators() {
        assertEquals(new BigDecimal(5), Expression.preview("5+"));
        assertEquals(new BigDecimal(5), Expression.preview("5×("));
        assertEquals(new BigDecimal(5), Expression.preview("5+√"));
        assertNull(Expression.preview(""));
        assertNull(Expression.preview("+"));
        assertNull(Expression.preview("5÷0"));
    }

    @Test
    public void displayFormatting() {
        assertEquals("1,234,567.891", NumFmt.display(new BigDecimal("1234567.891"), true));
        assertEquals("1234567.891", NumFmt.display(new BigDecimal("1234567.891"), false));
        assertEquals("-1,000", NumFmt.display(new BigDecimal("-1000"), true));
        assertEquals("0", NumFmt.display(new BigDecimal("0.000"), true));
        assertEquals("1E+15", NumFmt.display(new BigDecimal("1000000000000000"), true));
        assertEquals("1,234.", NumFmt.groupTyped("1234.", true));
        assertEquals("-12,345.60", NumFmt.groupTyped("-12345.60", true));
    }
}
