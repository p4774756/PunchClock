package com.example.plugin.calculator;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1792 程式進位模式：進位轉換、位元運算、64 位元溢位。 */
public class ProgrammerCalcTest {

    private static ProgrammerCalc keys(String... ks) {
        ProgrammerCalc p = new ProgrammerCalc();
        for (String k : ks) {
            p.press(k);
        }
        return p;
    }

    @Test
    public void baseConversionOfPositiveValue() {
        ProgrammerCalc p = keys("2", "5", "5");
        assertEquals(255, p.value());
        assertEquals("255", ProgrammerCalc.format(255, 10, false));
        assertEquals("FF", ProgrammerCalc.format(255, 16, false));
        assertEquals("11111111", ProgrammerCalc.format(255, 2, false));
        assertEquals("377", ProgrammerCalc.format(255, 8, false));
        assertEquals("1111 1111", ProgrammerCalc.format(255, 2, true));
        assertEquals("1 0000", ProgrammerCalc.format(65536, 16, true));
        assertEquals("1,234,567", ProgrammerCalc.format(1234567, 10, true));
        assertEquals("-1,234", ProgrammerCalc.format(-1234, 10, true));
    }

    @Test
    public void negativeValuesAreTwosComplement64Bit() {
        assertEquals("FFFFFFFFFFFFFFFF", ProgrammerCalc.format(-1, 16, false));
        assertEquals("FFFF FFFF FFFF FF00", ProgrammerCalc.format(-256, 16, true));
        assertEquals(64, ProgrammerCalc.format(-1, 2, false).length());
        assertEquals("1777777777777777777777", ProgrammerCalc.format(-1, 8, false));
        assertEquals("8000000000000000", ProgrammerCalc.format(Long.MIN_VALUE, 16, false));
    }

    @Test
    public void typingInEachBase() {
        ProgrammerCalc hex = new ProgrammerCalc();
        hex.setBase(16);
        for (String k : new String[]{"D", "E", "A", "D", "B", "E", "E", "F"}) {
            hex.press(k);
        }
        assertEquals(0xDEADBEEFL, hex.value());
        assertEquals("DEADBEEF", hex.copyText());

        ProgrammerCalc bin = new ProgrammerCalc();
        bin.setBase(2);
        for (String k : new String[]{"1", "0", "1", "1"}) {
            bin.press(k);
        }
        assertEquals(11, bin.value());
        assertFalse("二進位不能打 2", bin.digit(2));

        ProgrammerCalc oct = new ProgrammerCalc();
        oct.setBase(8);
        oct.press("7");
        oct.press("7");
        assertEquals(63, oct.value());
        assertFalse("八進位不能打 8", oct.digit(8));
        assertFalse("十進位不能打 A", new ProgrammerCalc().digit(10));
    }

    @Test
    public void hexInputUsesAll64BitsAndRejectsTheNextDigit() {
        ProgrammerCalc p = new ProgrammerCalc();
        p.setBase(16);
        for (int i = 0; i < 16; i++) {
            assertTrue(p.digit(15));
        }
        assertEquals(-1L, p.value());
        assertFalse(p.digit(1));
        assertEquals(-1L, p.value());
    }

    @Test
    public void decimalInputRejectsDigitsPastLongMax() {
        ProgrammerCalc p = new ProgrammerCalc();
        for (char c : "922337203685477580".toCharArray()) {
            assertTrue(p.digit(c - '0'));
        }
        assertTrue(p.digit(7));
        assertEquals(Long.MAX_VALUE, p.value());
        assertFalse(p.digit(0));
        assertEquals(Long.MAX_VALUE, p.value());

        ProgrammerCalc q = new ProgrammerCalc();
        for (char c : "922337203685477580".toCharArray()) {
            q.digit(c - '0');
        }
        assertFalse("…808 會超過 Long.MAX", q.digit(8));
    }

    @Test
    public void switchingBaseKeepsValue() {
        ProgrammerCalc p = keys("2", "5", "5");
        p.setBase(2);
        assertEquals("11111111", p.copyText());
        p.setBase(16);
        assertEquals("FF", p.copyText());
        p.setBase(8);
        assertEquals("377", p.copyText());
        p.setBase(10);
        assertEquals("255", p.copyText());
    }

