package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1775：未讀標記、推文數、標題／作者搜尋。 */
public class BbsUnreadSearchTest {

    static final String UP = "\u001b[A";
    static final String ESC = "\u001b";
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
        BbsTestSupport.seed(store, "Hua", "小華");
    }

    private BbsSession login(FakeSink sink, String id) {
        BbsSession s = new BbsSession(store, () -> 1, new FakeAuth("pw"), "ip-" + id, sink, clock::get);
        s.start();
        s.onText(BbsTestSupport.loginKeys(id));
        return s;
    }

    private static String row(FakeSink sink, String needle) {
        for (String r : sink.lastRows()) {
            assertTrue(r, BbsText.width(r) <= 80);
            if (r.contains(needle)) {
                return r;
            }
        }
        throw new AssertionError(needle + " not found:\n" + sink.lastText());
    }

    @Test
    public void unreadMarksPersistPerAccountAndOldDataIsCompatible() throws Exception {
        store.addPost("Talk", "Hua", "第一篇", "a", "1");
        store.addPost("Talk", "Hua", "第二篇", "b", "2");
        assertFalse(Files.exists(store.directory().resolve("read.json")));
        FakeSink sink = new FakeSink();
        BbsSession s = login(sink, "Ming");
        assertTrue("看板列表顯示有新文", row(sink, "Talk").contains("+Talk"));
        assertFalse(row(sink, "Dev").contains("+Dev"));
        s.onText("\r");
        assertTrue(row(sink, "第一篇"), row(sink, "第一篇").contains("+"));
        s.onText(UP + "\r");
        s.onText("q");
        assertFalse(row(sink, "第一篇"), row(sink, "第一篇").contains("+"));
        assertTrue(row(sink, "第二篇").contains("+"));
        // 自己的新文自動已讀
        s.onText(CTRL_P + "我的文\r內容" + CTRL_X);
        assertFalse(row(sink, "我的文"), row(sink, "我的文").contains("+"));
        assertTrue(store.isRead("ming", "Talk", 3));

        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        assertTrue(reloaded.isRead("Ming", "Talk", 1));
        assertFalse(reloaded.isRead("Ming", "Talk", 2));
        assertFalse("別的帳號不受影響", reloaded.isRead("Hua", "Talk", 1));
        assertTrue(reloaded.hasUnread("Ming", "Talk"));
        reloaded.markRead("Ming", "Talk", 2);
        assertFalse(reloaded.hasUnread("Ming", "Talk"));
        reloaded.deleteAccount("Ming");
        assertFalse(new BbsStore(store.directory(), clock::get).isRead("Ming", "Talk", 1));
    }

    @Test
    public void listShowsPushScoreColors() {
        assertEquals("  ", BbsSession.badge(0));
        assertEquals("\u001b[1;32m 3\u001b[m", BbsSession.badge(3));
        assertEquals("\u001b[1;31m12\u001b[m", BbsSession.badge(12));
        assertEquals("\u001b[1;31m爆\u001b[m", BbsSession.badge(150));
        assertEquals("\u001b[1;30m-2\u001b[m", BbsSession.badge(-2));
        assertEquals("\u001b[1;30mX1\u001b[m", BbsSession.badge(-12));
        for (int v = -120; v <= 120; v++) {
            assertEquals(2, BbsText.visibleWidth(BbsSession.badge(v)));
        }
    }

    @Test
    public void pushCountAppearsAlignedInList() throws Exception {
        store.addPost("Talk", "Hua", "熱門文章", "a", "1");
        for (int i = 0; i < 12; i++) {
            store.addPush("Talk", 1, BbsStore.PUSH_UP, "Ming", "推", "p" + i);
        }
        store.addPost("Talk", "Hua", "冷門文章", "b", "2");
        store.addPush("Talk", 2, BbsStore.PUSH_DOWN, "Ming", "噓", "q");
        FakeSink sink = new FakeSink();
        BbsSession s = login(sink, "Ming");
        s.onText("\r");
        String hot = row(sink, "熱門文章");
        String cold = row(sink, "冷門文章");
        assertTrue(hot, hot.contains("+12 "));
        assertTrue(cold, cold.contains("+-1 "));
        assertEquals(hot.indexOf("Hua"), cold.indexOf("Hua"));
        assertTrue(sink.last().contains("\u001b[1;31m12"));
    }

    @Test
    public void slashAndAFilterAndEscClears() throws Exception {
        store.addPost("Talk", "Hua", "午餐討論", "a", "1");
        store.addPost("Talk", "Ming", "晚餐討論", "b", "2");
        store.addPost("Talk", "Hua", "健身心得", "c", "3");
        FakeSink sink = new FakeSink();
        BbsSession s = login(sink, "Ming");
        s.onText("\r/");
        assertEquals(BbsSession.State.SEARCH_TITLE, s.state());
        assertTrue(sink.lastText().contains("搜尋標題關鍵字"));
        s.onText("討論\r");
        assertEquals(BbsSession.State.POSTS, s.state());
        String text = sink.lastText();
        assertTrue(text, text.contains("午餐討論") && text.contains("晚餐討論"));
        assertFalse(text, text.contains("健身心得"));
        assertTrue(text, text.contains("篩選：標題含「討論」"));
        s.onText("a");
        assertEquals(BbsSession.State.SEARCH_AUTHOR, s.state());
        s.onText("hua\r");
        text = sink.lastText();
        assertTrue(text, text.contains("午餐討論"));
        assertFalse(text, text.contains("晚餐討論"));
        s.onText(ESC);
        text = sink.lastText();
        assertTrue(text, text.contains("健身心得") && text.contains("晚餐討論"));
        assertTrue(text, text.contains("已清除篩選"));
        s.onText("/不存在\r");
        assertTrue(sink.lastText().contains("找不到標題含「不存在」的文章"));
        assertTrue(sink.lastText().contains("健身心得"));
        s.onText("a");
        s.onText(ESC);
        assertEquals(BbsSession.State.POSTS, s.state());
    }

    @Test
    public void guestUnreadStaysInSession() throws Exception {
        store.addPost("Talk", "Hua", "文章", "a", "1");
        FakeSink sink = new FakeSink();
        BbsSession s = login(sink, "guest");
        s.onText("\r\rq");
        assertFalse(row(sink, "文章").contains("+"));
        assertFalse(Files.exists(store.directory().resolve("read.json")));
    }
}
