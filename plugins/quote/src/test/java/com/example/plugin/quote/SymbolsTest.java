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
        assertEquals(java.util.Arrays.asList("AAPL", "AAPL-USD"), Symbols.candidates("aapl"));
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

    @Test
    public void japanAndKoreaNeedSuffix() {
        assertEquals(Collections.singletonList("7203.T"), Symbols.candidates("7203.t"));
        assertEquals(Collections.singletonList("130A.T"), Symbols.candidates("130a.T"));
        assertEquals(Collections.singletonList("005930.KS"), Symbols.candidates("005930.ks"));
        assertEquals(Collections.singletonList("247540.KQ"), Symbols.candidates(" 247540.KQ "));
        assertEquals(Collections.singletonList("^N225"), Symbols.candidates("^n225"));
        assertEquals(Collections.singletonList("^KS11"), Symbols.candidates("^KS11"));
        // 不帶後綴的數字仍是台股優先
        assertEquals(Arrays.asList("2327.TW", "2327.TWO"), Symbols.candidates("2327"));
        assertEquals(Arrays.asList("005930.TW", "005930.TWO"), Symbols.candidates("005930"));
        for (String bad : new String[] {"72031.T", "720.T", "05930.KS", "0059300.KQ", "005930.KX", "130A.KS"}) {
            assertTrue(bad, Symbols.candidates(bad).isEmpty());
        }
    }

    @Test
    public void japanAndKoreaDisplayKeepsSuffix() {
        assertEquals("2327.T", Symbols.display("2327.T"));
        assertEquals("2327", Symbols.display("2327.TW"));
        assertEquals("005930.KS", Symbols.display("005930.KS"));
        assertEquals("247540.KQ", Symbols.display("247540.KQ"));
        assertEquals("日股", Symbols.market("7203.T"));
        assertEquals("日股", Symbols.market("130A.T"));
        assertEquals("韓股", Symbols.market("005930.KS"));
        assertEquals("韓股", Symbols.market("247540.KQ"));
        assertEquals("指數", Symbols.market("^N225"));
        assertFalse(Symbols.isTaiwan("7203.T"));
        assertTrue(Symbols.isJapanOrKorea("247540.KQ"));
        assertFalse(Symbols.isJapanOrKorea("2330.TW"));
        assertFalse(Symbols.isJapanOrKorea("AAPL"));
    }
}
