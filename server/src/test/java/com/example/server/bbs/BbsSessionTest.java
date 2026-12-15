package com.example.server.bbs;

import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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
        BbsTestSupport.seed(store, "Ming", "小明");
        BbsTestSupport.seed(store, "Visitor", "");
        BbsTestSupport.seed(store, "Author", "");
        BbsTestSupport.seed(store, "Tester", "");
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
        assertTrue(text, text.contains("歡迎光臨 茶水間 BBS"));
        assertTrue(text, text.contains("目前線上 3 人"));
        assertTrue(text, text.contains("看板 4 個"));
        assertTrue(text, text.contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        assertTrue(text, text.contains("|____/|____/|____/"));
        assertTrue("有 ANSI 色碼", sink.last().contains("\u001b[1;36m"));
        assertTrue("輸入時顯示游標", sink.last().endsWith("\u001b[?25h"));
    }

    @Test
    public void registeredAccountLogsInWithoutPasswordAndShowsBoards() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText().contains("請輸入代號"));
        s.onText(BbsTestSupport.loginKeys("ming")); // 不分大小寫，顯示保留註冊時的大小寫
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertEquals("Ming", s.nickname());
        assertFalse(s.isAdmin());
        assertFalse(s.isGuest());
        String text = sink.lastText();
        assertTrue(text, text.contains("歡迎回來，Ming（第 1 次上站）"));
        assertTrue(text, text.contains("【看板列表】"));
        assertTrue(text, text.contains("Talk"));
        assertTrue(text, text.contains("閒聊"));
        assertTrue(text, text.contains("運動推拿"));
        assertTrue(text, text.contains("線上 3 人"));
        assertFalse("一般帳號看不到站長功能", text.contains("(a)新增看板"));
    }

    @Test
    public void unregisteredIdIsBlockedAndNeverAutoCreated() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("nobody\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertNull(s.nickname());
        assertTrue(sink.lastText(), sink.lastText().contains("查無此帳號，請輸入 new 註冊新帳號或以 guest 參觀"));
        assertNull(store.account("nobody"));
        s.onText("小明\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText().contains("查無此帳號"));
        assertEquals(4, store.accountCount());
    }

    @Test
    public void welcomeScreenAndPromptMentionGuestAndNew() {
        FakeSink sink = new FakeSink();
        session(sink, "ip");
        String text = sink.lastText();
        assertTrue(text, text.contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        assertFalse(text, text.contains("請輸入暱稱"));
    }

    @Test
    public void loginCountAndLastLoginPersistAcrossReload() throws Exception {
        for (int i = 0; i < 2; i++) {
            clock.advance(60_000L);
            FakeSink sink = new FakeSink();
            BbsSession s = session(sink, "ip");
            s.onText(BbsTestSupport.loginKeys("MING"));
            assertTrue(sink.lastText(), sink.lastText().contains("歡迎回來，Ming（第 " + (i + 1) + " 次上站）"));
        }
        BbsStore.Account a = store.account("ming");
        assertEquals(2, a.loginCount);
        assertEquals(clock.get(), a.lastLoginAt);
        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        BbsStore.Account b = reloaded.account("MiNg");
        assertEquals("Ming", b.id);
        assertEquals("ming", b.canonicalId);
        assertEquals("小明", b.nickname);
        assertEquals(2, b.loginCount);
        assertEquals(a.lastLoginAt, b.lastLoginAt);
        assertTrue(b.createdAt > 0 && b.createdAt < b.lastLoginAt);
    }

    private static final String PWK = BbsTestSupport.PW + "\r";

    @Test
    public void registrationFlowCreatesPendingAccountThatCannotLoginUntilApproved() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("NEW\r");
        assertEquals(BbsSession.State.REG_ID, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("註冊新帳號"));
        s.onText("Alice_9\r");
        assertEquals(BbsSession.State.REG_NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("帳號代號：Alice_9"));
        s.onText("小愛\r");
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("設定密碼："));
        s.onText(PWK);
        assertEquals(BbsSession.State.REG_PASSWORD2, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確認密碼："));
        s.onText(PWK);
        assertEquals(BbsSession.State.REG_CONFIRM, s.state());
        String text = sink.lastText();
        assertTrue(text, text.contains("帳號代號：Alice_9"));
        assertTrue(text, text.contains("暱稱：小愛"));
        assertTrue(text, text.contains("密碼：已設定"));
        assertTrue(text, text.contains("審核中"));
        assertTrue(text, text.contains("[Y/n]"));
        assertFalse("畫面不顯示密碼", sink.last().contains(BbsTestSupport.PW));
        assertNull("確認前不建立帳號", store.account("alice_9"));
        s.onText("\r");
        assertEquals("註冊後不會自動登入", BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("帳號 Alice_9 審核中，請等候管理員核准"));
        BbsStore.Account a = store.account("ALICE_9");
        assertEquals("Alice_9", a.id);
        assertEquals("alice_9", a.canonicalId);
        assertEquals("小愛", a.nickname);
        assertEquals(0, a.loginCount);
        assertTrue(a.isPending());
        assertNotNull(a.passwordHash);
        assertFalse("不存明碼", a.passwordHash.contains(BbsTestSupport.PW));
        assertTrue(a.passwordHash.startsWith("pbkdf2-sha256$"));
        assertEquals(clock.get(), a.createdAt);

        // 密碼正確但還在審核：只看到審核中訊息，進不了看板
        FakeSink ps = new FakeSink();
        BbsSession p = session(ps, "ip2");
        p.onText(BbsTestSupport.loginKeys("alice_9"));
        assertEquals(BbsSession.State.NICK, p.state());
        assertTrue(ps.lastText(), ps.lastText().contains("帳號審核中，請等候管理員核准"));
        assertNull(p.nickname());
        assertEquals(0, store.account("alice_9").loginCount);

        // 站長核准後才能登入
        store.approveAccount("alice_9");
        BbsSession q = session(new FakeSink(), "ip3");
        q.onText(BbsTestSupport.loginKeys("ALICE_9"));
        assertEquals(BbsSession.State.BOARDS, q.state());
        assertEquals("Alice_9", q.nickname());
        assertEquals(1, store.account("alice_9").loginCount);
    }

    @Test
    public void registrationPasswordIsValidatedAndMustBeConfirmed() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\rFrank\r\r");
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        s.onText("\r");
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("密碼至少 8 個字元"));
        s.onText("short7!\r");
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("密碼至少 8 個字元"));
        s.onText("        \r");
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("✖"));
        s.onText("FRANK\r");
        s.onText("frankfrank\r");
        assertEquals(BbsSession.State.REG_PASSWORD2, s.state());
        s.onText("frankfranX\r"); // 兩次不一致 → 回到設定密碼
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("兩次輸入的密碼不一致"));
        assertNull(store.account("frank"));
        s.onText("abcdefgh\rabcdefgh\r");
        assertEquals(BbsSession.State.REG_CONFIRM, s.state());
    }

    @Test
    public void passwordIsMaskedWhileTyping() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\rGina\r\rsecretpw");
        String text = sink.lastText();
        assertTrue(text, text.contains("********"));
        assertFalse(text, text.contains("secretpw"));
        assertFalse(sink.last().contains("secretpw"));
        s.onText("\r");
        s.onText("secretpw");
        assertFalse(sink.lastText().contains("secretpw"));
        BbsSession l = session(sink, "ip9");
        l.onText("Ming\rsecretpw");
        assertFalse(sink.last().contains("secretpw"));
        assertTrue(sink.lastText(), sink.lastText().contains("密碼：********"));
    }

    @Test
    public void wrongPasswordIsRejectedAndRepeatedFailuresLockOutTheSource() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("ming\r");
        assertEquals(BbsSession.State.LOGIN_PASSWORD, s.state());
        for (int i = 0; i < BbsStore.LOGIN_FAIL_MAX; i++) {
            s.onText("wrong-password\r");
            assertEquals(BbsSession.State.LOGIN_PASSWORD, s.state());
            assertTrue(sink.lastText(), sink.lastText().contains("帳號或密碼錯誤"));
        }
        assertNull(s.nickname());
        // 鎖定中連正確密碼也不接受
        s.onText(PWK);
        assertEquals(BbsSession.State.LOGIN_PASSWORD, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("登入失敗次數過多"));
        s.onText("\u001b");
        s.onText("ming\r");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("登入失敗次數過多"));
        clock.advance(BbsStore.LOGIN_FAIL_WINDOW_MS + 1000);
        s.onText(BbsTestSupport.loginKeys("ming"));
        assertEquals(BbsSession.State.BOARDS, s.state());
    }

    @Test
    public void legacyAccountWithoutPasswordCannotLogin() throws Exception {
        java.nio.file.Path dir = tmp.newFolder("legacy").toPath();
        java.nio.file.Files.write(dir.resolve("accounts.json"),
                "[{\"id\":\"Old\",\"nickname\":\"老朋友\",\"createdAt\":1,\"loginCount\":3}]"
                        .getBytes(StandardCharsets.UTF_8));
        BbsStore legacy = new BbsStore(dir, clock::get);
        FakeSink sink = new FakeSink();
        BbsSession s = new BbsSession(legacy, () -> 1, auth, "ip", sink, clock::get);
        s.start();
        s.onText(BbsTestSupport.loginKeys("old"));
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("尚未設定密碼"));
        assertEquals(3, legacy.account("old").loginCount);
    }

    @Test
    public void adminLoginStillUsesOnlyTheAdminPasswordWithoutApproval() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("admin\rs3cret\r");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("站長登入成功"));
    }

    @Test
    public void registrationRejectsBadFormatReservedAndDuplicateIds() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\r");
        String[] bad = {"", "a", "1abc", "_abc", "ab cd", "小明明", "ab-cd"};
        for (String id : bad) {
            s.onText(id + "\r");
            assertEquals("應停在步驟一：" + id, BbsSession.State.REG_ID, s.state());
            assertTrue(id + " → " + sink.lastText(), sink.lastText().contains("✖"));
        }
        s.onText("a\r");
        assertTrue(sink.lastText(), sink.lastText().contains("代號須為 2–12 字元，以英文字母開頭"));
        for (String id : new String[] {"new", "NEW", "guest", "Guest", "admin", "ADMIN", "sysop", "SysOp", "站長"}) {
            s.onText(id + "\r");
            assertEquals("保留字：" + id, BbsSession.State.REG_ID, s.state());
            assertTrue(id + " → " + sink.lastText(), sink.lastText().contains("是保留字"));
        }
        s.onText("MING\r");
        assertEquals(BbsSession.State.REG_ID, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("已被使用"));
        assertEquals(4, store.accountCount());
        s.onText("Twelve_chars\r");
        assertEquals("12 字元可用", BbsSession.State.REG_NICK, s.state());
    }

    @Test
    public void registrationEscCancelsBackToLoginAtEveryStep() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\r\u001b");
        assertEquals(BbsSession.State.NICK, s.state());
        s.onText("new\rCarol\r\u001b");
        assertEquals(BbsSession.State.NICK, s.state());
        s.onText("new\rCarol\r\r\u001b");
        assertEquals(BbsSession.State.NICK, s.state());
        s.onText("new\rCarol\r\r" + PWK + "\u001b");
        assertEquals(BbsSession.State.NICK, s.state());
        s.onText("new\rCarol\r\r" + PWK + PWK + "n");
        assertEquals(BbsSession.State.NICK, s.state());
        assertNull(store.account("carol"));
        assertEquals(4, store.accountCount());
        assertTrue(sink.lastText(), sink.lastText().contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        // 取消後重新註冊不會殘留上次輸入
        s.onText("new\r");
        assertEquals(BbsSession.State.REG_ID, s.state());
        assertFalse(sink.lastText().contains("Carol"));
    }

    @Test
    public void registrationNicknameIsLimitedAndReservedWordsRejected() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\rDave\r");
        s.onText("站長\r");
        assertEquals(BbsSession.State.REG_NICK, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("保留給站方"));
        s.onText("一二三四五六七八\r"); // 超過 12 格的字會被輸入框擋掉
        assertEquals(BbsSession.State.REG_PASSWORD, s.state());
        s.onText(PWK + PWK);
        assertEquals(BbsSession.State.REG_CONFIRM, s.state());
        s.onText("y");
        assertEquals("一二三四五六", store.account("dave").nickname);
    }

    @Test
    public void accountsRegisteredAreAuthorsOfPostsAndPushes() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\rErin\r\r" + PWK + PWK + "\r"); // 註冊（待審核）
        assertEquals(BbsSession.State.NICK, s.state());
        store.approveAccount("Erin");
        s.onText(BbsTestSupport.loginKeys("Erin") + "\r\r"); // 登入 → 進 Talk
        assertEquals(BbsSession.State.POSTS, s.state());
        s.onText(CTRL_P + "標題\r內容" + CTRL_X);
        assertEquals("Erin", store.posts("Talk").get(0).author);
        s.onText(RIGHT + "X" + "1" + "好\r");
        assertEquals("Erin", store.posts("Talk").get(0).pushes.get(0).author);
    }

    @Test
    public void guestBrowsesReadOnlyAndCannotPostOrPush() throws Exception {
        store.addPost("Talk", "Ming", "既有文章", "內文第一行", "s");
        store.addPush("Talk", 1, BbsStore.PUSH_UP, "Visitor", "好文", "p");
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("GUEST\r");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertTrue(s.isGuest());
        assertFalse(s.isAdmin());
        assertEquals(0, auth.failures);
        assertEquals(4, store.accountCount());
        assertTrue(sink.lastText(), sink.lastText().contains("【看板列表】"));
        assertTrue(sink.lastText(), sink.lastText().contains("guest"));
        s.onText("\r");
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("既有文章"));
        // 列表上發文／推文被擋
        s.onText(CTRL_P);
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("guest 為唯讀參觀模式，請註冊帳號後再發文／推文"));
        s.onText("x");
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("guest 為唯讀參觀模式"));
        // 閱讀文章與推文
        s.onText(RIGHT);
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("內文第一行"));
        assertTrue(sink.lastText(), sink.lastText().contains("推 Visitor: 好文"));
        s.onText("X");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("guest 為唯讀參觀模式，請註冊帳號後再發文／推文"));
        s.onText(CTRL_P);
        assertEquals(BbsSession.State.READ, s.state());
        s.onText("r");
        assertEquals("回文也屬發文", BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("guest 為唯讀參觀模式"));
        // 提示只維持到下一個按鍵
        s.onText(UP);
        assertFalse(sink.lastText().contains("唯讀參觀模式"));
        assertEquals(1, store.posts("Talk").size());
        assertEquals(1, store.posts("Talk").get(0).pushes.size());
    }

    @Test
    public void adminLoginUsesPasswordAndLocksAfterFailures() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("admin\r");
        assertEquals(BbsSession.State.PASSWORD, s.state());
        s.onText("wrong\r");
        assertEquals("密碼錯誤仍停在密碼畫面（#1682）", BbsSession.State.PASSWORD, s.state());
        assertTrue(sink.lastText().contains("密碼錯誤，請重試（Esc 返回暱稱輸入）"));
        assertFalse("密碼不回顯", sink.last().contains("wrong"));
        assertNull("密碼不會變成暱稱", s.nickname());
        s.onText("s3cret\r");
        assertTrue(s.isAdmin());
        assertEquals("站長", s.nickname());
        assertTrue(sink.lastText().contains("(a)新增 (e)編輯 (d)刪除 (u/j)排序"));

        // 第一個連線已經錯 1 次（假的鎖定規則：累計 3 次就鎖）
        FakeSink sink2 = new FakeSink();
        BbsSession s2 = session(sink2, "ip2");
        s2.onText("admin\rx\r");
        assertEquals(BbsSession.State.PASSWORD, s2.state());
        s2.onText("y\r");
        assertEquals("鎖定後仍停在密碼畫面，不會把密碼當暱稱", BbsSession.State.PASSWORD, s2.state());
        assertTrue(sink2.lastText(), sink2.lastText().contains("登入失敗次數過多，請 60 秒後再試"));
        assertEquals(3, auth.failures);
        // 鎖定中連正確密碼都不收，也不再計次
        s2.onText("s3cret\r");
        assertEquals(BbsSession.State.PASSWORD, s2.state());
        assertFalse(s2.isAdmin());
        assertNull(s2.nickname());
        assertEquals(3, auth.failures);
        assertTrue(sink2.lastText().contains("登入失敗次數過多"));
        // 鎖定中重新輸入 admin 也直接擋下
        s2.onText("\u001b");
        assertEquals(BbsSession.State.NICK, s2.state());
        s2.onText("admin\r");
        assertEquals(BbsSession.State.NICK, s2.state());
        assertTrue(sink2.lastText().contains("登入失敗次數過多"));
        assertNull(s2.nickname());
    }

    @Test
    public void wrongPasswordNeverFallsBackToNicknameEntry() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("admin\r");
        for (String bad : new String[] {"bad1\r", "\r"}) {
            s.onText(bad);
            assertEquals(BbsSession.State.PASSWORD, s.state());
            assertNull(s.nickname());
            assertFalse(s.isAdmin());
            assertFalse(sink.last().contains("bad1"));
        }
        // 再打一次正確密碼可成功以站長身分登入（先前失敗兩次，尚未鎖定（假鎖定規則累計 3 次））
        s.onText("s3cret\r");
        assertTrue(s.isAdmin());
        assertEquals("站長", s.nickname());
        assertEquals(BbsSession.State.BOARDS, s.state());
    }

    @Test
    public void passwordScreenIsDistinctMaskedAndEscReturnsToNickname() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        assertTrue(sink.lastText().contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        s.onText("admin\r");
        assertTrue(sink.lastText(), sink.lastText().contains("站長密碼驗證（Esc 返回"));
        assertFalse(sink.lastText().contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        s.onText("abc");
        String row = null;
        for (String r : sink.lastRows()) {
            if (r.contains("站長密碼：")) {
                row = r;
            }
        }
        assertTrue(Arrays.toString(sink.lastRows()), row != null && row.contains("***") && !row.contains("abc"));
        assertFalse(sink.last().contains("abc"));
        s.onText("\u001b");
        assertEquals(BbsSession.State.NICK, s.state());
        assertTrue(sink.lastText().contains("請輸入代號，或以 guest 參觀，或以 new 註冊："));
        assertFalse(sink.lastText().contains("站長密碼驗證"));
        // 回到暱稱畫面後輸入的是暱稱，不是上次未送出的密碼
        s.onText(BbsTestSupport.loginKeys("Visitor"));
        assertEquals("Visitor", s.nickname());
        assertFalse(s.isAdmin());
    }

    @Test
    public void postReadPushBooArrowAndReply() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText(BbsTestSupport.loginKeys("Ming"));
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
        assertTrue(list, list.contains("Ming"));
        assertTrue(list, list.contains("發文成功"));

        s.onText(RIGHT);
        assertEquals(BbsSession.State.READ, s.state());
        String read = sink.lastText();
        assertTrue(read, read.contains("作者  Ming"));
        assertTrue(read, read.contains("標題  哈囉大家"));
        assertTrue(read, read.contains("第二行 https://example.com/a"));
        assertTrue(read, read.contains("※ 發信站: 茶水間 BBS"));

        s.onText("X");
        assertEquals(BbsSession.State.PUSH_TYPE, s.state());
        assertTrue(sink.lastText().contains("1.值得推薦 2.給它噓聲 3.只加→註解"));
        s.onText("1");
        s.onText("好文\r");
        assertEquals(BbsSession.State.READ, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("推 Ming: 好文"));
        assertTrue("推文是綠色", sink.last().contains("\u001b[1;32m推 "));

        s.onText("x2太快了\r");
        assertTrue("冷卻中", sink.lastText().contains("推文太頻繁"));
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.onText("x2不同意\r");
        assertTrue(sink.lastText(), sink.lastText().contains("噓 Ming: 不同意"));
        assertTrue("噓文是紅色", sink.last().contains("\u001b[1;31m噓 "));
        clock.advance(BbsStore.PUSH_GAP_MS);
        s.onText("x3補充一下\r");
        assertTrue(sink.lastText(), sink.lastText().contains("→ Ming: 補充一下"));
        assertTrue("→ 是灰色", sink.last().contains("\u001b[1;30m→ "));
        assertEquals(0, store.post("Talk", 1).score());

        s.onText("r");
        assertEquals(BbsSession.State.TITLE, s.state());
        assertTrue(sink.lastText().contains("Re: 哈囉大家"));
        s.onText("\r");
        assertTrue(sink.lastText(), sink.lastText().contains("※ 引述《Ming》之銘言："));
        assertTrue(sink.lastText(), sink.lastText().contains("> 第一行"));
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
        guest.onText(BbsTestSupport.loginKeys("Visitor") + DOWN + "\r");
        assertEquals(BbsSession.State.POSTS, guest.state());
        guest.onText("d");
        guest.onText("t");
        assertEquals(BbsSession.State.POSTS, guest.state());
        assertEquals(2, store.posts("Dev").size());
        assertFalse(store.posts("Dev").get(0).pinned);

        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "a");
        s.onText("admin\rs3cret\r" + DOWN + "\r");
        assertTrue(sink.lastText().contains("(d)刪文 (t)置底"));
        s.onText(UP + "t");
        assertTrue(store.post("Dev", 1).pinned);
        assertTrue(sink.lastText(), sink.lastText().contains("★"));
        s.onText(UP + "d");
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

    private BbsSession adminSession(FakeSink sink, String source) {
        BbsSession s = session(sink, source);
        s.onText("admin\rs3cret\r");
        assertTrue(s.isAdmin());
        assertEquals(BbsSession.State.BOARDS, s.state());
        return s;
    }

    private static List<String> names(BbsStore store) {
        List<String> out = new ArrayList<>();
        for (BbsStore.Board b : store.boards()) {
            out.add(b.name);
        }
        return out;
    }

    @Test
    public void adminDeletesBoardWithConfirmationAndCancel() throws Exception {
        store.addPost("Dev", "a", "第一篇", "內容", "x1");
        store.addPost("Dev", "b", "第二篇", "內容", "x2");
        FakeSink sink = new FakeSink();
        BbsSession s = adminSession(sink, "a");
        assertTrue(sink.lastText().contains("(d)刪除 (u/j)排序"));
        s.onText(DOWN + "d");
        assertEquals(BbsSession.State.CONFIRM_BOARD_DELETE, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定刪除看板 Dev（含全部 2 篇文章）？按 y 確認，其他鍵取消"));
        // 其他鍵取消
        s.onText("n");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertEquals(4, store.boards().size());
        assertFalse(sink.lastText().contains("確定刪除看板"));
        s.onText("dx");
        assertEquals(4, store.boards().size());
        s.onText("d\r");
        assertEquals("Enter 也是取消", 4, store.boards().size());
        assertTrue(java.nio.file.Files.exists(store.directory().resolve("board-dev.json")));
        // 大寫 Y 也確認
        s.onText("dY");
        assertEquals(BbsSession.State.BOARDS, s.state());
        assertEquals(Arrays.asList("Talk", "Body", "Test"), names(store));
        assertFalse(java.nio.file.Files.exists(store.directory().resolve("board-dev.json")));
        assertTrue(sink.lastText(), sink.lastText().contains("已刪除看板 Dev"));
        // 游標落在原位置的下一個看板（Body），列表不再有 Dev
        assertFalse(sink.lastText().contains("Dev "));
        s.onText("d");
        assertTrue(sink.lastText(), sink.lastText().contains("確定刪除看板 Body"));
        s.onText("y");
        assertEquals(Arrays.asList("Talk", "Test"), names(store));
        // 刪到最後一個會被擋下
        s.onText("dyd");
        s.onText("y");
        assertEquals(1, store.boards().size());
        assertTrue(sink.lastText(), sink.lastText().contains("至少要保留一個看板"));
    }

    @Test
    public void adminMovesBoardsAndCursorFollows() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = adminSession(sink, "a");
        // 在最上面再上移：不變
        s.onText("u");
        assertEquals(Arrays.asList("Talk", "Dev", "Body", "Test"), names(store));
        assertTrue(sink.lastText(), sink.lastText().contains("已在最上面"));
        s.onText("j");
        assertEquals(Arrays.asList("Dev", "Talk", "Body", "Test"), names(store));
        assertTrue(sink.lastText().contains("已下移看板 Talk"));
        // 游標跟著 Talk：再下移一次
        s.onText("J");
        assertEquals(Arrays.asList("Dev", "Body", "Talk", "Test"), names(store));
        s.onText("U");
        assertEquals(Arrays.asList("Dev", "Talk", "Body", "Test"), names(store));
        // 持久化
        assertEquals(Arrays.asList("Dev", "Talk", "Body", "Test"),
                names(new BbsStore(store.directory(), clock::get)));
        // 游標確實跟著：Enter 進入的是 Talk
        s.onText("\r");
        assertEquals(BbsSession.State.POSTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("Talk 看板"));
        s.onText(LEFT);
        // 最下面再下移：不變
        s.onText("\u001b[F");
        s.onText("j");
        assertEquals(Arrays.asList("Dev", "Talk", "Body", "Test"), names(store));
        assertTrue(sink.lastText().contains("已在最下面"));
    }

    @Test
    public void guestCannotDeleteOrMoveBoards() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "g");
        s.onText(BbsTestSupport.loginKeys("Visitor"));
        s.onText(DOWN);
        s.onText("d");
        assertEquals(BbsSession.State.BOARDS, s.state());
        s.onText("y");
        s.onText("u");
        s.onText("j");
        assertEquals(Arrays.asList("Talk", "Dev", "Body", "Test"), names(store));
        assertFalse(sink.lastText().contains("(d)刪除"));
    }

    @Test
    public void sessionsInsideDeletedBoardFallBackToBoardListSafely() throws Exception {
        store.addPost("Dev", "a", "第一篇", "內容", "x1");
        FakeSink guestSink = new FakeSink();
        BbsSession guest = session(guestSink, "g");
        guest.onText(BbsTestSupport.loginKeys("Visitor") + DOWN + "\r");
        assertEquals(BbsSession.State.POSTS, guest.state());
        FakeSink readerSink = new FakeSink();
        BbsSession reader = session(readerSink, "r");
        reader.onText(BbsTestSupport.loginKeys("Tester") + DOWN + "\r\r");
        assertEquals(BbsSession.State.READ, reader.state());
        FakeSink writerSink = new FakeSink();
        BbsSession writer = session(writerSink, "w");
        writer.onText(BbsTestSupport.loginKeys("Author") + DOWN + "\r");
        writer.onText(CTRL_P + "標題\r內容");
        assertEquals(BbsSession.State.BODY, writer.state());

        FakeSink adminSink = new FakeSink();
        BbsSession admin = adminSession(adminSink, "a");
        admin.onText(DOWN + "dy");
        assertNull(store.board("Dev"));

        guest.onText(DOWN);
        assertEquals(BbsSession.State.BOARDS, guest.state());
        assertTrue(guestSink.lastText(), guestSink.lastText().contains("這個看板已被站長刪除"));
        assertFalse(guestSink.lastText().contains("Dev"));
        reader.onText("x");
        assertEquals(BbsSession.State.BOARDS, reader.state());
        assertTrue(readerSink.lastText().contains("這個看板已被站長刪除"));
        writer.onText(CTRL_X);
        assertEquals(BbsSession.State.BOARDS, writer.state());
        assertTrue(writerSink.lastText().contains("這個看板已被站長刪除"));
        assertEquals(0, store.totalPosts());
        // 退回後仍可正常操作
        guest.onText("\r");
        assertEquals(BbsSession.State.POSTS, guest.state());
    }

    @Test
    public void boardListFollowsChangesMadeByOtherSessions() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession a = adminSession(sink, "a");
        FakeSink guestSink = new FakeSink();
        BbsSession guest = session(guestSink, "g");
        guest.onText(BbsTestSupport.loginKeys("Visitor") + DOWN);
        a.onText(DOWN + "dy");
        assertEquals(Arrays.asList("Talk", "Body", "Test"), names(store));
        guest.onText(DOWN);
        assertTrue(guestSink.lastText(), guestSink.lastText().contains("Body"));
        assertFalse(guestSink.lastText().contains("Dev"));
        // 管理員選到的看板被別人刪掉時，刪除不會拋例外
        FakeSink s2 = new FakeSink();
        BbsSession b = adminSession(s2, "b");
        b.onText(DOWN + "d");
        a.onText("dy");
        b.onText("y");
        assertEquals(BbsSession.State.BOARDS, b.state());
        assertTrue(s2.lastText(), s2.lastText().contains("看板不存在"));
    }

    @Test
    public void leavingClosesConnectionWithGoodbye() {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText(BbsTestSupport.loginKeys("Ming") + LEFT);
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
        byte[] all = BbsTestSupport.loginKeys("Tester").getBytes(StandardCharsets.UTF_8);
        s.onBytes(Arrays.copyOfRange(all, 0, 4));
        s.onBytes(Arrays.copyOfRange(all, 4, all.length));
        assertEquals("Tester", s.nickname());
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
        s.onText(BbsTestSupport.loginKeys("Ming") + "\r\r");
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
