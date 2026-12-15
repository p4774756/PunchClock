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
        BbsTestSupport.seed(store, "Ming", "小明");
    }

    private BbsSession compose(FakeSink sink) {
        BbsSession s = new BbsSession(store, () -> 1, new FakeAuth("pw"), "ip", sink, clock::get);
        s.start();
        s.onText(BbsTestSupport.loginKeys("Ming") + "\r" + CTRL_P + "標題\r");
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

    // ---- #1789 快選表選中項高對比 ----

    /** 與 SysHelper BBS 外掛 TerminalCanvas 相同的 16 色調色盤與粗體／反白規則。 */
    static final int[] PALETTE = {
            0x000000, 0x800000, 0x008000, 0x808000, 0x000080, 0x800080, 0x008080, 0xc0c0c0,
            0x808080, 0xff0000, 0x00ff00, 0xffff00, 0x0000ff, 0xff00ff, 0x00ffff, 0xffffff,
    };

    static double luminance(int rgb) {
        double[] c = new double[3];
        int[] sh = {16, 8, 0};
        for (int i = 0; i < 3; i++) {
            double v = ((rgb >> sh[i]) & 0xff) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /** 解析單一 SGR 參數串，回傳外掛實際畫出的 {前景, 背景}。 */
    static int[] rendered(String codes) {
        int fg = -1;
        int bg = -1;
        boolean bold = false;
        boolean reverse = false;
        for (String t : codes.split(";")) {
            int v = t.isEmpty() ? 0 : Integer.parseInt(t);
            if (v == 0) {
                fg = bg = -1;
                bold = reverse = false;
            } else if (v == 1) {
                bold = true;
            } else if (v == 7) {
                reverse = true;
            } else if (v >= 30 && v <= 37) {
                fg = v - 30;
            } else if (v >= 90 && v <= 97) {
                fg = v - 90 + 8;
            } else if (v >= 40 && v <= 47) {
                bg = v - 40;
            } else if (v >= 100 && v <= 107) {
                bg = v - 100 + 8;
            }
        }
        int f = fg < 0 ? 7 : fg;
        if (bold && f < 8) {
            f += 8;
        }
        int b = bg < 0 ? 0 : bg;
        return reverse ? new int[] {PALETTE[b], PALETTE[f]} : new int[] {PALETTE[f], PALETTE[b]};
    }

    /** 找出畫面上緊接在 text 前面的 SGR 參數。 */
    static String sgrBefore(String ansi, String text) {
        int at = ansi.indexOf(text);
        assertTrue("畫面上找不到 " + text, at > 0);
        int m = ansi.lastIndexOf('m', at);
        int esc = ansi.lastIndexOf("\u001b[", at);
        assertTrue("找不到 " + text + " 前面的色碼", esc >= 0 && m > esc);
        return ansi.substring(esc + 2, m);
    }

    static void assertHighContrast(String label, String codes) {
        int[] c = rendered(codes);
        double ratio = contrast(c[0], c[1]);
        assertTrue(label + " 色碼 " + codes + " 對比只有 " + Math.round(ratio * 100) / 100.0 + ":1", ratio >= 7.0);
    }

    @Test
    public void symbolPickerSelectionIsHighContrast() {
        // 舊配色 1;30;43 在外掛上是灰字配暗黃底，幾乎看不見
        int[] old = rendered("1;30;43");
        assertTrue(contrast(old[0], old[1]) < 1.5);
        FakeSink sink = new FakeSink();
        BbsSession s = compose(sink);
        int hidden = 0;
        int checked = 0;
        for (int c = 0; c < BbsSession.PICK_CATEGORIES.length; c++) {
            s.onText(CTRL_E);
            assertEquals(BbsSession.State.PICK_SYMBOL, s.state());
            // 類別會記住上次選擇，先回到第一類再往下切
            for (int i = 0; i < BbsSession.PICK_CATEGORIES.length; i++) {
                if (sink.lastText().contains("【" + BbsSession.PICK_CATEGORIES[0] + "】")) {
                    break;
                }
                s.onText(DOWN);
            }
            for (int i = 0; i < c; i++) {
                s.onText(DOWN);
            }
            assertTrue(sink.lastText(), sink.lastText().contains("【" + BbsSession.PICK_CATEGORIES[c] + "】"));
            String[] items = BbsSession.PICK_ITEMS[c];
            for (int step = 0; step < items.length + 1; step++) {
                int sel = step % items.length;
                String ansi = sink.last();
                assertFalse(ansi.contains("\u001b[1;30;43m"));
                String cell = ((sel % BbsSession.PICK_PAGE + 1) % 10) + "." + items[sel];
                if (!ansi.contains(cell)) {
                    // 這一頁放不下的尾端項目（既有行為，與配色無關）
                    hidden++;
                    s.onText(RIGHT);
                    continue;
                }
                String codes = sgrBefore(ansi, cell);
                assertEquals("第 " + c + " 類第 " + sel + " 項選中色碼", BbsSession.PICK_SELECTED, codes);
                assertHighContrast("符號快選選中項 " + cell, codes);
                checked++;
                // 同一頁其他項目維持亮白字
                int other = sel % BbsSession.PICK_PAGE == 0 ? sel + 1 : sel - (sel % BbsSession.PICK_PAGE);
                if (other < items.length) {
                    String oc = ((other % BbsSession.PICK_PAGE + 1) % 10) + "." + items[other];
                    assertEquals("1;37", sgrBefore(ansi, oc));
                }
                assertFits(sink);
                s.onText(RIGHT);
            }
            s.onText("\u001b");
            assertEquals(BbsSession.State.BODY, s.state());
        }
        assertTrue("應檢查到選中項", checked > 30);
        assertTrue("隱藏項目不應太多：" + hidden, hidden <= 6);
    }

    @Test
    public void colorPickerSelectionIsHighContrast() {
        int[] blueReverse = rendered("1;34;7");
        assertTrue("舊的藍色反白對比偏低", contrast(blueReverse[0], blueReverse[1]) < 3.0);
        FakeSink sink = new FakeSink();
        BbsSession s = compose(sink);
        s.onText(CTRL_C);
        assertEquals(BbsSession.State.PICK_COLOR, s.state());
        int n = BbsSession.PICK_COLORS.length;
        for (int step = 0; step < n; step++) {
            String ansi = sink.last();
            for (int i = 0; i < n; i++) {
                String key = i == n - 1 ? "0" : String.valueOf(i + 1);
                String label = key + "." + BbsSession.PICK_COLORS[i][0];
                String codes = sgrBefore(ansi, label);
                if (i == step) {
                    assertEquals("上色選單選中項 " + label, BbsSession.PICK_SELECTED, codes);
                    assertHighContrast("上色選單選中項 " + label, codes);
                } else {
                    String code = BbsSession.PICK_COLORS[i][1];
                    assertEquals(code.isEmpty() ? "0;37" : code, codes);
                }
            }
            assertFalse(ansi.contains(";7m"));
            assertFits(sink);
            s.onText(RIGHT);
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
