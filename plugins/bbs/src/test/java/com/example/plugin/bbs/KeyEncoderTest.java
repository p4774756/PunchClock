package com.example.plugin.bbs;

import org.junit.Test;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KeyEncoderTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    @Test
    public void specialKeys() {
        assertArrayEquals(b("\u001b[A"), KeyEncoder.pressed(KeyEvent.VK_UP, 0));
        assertArrayEquals(b("\u001b[B"), KeyEncoder.pressed(KeyEvent.VK_DOWN, 0));
        assertArrayEquals(b("\u001b[C"), KeyEncoder.pressed(KeyEvent.VK_RIGHT, 0));
        assertArrayEquals(b("\u001b[D"), KeyEncoder.pressed(KeyEvent.VK_LEFT, 0));
        assertArrayEquals(b("\u001b[5~"), KeyEncoder.pressed(KeyEvent.VK_PAGE_UP, 0));
        assertArrayEquals(b("\u001b[6~"), KeyEncoder.pressed(KeyEvent.VK_PAGE_DOWN, 0));
        assertArrayEquals(b("\u001b[1~"), KeyEncoder.pressed(KeyEvent.VK_HOME, 0));
        assertArrayEquals(b("\u001b[4~"), KeyEncoder.pressed(KeyEvent.VK_END, 0));
        assertArrayEquals(b("\r"), KeyEncoder.pressed(KeyEvent.VK_ENTER, 0));
        assertArrayEquals(b("\u0008"), KeyEncoder.pressed(KeyEvent.VK_BACK_SPACE, 0));
        assertArrayEquals(b("\u001b"), KeyEncoder.pressed(KeyEvent.VK_ESCAPE, 0));
        assertNull("一般字母交給 keyTyped", KeyEncoder.pressed(KeyEvent.VK_A, 0));
    }

    @Test
    public void ctrlLetters() {
        assertArrayEquals(new byte[] {0x10}, KeyEncoder.pressed(KeyEvent.VK_P, InputEvent.CTRL_DOWN_MASK));
        assertArrayEquals(new byte[] {0x18}, KeyEncoder.pressed(KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK));
        assertArrayEquals(new byte[] {0x01}, KeyEncoder.pressed(KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK));
        assertArrayEquals(new byte[] {0x1a}, KeyEncoder.pressed(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK));
        assertNull(KeyEncoder.pressed(KeyEvent.VK_P, InputEvent.META_DOWN_MASK));
    }

    @Test
    public void typedTextFilters() {
        assertTrue(KeyEncoder.isTypedText('a', 0));
        assertTrue(KeyEncoder.isTypedText('中', 0));
        assertFalse(KeyEncoder.isTypedText('\u0010', InputEvent.CTRL_DOWN_MASK));
        assertFalse(KeyEncoder.isTypedText('p', InputEvent.CTRL_DOWN_MASK));
        assertTrue("AltGr 符號", KeyEncoder.isTypedText('@', InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK));
        assertFalse(KeyEncoder.isTypedText('\b', 0));
        assertFalse(KeyEncoder.isTypedText('v', InputEvent.META_DOWN_MASK));
    }

    @Test
    public void encodesTextPerEncoding() throws Exception {
        assertArrayEquals("中文".getBytes(StandardCharsets.UTF_8), KeyEncoder.encode("中文", AnsiParser.Encoding.UTF8));
        byte[] big5 = KeyEncoder.encode("中文", AnsiParser.Encoding.BIG5);
        assertArrayEquals(new byte[] {(byte) 0xa4, (byte) 0xa4, (byte) 0xa4, (byte) 0xe5}, big5);
        assertArrayEquals(b("a\rb\rc"), KeyEncoder.encode("a\r\nb\nc", AnsiParser.Encoding.UTF8));
        assertArrayEquals("Big5 沒有的字送問號", b("?"), KeyEncoder.encode("😀", AnsiParser.Encoding.BIG5));
    }
}
