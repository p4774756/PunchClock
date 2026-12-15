package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1776：文章置底（站長 t）與個人暱稱／簽名檔（u）。 */
public class BbsPinProfileTest {

    static final String UP = "\u001b[A";
    static final String DOWN = "\u001b[B";
    static final String ESC = "\u001b";
    static final String CTRL_C = "\u0003";
    static final String CTRL_P = "\u0010";
    static final String CTRL_X = "\u0018";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();
    private BbsStore store;

    @Before
    public void setUp() throws Exception {
        store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        BbsTestSupport.seed(store, "Ming", "小明");
    }

    private BbsSession session(FakeSink sink, String login) {
        BbsSession s = new BbsSession(store, () -> 1, new FakeAuth("pw"), "ip", sink, clock::get);
        s.start();
        s.onText(login);
        return s;
    }

    static void fits(FakeSink sink) {
        for (String r : sink.lastRows()) {
            assertTrue(r, BbsText.width(r) <= 80);
        }
    }

    @Test
    public void adminPinsToBottomFromListAndReadView() throws Exception {
        store.addPost("Talk", "Ming", "板規", "規則", "1");
        store.addPost("Talk", "Ming", "閒聊一", "a", "2");
        store.addPost("Talk", "Ming", "閒聊二", "b", "3");
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "admin\rpw\r\r");
        assertTrue(sink.lastText(), sink.lastText().contains("(t)置底"));
        s.onText(UP + UP + "t");
        assertTrue(store.post("Talk", 1).pinned);
        assertEquals(1, store.posts("Talk").get(2).id);
        assertTrue(sink.lastText(), sink.lastText().contains("已置底"));
        String[] rows = sink.lastRows();
        int pinRow = -1;
        int otherRow = -1;
        for (int i = 0; i < rows.length; i++) {
            if (rows[i].contains("板規")) {
                pinRow = i;
            }
            if (rows[i].contains("閒聊二")) {
                otherRow = i;
            }
        }
        assertTrue("置底文章在最下面", pinRow > otherRow);
        assertTrue(rows[pinRow], rows[pinRow].contains("★"));
        fits(sink);
        // 閱讀畫面也能切換
        s.onText(UP + "\r");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("(t)置底"));
        s.onText("t");
        assertTrue(store.post("Talk", 3).pinned);
        fits(sink);
        // 重新進板時游標停在最後一篇一般文章
        s.onText("qq\r");
        assertTrue(sink.lastText(), sink.lastText().matches("(?s).*>\\s+2.*"));
    }

    @Test
    public void normalUserCannotPin() throws Exception {
        store.addPost("Talk", "Ming", "文", "a", "1");
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, BbsTestSupport.loginKeys("Ming") + "\r");
        s.onText("t\r");
        s.onText("t");
        assertFalse(store.post("Talk", 1).pinned);
    }

    @Test
    public void oldDataWithoutNewFieldsLoads() throws Exception {
        java.nio.file.Path dir = tmp.newFolder("old").toPath();
        Files.writeString(dir.resolve("boards.json"), "[{\"name\":\"Talk\",\"title\":\"閒聊\",\"description\":\"\"}]",
                StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("board-talk.json"),
                "[{\"id\":1,\"author\":\"Ming\",\"title\":\"舊文\",\"body\":\"x\",\"createdAt\":1}]", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("accounts.json"), "[{\"id\":\"Ming\",\"nickname\":\"小明\"}]", StandardCharsets.UTF_8);
        BbsStore old = new BbsStore(dir, clock::get);
        assertFalse(old.post("Talk", 1).pinned);
        assertEquals(0, old.post("Talk", 1).editedAt);
        assertNull(old.account("Ming").signature);
        assertTrue(old.hasUnread("Ming", "Talk"));
    }

    @Test
    public void profileUpdatesNicknameAndSignatureAppendedToPosts() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, BbsTestSupport.loginKeys("Ming"));
        assertTrue(sink.lastText(), sink.lastText().contains("[u]個人設定"));
        s.onText("u");
        assertEquals(BbsSession.State.PROFILE_NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("【個人設定】"));
        assertTrue(sink.lastText(), sink.lastText().contains("小明"));
        fits(sink);
        s.onText("\u0008\u0008阿明\r");
        assertEquals(BbsSession.State.PROFILE_SIG, s.state());
        s.onText("第一行簽名\r" + CTRL_C + "3綠色\r三\r四\r五");
        fits(sink);
        s.onText(CTRL_X);
        assertEquals(BbsSession.State.BOARDS, s.state());
        BbsStore.Account a = store.account("Ming");
        assertEquals("阿明", a.nickname);
        assertEquals("第一行簽名\n\u001b[1;32m綠色\n\u001b[1;32m三\n\u001b[1;32m四五", a.signature);
        assertEquals(a.signature, new BbsStore(store.directory(), clock::get).account("ming").signature);

        s.onText("\r" + CTRL_P + "有簽名\r內文" + CTRL_X);
        BbsStore.Post p = store.post("Talk", 1);
        assertEquals("內文\n\n--\n第一行簽名\n\u001b[1;32m綠色\n\u001b[1;32m三\n\u001b[1;32m四五", p.body);
        s.onText("\r");
        String text = sink.lastText();
        assertTrue(text, text.contains("第一行簽名"));
        int dashes = 0;
        for (String r : sink.lastRows()) {
            if (r.equals("--")) {
                dashes++;
            }
        }
        assertEquals("只有一條 -- 分隔線", 1, dashes);
        fits(sink);

        // 清空簽名檔
        s.onText("qqu\r\u0019\u0019\u0019\u0019" + CTRL_X);
        assertNull(store.account("Ming").signature);
        clock.advance(BbsStore.POST_GAP_MS);
        s.onText("\r" + CTRL_P + "無簽名\r內文" + CTRL_X);
        assertEquals("內文", store.post("Talk", 2).body);
    }

    @Test
    public void profileRejectsReservedNicknameAndEscCancels() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, BbsTestSupport.loginKeys("Ming"));
        s.onText("u\u0008\u0008站長\r");
        assertEquals(BbsSession.State.PROFILE_NICK, s.state());
        assertTrue(sink.lastText().contains("保留給站方"));
        s.onText(ESC);
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertEquals("小明", store.account("Ming").nickname);
        FakeSink gs = new FakeSink();
        BbsSession g = session(gs, "guest\r");
        g.onText("u");
        assertEquals(BbsSession.State.BOARDS, g.state());
        // 站長的 u 仍是看板上移
        FakeSink as = new FakeSink();
        BbsSession ad = session(as, "admin\rpw\r");
        ad.onText(DOWN + "u");
        assertEquals(BbsSession.State.BOARDS, ad.state());
        assertEquals("Dev", store.boards().get(0).name);
    }
}
