package com.example.server.bbs;

/**
 * BBS 畫面的字寬工具（#1656）：80×24 終端機上中文、全形符號與框線字各佔 2 格。
 *
 * <p>歧義寬度字（─│※★→ 等）一律當 2 格，跟 Big5 時代的 BBS 習慣一致；SysHelper BBS 外掛的
 * {@code CellWidth} 用同一份規則，畫面才對得齊（兩邊各有測試）。
 */
public final class BbsText {

    private BbsText() {
    }

    /** 一個字元佔幾格：控制字元 0、全形 2、其他 1。 */
    public static int width(int cp) {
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

    /** 字串（不含 ANSI 色碼）佔幾格。 */
    public static int width(String s) {
        if (s == null) {
            return 0;
        }
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            w += width(cp);
            i += Character.charCount(cp);
        }
        return w;
    }

    /** 截到最多 {@code max} 格（全形字放不下就整個字不放）。 */
    public static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int cw = width(cp);
            if (w + cw > max) {
                break;
            }
            sb.appendCodePoint(cp);
            w += cw;
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    /** 截到 {@code max} 格後用空白補滿到剛好 {@code max} 格。 */
    public static String pad(String s, int max) {
        String t = truncate(s, max);
        StringBuilder sb = new StringBuilder(t);
        for (int w = width(t); w < max; w++) {
            sb.append(' ');
        }
        return sb.toString();
    }

    /** 靠右對齊到 {@code max} 格。 */
    public static String padLeft(String s, int max) {
        String t = truncate(s, max);
        StringBuilder sb = new StringBuilder();
        for (int w = width(t); w < max; w++) {
            sb.append(' ');
        }
        return sb.append(t).toString();
    }

    /** 依格數折行（不處理色碼）；空行保留。 */
    public static java.util.List<String> wrap(String text, int max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String[] lines = (text == null ? "" : text).split("\n", -1);
        for (String line : lines) {
            if (line.isEmpty()) {
                out.add("");
                continue;
            }
            StringBuilder sb = new StringBuilder();
            int w = 0;
            for (int i = 0; i < line.length(); ) {
                int cp = line.codePointAt(i);
                int cw = width(cp);
                if (w + cw > max) {
                    out.add(sb.toString());
                    sb.setLength(0);
                    w = 0;
                }
                sb.appendCodePoint(cp);
                w += cw;
                i += Character.charCount(cp);
            }
            out.add(sb.toString());
        }
        return out;
    }

    /**
     * 使用者輸入的文字只留可見字元：去掉 ESC 等控制字元（不讓人塞 ANSI 色碼進別人畫面）、
     * 雙向文字覆寫符號與落單的代理字元。保留換行（{@code keepNewline} 時）。
     */
    public static String clean(String s, boolean keepNewline) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n' && keepNewline) {
                sb.append('\n');
                continue;
            }
            if (allowed(cp)) {
                sb.appendCodePoint(cp);
            }
        }
        return sb.toString();
    }

    static boolean allowed(int cp) {
        if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) {
            return false;
        }
        if ((cp >= 0x202a && cp <= 0x202e) || (cp >= 0x2066 && cp <= 0x2069) || cp == 0x200e || cp == 0x200f) {
            return false;
        }
        if (cp >= 0xd800 && cp <= 0xdfff) {
            return false;
        }
        return cp != 0xfeff;
    }
}
