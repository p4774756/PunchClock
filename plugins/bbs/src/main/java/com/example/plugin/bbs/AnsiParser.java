package com.example.plugin.bbs;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * VT100／ANSI 解析器（#1656）：把 BBS 送來的位元組（UTF-8 或 Big5）或文字寫進 {@link TerminalBuffer}。
 *
 * <p>處理游標移動、清除、捲動區、插入／刪除、SGR 顏色（16 色、高亮、反白、底線）。
 * Big5 模式支援 BBS 的「雙色字」：中文字的兩個位元組中間夾色碼時，左右兩半各用自己的顏色。
 * BEL（嗶聲）一律忽略——辦公室低調，完全靜音。
 */
final class AnsiParser {

    enum Encoding {
        UTF8("UTF-8"), BIG5("Big5");

        final String label;

        Encoding(String label) {
            this.label = label;
        }

        static Encoding parse(String s) {
            return s != null && s.trim().toLowerCase(java.util.Locale.ROOT).startsWith("big5") ? BIG5 : UTF8;
        }

        /** Big5 用微軟 950（Big5 超集合，符號較齊）；沒有就退回標準 Big5。 */
        Charset charset() {
            if (this == UTF8) {
                return StandardCharsets.UTF_8;
            }
            try {
                return Charset.forName("x-windows-950");
            } catch (RuntimeException e) {
                return Charset.forName("Big5");
            }
        }
    }

    private enum State { GROUND, ESC, CSI, OSC, OSC_ESC, CHARSET }

    private final TerminalBuffer buf;
    private final Consumer<byte[]> responder;
    private Encoding encoding = Encoding.UTF8;
    private CharsetDecoder big5;

    private State state = State.GROUND;
    private final StringBuilder params = new StringBuilder();
    private boolean privateMode;

    // UTF-8 組字
    private int utfNeed;
    private int utfCp;
    // Big5 組字
    private int lead = -1;
    private int leadAttr;

    // SGR 狀態
    private int fg = TerminalBuffer.DEFAULT;
    private int bg = TerminalBuffer.DEFAULT;
    private int flags;

    /**
     * @param responder 回應終端機查詢（例如游標位置 DSR）要送回去的位元組；可為 {@code null}
     */
    AnsiParser(TerminalBuffer buf, Consumer<byte[]> responder) {
        this.buf = buf;
        this.responder = responder;
    }

    Encoding encoding() {
        return encoding;
    }

    void setEncoding(Encoding e) {
        encoding = e == null ? Encoding.UTF8 : e;
        utfNeed = 0;
        lead = -1;
        big5 = null;
    }

    /** 收到二進位資料：依目前編碼解碼。 */
    void feed(byte[] data, int off, int len) {
        synchronized (buf) {
            for (int i = off; i < off + len; i++) {
                feedByte(data[i] & 0xff);
            }
        }
    }

    void feed(byte[] data) {
        feed(data, 0, data.length);
    }

    /** 收到文字（WebSocket 文字 frame）：已經是字元，不用再解碼。 */
    void feedText(String s) {
        synchronized (buf) {
            for (int i = 0; i < s.length(); ) {
                int cp = s.codePointAt(i);
                i += Character.charCount(cp);
                if (cp < 0x80) {
                    asciiOrControl(cp);
                } else if (state == State.GROUND) {
                    printable(cp, CellWidth.of(cp), buf.currentAttr());
                } else if (state == State.OSC) {
                    // OSC 標題文字：略過
                } else {
                    state = State.GROUND;
                }
            }
        }
    }

    private void feedByte(int b) {
        if (state != State.GROUND) {
            if (b < 0x80) {
                asciiOrControl(b);
            } else if (state != State.OSC) {
                state = State.GROUND;
            }
            return;
        }
        if (encoding == Encoding.BIG5) {
            big5Byte(b);
        } else {
            utf8Byte(b);
        }
    }

