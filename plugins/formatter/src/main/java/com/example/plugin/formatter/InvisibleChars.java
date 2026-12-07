package com.example.plugin.formatter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 隱藏字元的「顯示模型」（#1456）：輸入文字＋各開關，輸出要在畫面上標出的位置與種類。
 * 純邏輯、只讀文字，不會改動原始內容，也不依賴 Swing，方便單元測試；
 * 實際繪製由 {@link InvisibleTextArea} 依這份清單疊在文字上。
 */
final class InvisibleChars {

    enum Kind {
        /** 單獨的 \n。 */
        LF,
        /** \r\n（Windows 換行），與單獨 \n 混用時看得出差別。 */
        CRLF,
        /** 單獨的 \r。 */
        CR,
        TAB,
        /** 一般空白。 */
        SPACE,
        /** 行尾多餘的空白（另外標色）。 */
        TRAILING_SPACE,
        /** 全形空白、NBSP、零寬字元與其他常見空白。 */
        SPECIAL
    }

    /** 特殊空白的細分，畫面上用不同顏色的色塊。 */
    enum Special {
        NONE, FULLWIDTH, NBSP, ZERO_WIDTH, OTHER_SPACE
    }

    /** 四個可獨立開關的顯示選項，預設全關。 */
    static final class Options {
        final boolean newline;
        final boolean tab;
        final boolean space;
        final boolean special;

        Options() {
            this(false, false, false, false);
        }

        Options(boolean newline, boolean tab, boolean space, boolean special) {
            this.newline = newline;
            this.tab = tab;
            this.space = space;
            this.special = special;
        }

        boolean any() {
            return newline || tab || space || special;
        }

        Options withNewline(boolean on) {
            return new Options(on, tab, space, special);
        }

        Options withTab(boolean on) {
            return new Options(newline, on, space, special);
        }

        Options withSpace(boolean on) {
            return new Options(newline, tab, on, special);
        }

        Options withSpecial(boolean on) {
            return new Options(newline, tab, space, on);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Options)) {
                return false;
            }
            Options other = (Options) o;
            return newline == other.newline && tab == other.tab && space == other.space && special == other.special;
        }

        @Override
        public int hashCode() {
            return (newline ? 1 : 0) | (tab ? 2 : 0) | (space ? 4 : 0) | (special ? 8 : 0);
        }
    }

    /** 一個要標出的位置：[start, start+length) 是原文裡的字元範圍。 */
    static final class Mark {
        final int start;
        final int length;
        final Kind kind;
        final Special special;

        Mark(int start, int length, Kind kind, Special special) {
            this.start = start;
            this.length = length;
            this.kind = kind;
            this.special = special;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Mark)) {
                return false;
            }
            Mark m = (Mark) o;
            return start == m.start && length == m.length && kind == m.kind && special == m.special;
        }

        @Override
        public int hashCode() {
            return start * 31 + length * 7 + kind.hashCode() + special.hashCode();
        }

        @Override
        public String toString() {
            return kind + "@" + start + (length == 1 ? "" : "+" + length)
                    + (special == Special.NONE ? "" : "(" + special + ")");
        }
    }

    private InvisibleChars() {
    }

    static List<Mark> marks(CharSequence text, Options options) {
        return marks(text, 0, text == null ? 0 : text.length(), options);
    }

    /**
     * 掃描 [from, to) 範圍。回傳的 start 一律是整份文字裡的絕對位置。
     * 行尾空白以「行尾」判斷；為了讓只掃一段（例如畫面看得到的幾行）也正確，
     * 請讓 from 對齊行首、to 對齊行尾（或文字結尾）。
     */
    static List<Mark> marks(CharSequence text, int from, int to, Options options) {
        if (text == null || options == null || !options.any()) {
            return Collections.emptyList();
        }
        int end = Math.min(to, text.length());
        List<Mark> out = new ArrayList<>();
        for (int i = Math.max(0, from); i < end; i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    if (options.newline) {
                        out.add(new Mark(i, 2, Kind.CRLF, Special.NONE));
                    }
                    i++;
                } else if (options.newline) {
                    out.add(new Mark(i, 1, Kind.CR, Special.NONE));
                }
            } else if (c == '\n') {
                if (options.newline) {
                    out.add(new Mark(i, 1, Kind.LF, Special.NONE));
                }
            } else if (c == '\t') {
                if (options.tab) {
                    out.add(new Mark(i, 1, Kind.TAB, Special.NONE));
                }
            } else if (c == ' ') {
                if (options.space) {
                    out.add(new Mark(i, 1, trailing(text, i) ? Kind.TRAILING_SPACE : Kind.SPACE, Special.NONE));
                }
            } else if (options.special) {
                Special s = specialOf(c);
                if (s != Special.NONE) {
                    out.add(new Mark(i, 1, Kind.SPECIAL, s));
                }
            }
        }
        return out;
    }

    /** 這個空白之後直到行尾（\n、\r 或文字結尾）都只有空白／Tab。 */
    private static boolean trailing(CharSequence text, int index) {
        for (int j = index + 1; j < text.length(); j++) {
            char c = text.charAt(j);
            if (c == '\n' || c == '\r') {
                return true;
            }
            if (c != ' ' && c != '\t') {
                return false;
            }
        }
        return true;
    }

    static Special specialOf(char c) {
        switch (c) {
            case '\u3000':
                return Special.FULLWIDTH;
            case '\u00A0':
                return Special.NBSP;
            case '\u200B':
            case '\u200C':
            case '\u200D':
            case '\uFEFF':
            case '\u2060':
                return Special.ZERO_WIDTH;
            case '\u1680':
            case '\u180E':
            case '\u202F':
            case '\u205F':
                return Special.OTHER_SPACE;
            default:
                return c >= '\u2000' && c <= '\u200A' ? Special.OTHER_SPACE : Special.NONE;
        }
    }
}
