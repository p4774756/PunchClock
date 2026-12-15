package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 站長管理功能（#1771）：帳號名單、線上名單、推文／文章管理、看板旗標與進站設定。 */
public class BbsSysopTest {

    static final String UP = "\u001b[A";
    static final String DOWN = "\u001b[B";
    static final String CTRL_P = "\u0010";
    static final String BS = "\u007f";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();
    private BbsStore store;
    private FakeAuth auth;
    private BbsOnline registry;

    @Before
    public void setUp() throws Exception {
        store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
        auth = new FakeAuth("s3cret");
        registry = new BbsOnline();
        BbsTestSupport.seed(store, "Ming", "小明");
        BbsTestSupport.seed(store, "Visitor", "");
    }

    private BbsSession session(FakeSink sink, String source) {
        BbsSession s = new BbsSession(store, registry::count, auth, source, sink, clock::get, registry);
        s.start();
        return s;
    }

    private BbsSession admin(FakeSink sink) {
        BbsSession s = session(sink, "admin-ip");
        s.onText("admin\rs3cret\r");
        assertTrue(s.isAdmin());
        return s;
    }

    private BbsSession user(FakeSink sink, String id) {
        BbsSession s = session(sink, "ip-" + id);
        s.onText(BbsTestSupport.loginKeys(id));
        assertEquals(BbsSession.State.BOARDS, s.state());
        return s;
    }

