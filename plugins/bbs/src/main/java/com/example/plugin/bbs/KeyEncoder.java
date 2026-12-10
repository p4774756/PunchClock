package com.example.plugin.bbs;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 按鍵轉成送給 BBS 的位元組（#1656）：方向鍵、PageUp/PageDown、Home/End、Enter、退格、Esc、Ctrl+A～Z，
 * 一般文字（含中文輸入法送出的字）依目前編碼（UTF-8／Big5）編碼。
 */
final class KeyEncoder {

    static final byte[] UP = esc("[A");
    static final byte[] DOWN = esc("[B");
    static final byte[] RIGHT = esc("[C");
    static final byte[] LEFT = esc("[D");
    static final byte[] HOME = esc("[1~");
    static final byte[] INSERT = esc("[2~");
    static final byte[] DELETE = esc("[3~");
    static final byte[] END = esc("[4~");
    static final byte[] PAGE_UP = esc("[5~");
    static final byte[] PAGE_DOWN = esc("[6~");
    static final byte[] ENTER = {'\r'};
    static final byte[] BACKSPACE = {0x08};
    static final byte[] ESCAPE = {0x1b};
    static final byte[] TAB = {'\t'};

    private KeyEncoder() {
    }

    private static byte[] esc(String s) {
        return ("\u001b" + s).getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * {@code keyPressed} 階段的特殊鍵；回傳 {@code null} 代表不是特殊鍵（交給 {@code keyTyped} 處理文字）。
     */
    static byte[] pressed(int keyCode, int modifiers) {
        boolean ctrl = (modifiers & InputEvent.CTRL_DOWN_MASK) != 0;
        boolean alt = (modifiers & InputEvent.ALT_DOWN_MASK) != 0;
        boolean meta = (modifiers & InputEvent.META_DOWN_MASK) != 0;
        switch (keyCode) {
            case KeyEvent.VK_UP:
            case KeyEvent.VK_KP_UP:
                return UP;
            case KeyEvent.VK_DOWN:
            case KeyEvent.VK_KP_DOWN:
                return DOWN;
            case KeyEvent.VK_LEFT:
            case KeyEvent.VK_KP_LEFT:
                return LEFT;
            case KeyEvent.VK_RIGHT:
            case KeyEvent.VK_KP_RIGHT:
                return RIGHT;
            case KeyEvent.VK_PAGE_UP:
                return PAGE_UP;
            case KeyEvent.VK_PAGE_DOWN:
                return PAGE_DOWN;
            case KeyEvent.VK_HOME:
                return HOME;
            case KeyEvent.VK_END:
                return END;
            case KeyEvent.VK_INSERT:
                return INSERT;
            case KeyEvent.VK_DELETE:
                return DELETE;
            case KeyEvent.VK_ENTER:
                return ENTER;
            case KeyEvent.VK_BACK_SPACE:
                return BACKSPACE;
            case KeyEvent.VK_ESCAPE:
                return ESCAPE;
            case KeyEvent.VK_TAB:
                return TAB;
            default:
                break;
        }
        if (ctrl && !alt && !meta && keyCode >= KeyEvent.VK_A && keyCode <= KeyEvent.VK_Z) {
            return new byte[] {(byte) (keyCode - KeyEvent.VK_A + 1)};
        }
        if (ctrl && !alt && !meta && keyCode == KeyEvent.VK_OPEN_BRACKET) {
            return ESCAPE;
        }
        return null;
    }

    /** {@code keyTyped} 的文字：控制字元與 Ctrl 組合（已在 pressed 處理）不送。 */
    static boolean isTypedText(char c, int modifiers) {
        boolean ctrl = (modifiers & InputEvent.CTRL_DOWN_MASK) != 0;
        boolean alt = (modifiers & InputEvent.ALT_DOWN_MASK) != 0;
        boolean meta = (modifiers & InputEvent.META_DOWN_MASK) != 0;
        if (c == KeyEvent.CHAR_UNDEFINED || c < 0x20 || c == 0x7f) {
            return false;
        }
        if (meta) {
            return false;
        }
        // AltGr（Ctrl+Alt）在部分鍵盤是輸入符號，照送
        return !ctrl || alt;
    }

    /** 文字依編碼轉位元組；Big5 沒有的字送「?」。換行一律送 CR。 */
    static byte[] encode(String text, AnsiParser.Encoding enc) {
        String t = text.replace("\r\n", "\r").replace('\n', '\r');
        CharsetEncoder e = enc.charset().newEncoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        try {
            ByteBuffer b = e.encode(CharBuffer.wrap(t));
            byte[] out = new byte[b.remaining()];
            b.get(out);
            return out;
        } catch (java.nio.charset.CharacterCodingException ex) {
            return t.getBytes(StandardCharsets.US_ASCII);
        }
    }
}
