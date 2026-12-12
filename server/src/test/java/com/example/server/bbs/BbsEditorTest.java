package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1773：編輯器游標、快選表、安全色碼。 */
public class BbsEditorTest {

    static final String UP = "\u001b[A";
    static final String DOWN = "\u001b[B";
    static final String RIGHT = "\u001b[C";
    static final String LEFT = "\u001b[D";
    static final String HOME = "\u001b[H";
    static final String END = "\u001b[F";
    static final String DEL = "\u001b[3~";
    static final String CTRL_C = "\u0003";
    static final String CTRL_E = "\u0005";
    static final String CTRL_P = "\u0010";
    static final String CTRL_X = "\u0018";
    static final String CTRL_Y = "\u0019";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();
    private BbsStore store;

    @Before
    public void setUp() throws Exception {
        store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        store.registerAccount("Ming", "小明", "setup");
    }

    private BbsSession compose(FakeSink sink) {
        BbsSession s = new BbsSession(store, () -> 1, new FakeAuth("pw"), "ip", sink, clock::get);
        s.start();
        s.onText("Ming\r\r" + CTRL_P + "標題\r");
        assertEquals(BbsSession.State.BODY, s.state());
        return s;
    }

    static void assertFits(FakeSink sink) {
        for (String row : sink.lastRows()) {
            assertTrue(row, BbsText.width(row) <= BbsSession.COLS);
        }
        for (String row : BbsTestSupport.rows(sink.last())) {
            assertTrue(row, BbsText.width(row) <= BbsSession.COLS);
        }
    }

    @Test
    public void cursorMovesAndEditsInsideCjkText() {
        BbsEditor e = new BbsEditor(78, 10, 4000);
        e.insert("你好世界");
        assertEquals(8, e.cursorColumn());
        e.left();
        e.left();
        assertEquals(4, e.cursorColumn());
        e.insert("大");
        assertEquals("你好大世界", e.text());
        e.backspace();
        e.delete();
        assertEquals("你好界", e.text());
        e.home();
        e.insert("A");
        e.end();
        e.insert("Z");
        assertEquals("A你好界Z", e.text());
        e.home();
        e.right();
        e.right();
        e.newline();
        assertEquals("A你\n好界Z", e.text());
        e.up();
        assertEquals(0, e.row);
        e.end();
        e.down();
        assertEquals(1, e.row);
        assertEquals("游標停在不超過原欄位的全形字邊界", 2, e.cursorColumn());
        e.home();
        e.backspace();
        assertEquals("A你好界Z", e.text());
        e.deleteLine();
        assertEquals("", e.text());
    }

    @Test
    public void colorCodesAreZeroWidthAndAtomic() {
        BbsEditor e = new BbsEditor(10, 5, 4000);
        e.insert("ab");
        e.insert("\u001b[1;31m");
        e.insert("紅字");
        assertEquals(6, e.cursorColumn());
        assertEquals("ab\u001b[1;31m紅字", e.text());
        e.home();
        e.right();
        e.right();
        e.delete();
        assertEquals("游標跳過色碼刪字，色碼保留", "ab\u001b[1;31m字", e.text());
        e.end();
        e.newline();
        e.insert("續");
        assertEquals("換行延續顏色", "ab\u001b[1;31m字\n\u001b[1;31m續", e.text());
        e.insert("\u001b[2J\u001b[5;5H");
        assertFalse(e.text().contains("2J"));
        assertFalse(e.text().contains("5H"));
    }

    @Test
    public void lineWidthLimitWrapsAtEndAndRefusesInMiddle() {
        BbsEditor e = new BbsEditor(6, 5, 4000);
        e.insert("一二三四");
        assertEquals("一二三\n四", e.text());
        e.up();
        e.home();
        assertEquals("這一行已滿，請按 Enter 換行", e.insert("X"));
    }

    @Test
    public void sanitizeAllowsOnlySafeSgr() {
        String in = "\u001b[1;31m紅\u001b[m\u001b[2J\u001b[10;1H\u001b]0;title\u0007\u001b[38;5;1mX\u001b[0;44m藍底\n下";
        String out = BbsText.sanitizeAnsi(in, true);
        assertEquals("\u001b[1;31m紅\u001b[m0;titleX\u001b[0;44m藍底\n下", out);
        assertEquals(6, BbsText.visibleWidth("\u001b[1;31m紅\u001b[m色ab"));
        assertEquals("\u001b[31m一", BbsText.truncateAnsi("\u001b[31m一二", 3));
        assertEquals(java.util.List.of("\u001b[31m一二", "\u001b[31m三"), BbsText.wrapAnsi("\u001b[31m一二三", 4));
    }

    @Test
    public void ctrlCColorsTextAndReadViewRendersIt() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = compose(sink);
        s.onText(CTRL_C);
        assertEquals(BbsSession.State.PICK_COLOR, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("文字上色"));
        assertTrue(sink.lastText(), sink.lastText().contains("7.亮白"));
        assertFits(sink);
        s.onText("1");
        assertEquals(BbsSession.State.BODY, s.state());
        s.onText("重點" + CTRL_C + "0" + "普通");
        assertTrue(sink.last(), sink.last().contains("\u001b[1;31m重點\u001b[m普通"));
        s.onText(CTRL_X);
        assertEquals(BbsSession.State.POSTS, s.state());
        assertEquals("\u001b[1;31m重點\u001b[m普通", store.post("Talk", 1).body);
        s.onText("\r");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.last().contains("\u001b[1;31m重點\u001b[m普通"));
        assertFits(sink);
    }

    @Test
    public void ctrlEInsertsKaomojiAtCursor() {
        FakeSink sink = new FakeSink();
        BbsSession s = compose(sink);
        s.onText("ab" + LEFT + CTRL_E);
        assertEquals(BbsSession.State.PICK_SYMBOL, s.state());
        String text = sink.lastText();
        assertTrue(text, text.contains("【顏文字】"));
        assertTrue(text, text.contains("1.XD"));
        assertTrue(text, text.contains("4.(´・ω・｀)"));
        assertFits(sink);
        s.onText("2");
        assertEquals(BbsSession.State.BODY, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("aQAQb"));
        s.onText(CTRL_E + DOWN);
        assertTrue(sink.lastText().contains("【符號】"));
        assertFits(sink);
        s.onText(RIGHT + "\r");
        assertTrue(sink.lastText(), sink.lastText().contains("aQAQ☆b"));
        s.onText(CTRL_E + DOWN);
        assertTrue(sink.lastText().contains("【表情】"));
        assertFits(sink);
        s.onText("\u001b");
        assertEquals(BbsSession.State.BODY, s.state());
        // 每一頁、每一類都不超過 80 欄
        for (int c = 0; c < BbsSession.PICK_CATEGORIES.length; c++) {
            s.onText(CTRL_E);
            for (int i = 0; i < c; i++) {
                s.onText(DOWN);
            }
            for (int i = 0; i < 30; i++) {
                s.onText(RIGHT);
                assertFits(sink);
            }
            s.onText("\u001b");
        }
    }

    @Test
    public void arrowKeysHomeEndDeleteAndCtrlYInComposer() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = compose(sink);
        s.onText("第一行\r第二行" + UP + END + "!" + DOWN + HOME + DEL + "2" + CTRL_Y);
        assertTrue(sink.lastText(), sink.lastText().contains("第一行!"));
        assertFalse(sink.lastText(), sink.lastText().contains("2二行"));
        s.onText(END + "\r尾巴" + CTRL_X);
        assertEquals("第一行!\n尾巴", store.post("Talk", 1).body);
        assertNull(null);
    }
}
