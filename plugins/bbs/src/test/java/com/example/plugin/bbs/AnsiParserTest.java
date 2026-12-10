package com.example.plugin.bbs;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AnsiParserTest {

    private final TerminalBuffer buf = new TerminalBuffer();
    private final List<byte[]> replies = new ArrayList<>();
    private final AnsiParser p = new AnsiParser(buf, replies::add);

    private void utf8(String s) {
        p.feed(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void cursorPositioningAndClear() {
        utf8("hello\u001b[3;10HX\u001b[1;1H\u001b[2Jfresh");
        assertEquals("fresh", buf.rowText(0).trim());
        assertEquals("", buf.rowText(2).trim());
        utf8("\u001b[5;3Habcdef\u001b[5;4H\u001b[K");
        assertEquals("  a", buf.rowText(4).replaceAll("\\s+$", ""));
        utf8("\u001b[6;1H123456\u001b[6;3H\u001b[1K");
        assertEquals("   456", buf.rowText(5).replaceAll("\\s+$", ""));
        utf8("\u001b[10;20H");
        assertEquals(19, buf.cursorX());
        assertEquals(9, buf.cursorY());
        utf8("\u001b[2A\u001b[5C");
        assertEquals(24, buf.cursorX());
        assertEquals(7, buf.cursorY());
    }

    @Test
    public void sgrColorsBoldReverseAndReset() {
        utf8("\u001b[1;31mR\u001b[0;32;44mG\u001b[7mV\u001b[mN\u001b[93;101mB");
        int r = buf.attrAt(0, 0);
        assertEquals(1, TerminalBuffer.fg(r));
        assertTrue((TerminalBuffer.flags(r) & TerminalBuffer.FLAG_BOLD) != 0);
        assertEquals(TerminalCanvas.PALETTE[9], TerminalCanvas.fgColor(r));
        int g = buf.attrAt(1, 0);
        assertEquals(2, TerminalBuffer.fg(g));
        assertEquals(4, TerminalBuffer.bg(g));
        assertEquals(0, TerminalBuffer.flags(g) & TerminalBuffer.FLAG_BOLD);
        int v = buf.attrAt(2, 0);
        assertEquals("反白：前景變背景色", TerminalCanvas.PALETTE[4], TerminalCanvas.fgColor(v));
        assertEquals(TerminalCanvas.PALETTE[2], TerminalCanvas.bgColor(v));
        int n = buf.attrAt(3, 0);
        assertEquals(TerminalBuffer.DEFAULT, TerminalBuffer.fg(n));
        assertEquals(TerminalCanvas.DEFAULT_FG, TerminalCanvas.fgColor(n));
        int b = buf.attrAt(4, 0);
        assertEquals(11, TerminalBuffer.fg(b));
        assertEquals(9, TerminalBuffer.bg(b));
    }

    @Test
    public void cjkTakesTwoCellsAndAlignsColumns() {
        utf8("中文ab※→\r\n12345678");
        assertEquals('中', buf.charAt(0, 0));
        assertEquals(TerminalBuffer.WIDE, buf.widthAt(0, 0));
        assertEquals(TerminalBuffer.TRAIL, buf.widthAt(1, 0));
        assertEquals('文', buf.charAt(2, 0));
        assertEquals('a', buf.charAt(4, 0));
        assertEquals('※', buf.charAt(6, 0));
        assertEquals('→', buf.charAt(8, 0));
        assertEquals(TerminalBuffer.WIDE, buf.widthAt(8, 0));
        assertEquals("中文ab※→", buf.rowText(0).trim());
        // 下一列的第 5 個字跟上一列的 a 對齊
        assertEquals('5', buf.charAt(4, 1));
    }

    @Test
    public void wideCharAtLastColumnWrapsAndDeferredWrap() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 79; i++) {
            sb.append('x');
        }
        utf8(sb + "中");
        assertEquals(' ', buf.charAt(79, 0));
        assertEquals('中', buf.charAt(0, 1));
        buf.reset();
        StringBuilder full = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            full.append('y');
        }
        utf8(full.toString());
        assertEquals("寫滿 80 欄先不換行", 0, buf.cursorY());
        utf8("\r\nz");
        assertEquals('z', buf.charAt(0, 1));
        assertEquals("沒有多跳一行", 1, buf.cursorY());
    }

    @Test
    public void overwritingHalfOfWideCharClearsOtherHalf() {
        utf8("中文\u001b[1;2Hx");
        assertEquals(' ', buf.charAt(0, 0));
        assertEquals(TerminalBuffer.NARROW, buf.widthAt(0, 0));
        assertEquals('x', buf.charAt(1, 0));
        assertEquals('文', buf.charAt(2, 0));
    }

    @Test
    public void utf8SplitAcrossChunks() {
        byte[] b = "測試".getBytes(StandardCharsets.UTF_8);
        p.feed(b, 0, 2);
        p.feed(b, 2, b.length - 2);
        assertEquals("測試", buf.rowText(0).trim());
    }

    @Test
    public void big5DecodingAndDoubleColorCharacters() throws Exception {
        p.setEncoding(AnsiParser.Encoding.BIG5);
        Charset big5 = AnsiParser.Encoding.BIG5.charset();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("批踢踢 ".getBytes(big5));
        byte[] han = "推".getBytes(big5);
        assertEquals(2, han.length);
        // 雙色字：前半紅、後半綠
        out.write("\u001b[1;31m".getBytes(StandardCharsets.US_ASCII));
        out.write(han[0]);
        out.write("\u001b[32m".getBytes(StandardCharsets.US_ASCII));
        out.write(han[1]);
        out.write("\u001b[m─".getBytes(big5));
        p.feed(out.toByteArray());
        assertEquals("批踢踢 推─", buf.rowText(0).trim());
        assertEquals('推', buf.charAt(7, 0));
        assertEquals(1, TerminalBuffer.fg(buf.attrAt(7, 0)));
        assertEquals(2, TerminalBuffer.fg(buf.attrAt(8, 0)));
        assertEquals(TerminalBuffer.WIDE, buf.widthAt(9, 0));
        // 拆成兩段送也能組起來
        buf.reset();
        byte[] two = "中文".getBytes(big5);
        p.feed(two, 0, 1);
        p.feed(two, 1, 3);
        assertEquals("中文", buf.rowText(0).trim());
    }

    @Test
    public void scrollRegionInsertDeleteAndReverseIndex() {
        for (int i = 1; i <= 24; i++) {
            utf8("\u001b[" + i + ";1H" + "L" + i);
        }
        utf8("\u001b[3;5r\u001b[5;1H\n");
        assertEquals("L4", buf.rowText(2).trim());
        assertEquals("L5", buf.rowText(3).trim());
        assertEquals("", buf.rowText(4).trim());
        assertEquals("捲動區外不動", "L6", buf.rowText(5).trim());
        assertEquals("L1", buf.rowText(0).trim());
        utf8("\u001b[3;1H\u001bM");
        assertEquals("", buf.rowText(2).trim());
        assertEquals("L4", buf.rowText(3).trim());
        utf8("\u001b[r\u001b[10;1H\u001b[2L");
        assertEquals("", buf.rowText(9).trim());
        assertEquals("L10", buf.rowText(11).trim());
        utf8("\u001b[3M");
        assertEquals("L11", buf.rowText(9).trim());
        utf8("\u001b[20;1Habcdef\u001b[20;2H\u001b[2P");
        assertEquals("adef", buf.rowText(19).trim());
        utf8("\u001b[2@");
        assertEquals("a  def", buf.rowText(19).trim());
    }

    @Test
    public void bellIsSilentAndCursorVisibilityAndDsr() {
        utf8("a\u0007b\u001b[?25l");
        assertEquals("ab", buf.rowText(0).trim());
        assertFalse(buf.cursorVisible());
        utf8("\u001b[?25h\u001b[6n");
        assertTrue(buf.cursorVisible());
        assertEquals(1, replies.size());
        assertArrayEquals("\u001b[1;3R".getBytes(StandardCharsets.US_ASCII), replies.get(0));
        utf8("\u001b]0;title\u0007c");
        assertEquals("abc", buf.rowText(0).trim());
    }

    @Test
    public void textFramesFeedDirectly() {
        p.setEncoding(AnsiParser.Encoding.BIG5);
        p.feedText("\u001b[1;33m自家站\u001b[m ok");
        assertEquals("自家站 ok", buf.rowText(0).trim());
        assertEquals(3, TerminalBuffer.fg(buf.attrAt(0, 0)));
    }
}
