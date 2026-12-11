package com.example.plugin.bbs;

import org.junit.Test;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.KeyEvent;
import java.awt.font.TextHitInfo;
import java.awt.im.InputMethodRequests;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1678 中文輸入法：確認的字才送出、組字中只預覽、選字窗位置貼齊游標、依站台編碼送出。 */
public class TerminalCanvasImeTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static InputMethodEvent ime(TerminalCanvas c, String text, int committed) {
        return new InputMethodEvent(c, InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                text == null ? null : new AttributedString(text.isEmpty() ? " " : text).getIterator(),
                text == null || text.isEmpty() ? 0 : committed, null, null);
    }

    private static void fire(TerminalCanvas c, InputMethodEvent e) {
        for (InputMethodListener l : c.getInputMethodListeners()) {
            l.inputMethodTextChanged(e);
        }
    }

    @Test
    public void composedTextIsPreviewOnlyAndCommittedTextIsSent() {
        TerminalBuffer buf = new TerminalBuffer();
        List<String> sent = new ArrayList<>();
        List<byte[]> raw = new ArrayList<>();
        TerminalCanvas c = new TerminalCanvas(buf, raw::add, sent::add);
        InputMethodEvent composing = ime(c, "ㄓㄢˋ", 0);
        fire(c, composing);
        assertTrue(composing.isConsumed());
        assertTrue(c.isComposing());
        assertEquals("ㄓㄢˋ", c.composedText());
        assertTrue("組字中的注音不可送出", sent.isEmpty());

        // 組字中按 Enter／方向鍵交給輸入法，不送控制碼
        KeyEvent enter = new KeyEvent(c, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_ENTER, '\n');
        for (java.awt.event.KeyListener k : c.getKeyListeners()) {
            k.keyPressed(enter);
        }
        KeyEvent typed = new KeyEvent(c, KeyEvent.KEY_TYPED, 0L, 0, KeyEvent.VK_UNDEFINED, 'ㄓ');
        for (java.awt.event.KeyListener k : c.getKeyListeners()) {
            k.keyTyped(typed);
        }
        assertTrue(raw.isEmpty());
        assertTrue(sent.isEmpty());

        // 選字確認：整段送出一次，預覽清掉
        InputMethodEvent commit = ime(c, "站", 1);
        fire(c, commit);
        assertTrue(commit.isConsumed());
        assertEquals(1, sent.size());
        assertEquals("站", sent.get(0));
        assertFalse(c.isComposing());

        // 一部分確認、一部分還在組字
        fire(c, ime(c, "中ㄨㄣˊ", 1));
        assertEquals("中", sent.get(1));
        assertEquals("ㄨㄣˊ", c.composedText());

        // 取消組字：清空預覽，不送任何東西
        fire(c, ime(c, null, 0));
        assertFalse(c.isComposing());
        assertEquals(2, sent.size());

        // 沒在組字時，一般按鍵照舊
        for (java.awt.event.KeyListener k : c.getKeyListeners()) {
            k.keyPressed(new KeyEvent(c, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_ENTER, '\n'));
        }
        assertEquals(1, raw.size());
    }

    @Test
    public void committedTextUsesSiteEncoding() throws Exception {
        for (AnsiParser.Encoding enc : AnsiParser.Encoding.values()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            TerminalCanvas c = new TerminalCanvas(new TerminalBuffer(), b -> { },
                    t -> out.writeBytes(KeyEncoder.encode(t, enc)));
            fire(c, ime(c, "中文", 2));
            assertArrayEquals(enc.name(), "中文".getBytes(enc.charset()), out.toByteArray());
        }
    }

    @Test
    public void textLocationFollowsTerminalCursor() {
        TerminalBuffer buf = new TerminalBuffer();
        AnsiParser p = new AnsiParser(buf, null);
        p.feed("\u001b[5;11H".getBytes(StandardCharsets.US_ASCII)); // 第 5 列、第 11 欄（0 起算 4、10）
        TerminalCanvas c = new TerminalCanvas(buf, b -> { }, t -> { });
        c.setSize(800, 480);
        InputMethodRequests req = c.getInputMethodRequests();
        assertNotNull(req);
        int cw = c.cellWidth();
        int ch = c.cellHeight();
        int ox = (800 - cw * 80) / 2;
        int oy = (480 - ch * 24) / 2;
        Rectangle r = req.getTextLocation(TextHitInfo.leading(0));
        assertEquals(new Rectangle(ox + 10 * cw, oy + 4 * ch, cw, ch), r);
        fire(c, ime(c, "ㄓㄢ", 0));
        Rectangle after = req.getTextLocation(TextHitInfo.leading(2));
        assertEquals(ox + 14 * cw, after.x); // 注音是全形，各佔兩格
        assertEquals(0, req.getCommittedTextLength());
    }

    @Test
    public void composedTextIsDrawnAtCursor() {
        TerminalBuffer buf = new TerminalBuffer();
        TerminalCanvas c = new TerminalCanvas(buf, b -> { }, t -> { });
        c.setSize(800, 480);
        c.setConnected(true);
        fire(c, ime(c, "ㄓㄢˋ", 0));
        BufferedImage img = new BufferedImage(800, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        int cw = c.cellWidth();
        int ch = c.cellHeight();
        int ox = (800 - cw * 80) / 2;
        int oy = (480 - ch * 24) / 2;
        // 預覽底色（淺黃）蓋在游標格，底線為黑
        assertEquals(0xffffe0, img.getRGB(ox + 1, oy + 1) & 0xffffff);
        assertEquals(0x000000, img.getRGB(ox + 1, oy + ch - 2) & 0xffffff);
        assertNotEquals(0xffffe0, img.getRGB(ox + cw * 7, oy + 1) & 0xffffff);
        c.setConnected(false);
        assertFalse(c.isComposing());
    }
}