    private void utf8Byte(int b) {
        if (utfNeed > 0) {
            if ((b & 0xc0) == 0x80) {
                utfCp = (utfCp << 6) | (b & 0x3f);
                if (--utfNeed == 0) {
                    int cp = utfCp;
                    if (cp > 0x10ffff || (cp >= 0xd800 && cp <= 0xdfff)) {
                        cp = 0xfffd;
                    }
                    printable(cp, CellWidth.of(cp), buf.currentAttr());
                }
                return;
            }
            utfNeed = 0;
            printable(0xfffd, 1, buf.currentAttr());
        }
        if (b < 0x80) {
            asciiOrControl(b);
        } else if (b >= 0xc2 && b <= 0xdf) {
            utfNeed = 1;
            utfCp = b & 0x1f;
        } else if (b >= 0xe0 && b <= 0xef) {
            utfNeed = 2;
            utfCp = b & 0x0f;
        } else if (b >= 0xf0 && b <= 0xf4) {
            utfNeed = 3;
            utfCp = b & 0x07;
        } else {
            printable(0xfffd, 1, buf.currentAttr());
        }
    }

    private void big5Byte(int b) {
        if (lead >= 0 && b == 0x1b) {
            // 雙色字：中文字兩個位元組中間夾色碼，先處理色碼，留著前半個字等後半
            state = State.ESC;
            return;
        }
        if (lead >= 0) {
            int l = lead;
            lead = -1;
            if ((b >= 0x40 && b <= 0x7e) || (b >= 0xa1 && b <= 0xfe)) {
                int cp = decodeBig5(l, b);
                printable(cp, 2, leadAttr);
                return;
            }
            printable('?', 1, leadAttr);
        }
        if (b < 0x80) {
            asciiOrControl(b);
        } else if (b >= 0x81 && b <= 0xfe) {
            lead = b;
            leadAttr = buf.currentAttr();
        } else {
            printable('?', 1, buf.currentAttr());
        }
    }

    private int decodeBig5(int l, int t) {
        if (big5 == null) {
            big5 = encoding.charset().newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
        }
        big5.reset();
        CharBuffer out = CharBuffer.allocate(4);
        CoderResult r = big5.decode(ByteBuffer.wrap(new byte[] {(byte) l, (byte) t}), out, true);
        out.flip();
        if (r.isError() || out.remaining() == 0) {
            return 0xff1f; // 全形問號，維持兩格寬
        }
        return Character.codePointAt(out, 0);
    }

    private void printable(int cp, int w, int leftAttr) {
        if (w == 0) {
            return;
        }
        buf.put(cp, Math.max(1, Math.min(2, w)), leftAttr);
    }

    private void asciiOrControl(int b) {
        switch (state) {
            case GROUND:
                ground(b);
                break;
            case ESC:
                escape(b);
                break;
            case CSI:
                csi(b);
                break;
            case OSC:
                if (b == 0x07) {
                    state = State.GROUND;
                } else if (b == 0x1b) {
                    state = State.OSC_ESC;
                }
                break;
            case OSC_ESC:
                state = b == '\\' ? State.GROUND : State.OSC;
                break;
            case CHARSET:
                state = State.GROUND;
                break;
            default:
                state = State.GROUND;
        }
    }

    private void ground(int b) {
        switch (b) {
            case 0x07: // BEL：靜音
                return;
            case 0x08:
                buf.backspace();
                return;
            case 0x09:
                buf.tab();
                return;
            case 0x0a:
            case 0x0b:
            case 0x0c:
                buf.lineFeed();
                return;
            case 0x0d:
                buf.carriageReturn();
                return;
            case 0x1b:
                state = State.ESC;
                return;
            default:
                if (b >= 0x20 && b < 0x7f) {
                    buf.put(b, 1);
                }
        }
    }

