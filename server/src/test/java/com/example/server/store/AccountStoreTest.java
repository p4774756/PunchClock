package com.example.server.store;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1926 一般帳號、專屬心跳 Token 與裝置歸屬。 */
public class AccountStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private AccountStore store() throws Exception {
        return new AccountStore(tmp.getRoot().toPath().resolve("accounts"));
    }

    @Test
    public void createReturnsTokenOnceAndValidatesInput() throws Exception {
        AccountStore s = store();
        AccountStore.Result r = s.create("Amy", "password123");
        assertTrue(r.message, r.ok);
        assertNotNull(r.token);
        assertTrue(r.token.length() >= 40);
        assertTrue("帳號轉小寫", s.exists("amy"));
        assertEquals("amy", s.ownerForToken(r.token));
        assertEquals(409, s.create("amy", "password123").status);
        assertEquals(400, s.create("admin", "password123").status);
        assertEquals(400, s.create("root", "password123").status);
        assertEquals(400, s.create("a", "password123").status);
        assertEquals(400, s.create("有中文", "password123").status);
        assertEquals(400, s.create("bob", "short").status);
        assertFalse(s.exists("bob"));
    }

    @Test
    public void passwordsAndTokensAreNeverStoredInPlaintext() throws Exception {
        AccountStore s = store();
        AccountStore.Result r = s.create("amy", "password123");
        Path file = s.directory().resolve("accounts.json");
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertFalse(json.contains("password123"));
        assertFalse(json.contains(r.token));
        assertTrue("密碼是 bcrypt", json.contains("$2a$"));
    }

    @Test
    public void checkPasswordRespectsEnabledFlag() throws Exception {
        AccountStore s = store();
        String token = s.create("amy", "password123").token;
        assertTrue(s.checkPassword("amy", "password123"));
        assertTrue(s.checkPassword(" AMY ", "password123"));
        assertFalse(s.checkPassword("amy", "wrong-password"));
        assertFalse(s.checkPassword("nobody", "password123"));
        assertTrue(s.setEnabled("amy", false).ok);
        assertFalse(s.checkPassword("amy", "password123"));
        assertNull("停用後 Token 失效", s.ownerForToken(token));
        assertFalse(s.isActive("amy"));
        assertTrue(s.setEnabled("amy", true).ok);
        assertEquals("重新啟用恢復", "amy", s.ownerForToken(token));
    }

    @Test
    public void resetTokenInvalidatesOldOne() throws Exception {
        AccountStore s = store();
        String oldToken = s.create("amy", "password123").token;
        AccountStore.Result r = s.resetToken("amy");
        assertTrue(r.ok);
        assertNull(s.ownerForToken(oldToken));
        assertEquals("amy", s.ownerForToken(r.token));
        assertTrue(s.resetPassword("amy", "another-pass").ok);
        assertTrue(s.checkPassword("amy", "another-pass"));
        assertFalse(s.checkPassword("amy", "password123"));
        assertEquals(404, s.resetToken("nobody").status);
    }

    @Test
    public void claimBlocksOtherAccountsFromHijackingDeviceId() throws Exception {
        AccountStore s = store();
        s.create("amy", "password123");
        assertTrue(s.claim("amy-pc", "amy"));
        assertTrue("同一帳號重複心跳沒事", s.claim("amy-pc", "amy"));
        assertFalse("admin 也不能蓋掉別人的裝置", s.claim("amy-pc", "admin"));
        assertTrue(s.claim("office", "admin"));
        assertFalse("一般帳號不能搶 admin 的裝置", s.claim("office", "amy"));
        assertEquals("amy", s.ownerOf("amy-pc"));
        assertEquals("admin", s.effectiveOwnerOf("never-seen"));
        assertNull(s.ownerOf("never-seen"));
        assertTrue(s.canUseDevice("never-seen", "amy"));
        assertFalse(s.canUseDevice("office", "amy"));
        assertEquals(List.of("amy-pc"), s.devicesOf("amy"));
    }

    @Test
    public void suspendedDevicesFollowAccountState() throws Exception {
        AccountStore s = store();
        s.create("amy", "password123");
        s.claim("amy-pc", "amy");
        s.claim("office", "admin");
        assertFalse(s.isDeviceSuspended("amy-pc"));
        s.setEnabled("amy", false);
        assertTrue(s.isDeviceSuspended("amy-pc"));
        assertFalse(s.isDeviceSuspended("office"));
        assertFalse("停用仍保留歸屬，別人不能接手", s.claim("amy-pc", "admin"));
    }

    @Test
    public void deleteReleasesDevicesAndPersistsAcrossRestart() throws Exception {
        AccountStore s = store();
        String token = s.create("amy", "password123").token;
        s.create("bob", "password123");
        s.claim("amy-pc", "amy");
        s.claim("bob-pc", "bob");
        s.claim("office", "admin");

        AccountStore reloaded = store();
        assertEquals("amy", reloaded.ownerForToken(token));
        assertEquals("amy", reloaded.ownerOf("amy-pc"));
        assertEquals("admin", reloaded.ownerOf("office"));
        assertTrue(reloaded.checkPassword("bob", "password123"));

        AccountStore.Result r = reloaded.delete("amy");
        assertTrue(r.ok);
        assertEquals(List.of("amy-pc"), r.devices);
        assertNull(reloaded.ownerForToken(token));
        assertNull(reloaded.ownerOf("amy-pc"));
        assertFalse(reloaded.checkPassword("amy", "password123"));

        AccountStore again = store();
        assertFalse(again.exists("amy"));
        assertEquals("bob", again.ownerOf("bob-pc"));
        List<Map<String, Object>> list = again.list();
        assertEquals(1, list.size());
        assertEquals("bob", list.get(0).get("username"));
        assertEquals(List.of("bob-pc"), list.get(0).get("devices"));
    }

    @Test
    public void releaseDeviceFreesOwnershipAcrossReloadAndLetsAnotherAccountClaim() throws Exception {
        AccountStore s = store();
        s.create("amy", "password123");
        s.create("bob", "password123");
        s.claim("shared-pc", "amy");
        s.claim("amy-laptop", "amy");
        assertFalse("別的帳號原本不能用", s.claim("shared-pc", "bob"));

        assertFalse("沒登記過的裝置 ID 是 no-op", s.releaseDevice("never-seen"));
        assertFalse(s.releaseDevice(null));
        assertFalse(s.releaseDevice("  "));

        assertTrue("正規化後一樣找得到", s.releaseDevice("  shared-pc "));
        assertNull(s.ownerOf("shared-pc"));
        assertFalse("釋放後再釋放一次是 no-op", s.releaseDevice("shared-pc"));
        assertEquals("其他裝置不受影響", "amy", s.ownerOf("amy-laptop"));

        AccountStore reloaded = store();
        assertNull("釋放有存檔，重啟後仍是未歸屬", reloaded.ownerOf("shared-pc"));
        assertEquals("amy", reloaded.ownerOf("amy-laptop"));
        assertTrue("釋放後 bob 可以接手", reloaded.claim("shared-pc", "bob"));
        assertEquals("bob", reloaded.ownerOf("shared-pc"));
        assertFalse("換人後原本的 amy 不能再蓋回去", reloaded.claim("shared-pc", "amy"));
    }
}