    @Test
    public void bitwiseOperations() {
        assertEquals(8, keys("1", "2", "AND", "1", "0", "=").value());
        assertEquals(14, keys("1", "2", "OR", "1", "0", "=").value());
        assertEquals(6, keys("1", "2", "XOR", "1", "0", "=").value());
        assertEquals(-1, keys("NOT").value());
        assertEquals(-256, keys("2", "5", "5", "NOT").value());
        assertEquals(255, keys("2", "5", "5", "NOT", "NOT").value());
        assertEquals(16, keys("1", "<<", "4", "=").value());
        assertEquals(Long.MIN_VALUE, keys("1", "<<", "6", "3", "=").value());
        assertEquals(-4, keys("1", "6", "±", ">>", "2", "=").value());
        assertEquals(2, keys("8", ">>", "2", "=").value());
        assertEquals(0xF0L, keys("2", "5", "5", "AND", "2", "4", "0", "=").value());
    }

    @Test
    public void shiftCountOutOfRange() {
        ProgrammerCalc p = keys("1", "<<", "6", "4", "=");
        assertEquals("位移量需介於 0 到 63", p.error());
        assertEquals("錯誤", p.resultLine(true));
        assertNull(p.copyText());
        p.press("AC");
        assertNull(p.error());
        assertEquals(0, p.value());
    }

    @Test
    public void arithmeticIsLeftToRight() {
        assertEquals(20, keys("2", "+", "3", "×", "4", "=").value());
        assertEquals(-3, keys("7", "±", "÷", "2", "=").value());
        assertEquals(5, keys("7", "−", "2", "=").value());
        assertEquals(10, keys("2", "+", "3", "+", "5", "=").value());
        assertEquals(6, keys("2", "+", "4", "=").value());
        // 連按運算符號只換運算
        assertEquals(12, keys("3", "+", "×", "4", "=").value());
    }

    @Test
    public void divideByZeroAndRecovery() {
        ProgrammerCalc p = keys("5", "÷", "0", "=");
        assertEquals("除數不可為零", p.error());
        p.press("7");
        assertNull(p.error());
        assertEquals(7, p.value());
    }

    @Test
    public void overflowIsReported() {
        ProgrammerCalc add = keys("9", "2", "2", "3", "3", "7", "2", "0", "3", "6", "8", "5", "4", "7", "7", "5", "8", "0", "7", "+", "1", "=");
        assertEquals("溢位（超出 64 位元範圍）", add.error());
        ProgrammerCalc mul = keys("9", "2", "2", "3", "3", "7", "2", "0", "3", "6", "8", "5", "4", "7", "7", "5", "8", "0", "7", "×", "2", "=");
        assertEquals("溢位（超出 64 位元範圍）", mul.error());
        try {
            ProgrammerCalc.apply(Long.MIN_VALUE, ProgrammerCalc.Op.DIV, -1);
            fail();
        } catch (CalcException e) {
            assertTrue(e.getMessage().contains("溢位"));
        }
        try {
            ProgrammerCalc.apply(Long.MIN_VALUE, ProgrammerCalc.Op.SUB, 1);
            fail();
        } catch (CalcException e) {
            assertTrue(e.getMessage().contains("溢位"));
        }
        ProgrammerCalc negateMin = new ProgrammerCalc();
        negateMin.setValue(Long.MIN_VALUE);
        negateMin.press("±");
        assertTrue(negateMin.error().contains("溢位"));
    }

    @Test
    public void integerDivisionTruncatesTowardZero() {
        assertEquals(-3, keys("7", "±", "÷", "2", "=").value());
        assertEquals(3, keys("7", "÷", "2", "=").value());
    }

    @Test
    public void backspaceNegateAndClear() {
        assertEquals(12, keys("1", "2", "3", "⌫").value());
        ProgrammerCalc hex = new ProgrammerCalc();
        hex.setBase(16);
        hex.press("F");
        hex.press("F");
        hex.press("⌫");
        assertEquals(15, hex.value());
        assertEquals(-5, keys("5", "±").value());
        assertEquals(-53, keys("5", "±", "3").value());
        assertEquals(0, keys("9", "AC").value());
    }

    @Test
    public void expressionLine() {
        assertEquals("12 AND", keys("1", "2", "AND").expressionLine());
        assertEquals("12 AND 10 =", keys("1", "2", "AND", "1", "0", "=").expressionLine());
        assertEquals("NOT 255", keys("2", "5", "5", "NOT").expressionLine());
        assertEquals("", keys("1", "2").expressionLine());
    }

    @Test
    public void asciiAliases() {
        assertEquals(5, keys("2", "+", "3", "=").value());
        assertEquals(6, keys("2", "*", "3", "=").value());
        assertEquals(2, keys("6", "/", "3", "=").value());
        assertEquals(1, keys("3", "-", "2", "=").value());
    }
}
