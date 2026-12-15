package com.example.server.bbs;

import com.example.server.bbs.BbsStore.BbsException;
import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1774：修改文章（E）、回文引用（y）、同串跳轉（[ ]）。 */
public class BbsReplyEditTest {

    static final String CTRL_X = "\u0018";
    static final String CTRL_Y = "\u0019";
    static final String LEFT = "\u001b[D";
    static final String UP = "\u001b[A";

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

    @Test
    public void replyTitleNeverStacksRe() {
        assertEquals("Re: 午餐", BbsStore.replyTitle("午餐"));
        assertEquals("Re: 午餐", BbsStore.replyTitle("Re: 午餐"));
        assertEquals("Re: 午餐", BbsStore.replyTitle("RE:re: 午餐"));
        assertEquals("午餐", BbsStore.baseTitle("Re:Re: 午餐"));
    }

    @Test
    public void quoteUsesGreaterThanAndSkipsOldQuotesAndSignature() throws Exception {
        BbsStore.Post p = store.addPost("Talk", "Ming", "t",
                "※ 引述《Hua》之銘言：\n> 舊引言\n\u001b[1;31m第一行\u001b[m\n二\n三\n四\n五\n六\n七\n--\n簽名", "x");
        java.util.List<String> q = BbsSession.quoteLines(p);
        assertEquals("※ 引述《Ming》之銘言：", q.get(0));
        assertEquals("> 第一行", q.get(1));
        assertEquals("> 六", q.get(6));
        assertEquals("> ...", q.get(7));
        assertFalse(String.join("\n", q).contains("簽名"));
        assertFalse(String.join("\n", q).contains("舊引言"));
    }

    @Test
    public void yRepliesWithQuoteAndEditsOnlyOwnPost() throws Exception {
        store.addPost("Talk", "Ming", "午餐吃什麼", "第一行\n第二行", "x");
        FakeSink hs = new FakeSink();
        BbsSession hua = login(hs, "Hua");
        hua.onText("\r");
        assertEquals(BbsSession.State.POSTS, hua.state());
        hua.onText("y");
        assertEquals(BbsSession.State.TITLE, hua.state());
        assertTrue(hs.lastText(), hs.lastText().contains("Re: 午餐吃什麼"));
        assertTrue(hs.lastText(), hs.lastText().contains("> 第一行"));
        hua.onText("\r同意" + CTRL_X);
        assertEquals(2, store.posts("Talk").size());
        BbsStore.Post re = store.post("Talk", 2);
        assertEquals("Re: 午餐吃什麼", re.title);
        assertTrue(re.body, re.body.startsWith("※ 引述《Ming》之銘言：\n> 第一行\n> 第二行\n"));
        // 回文的回文不疊 Re:
        clock.advance(BbsStore.POST_GAP_MS);
        hua.onText("y\r" + CTRL_X);
        assertEquals("Re: 午餐吃什麼", store.post("Talk", 3).title);

        // 不能改別人的文章
        hua.onText(UP + UP + "E");
        assertEquals(BbsSession.State.POSTS, hua.state());
        assertTrue(hs.lastText(), hs.lastText().contains("只能修改自己的文章"));
        try {
            store.editPost("Talk", 1, "Hua", "x", "y", false);
            fail();
        } catch (BbsException e) {
            assertEquals("只能修改自己的文章", e.getMessage());
        }

        // 作者本人可改，記錄編輯時間
        FakeSink ms = new FakeSink();
        BbsSession ming = login(ms, "Ming");
        ming.onText("\r" + UP + UP + "\r");
        assertEquals(BbsSession.State.READ, ming.state());
        ming.onText("e");
        assertEquals(BbsSession.State.TITLE, ming.state());
        assertTrue(ms.lastText(), ms.lastText().contains("【修改文章】"));
        ming.onText("\r補充" + CTRL_X);
        assertEquals(BbsSession.State.READ, ming.state());
        BbsStore.Post edited = store.post("Talk", 1);
        assertEquals("第一行\n第二行補充", edited.body);
        assertEquals(clock.get(), edited.editedAt);
        assertTrue(ms.lastText(), ms.lastText().contains("※ 編輯: Ming"));
        assertEquals(edited.editedAt, new BbsStore(store.directory(), clock::get).post("Talk", 1).editedAt);
    }

    @Test
    public void adminCanEditAnyPostAndBannedOrReadonlyBlocked() throws Exception {
        store.addPost("Talk", "Ming", "公告", "內容", "x");
        FakeSink as = new FakeSink();
        BbsSession admin = new BbsSession(store, () -> 1, new FakeAuth("pw"), "a", as, clock::get);
        admin.start();
        admin.onText("admin\rpw\r\rE\r!" + CTRL_X);
        assertEquals("內容!", store.post("Talk", 1).body);
        assertEquals("站長", store.post("Talk", 1).editedBy);

        FakeSink ms = new FakeSink();
        BbsSession ming = login(ms, "Ming");
        ming.onText("\r");
        store.setBanned("Ming", true);
        ming.onText("E");
        assertEquals(BbsSession.State.POSTS, ming.state());
        ming.onText("y");
        assertEquals(BbsSession.State.POSTS, ming.state());
        store.setBanned("Ming", false);
        store.toggleReadonly("Talk");
        ming.onText("y");
        assertEquals(BbsSession.State.POSTS, ming.state());
        assertTrue(ms.lastText().contains(BbsStore.READONLY_HINT));
    }

    @Test
    public void bracketsJumpWithinSameThread() throws Exception {
        store.addPost("Talk", "Ming", "週末爬山", "a", "1");
        store.addPost("Talk", "Hua", "其他話題", "b", "2");
        store.addPost("Talk", "Hua", "Re: 週末爬山", "c", "3");
        store.addPost("Talk", "Ming", "re:Re: 週末爬山", "d", "4");
        FakeSink sink = new FakeSink();
        BbsSession s = login(sink, "Ming");
        s.onText("\r");
        s.onText(UP + UP + UP + "\r");
        assertTrue(sink.lastText(), sink.lastText().contains("週末爬山"));
        s.onText("]");
        assertTrue(sink.lastText(), sink.lastText().contains("bbs://Talk/3"));
        s.onText("]");
        assertTrue(sink.lastText(), sink.lastText().contains("bbs://Talk/4"));
        s.onText("]");
        assertTrue(sink.lastText(), sink.lastText().contains("沒有下一篇同標題文章"));
        s.onText("[[");
        assertTrue(sink.lastText(), sink.lastText().contains("bbs://Talk/1"));
        s.onText(LEFT + "]");
        assertEquals(BbsSession.State.POSTS, s.state());
        s.onText("\r");
        assertTrue(sink.lastText(), sink.lastText().contains("bbs://Talk/3"));
        for (String row : sink.lastRows()) {
            assertTrue(BbsText.width(row) <= 80);
        }
    }
}
