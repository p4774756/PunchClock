package com.example.server.bbs;

import java.util.ArrayList;
import java.util.List;

/**
 * 把終端機送來的字元流拆成按鍵（#1656）：方向鍵、PageUp/PageDown、Home/End 的 ESC 序列，
 * Enter（CR、LF、CR LF）、退格（BS／DEL）、Ctrl 組合鍵與一般文字。
 */
final class BbsKeys {

    enum Kind { CHAR, UP, DOWN, LEFT, RIGHT, PGUP, PGDN, HOME, END, ENTER, BACKSPACE, ESC, DELETE, TAB, CTRL }

    static final class Key {
        final Kind kind;
        /** CHAR 時是字元；CTRL 時是小寫字母（例如 Ctrl+P 為 'p'）。 */
        final int cp;

        Key(Kind kind, int cp) {
            this.kind = kind;
            this.cp = cp;
        }

        static Key of(Kind kind) {
            return new Key(kind, 0);
        }

        boolean isChar(char c) {
            return kind == Kind.CHAR && Character.toLowerCase(cp) == Character.toLowerCase(c);
        }

        boolean isCtrl(char c) {
            return kind == Kind.CTRL && cp == c;
        }

        @Override
        public String toString() {
            return kind == Kind.CHAR ? "CHAR(" + new String(Character.toChars(cp)) + ")"
                    : kind == Kind.CTRL ? "CTRL(" + (char) cp + ")" : kind.name();
        }
    }

    /** 上一段以 CR 結尾時，下一段開頭的 LF 要吃掉。 */
    private boolean lastWasCr;

    List<Key> feed(String s) {
        List<Key> out = new ArrayList<>();
        int n = s.length();
        int i = 0;
        while (i < n) {
            int cp = s.codePointAt(i);
            int len = Character.charCount(cp);
            boolean cr = false;
            if (cp == 0x1b) {
                i = escape(s, i, out);
                lastWasCr = false;
                continue;
            }
            if (cp == '\r') {
                out.add(Key.of(Kind.ENTER));
                cr = true;
            } else if (cp == '\n') {
                if (!lastWasCr) {
                    out.add(Key.of(Kind.ENTER));
                }
            } else if (cp == 0) {
                // CR NUL（telnet 風格）或雜訊：忽略
                if (lastWasCr) {
                    cr = true;
                }
            } else if (cp == 0x08 || cp == 0x7f) {
                out.add(Key.of(Kind.BACKSPACE));
            } else if (cp == '\t') {
                out.add(Key.of(Kind.TAB));
            } else if (cp < 0x20) {
                out.add(new Key(Kind.CTRL, 'a' + cp - 1));
            } else if (cp >= 0x80 && cp < 0xa0) {
                // C1 控制字元：忽略
            } else {
                out.add(new Key(Kind.CHAR, cp));
            }
            lastWasCr = cr;
            i += len;
        }
        return out;
    }

    /** 從 {@code s[i]}（ESC）開始解析，回傳下一個要讀的位置。 */
    private static int escape(String s, int i, List<Key> out) {
        int n = s.length();
        if (i + 1 >= n) {
            out.add(Key.of(Kind.ESC));
            return i + 1;
        }
        char c = s.charAt(i + 1);
        if (c == '[' || c == 'O') {
            int j = i + 2;
            StringBuilder params = new StringBuilder();
            while (j < n) {
                char d = s.charAt(j);
                if (d >= 0x40 && d <= 0x7e) {
                    break;
                }
                params.append(d);
                j++;
            }
            if (j >= n) {
                return n;
            }
            char fin = s.charAt(j);
            Kind k = null;
            switch (fin) {
                case 'A':
                    k = Kind.UP;
                    break;
                case 'B':
                    k = Kind.DOWN;
                    break;
                case 'C':
                    k = Kind.RIGHT;
                    break;
                case 'D':
                    k = Kind.LEFT;
                    break;
                case 'H':
                    k = Kind.HOME;
                    break;
                case 'F':
                    k = Kind.END;
                    break;
                case '~':
                    k = tilde(params.toString());
                    break;
                default:
                    break;
            }
            if (k != null) {
                out.add(Key.of(k));
            }
            return j + 1;
        }
        if (c == 0x1b) {
            out.add(Key.of(Kind.ESC));
            return i + 1;
        }
        // Alt+字元：當成一般字元
        return i + 1;
    }

    private static Kind tilde(String p) {
        String first = p.split(";", -1)[0];
        switch (first) {
            case "1":
            case "7":
                return Kind.HOME;
            case "4":
            case "8":
                return Kind.END;
            case "3":
                return Kind.DELETE;
            case "5":
                return Kind.PGUP;
            case "6":
                return Kind.PGDN;
            default:
                return null;
        }
    }
}
