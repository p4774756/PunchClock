package com.example.server.auth;

import com.example.server.store.AccountStore;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1926 帳號＋密碼登入、一般帳號 session 與撤銷。 */
public class AuthServiceAccountsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private AuthService auth;
    private AccountStore store;

    @Before
    public void setUp() {
        auth = new AuthService(AuthConfig.from(Map.of(
                "ADMIN_PASSWORD", "admin-secret-pass",
                "HEARTBEAT_SECRET", "global-heartbeat")));
        store = new AccountStore(tmp.getRoot().toPath());
        auth.attachAccountStore(store);
        store.create("amy", "amy-password");
    }

    @Test
    public void authenticateAdminAndMembers() {
        assertEquals("admin", auth.authenticate("admin", "admin-secret-pass"));
        assertEquals("admin", auth.authenticate(" Admin ", "admin-secret-pass"));
        assertEquals("沒填帳號相容舊表單 = admin", "admin", auth.authenticate(null, "admin-secret-pass"));
        assertEquals("admin", auth.authenticate("", "admin-secret-pass"));
        assertNull(auth.authenticate("admin", "amy-password"));
        assertEquals("amy", auth.authenticate("amy", "amy-password"));
        assertNull("一般帳號不能用 admin 密碼", auth.authenticate("amy", "admin-secret-pass"));
        assertNull(auth.authenticate("nobody", "amy-password"));
    }

    @Test
    public void memberSessionIsNotAdmin() {
        String adminSession = auth.createSessionToken("admin");
        String amySession = auth.createSessionToken("amy");
        assertEquals("admin", auth.sessionUserForToken(adminSession));
        assertEquals("amy", auth.sessionUserForToken(amySession));
        assertTrue(auth.isAuthFromCookieHeader("auth=" + adminSession));
        assertFalse("一般帳號沒有站長權限", auth.isAuthFromCookieHeader("auth=" + amySession));
        assertEquals("amy", auth.sessionUserFromCookieHeader("x=1; auth=" + amySession));
        assertEquals("預設 session 是 admin", "admin", auth.sessionUserForToken(auth.createSessionToken()));
    }

    @Test
    public void disablingOrRevokingKillsMemberSessions() {
        String s1 = auth.createSessionToken("amy");
        String s2 = auth.createSessionToken("amy");
        String adminSession = auth.createSessionToken("admin");
        store.setEnabled("amy", false);
        assertNull("停用後 session 立即無效", auth.sessionUserForToken(s1));
        store.setEnabled("amy", true);
        assertEquals(2, auth.revokeSessionsFor("amy"));
        assertNull(auth.sessionUserForToken(s1));
        assertNull(auth.sessionUserForToken(s2));
        assertEquals("admin 不受影響", "admin", auth.sessionUserForToken(adminSession));
        String s3 = auth.createSessionToken("amy");
        store.delete("amy");
        assertNull(auth.sessionUserForToken(s3));
    }

    @Test
    public void withoutAccountStoreOnlyAdminWorks() {
        AuthService plain = new AuthService(AuthConfig.from(Map.of(
                "ADMIN_PASSWORD", "admin-secret-pass",
                "HEARTBEAT_SECRET", "global-heartbeat")));
        assertNull(plain.authenticate("amy", "amy-password"));
        assertNull(plain.sessionUserForToken(plain.createSessionToken("amy")));
        assertTrue(plain.canUseDevice("amy", "any"));
        assertFalse(plain.isDeviceSuspended("any"));
    }
}
