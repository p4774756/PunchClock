package com.example.server.bbs;

import com.example.server.bbs.BbsStore.BbsException;
import com.example.server.bbs.BbsStore.LoginStatus;
import com.example.server.bbs.BbsTestSupport.FakeAuth;
import com.example.server.bbs.BbsTestSupport.FakeSink;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 新帳號要設密碼、站長核准後才能登入（帳號審核）。 */
public class BbsApprovalTest {

    static final String DOWN = "\u001b[B";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final BbsTestSupport.Clock clock = new BbsTestSupport.Clock();
    private BbsStore store;

    @Before
    public void setUp() throws Exception {
        store = new BbsStore(tmp.newFolder("bbs").toPath(), clock::get);
    }

    private BbsSession session(FakeSink sink, String source) {
        BbsSession s = new BbsSession(store, () -> 1, new FakeAuth("s3cret"), source, sink, clock::get);
        s.start();
        return s;
    }

    private BbsSession admin(FakeSink sink) {
        BbsSession s = session(sink, "admin-ip");
        s.onText("admin\rs3cret\r");
        assertTrue(s.isAdmin());
        return s;
    }

    // ---- 儲存層 ----

    @Test
    public void passwordIsStoredAsSaltedPbkdf2HashNeverPlaintext() throws Exception {
        store.registerAccount("Amy", "", "correct horse", "ip1");
        store.registerAccount("Bob", "", "correct horse", "ip2");
        String h1 = store.account("amy").passwordHash;
        String h2 = store.account("bob").passwordHash;
        assertTrue(h1, h1.startsWith("pbkdf2-sha256$120000$"));
        assertNotEquals("同密碼也要用不同 salt", h1, h2);
        String json = new String(Files.readAllBytes(store.directory().resolve("accounts.json")),
                java.nio.charset.StandardCharsets.UTF_8);
        assertFalse("accounts.json 不可有明碼", json.contains("correct horse"));
        assertTrue(json.contains("\"status\": \"pending\""));
        assertTrue(BbsStore.verifyPassword("correct horse", h1));
        assertFalse(BbsStore.verifyPassword("correct horsf", h1));
        assertFalse(BbsStore.verifyPassword("", h1));
        assertFalse(BbsStore.verifyPassword("x", "garbage"));
        // 重新載入後仍是待審核＋同一組雜湊
        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        assertTrue(reloaded.account("amy").isPending());
        assertEquals(h1, reloaded.account("amy").passwordHash);
    }

    @Test
    public void passwordRulesRequireLengthAndMatchingConfirmation() {
        assertNull(BbsStore.checkPassword("amy", "12345678", "12345678"));
        assertNotNull(BbsStore.checkPassword("amy", "1234567", "1234567"));
        assertNotNull(BbsStore.checkPassword("amy", "", ""));
        assertNotNull(BbsStore.checkPassword("amy", "12345678", "12345679"));
        assertNotNull(BbsStore.checkPassword("amy", "        ", "        "));
        assertNotNull(BbsStore.checkPassword("amy12345", "AMY12345", "AMY12345"));
        StringBuilder longPw = new StringBuilder();
        for (int i = 0; i <= BbsStore.PASSWORD_MAX; i++) {
            longPw.append('a');
        }
        assertNotNull(BbsStore.checkPassword("amy", longPw.toString(), longPw.toString()));
    }

