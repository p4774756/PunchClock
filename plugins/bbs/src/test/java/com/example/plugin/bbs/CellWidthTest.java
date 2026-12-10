package com.example.plugin.bbs;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 字寬規則要跟伺服器 BbsText 一模一樣，畫面才會對齊（兩邊用同一個指紋鎖住）。 */
public class CellWidthTest {

    /** 0～0x3FFFF 每個字的寬度做出的指紋；伺服器端 BbsTextTest 有同一個數字。 */
    static final long FINGERPRINT = 3989380536162557798L;

    @Test
    public void samples() {
        assertEquals(1, CellWidth.of('a'));
        assertEquals(2, CellWidth.of('中'));
        assertEquals(2, CellWidth.of('─'));
        assertEquals(2, CellWidth.of('★'));
        assertEquals(2, CellWidth.of('→'));
        assertEquals(2, CellWidth.of('　'));
        assertEquals(0, CellWidth.of(0x07));
    }

    @Test
    public void fingerprintMatchesServer() {
        assertEquals(FINGERPRINT, fingerprint());
    }

    static long fingerprint() {
        long h = 1125899906842597L;
        for (int cp = 0; cp <= 0x3ffff; cp++) {
            h = 31 * h + CellWidth.of(cp);
        }
        return h;
    }
}