    private static String clear(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(BS);
        }
        return sb.toString();
    }

    // ---- 預設站名 ----

    @Test
    public void defaultSiteNameIsTeaRoomBbs() {
        assertEquals("茶水間 BBS", BbsStore.DEFAULT_SITE_NAME);
        assertEquals("茶水間 BBS", store.siteName());
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        assertTrue(sink.lastText(), sink.lastText().contains("★ 歡迎光臨 茶水間 BBS ★"));
        assertFalse(sink.lastText().contains("像素小站"));
        s.onText(BbsTestSupport.loginKeys("ming"));
        assertTrue(sink.lastText(), sink.lastRows()[0].contains("茶水間 BBS"));
    }

    // ---- 1. 帳號名單與管理 ----

    @Test
    public void adminAccountListShowsColumnsAndStatus() throws Exception {
        store.addPost("Talk", "Ming", "哈囉", "內文", "x");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        assertTrue(sink.lastText(), sink.lastText().contains("(l)帳號"));
        s.onText("l");
        assertEquals(BbsSession.State.ACCOUNTS, s.state());
        String[] rows = sink.lastRows();
        String text = String.join("\n", rows);
        assertTrue(text, rows[0].contains("【帳號名單】"));
        assertTrue(text, text.contains("帳 號") && text.contains("最後上站") && text.contains("狀態"));
        assertTrue(text, text.contains("(b)停權／解封") && text.contains("(d)刪除"));
        String mingRow = null;
        for (String r : rows) {
            if (r.contains("Ming")) {
                mingRow = r;
            }
        }
        assertNotNull(text, mingRow);
        assertTrue(mingRow, mingRow.contains("小明"));
        assertTrue(mingRow, mingRow.matches(".*\\s1\\s+正常$"));
        assertTrue(text, text.contains("共 2 個"));
        s.onText("q");
        assertEquals(BbsSession.State.BOARDS, s.state());
    }

    @Test
    public void regularUserCannotOpenAccountsOrSiteSettings() {
        FakeSink sink = new FakeSink();
        BbsSession s = user(sink, "Ming");
        s.onText("l");
        assertEquals(BbsSession.State.BOARDS, s.state());
        s.onText("s");
        assertEquals(BbsSession.State.BOARDS, s.state());
        s.onText("o");
        s.onText("h");
        assertFalse(store.board("Talk").readonly);
        assertFalse(store.board("Talk").hidden);
        assertFalse(sink.lastText().contains("站長："));
    }

    @Test
    public void banKicksOnlineUserBlocksLoginAndUnbanRestores() throws Exception {
        FakeSink mingSink = new FakeSink();
        BbsSession ming = user(mingSink, "Ming");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        assertEquals(2, registry.count());
        s.onText("l"); // 游標在第 1 個帳號 Ming
        s.onText("b");
        assertEquals(BbsSession.State.CONFIRM_BAN, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定停權 Ming？"));
        s.onText("n");
        assertFalse(store.account("ming").banned);
        assertFalse(mingSink.closed);
        s.onText("b");
        s.onText("y");
        assertTrue(store.account("ming").banned);
        assertTrue(sink.lastText(), sink.lastText().contains("已停權 Ming（已讓 1 條連線下線）"));
        assertTrue(sink.lastText(), sink.lastText().contains("停權"));
        assertTrue("被停權的連線立刻斷線", mingSink.closed);
        assertEquals(BbsSession.State.BYE, ming.state());
        assertTrue(mingSink.lastText(), mingSink.lastText().contains("此帳號已被站長停權"));
        assertEquals(1, registry.count());
        ming.onText("x"); // 斷線後不再處理

        int before = store.account("ming").loginCount;
        FakeSink again = new FakeSink();
        BbsSession retry = session(again, "ip");
        retry.onText(BbsTestSupport.loginKeys("ming"));
        assertEquals(BbsSession.State.NICK, retry.state());
        assertTrue(again.lastText(), again.lastText().contains(BbsSession.BANNED_HINT));
        assertEquals("停權登入不累計", before, store.account("ming").loginCount);

        // 重新載入仍是停權
        assertTrue(new BbsStore(store.directory(), clock::get).account("Ming").banned);

        s.onText("b");
        assertTrue(sink.lastText(), sink.lastText().contains("確定解除 Ming 的停權？"));
        s.onText("y");
        assertFalse(store.account("ming").banned);
        assertTrue(sink.lastText(), sink.lastText().contains("已解除 Ming 的停權"));
        FakeSink ok = new FakeSink();
        user(ok, "Ming");
    }

    @Test
    public void deleteAccountWithConfirmationKeepsPosts() throws Exception {
        store.addPost("Talk", "Visitor", "留著", "內文", "x");
        FakeSink vSink = new FakeSink();
        user(vSink, "Visitor");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("l" + DOWN + "d");
        assertEquals(BbsSession.State.CONFIRM_ACCOUNT_DELETE, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定刪除帳號 Visitor？"));
        s.onText("q"); // 非 y 取消
        assertNotNull(store.account("visitor"));
        s.onText("d");
        s.onText("y");
        assertNull(store.account("visitor"));
        assertTrue(vSink.closed);
        assertTrue(sink.lastText(), sink.lastText().contains("已刪除帳號 Visitor"));
        assertTrue(sink.lastText(), sink.lastText().contains("共 1 個"));
        assertEquals("文章保留", 1, store.postCount("Talk"));
        assertNull(new BbsStore(store.directory(), clock::get).account("visitor"));
        assertNull("代號可重新註冊", store.checkAccountId("Visitor"));
    }

    @Test
    public void oldAccountRecordsWithoutNewFieldsLoadCleanly() throws Exception {
        Path dir = tmp.newFolder("old").toPath();
        Files.write(dir.resolve("accounts.json"),
                "[{\"id\":\"Old\",\"nickname\":\"老朋友\",\"createdAt\":1,\"loginCount\":3}]".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("boards.json"),
                "[{\"name\":\"Talk\",\"title\":\"閒聊\",\"description\":\"d\",\"createdAt\":1,\"nextId\":1}]"
                        .getBytes(StandardCharsets.UTF_8));
        BbsStore old = new BbsStore(dir, clock::get);
        BbsStore.Account a = old.account("old");
        assertFalse(a.banned);
        assertEquals(0L, a.lastLoginAt);
        assertFalse(old.board("Talk").readonly);
        assertFalse(old.board("Talk").hidden);
        assertEquals("茶水間 BBS", old.siteName());
        assertEquals("", old.announcement());
        old.recordLogin("Old");
        assertEquals(clock.get(), old.account("old").lastLoginAt);
    }

    // ---- 2. 線上名單 ----

    @Test
    public void onlineListShowsSessionsAndPlaces() {
        FakeSink mingSink = new FakeSink();
        BbsSession ming = user(mingSink, "Ming");
        ming.onText("\r"); // 進 Talk 看板
        FakeSink pending = new FakeSink();
        session(pending, "ip-pending");
        FakeSink sink = new FakeSink();
        BbsSession v = user(sink, "Visitor");
        assertTrue(sink.lastText(), sink.lastText().contains("[w]線上名單"));
        clock.advance(5 * 60_000L);
        v.onText("w");
        assertEquals(BbsSession.State.ONLINE, v.state());
        String text = sink.lastText();
        assertTrue(text, text.contains("【線上名單】"));
        assertTrue(text, text.contains("Ming") && text.contains("小明") && text.contains("Talk 看板"));
        assertTrue(text, text.contains("（登入中）"));
        assertTrue(text, text.contains("Visitor*"));
        assertTrue(text, text.contains("5分"));
        assertTrue(text, text.contains("共 3 人"));
        assertFalse("一般使用者沒有踢人功能", text.contains("(k)踢下線"));
        v.onText(UP + UP + "k");
        assertEquals(BbsSession.State.ONLINE, v.state());
        assertFalse(mingSink.closed);
        v.onText("q");
        assertEquals(BbsSession.State.BOARDS, v.state());
    }

    @Test
    public void adminKicksUserButNotSelf() {
        FakeSink mingSink = new FakeSink();
        BbsSession ming = user(mingSink, "Ming");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("w");
        assertTrue(sink.lastText(), sink.lastText().contains("(k)踢下線"));
        // 游標在第 1 人（Ming），先移到自己
        s.onText(DOWN + "k");
        assertEquals(BbsSession.State.ONLINE, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("不能把自己踢下線"));
        s.onText(UP + "k");
        assertEquals(BbsSession.State.CONFIRM_KICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定將 Ming 踢下線？"));
        s.onText("y");
        assertTrue(mingSink.closed);
        assertEquals(BbsSession.State.BYE, ming.state());
        assertTrue(mingSink.lastText(), mingSink.lastText().contains("您已被站長請出 茶水間 BBS"));
        assertTrue(sink.lastText(), sink.lastText().contains("已將 Ming 踢下線"));
        assertTrue(sink.lastText(), sink.lastText().contains("共 1 人"));
        assertEquals(1, registry.count());
    }

    @Test
    public void leavingRemovesFromOnlineList() {
        FakeSink sink = new FakeSink();
        BbsSession s = user(sink, "Ming");
        assertEquals(1, registry.count());
        s.onText("qy");
        assertEquals(0, registry.count());
    }

    // ---- 3. 推文與文章管理 ----

    private BbsStore.Post seedPost() throws Exception {
        BbsStore.Post p = store.addPost("Talk", "Ming", "測試文", "內文", "seed");
        store.addPush("Talk", p.id, BbsStore.PUSH_UP, "Ming", "第一則", "p1");
        clock.advance(1000);
        store.addPush("Talk", p.id, BbsStore.PUSH_DOWN, "Visitor", "第二則", "p2");
        clock.advance(1000);
        store.addPush("Talk", p.id, BbsStore.PUSH_NOTE, "Ming", "第三則", "p3");
        return p;
    }

    @Test
    public void adminDeletesSingleSelectedPush() throws Exception {
        BbsStore.Post p = seedPost();
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("\r\r");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("(p)刪推文"));
        s.onText("p");
        assertEquals(BbsSession.State.PUSH_SELECT, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("【刪除推文】第 3/3 則"));
        s.onText(UP);
        assertTrue(sink.lastText(), sink.lastText().contains("第 2/3 則"));
        assertTrue("選中的推文反白", sink.last().contains("\u001b[1;37;45m噓 Visitor: 第二則"));
        s.onText("\r");
        assertEquals(BbsSession.State.CONFIRM_PUSH_DELETE, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定刪除第 2 則推文？(y/N)"));
        s.onText("y");
        assertEquals(BbsSession.State.READ, s.state());
        BbsStore.Post after = store.post("Talk", p.id);
        assertEquals(2, after.pushes.size());
        assertEquals("第一則", after.pushes.get(0).text);
        assertEquals("第三則", after.pushes.get(1).text);
        assertTrue(sink.lastText(), sink.lastText().contains("已刪除推文"));
        assertFalse(sink.lastText().contains("第二則"));
        assertEquals(2, new BbsStore(store.directory(), clock::get).post("Talk", p.id).pushes.size());
    }

    @Test
    public void deletePushRejectsStaleSelection() throws Exception {
        BbsStore.Post p = seedPost();
        long at = store.post("Talk", p.id).pushes.get(0).at;
        try {
            store.deletePush("Talk", p.id, 1, at);
            fail();
        } catch (BbsStore.BbsException e) {
            assertTrue(e.getMessage().contains("推文已變動"));
        }
        assertEquals(3, store.post("Talk", p.id).pushes.size());
    }

    @Test
    public void regularUserHasNoPushDeleteLockOrMove() throws Exception {
        BbsStore.Post p = seedPost();
        FakeSink sink = new FakeSink();
        BbsSession s = user(sink, "Ming");
        s.onText("\r\r");
        s.onText("p");
        assertEquals(BbsSession.State.READ, s.state());
        s.onText("l");
        assertFalse(store.post("Talk", p.id).locked);
        s.onText("m");
        assertEquals(BbsSession.State.READ, s.state());
        assertFalse(sink.lastText().contains("站長："));
    }

    @Test
    public void lockBlocksRegularPushesButNotAdmin() throws Exception {
        BbsStore.Post p = seedPost();
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("\r"); // 文章列表
        s.onText("l");
        assertTrue(store.post("Talk", p.id).locked);
        assertTrue(sink.lastText(), sink.lastText().contains("已鎖定推文"));
        assertTrue(sink.lastText(), sink.lastText().contains("□ [鎖定]測試文"));
        s.onText("\r");
        assertTrue(sink.lastText(), sink.lastRows()[1].contains("[鎖定]"));
        assertTrue(sink.lastText(), sink.lastText().contains("本文已被站長鎖定，不開放推文"));

        FakeSink mSink = new FakeSink();
        BbsSession m = user(mSink, "Ming");
        clock.advance(10_000);
        m.onText("\r\rx");
        assertEquals(BbsSession.State.READ, m.state());
        assertTrue(mSink.lastText(), mSink.lastText().contains(BbsStore.LOCKED_HINT));
        try {
            store.addPush("Talk", p.id, BbsStore.PUSH_UP, "Ming", "硬推", "zz");
            fail();
        } catch (BbsStore.BbsException e) {
            assertEquals(BbsStore.LOCKED_HINT, e.getMessage());
        }
        // 站長仍可推文
        s.onText("x1站長說明\r");
        assertTrue(s.message(), s.message().contains("推文成功"));
        assertEquals(4, store.post("Talk", p.id).pushes.size());
        // 解鎖（閱讀畫面）
        s.onText("l");
        assertFalse(store.post("Talk", p.id).locked);
        assertTrue(new BbsStore(store.directory(), clock::get).post("Talk", p.id).pushes.size() == 4);
    }

    @Test
    public void adminMovesPostWithPushesToAnotherBoard() throws Exception {
        BbsStore.Post p = seedPost();
        store.addPost("Dev", "Ming", "Dev 原有", "x", "dev");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("\r\r"); // 閱讀
        s.onText("m");
        assertEquals(BbsSession.State.MOVE_TARGET, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("搬移到看板"));
        s.onText(DOWN);
        assertTrue(sink.lastText(), sink.lastText().contains("Dev"));
        s.onText("\r");
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("已搬移到 Dev 看板（新編號 2）"));
        assertNull(store.post("Talk", p.id));
        BbsStore.Post moved = store.post("Dev", 2);
        assertEquals("測試文", moved.title);
        assertEquals("Dev", moved.board);
        assertEquals(3, moved.pushes.size());
        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        assertEquals(0, reloaded.postCount("Talk"));
        assertEquals(3, reloaded.post("Dev", 2).pushes.size());
        assertEquals(3, reloaded.board("Dev").nextId);
    }

    @Test
    public void moveFromPostListByTypingAndRejectsBadTarget() throws Exception {
        seedPost();
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("\r");
        s.onText("mNope\r");
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("目標看板不存在"));
        s.onText("mTalk\r");
        assertTrue(sink.lastText(), sink.lastText().contains("文章已經在 Talk 看板"));
        s.onText("mbody\r");
        assertEquals(1, store.postCount("Body"));
        assertEquals(0, store.postCount("Talk"));
        s.onText("m\u001b");
        assertEquals(BbsSession.State.POSTS, s.state());
    }

    // ---- 4. 看板旗標與進站設定 ----

    @Test
    public void readonlyBoardOnlyAdminCanPost() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("o");
        assertTrue(store.board("Talk").readonly);
        assertTrue(sink.lastText(), sink.lastText().contains("Talk 已設為唯讀板"));
        assertTrue(sink.lastText(), sink.lastText().contains("[唯讀]"));

        FakeSink mSink = new FakeSink();
        BbsSession m = user(mSink, "Ming");
        assertTrue(mSink.lastText(), mSink.lastText().contains("[唯讀]"));
        m.onText("\r");
        assertTrue(mSink.lastText(), mSink.lastText().contains("[唯讀] 只有站長可以發文"));
        m.onText(CTRL_P);
        assertEquals(BbsSession.State.POSTS, m.state());
        assertTrue(mSink.lastText(), mSink.lastText().contains(BbsStore.READONLY_HINT));
        try {
            store.addPost("Talk", "Ming", "t", "b", "z");
            fail();
        } catch (BbsStore.BbsException e) {
            assertEquals(BbsStore.READONLY_HINT, e.getMessage());
        }
        s.onText("\r" + CTRL_P + "公告\r內文\u0018");
        assertEquals(1, store.postCount("Talk"));
        assertTrue(new BbsStore(store.directory(), clock::get).board("Talk").readonly);
        s.onText("q" + "o");
        assertFalse(store.board("Talk").readonly);
    }

    @Test
    public void hiddenBoardInvisibleToRegularUsers() throws Exception {
        store.addPost("Dev", "Ming", "秘密", "x", "z");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText(DOWN + "h");
        assertTrue(store.board("Dev").hidden);
        assertTrue(sink.lastText(), sink.lastText().contains("[隱藏]"));
        assertTrue(sink.lastText(), sink.lastText().contains("Dev"));

        FakeSink welcome = new FakeSink();
        BbsSession m = session(welcome, "ip-m");
        assertTrue(welcome.lastText(), welcome.lastText().contains("看板 3 個　文章 0 篇"));
        m.onText(BbsTestSupport.loginKeys("Ming"));
        String text = welcome.lastText();
        assertFalse(text, text.contains("Dev"));
        assertFalse(text, text.contains("工程師"));
        // 一般使用者在隱藏板裡會被請回看板列表
        s.onText("\r"); // 站長進 Dev
        FakeSink inside = new FakeSink();
        BbsSession v = user(inside, "Visitor");
        s.onText("q" + "h"); // 先取消隱藏
        v.onText(DOWN + "\r");
        assertEquals(BbsSession.State.POSTS, v.state());
        s.onText("h"); // 再隱藏
        v.onText(DOWN);
        assertEquals(BbsSession.State.BOARDS, v.state());
        assertTrue(inside.lastText(), inside.lastText().contains("這個看板目前不開放"));
        try {
            store.addPost("Dev", "Visitor", "t", "b", "zz");
            fail();
        } catch (BbsStore.BbsException e) {
            assertEquals("看板不存在", e.getMessage());
        }
        assertTrue(new BbsStore(store.directory(), clock::get).board("Dev").hidden);
    }

    @Test
    public void hiddenBoardPlaceNotRevealedInOnlineList() throws Exception {
        store.toggleHidden("Talk");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("\r");
        FakeSink mSink = new FakeSink();
        BbsSession m = user(mSink, "Ming");
        m.onText("w");
        assertFalse(mSink.lastText(), mSink.lastText().contains("Talk"));
        FakeSink a2 = new FakeSink();
        BbsSession other = admin(a2);
        other.onText("w");
        assertTrue(a2.lastText(), a2.lastText().contains("Talk 看板"));
    }

    @Test
    public void adminEditsSiteNameAndAnnouncement() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("s");
        assertEquals(BbsSession.State.SITE_NAME, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("進站設定"));
        assertTrue(sink.lastText(), sink.lastText().contains("站名（最多 10 個中文字）：茶水間 BBS"));
        s.onText(clear(20) + "午茶小站\r");
        assertEquals(BbsSession.State.SITE_ANNOUNCE, s.state());
        s.onText("歡迎來聊天，請互相尊重\r");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("已更新進站設定"));
        assertTrue(sink.lastText(), sink.lastRows()[0].contains("午茶小站"));
        assertEquals("午茶小站", store.siteName());

        FakeSink w = new FakeSink();
        BbsSession n = session(w, "ip");
        assertTrue(w.lastText(), w.lastText().contains("★ 歡迎光臨 午茶小站 ★"));
        assertTrue(w.lastText(), w.lastText().contains("【公告】歡迎來聊天，請互相尊重"));
        n.onText("ming\rqy");
        assertTrue(w.last(), w.last().contains("午茶小站"));

        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        assertEquals("午茶小站", reloaded.siteName());
        assertEquals("歡迎來聊天，請互相尊重", reloaded.announcement());

        // Esc 取消不改
        s.onText("s" + clear(20) + "亂改\u001b");
        assertEquals("午茶小站", store.siteName());
        // 空白站名被擋
        s.onText("s" + clear(20) + "\r");
        assertTrue(sink.lastText(), sink.lastText().contains("站名不可空白"));
        assertEquals("午茶小站", store.siteName());
    }

    @Test
    public void siteNameValidation() {
        try {
            store.setSite("一二三四五六七八九十十一", "");
            fail();
        } catch (BbsStore.BbsException e) {
            assertTrue(e.getMessage().contains("站名最多"));
        }
        assertEquals("茶水間 BBS", store.siteName());
    }

    @Test
    public void adminScreensFitIn80Columns() throws Exception {
        seedPost();
        store.toggleReadonly("Talk");
        store.toggleHidden("Talk");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        // 每個畫面 rows() 會檢查沒有超過 80 格
        for (String k : new String[] {"l", "b", "n", "q", "w", "q", "s", "\u001b", "\r", "m", "\u001b", "\r", "p",
                "\r", "n", "m", "\u001b"}) {
            s.onText(k);
            BbsTestSupport.rows(sink.last());
        }
        String hint = sink.lastText();
        assertTrue(hint, hint.contains("(l)鎖推"));
    }
}