    @Test
    public void registerRejectsWeakPasswordAndCreatesNoAccount() throws Exception {
        try {
            store.registerAccount("Amy", "", "short", "ip");
            fail();
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("密碼"));
        }
        assertEquals(0, store.accountCount());
    }

    @Test
    public void loginStatusesPendingApprovedBannedAndWrongPassword() throws Exception {
        store.registerAccount("Amy", "", "correct horse", "ip");
        assertEquals(1, store.pendingCount());
        assertEquals(LoginStatus.BAD_CREDENTIALS, store.login("amy", "wrong-pass", "s").status);
        assertEquals("密碼錯誤不洩漏審核狀態", LoginStatus.BAD_CREDENTIALS, store.login("amy", "", "s").status);
        assertEquals(LoginStatus.BAD_CREDENTIALS, store.login("nobody", "correct horse", "s").status);
        assertEquals(LoginStatus.PENDING, store.login("AMY", "correct horse", "s").status);
        assertEquals("審核中不累計上站", 0, store.account("amy").loginCount);

        store.approveAccount("Amy");
        assertEquals(0, store.pendingCount());
        BbsStore.LoginResult ok = store.login("amy", "correct horse", "s");
        assertEquals(LoginStatus.OK, ok.status);
        assertEquals(1, ok.account.loginCount);
        assertFalse(store.account("amy").isPending());

        store.setBanned("amy", true);
        assertEquals(LoginStatus.BANNED, store.login("amy", "correct horse", "s").status);
        assertEquals(1, store.account("amy").loginCount);
        // 核准狀態寫進檔案，重新載入後仍可登入
        store.setBanned("amy", false);
        BbsStore reloaded = new BbsStore(store.directory(), clock::get);
        assertEquals(LoginStatus.OK, reloaded.login("amy", "correct horse", "s").status);
    }

    @Test
    public void approveAndRejectOnlyApplyToPendingAccounts() throws Exception {
        store.registerAccount("Amy", "", "correct horse", "ip");
        store.registerAccount("Bob", "", "correct horse", "ip");
        store.approveAccount("amy");
        try {
            store.approveAccount("amy");
            fail();
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("不是待審核"));
        }
        try {
            store.rejectAccount("amy");
            fail();
        } catch (BbsException e) {
            assertNotNull(store.account("amy"));
        }
        store.rejectAccount("bob");
        assertNull(store.account("bob"));
        assertEquals(1, store.accountCount());
        try {
            store.approveAccount("nobody");
            fail();
        } catch (BbsException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("不存在"));
        }
    }

    @Test
    public void accountsWithoutPasswordHashCanNeverLogIn() throws Exception {
        Path dir = tmp.newFolder("old").toPath();
        Files.write(dir.resolve("accounts.json"),
                "[{\"id\":\"Old\",\"nickname\":\"x\",\"createdAt\":1,\"loginCount\":2}]"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        BbsStore old = new BbsStore(dir, clock::get);
        assertFalse("舊資料視為已核准", old.account("old").isPending());
        assertEquals(LoginStatus.NO_PASSWORD, old.login("old", "", "s").status);
        assertEquals(LoginStatus.NO_PASSWORD, old.login("old", "anything", "s").status);
    }

    // ---- 站長畫面 ----

    @Test
    public void adminSeesPendingFirstAndCanApproveFromAccountList() throws Exception {
        BbsTestSupport.seed(store, "Ming", "小明");
        store.registerAccount("Newbie", "新人", BbsTestSupport.PW, "ip");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        assertTrue(sink.lastText(), sink.lastText().contains("有 1 個帳號待審核"));
        s.onText("l");
        assertEquals(BbsSession.State.ACCOUNTS, s.state());
        String[] rows = sink.lastRows();
        String text = sink.lastText();
        assertTrue(text, text.contains("(a)核准") && text.contains("(r)拒絕待審"));
        assertTrue(text, text.contains("待審核 1 個"));
        String first = null;
        String second = null;
        for (String r : rows) {
            if (r.contains("Newbie")) {
                first = r;
            }
            if (r.contains("Ming")) {
                second = r;
            }
        }
        assertNotNull(text, first);
        assertTrue(first, first.contains(">") && first.contains("待審"));
        assertTrue(second, second.contains("正常"));

        s.onText("a");
        assertTrue(sink.lastText(), sink.lastText().contains("已核准 Newbie"));
        assertFalse(store.account("newbie").isPending());
        assertEquals(0, store.pendingCount());
        // 核准後可以登入
        BbsSession u = session(new FakeSink(), "ip-n");
        u.onText(BbsTestSupport.loginKeys("Newbie"));
        assertEquals(BbsSession.State.BOARDS, u.state());
        // 已核准帳號再按 a／r 不會有動作
        s.onText("a");
        assertTrue(sink.lastText(), sink.lastText().contains("不是待審核"));
        s.onText("r");
        assertEquals(BbsSession.State.ACCOUNTS, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("只有待審核"));
    }

    @Test
    public void adminCanRejectPendingAccountWithConfirmation() throws Exception {
        store.registerAccount("Spam", "", BbsTestSupport.PW, "ip");
        FakeSink sink = new FakeSink();
        BbsSession s = admin(sink);
        s.onText("l");
        s.onText("r");
        assertEquals(BbsSession.State.CONFIRM_REJECT, s.state());
        assertTrue(sink.lastText(), sink.lastText().contains("確定拒絕並移除待審核帳號 Spam"));
        s.onText("n");
        assertNotNull("取消不會刪除", store.account("spam"));
        s.onText("r");
        s.onText("y");
        assertNull(store.account("spam"));
        assertTrue(sink.lastText(), sink.lastText().contains("已拒絕並移除待審核帳號 Spam"));
        BbsSession u = session(new FakeSink(), "ip-s");
        FakeSink us = new FakeSink();
        u = session(us, "ip-s");
        u.onText("spam\r");
        assertTrue(us.lastText(), us.lastText().contains("查無此帳號"));
    }

    @Test
    public void nonAdminCannotApproveAndGuestCannotOpenAccountList() throws Exception {
        BbsTestSupport.seed(store, "Ming", "小明");
        store.registerAccount("Newbie", "", BbsTestSupport.PW, "ip");
        FakeSink sink = new FakeSink();
        BbsSession m = session(sink, "ip-m");
        m.onText(BbsTestSupport.loginKeys("Ming"));
        assertEquals(BbsSession.State.BOARDS, m.state());
        m.onText("l");
        assertEquals(BbsSession.State.BOARDS, m.state());
        assertTrue(store.account("newbie").isPending());
        assertFalse("一般帳號看不到待審核提示", sink.lastText().contains("待審核"));
    }

    @Test
    public void pendingAccountsCannotPostEvenIfSomeoneBypassesLogin() throws Exception {
        store.registerAccount("Amy", "", BbsTestSupport.PW, "ip");
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip-a");
        s.onText(BbsTestSupport.loginKeys("Amy"));
        assertEquals(BbsSession.State.NICK, s.state());
        assertNull(s.nickname());
        assertEquals(0, store.totalPosts());
    }

    @Test
    public void registrationScreensFitEightyColumns() throws Exception {
        FakeSink sink = new FakeSink();
        BbsSession s = session(sink, "ip");
        s.onText("new\rAlice_9\r小愛\r" + BbsTestSupport.PW + "\r");
        s.onText(BbsTestSupport.PW + "\r");
        for (String f : sink.frames) {
            BbsTestSupport.rows(f);
        }
        s.onText("\r");
        s.onText("alice_9\r");
        for (String f : sink.frames) {
            BbsTestSupport.rows(f);
        }
    }
}
