package com.example.plugin.quote;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SymbolsTest {

    @Test
    public void taiwanCodesTryListedThenOtc() {
        assertEquals(Arrays.asList("2330.TW", "2330.TWO"), Symbols.candidates("2330"));
        assertEquals(Arrays.asList("00878.TW", "00878.TWO"), Symbols.candidates(" 00878 "));
        assertEquals(Arrays.asList("006208.TW", "006208.TWO"), Symbols.candidates("006208"));
        assertEquals(Arrays.asList("2881A.TW", "2881A.TWO"), Symbols.candidates("2881a"));
        assertEquals(Collections.singletonList("6488.TWO"), Symbols.candidates("6488.two"));
        assertEquals(Collections.singletonList("2330.TW"), Symbols.candidates("2330.TW"));
    }

    @Test
    public void usTickersAndIndexes() {
        assertEquals(Collections.singletonList("AAPL"), Symbols.candidates("aapl"));
        assertEquals(Collections.singletonList("BRK-B"), Symbols.candidates("BRK.B"));
        assertEquals(Collections.singletonList("BRK-B"), Symbols.candidates("brk-b"));
        assertEquals(Collections.singletonList("^GSPC"), Symbols.candidates("^gspc"));
        assertEquals(Collections.singletonList("^TWII"), Symbols.candidates("^TWII"));
    }

    @Test
    public void rejectsGarbage() {
        for (String bad : new String[] {null, "", "   ", "12", "台積電", "AAPL; rm", "../x", "A B C D E F G H I J K L",
                "1234567890"}) {
            assertTrue(String.valueOf(bad), Symbols.candidates(bad).isEmpty());
        }
    }

    @Test
    public void displayAndMarket() {
        assertEquals("2330", Symbols.display("2330.TW"));
        assertEquals("6488", Symbols.display("6488.TWO"));
        assertEquals("AAPL", Symbols.display("AAPL"));
        assertEquals("上市", Symbols.market("2330.TW"));
        assertEquals("上櫃", Symbols.market("6488.TWO"));
        assertEquals("美股", Symbols.market("AAPL"));
        assertEquals("指數", Symbols.market("^GSPC"));
        assertTrue(Symbols.isTaiwan("6488.TWO"));
        assertFalse(Symbols.isTaiwan("AAPL"));
    }
}
