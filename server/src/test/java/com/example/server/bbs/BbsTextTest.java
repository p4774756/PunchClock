package com.example.server.bbs;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class BbsTextTest {

    @Test
    public void cjkAndAmbiguousSymbolsAreTwoCells() {
        assertEquals(1, BbsText.width('A'));
        assertEquals(2, BbsText.width('中'));
        assertEquals(2, BbsText.width('─'));
        assertEquals(2, BbsText.width('※'));
        assertEquals(2, BbsText.width('→'));
        assertEquals(2, BbsText.width('★'));
        assertEquals(2, BbsText.width('，'));
        assertEquals(0, BbsText.width(0x1b));
        assertEquals(9, BbsText.width("Hi 你好嗎"));
    }

    /** 跟 SysHelper BBS 外掛的 CellWidthTest 同一個指紋：兩邊字寬規則一致，畫面才會對齊。 */
    @Test
    public void widthFingerprintMatchesPlugin() {
        long h = 1125899906842597L;
        for (int cp = 0; cp <= 0x3ffff; cp++) {
            h = 31 * h + BbsText.width(cp);
        }
        assertEquals(3989380536162557798L, h);
    }

    @Test
    public void truncatePadAndWrapCountCells() {
        assertEquals("你好", BbsText.truncate("你好嗎", 5));
        assertEquals("你好 ", BbsText.pad("你好嗎", 5));
        assertEquals("  ab", BbsText.padLeft("ab", 4));
        List<String> lines = BbsText.wrap("一二三四五", 4);
        assertEquals(List.of("一二", "三四", "五"), lines);
        assertEquals(List.of("a", "", "b"), BbsText.wrap("a\n\nb", 10));
    }

    @Test
    public void cleanStripsEscapesAndBidiOverrides() {
        String dirty = "hi\u001b[31mred\u0007\u202e!\r";
        String clean = BbsText.clean(dirty, false);
        assertFalse(clean.contains("\u001b"));
        assertFalse(clean.contains("\u202e"));
        assertEquals("hi[31mred!", clean);
        assertEquals("a\nb", BbsText.clean("a\nb", true));
        assertEquals("ab", BbsText.clean("a\nb", false));
    }
}
