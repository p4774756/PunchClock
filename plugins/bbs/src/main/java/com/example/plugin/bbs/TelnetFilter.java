package com.example.plugin.bbs;

import java.io.ByteArrayOutputStream;

/**
 * Telnet 協商（#1656）：從資料流拿掉 IAC 指令並產生回覆。終端機類型回 VT100、視窗大小回 80×24；
 * 接受對方 ECHO／SGA／BINARY，其他選項一律婉拒。
 */
final class TelnetFilter {

    static final int IAC = 255;
    static final int DONT = 254;
    static final int DO = 253;
    static final int WONT = 252;
    static final int WILL = 251;
    static final int SB = 250;
    static final int NOP = 241;
    static final int SE = 240;
    static final int BINARY = 0;
    static final int ECHO = 1;
    static final int SGA = 3;
    static final int TTYPE = 24;
    static final int NAWS = 31;

    private enum St { DATA, IAC, OPT, SB, SB_IAC }

    private St st = St.DATA;
    private int verb;
    private final ByteArrayOutputStream sb = new ByteArrayOutputStream();
    private final boolean[] answeredDo = new boolean[256];
    private final boolean[] answeredWill = new boolean[256];

    /** 過濾一段資料：回傳給終端機的資料，要回給伺服器的協商寫進 {@code reply}。 */
    byte[] filter(byte[] in, int off, int len, ByteArrayOutputStream reply) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(len);
        for (int i = off; i < off + len; i++) {
            int b = in[i] & 0xff;
            switch (st) {
                case DATA:
                    if (b == IAC) {
                        st = St.IAC;
                    } else {
                        out.write(b);
                    }
                    break;
                case IAC:
                    if (b == IAC) {
                        out.write(IAC);
                        st = St.DATA;
                    } else if (b == DO || b == DONT || b == WILL || b == WONT) {
                        verb = b;
                        st = St.OPT;
                    } else if (b == SB) {
                        sb.reset();
                        st = St.SB;
                    } else {
                        st = St.DATA;
                    }
                    break;
                case OPT:
                    negotiate(verb, b, reply);
                    st = St.DATA;
                    break;
                case SB:
                    if (b == IAC) {
                        st = St.SB_IAC;
                    } else if (sb.size() < 64) {
                        sb.write(b);
                    }
                    break;
                case SB_IAC:
                    if (b == SE) {
                        subnegotiation(sb.toByteArray(), reply);
                        st = St.DATA;
                    } else {
                        if (b == IAC && sb.size() < 64) {
                            sb.write(IAC);
                        }
                        st = St.SB;
                    }
                    break;
                default:
                    st = St.DATA;
            }
        }
        return out.toByteArray();
    }

    private void negotiate(int v, int opt, ByteArrayOutputStream reply) {
        if (v == DO) {
            if (answeredDo[opt]) {
                return;
            }
            answeredDo[opt] = true;
            if (opt == TTYPE || opt == NAWS || opt == SGA || opt == BINARY) {
                write(reply, IAC, WILL, opt);
                if (opt == NAWS) {
                    write(reply, IAC, SB, NAWS, 0, TerminalBuffer.COLS, 0, TerminalBuffer.ROWS, IAC, SE);
                }
            } else {
                write(reply, IAC, WONT, opt);
            }
        } else if (v == WILL) {
            if (answeredWill[opt]) {
                return;
            }
            answeredWill[opt] = true;
            if (opt == ECHO || opt == SGA || opt == BINARY) {
                write(reply, IAC, DO, opt);
            } else {
                write(reply, IAC, DONT, opt);
            }
        }
        // WONT／DONT：不回，避免互相回覆打轉
    }

    private static void subnegotiation(byte[] data, ByteArrayOutputStream reply) {
        if (data.length >= 2 && (data[0] & 0xff) == TTYPE && data[1] == 1) {
            write(reply, IAC, SB, TTYPE, 0);
            byte[] name = "VT100".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            reply.write(name, 0, name.length);
            write(reply, IAC, SE);
        }
    }

    /** 送出的資料裡 0xFF 要寫兩次。 */
    static byte[] escape(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 4);
        for (byte b : data) {
            out.write(b);
            if ((b & 0xff) == IAC) {
                out.write(IAC);
            }
        }
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, int... bytes) {
        for (int b : bytes) {
            out.write(b);
        }
    }
}
