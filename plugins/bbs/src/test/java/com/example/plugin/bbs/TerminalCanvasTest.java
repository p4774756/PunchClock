package com.example.plugin.bbs;

import org.junit.Test;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 畫面：框線字畫成連續的線、方塊字填滿、雙色字左右兩半不同色。 */
public class TerminalCanvasTest {

    private static BufferedImage render(TerminalCanvas c) {
        c.setSize(800, 480);
        c.setConnected(true);
        BufferedImage img = new BufferedImage(800, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        return img;
    }

    @Test
    public void boxDrawingLinesAreContinuousAcrossCells() {
        TerminalBuffer buf = new TerminalBuffer();
        AnsiParser p = new AnsiParser(buf, null);
        p.feed("\u001b[1;37m────────\u001b[2;1H█".getBytes(StandardCharsets.UTF_8));
        TerminalCanvas c = new TerminalCanvas(buf, b -> { }, t -> { });
        BufferedImage img = render(c);
        int cw = c.cellWidth();
        int ch = c.cellHeight();
        int ox = (800 - cw * 80) / 2;
        int oy = (480 - ch * 24) / 2;
        int y = oy + ch / 2;
        for (int x = ox + 1; x < ox + cw * 16 - 1; x++) {
            assertNotEquals("第 " + x + " 點斷掉", 0, img.getRGB(x, y) & 0xffffff);
        }
        // 全形方塊填滿兩格
        assertEquals(0xffffff & TerminalCanvas.PALETTE[15].getRGB(), img.getRGB(ox + 1, oy + ch + 1) & 0xffffff);
        assertEquals(0xffffff & TerminalCanvas.PALETTE[15].getRGB(), img.getRGB(ox + cw * 2 - 2, oy + ch * 2 - 2) & 0xffffff);
        assertNotNull(TerminalCanvas.boxArms('┼'));
        assertNull(TerminalCanvas.boxArms('a'));
    }

    @Test
    public void doubleColorCharacterUsesTwoColors() throws Exception {
        TerminalBuffer buf = new TerminalBuffer();
        AnsiParser p = new AnsiParser(buf, null);
        p.setEncoding(AnsiParser.Encoding.BIG5);
        byte[] han = "█".getBytes(AnsiParser.Encoding.BIG5.charset());
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write("\u001b[1;31m".getBytes(StandardCharsets.US_ASCII));
        out.write(han[0]);
        out.write("\u001b[1;32m".getBytes(StandardCharsets.US_ASCII));
        out.write(han[1]);
        p.feed(out.toByteArray());
        TerminalCanvas c = new TerminalCanvas(buf, b -> { }, t -> { });
        BufferedImage img = render(c);
        int cw = c.cellWidth();
        int ch = c.cellHeight();
        int ox = (800 - cw * 80) / 2;
        int oy = (480 - ch * 24) / 2;
        assertEquals("左半紅", 0xff0000, img.getRGB(ox + cw / 2, oy + ch / 2) & 0xffffff);
        assertEquals("右半綠", 0x00ff00, img.getRGB(ox + cw + cw / 2, oy + ch / 2) & 0xffffff);
    }
}
