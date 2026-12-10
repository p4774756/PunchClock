package com.example.plugin.bbs;

/**
 * 終端機的字寬（#1656）：中文、全形符號與框線字各佔 2 格。歧義寬度字（─│※★→ 等）一律當 2 格，
 * 跟 Big5 時代的 BBS 一致；伺服器端 {@code BbsText} 用同一份規則（兩邊都有測試鎖住）。
 */
final class CellWidth {

    private CellWidth() {
    }

    /** 一個字元佔幾格：控制字元 0、全形 2、其他 1。 */
    static int of(int cp) {
        if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) {
            return 0;
        }
        return isWide(cp) ? 2 : 1;
    }

    static boolean isWide(int cp) {
        if (cp < 0xa7) {
            return false;
        }
        return cp == 0xa7 || cp == 0xb0 || cp == 0xb1 || cp == 0xd7 || cp == 0xf7
                || (cp >= 0x1100 && cp <= 0x115f)
                || (cp >= 0x2010 && cp <= 0x2027)
                || (cp >= 0x2030 && cp <= 0x203e)
                || cp == 0x2103 || cp == 0x2105 || cp == 0x2116 || cp == 0x2121
                || (cp >= 0x2160 && cp <= 0x217f)
                || (cp >= 0x2190 && cp <= 0x22ff)
                || (cp >= 0x2460 && cp <= 0x27bf)
                || (cp >= 0x2e80 && cp <= 0x303e)
                || (cp >= 0x3041 && cp <= 0x33ff)
                || (cp >= 0x3400 && cp <= 0x4dbf)
                || (cp >= 0x4e00 && cp <= 0x9fff)
                || (cp >= 0xa000 && cp <= 0xa4cf)
                || (cp >= 0xac00 && cp <= 0xd7a3)
                || (cp >= 0xf900 && cp <= 0xfaff)
                || (cp >= 0xfe10 && cp <= 0xfe19)
                || (cp >= 0xfe30 && cp <= 0xfe6f)
                || (cp >= 0xff00 && cp <= 0xff60)
                || (cp >= 0xffe0 && cp <= 0xffe6)
                || (cp >= 0x1f300 && cp <= 0x1f64f)
                || (cp >= 0x1f900 && cp <= 0x1f9ff)
                || (cp >= 0x20000 && cp <= 0x3fffd);
    }

}
