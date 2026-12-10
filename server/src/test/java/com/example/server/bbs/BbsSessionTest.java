package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BbsSessionTest {

    static final String UP = "\u001b[A";
    static final String DOWN = "\u001b[B";
    static final String RIGHT = "\u001b[C";
    static final String LEFT = "\u001b[D";
    static final String CTRL_P = "\u0010";
    static final String CTRL_X = "\u0018";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();
    private BbsStore store;
    private FakeAuth auth;

    @Before
    public void setUp() throws Exception {
        store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        auth = new FakeAuth("s3cret");
    }

    private BbsSession session(FakeSink sink, String source) {
        BbsSession s = new BbsSession(store, () -> 3, auth, source, sink, clock::get);
        s.start();
        return s;
    }

    @Test
    public void welcomeShowsLogoOnlineCountAndPrompt() {
        FakeSink sink = new FakeSink();
        session(sink, "ip");
        String text = sink.lastText();
        assertTrue(text, text.contains("歡迎光臨 像素小站 BBS"));
        assertTrue(text, text.contains("目前線上 3 人"));
        assertTrue(text, text.contains("看板 4 個"));
        assertTrue(text, text.contains("請輸入暱稱"));
        assertTrue(text, text.contains("|_|   |_/_/\\_\\___|_|"));
        assertTrue("有 ANSI 色碼", sink.last().contains("\u001b[1;36m"));
        assertTrue("輸入時顯示游標", sink.last().endsWith("\u001b[?25h"));
    }

    @Test
    public void guestEntersWithNicknameAndReservedNamesAreRejected() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("站長\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText().contains("保留給站方"));
        s.onText("\r");
        assertTrue(sink.lastText().contains("請輸入暱稱"));
        s.onText("小明\r");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertEquals("小明", s.nickname());
        assertFalse(s.isAdmin());
        String text = sink.lastText();
        assertTrue(text, text.contains("【看板列表】"));
        assertTrue(text, text.contains("Talk"));
        assertTrue(text, text.contains("閒聊"));
        assertTrue(text, text.contains("Body"));
        assertTrue(text, text.contains("運動推拿"));
        assertTrue(text, text.contains("線上 3 人"));
        assertFalse("訪客看不到站長功能", text.contains("(a)新增看板"));
    }

    @Test
    public void adminLoginUsesPasswordAndLocksAfterFailures() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("admin\r");
        assertEquals(BbsSession.State.PASSWORD, s.state());
        s.onText("wrong\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText().contains("密碼錯誤"));
        assertFalse("密碼不回顯", sink.last().contains("wrong"));
        s.onText("admin\rs3cret\r");
        assertTrue(s.isAdmin());
        assertEquals("站長", s.nickname());
        assertTrue(sink.lastText().contains("(a)新增看板"));

        FakeSink sink2 = new FakeSink();
        BbsSession s2 = session(sink2, "ip2");
        // 第一個連線已經錯 1 次（假的鎖定規則：同來源累計 3 次就鎖）
        s2.onText("admin\rx\r");
        s2.onText("admin\ry\r");
        s2.onText("admin\r");
        assertEquals(BbsSession.State.NICK, s2.state());
        assertTrue(sink2.lastText(), sink2.lastText().contains("登入失敗次數過多"));
    }

    @Test
    public void postReadPushBooArrowAndReply() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("小明\r");
        s.onText("\r"); // 進 Talk
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText().contains("本看板目前還沒有文章"));
        s.onText(CTRL_P);
        assertEquals(BbsSession.State.TITLE, s.state());
        s.onText("哈囉大家\r");
        assertEquals(BbsSession.State.BODY, s.state());
        s.onText("第一行\r第二行 https://example.com/a\r");
        s.onText(CTRL_X);
        assertEquals(BbsSession.State.POSTS, s.state());
        String list = sink.lastText();
        assertTrue(list, list.contains("□ 哈囉大家"));
        assertTrue(list, list.contains("小明"));
        assertTrue(list, list.contains("發文成功"));

        s.onText(RIGHT);
        assertEquals(BbsSession.State.READ, s.state());
        String read = sink.lastText();
        assertTrue(read, read.contains("作者  小明"));
        assertTrue(read, read.contains("標題  哈囉大家"));
        assertTrue(read, read.contains("第二行 https://example.com/a"));
        assertTrue(read, read.contains("※ 發信站: 像素小站 BBS"));

        s.onText("X");
        assertEquals(BbsSession.State.PUSH_TYPE, s.state());
        assertTrue(sink.lastText().contains("1.值得推薦 2.給它噓聲 3.只加→註解"));
        s.onText("1");
        s.onText("好文\r");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("推 小明: 好文"));
        assertTrue("推文是綠色", sink.last().contains("\u001b[1;32m推 "));

        s.onText("x2太快了\r");
        assertTrue("冷卻中", sink.lastText().contains("推文太頻繁"));
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.onText("x2不同意\r");
        assertTrue(sink.lastText(), sink.lastText().contains("噓 小明: 不同意"));
        assertTrue("噓文是紅色", sink.last().contains("\u001b[1;31m噓 "));
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.onText("x3補充一下\r");
        assertTrue(sink.lastText(), sink.lastText().contains("→ 小明: 補充一下"));
        assertTrue("→ 是灰色", sink.last().contains("\u001b[1;30m→ "));
        assertEquals(0, store.post("Talk", 1).score());

        s.onText("r");
        assertEquals(BbsSession.State.TITLE, s.state());
        assertTrue(sink.lastText().contains("Re: 哈囉大家"));
        s.onText("\r");
        assertTrue(sink.lastText(), sink.lastText().contains("※ 引述《小明》之銘言："));
        assertTrue(sink.lastText(), sink.lastText().contains(": 第一行"));
        s.onText("同意" + CTRL_X);
        assertTrue("冷卻中不能回文", sink.lastText().contains("發文太頻繁"));
        clock.advance(BbsStore.POST_GAP_MS);
        s.onText(CTRL_X);
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("R: 哈囉大家"));
        assertEquals(2, store.posts("Talk").size());

        s.onText(LEFT);
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertTrue(sink.lastText().contains("【看板列表】"));
    }

    @Test
    public void listBadgesShowScoreLikeClassicBbs() {
        assertEquals("  ", BbsSession.badge(0));
        assertEquals(" 5", BbsTestSupport.rows(BbsSession.badge(5))[0]);
        assertEquals("42", BbsTestSupport.rows(BbsSession.badge(42))[0]);
        assertEquals("爆", BbsTestSupport.rows(BbsSession.badge(100))[0]);
        assertEquals("X2", BbsTestSupport.rows(BbsSession.badge(-25))[0]);
        assertEquals("XX", BbsTestSupport.rows(BbsSession.badge(-100))[0]);
    }

    @Test
    public void adminCanPinDeleteAndAddBoardsGuestCannot() throws Exception {
        store.addPost("Dev", "a", "第一篇", "內容", "x1");
        store.addPost("Dev", "b", "第二篇", "內容", "x2");
        FakeSink guestSink = new FakeSink();
        BbsSession guest = session(guestSink, "g");
        guest.onText("訪客\r" + DOWN + "\r");
        assertEquals(BbsSession.State.POSTS, guest.state());
        guest.onText("d");
        guest.onText("t");
        assertEquals(BbsSession.State.POSTS, guest.state());
        assertEquals(2, store.posts("Dev").size());
        assertFalse(store.posts("Dev").get(0).pinned);

        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "a");
        s.onText("admin\rs3cret\r" + DOWN + "\r");
        assertTrue(sink.lastText().contains("(d)刪文 (t)置頂"));
        s.onText(UP + "t");
        assertTrue(store.post("Dev", 1).pinned);
        assertTrue(sink.lastText(), sink.lastText().contains("★"));
        s.onText(DOWN + "d");
        assertTrue(sink.lastText().contains("確定要刪除這篇文章嗎"));
        s.onText("n");
        assertEquals(2, store.posts("Dev").size());
        s.onText("dy");
        assertEquals(1, store.posts("Dev").size());
        assertNull(store.post("Dev", 2));
        assertTrue(sink.lastText().contains("已刪除文章"));

        s.onText(LEFT + "a");
        s.onText("Music\r音樂\r聽歌分享\r");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("Music"));
        assertTrue(sink.lastText().contains("已新增看板 Music"));
        assertEquals(5, store.boards().size());
        s.onText("e\u0008\u0008欣賞\r好歌推薦\r");
        assertEquals("欣賞", store.board("Music").title);
        assertEquals("聽歌分享好歌推薦", store.board("Music").description);
    }

    @Test
    public void leavingClosesConnectionWithGoodbye() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("小明\r" + LEFT);
        assertTrue(sink.lastText().contains("確定要離開"));
        s.onText("n");
        assertEquals(BbsSession.State.BOARDS, s.state());
        s.onText("qy");
        assertTrue(sink.closed);
        assertTrue(sink.lastText(), sink.lastText().contains("謝謝光臨"));
        int frames = sink.frames.size();
        s.onText("x");
        assertEquals("離站後不再輸出", frames, sink.frames.size());
    }

    @Test
    public void binaryFramesSplitInsideUtf8CharsAreJoined() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        byte[] all = "測試員\r".getBytes(StandardCharsets.UTF_8);
        s.onBytes(Arrays.copyOfRange(all, 0, 4));
        s.onBytes(Arrays.copyOfRange(all, 4, all.length));
        assertEquals("測試員", s.nickname());
    }

    @Test
    public void escapeSequencesAndCrLfVariants() {
        BbsKeys keys = new BbsKeys();
        assertEquals("[UP, DOWN, RIGHT, LEFT, PGUP, PGDN, HOME, END]",
                keys.feed("\u001b[A\u001bOB\u001b[C\u001b[D\u001b[5~\u001b[6~\u001b[1~\u001b[4~").toString());
        assertEquals("[ENTER, ENTER, ENTER]", keys.feed("\r\n\n\r").toString());
        assertEquals("拆成兩段的 CR LF 只算一次 Enter", "[]", keys.feed("\n").toString());
        assertEquals("[BACKSPACE, BACKSPACE, CTRL(p), CTRL(x), ESC]", keys.feed("\u0008\u007f\u0010\u0018\u001b").toString());
        assertEquals("[CHAR(中), CHAR(a)]", keys.feed("中a").toString());
    }

    @Test
    public void everyScreenFitsEightyColumnsAndPositionsCjkCorrectly() throws Exception {
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 22; i++) {
            longTitle.append('長');
        }
        store.addPost("Talk", "很長的暱稱十二", longTitle.toString(), "全形內容，測試對齊。\n" + longTitle + longTitle, "s");
        for (int i = 0; i < 5; i++) {
            store.addPush("Talk", 1, BbsStore.PUSH_UP, "推文者" + i, longTitle.substring(0, 20), "p" + i);
        }
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("小明\r\r\r");
        // rows() 遇到超過 80 格會丟 AssertionError；每個畫面都還原一次
        for (String frame : sink.frames) {
            BbsTestSupport.rows(frame);
        }
        String[] rows = sink.lastRows();
        assertTrue(Arrays.toString(rows), rows[0].startsWith(" 作者  很長的暱稱十二"));
        assertTrue(rows[0].endsWith("看板  Talk"));
        String push = null;
        for (String r : rows) {
            if (r.startsWith("推 推文者0")) {
                push = r;
            }
        }
        assertTrue(Arrays.toString(rows), push != null);
        assertEquals("推文日期靠右對齊到第 79 格", 79, BbsText.width(push));
    }
}