    private void escape(int b) {
        state = State.GROUND;
        switch (b) {
            case '[':
                state = State.CSI;
                params.setLength(0);
                privateMode = false;
                break;
            case ']':
                state = State.OSC;
                break;
            case '(':
            case ')':
            case '*':
            case '+':
                state = State.CHARSET;
                break;
            case '7':
                buf.saveCursor();
                break;
            case '8':
                buf.restoreCursor();
                syncSgrFromBuffer();
                break;
            case 'D':
                buf.lineFeed();
                break;
            case 'E':
                buf.carriageReturn();
                buf.lineFeed();
                break;
            case 'M':
                buf.reverseIndex();
                break;
            case 'c':
                resetSgr();
                buf.reset();
                break;
            case 0x1b:
                state = State.ESC;
                break;
            default:
                break;
        }
    }

    private void csi(int b) {
        if (b == 0x1b) {
            state = State.ESC;
            return;
        }
        if (b < 0x20) {
            ground(b); // CSI 中夾控制字元：照樣執行
            if (state == State.GROUND) {
                state = State.CSI;
            }
            return;
        }
        if (b >= 0x30 && b <= 0x3f) {
            if (b == '?' || b == '>' || b == '<' || b == '=') {
                privateMode = true;
            } else if (params.length() < 64) {
                params.append((char) b);
            }
            return;
        }
        if (b >= 0x20 && b <= 0x2f) {
            return; // 中間字元：忽略
        }
        state = State.GROUND;
        dispatch((char) b, parseParams());
    }

    private int[] parseParams() {
        if (params.length() == 0) {
            return new int[0];
        }
        String[] parts = params.toString().split(";", -1);
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            int v = 0;
            for (int k = 0; k < p.length(); k++) {
                char c = p.charAt(k);
                if (c >= '0' && c <= '9') {
                    v = Math.min(9999, v * 10 + (c - '0'));
                }
            }
            out[i] = p.isEmpty() ? -1 : v;
        }
        return out;
    }

    private static int arg(int[] p, int i, int def) {
        return i < p.length && p[i] > 0 ? p[i] : def;
    }

    private static int arg0(int[] p, int i) {
        return i < p.length && p[i] >= 0 ? p[i] : 0;
    }

    private void dispatch(char fin, int[] p) {
        if (privateMode) {
            if ((fin == 'h' || fin == 'l') && p.length > 0) {
                for (int v : p) {
                    if (v == 25) {
                        buf.setCursorVisible(fin == 'h');
                    }
                }
            }
            return;
        }
        switch (fin) {
            case 'A':
                buf.moveBy(0, -arg(p, 0, 1));
                break;
            case 'B':
            case 'e':
                buf.moveBy(0, arg(p, 0, 1));
                break;
            case 'C':
            case 'a':
                buf.moveBy(arg(p, 0, 1), 0);
                break;
            case 'D':
                buf.moveBy(-arg(p, 0, 1), 0);
                break;
            case 'E':
                buf.moveBy(0, arg(p, 0, 1));
                buf.carriageReturn();
                break;
            case 'F':
                buf.moveBy(0, -arg(p, 0, 1));
                buf.carriageReturn();
                break;
            case 'G':
            case '`':
                buf.setColumn(arg(p, 0, 1) - 1);
                break;
            case 'd':
                buf.setRow(arg(p, 0, 1) - 1);
                break;
            case 'H':
            case 'f':
                buf.moveTo(arg(p, 1, 1) - 1, arg(p, 0, 1) - 1);
                break;
            case 'J':
                buf.eraseDisplay(arg0(p, 0));
                break;
            case 'K':
                buf.eraseLine(arg0(p, 0));
                break;
            case 'L':
                buf.insertLines(arg(p, 0, 1));
                break;
            case 'M':
                buf.deleteLines(arg(p, 0, 1));
                break;
            case '@':
                buf.insertChars(arg(p, 0, 1));
                break;
            case 'P':
                buf.deleteChars(arg(p, 0, 1));
                break;
            case 'X':
                buf.eraseChars(arg(p, 0, 1));
                break;
            case 'S':
                buf.scrollUp(arg(p, 0, 1));
                break;
            case 'T':
                buf.scrollDown(arg(p, 0, 1));
                break;
            case 'r':
                buf.setScrollRegion(arg(p, 0, 1) - 1, arg(p, 1, buf.rows) - 1);
                break;
            case 's':
                buf.saveCursor();
                break;
            case 'u':
                buf.restoreCursor();
                syncSgrFromBuffer();
                break;
            case 'm':
                sgr(p);
                break;
            case 'n':
                if (arg0(p, 0) == 6 && responder != null) {
                    String r = "\u001b[" + (buf.cursorY() + 1) + ";" + (buf.cursorX() + 1) + "R";
                    responder.accept(r.getBytes(StandardCharsets.US_ASCII));
                } else if (arg0(p, 0) == 5 && responder != null) {
                    responder.accept("\u001b[0n".getBytes(StandardCharsets.US_ASCII));
                }
                break;
            default:
                break;
        }
    }

    private void sgr(int[] p) {
        if (p.length == 0) {
            resetSgr();
            return;
        }
        for (int i = 0; i < p.length; i++) {
            int v = p[i] < 0 ? 0 : p[i];
            if (v == 0) {
                fg = TerminalBuffer.DEFAULT;
                bg = TerminalBuffer.DEFAULT;
                flags = 0;
            } else if (v == 1) {
                flags |= TerminalBuffer.FLAG_BOLD;
            } else if (v == 2 || v == 22) {
                flags &= ~TerminalBuffer.FLAG_BOLD;
            } else if (v == 4) {
                flags |= TerminalBuffer.FLAG_UNDERLINE;
            } else if (v == 24) {
                flags &= ~TerminalBuffer.FLAG_UNDERLINE;
            } else if (v == 5 || v == 6) {
                flags |= TerminalBuffer.FLAG_BLINK;
            } else if (v == 25) {
                flags &= ~TerminalBuffer.FLAG_BLINK;
            } else if (v == 7) {
                flags |= TerminalBuffer.FLAG_REVERSE;
            } else if (v == 27) {
                flags &= ~TerminalBuffer.FLAG_REVERSE;
            } else if (v >= 30 && v <= 37) {
                fg = v - 30;
            } else if (v == 39) {
                fg = TerminalBuffer.DEFAULT;
            } else if (v >= 40 && v <= 47) {
                bg = v - 40;
            } else if (v == 49) {
                bg = TerminalBuffer.DEFAULT;
            } else if (v >= 90 && v <= 97) {
                fg = v - 90 + 8;
            } else if (v >= 100 && v <= 107) {
                bg = v - 100 + 8;
            } else if ((v == 38 || v == 48) && i + 1 < p.length) {
                // 256 色／真彩：只接受前 16 色，其餘略過參數
                if (p[i + 1] == 5 && i + 2 < p.length) {
                    int n = p[i + 2];
                    if (n >= 0 && n < 16) {
                        if (v == 38) {
                            fg = n;
                        } else {
                            bg = n;
                        }
                    }
                    i += 2;
                } else if (p[i + 1] == 2) {
                    i += 4;
                }
            }
        }
        buf.setAttr(TerminalBuffer.attr(fg, bg, flags));
    }

    private void resetSgr() {
        fg = TerminalBuffer.DEFAULT;
        bg = TerminalBuffer.DEFAULT;
        flags = 0;
        buf.setAttr(TerminalBuffer.attr(fg, bg, flags));
    }

    private void syncSgrFromBuffer() {
        int a = buf.currentAttr();
        fg = TerminalBuffer.fg(a);
        bg = TerminalBuffer.bg(a);
        flags = TerminalBuffer.flags(a);
    }
}
