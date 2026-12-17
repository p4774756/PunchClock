package com.example.server;

import com.example.server.auth.AuthConfig;
import com.example.server.auth.AuthService;
import com.example.server.auth.CsrfTokens;
import com.example.server.store.AccountStore;
import com.example.server.store.ClientReleaseService;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import io.javalin.Javalin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1926 整合測試：帳號＋密碼登入、admin 管理帳號、專屬心跳 Token、裝置歸屬與防搶、
 * 一般帳號只看得到自己的裝置、站長 API 403、停用／刪除帳號立刻斷線。
 */
public class MultiAccountConsoleTest {

    private static final String ADMIN_PASSWORD = "admin-test-password";
    private static final String GLOBAL_SECRET = "global-heartbeat-secret";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Gson gson = new Gson();
    private Javalin app;
    private String base;
    private AccountStore accounts;

    @Before
    public void start() throws Exception {
        AuthService auth = new AuthService(AuthConfig.from(Map.of(
                "ADMIN_PASSWORD", ADMIN_PASSWORD,
                "HEARTBEAT_SECRET", GLOBAL_SECRET)));
        accounts = new AccountStore(tmp.newFolder("accounts").toPath());
        app = new ServerApp(ClientReleaseService.fixed(ClientRelease.NONE), auth, accounts).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @After
    public void stop() {
        if (app != null) {
            app.stop();
        }
    }

    // ---------- helpers ----------

    private static final class Session {
        final String cookie;
        final String csrf;
        final Map<String, Object> body;

        Session(String cookie, String csrf, Map<String, Object> body) {
            this.cookie = cookie;
            this.csrf = csrf;
            this.body = body;
        }
    }

    private HttpResponse<String> loginRaw(String username, String password) throws Exception {
        String form = (username == null ? "" : "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8) + "&")
                + "password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
        return http.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private Session login(String username, String password) throws Exception {
        HttpResponse<String> res = loginRaw(username, password);
        assertEquals("login " + username + " -> " + res.body(), 200, res.statusCode());
        String cookie = null;
        for (String h : res.headers().allValues("Set-Cookie")) {
            if (h.startsWith("auth=")) {
                cookie = h.split(";", 2)[0];
            }
        }
        assertNotNull(cookie);
        Map<String, Object> body = json(res.body());
        return new Session(cookie, String.valueOf(body.get("csrfToken")), body);
    }

    private HttpResponse<String> send(String method, String path, Session s, String jsonBody) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Accept", "application/json");
        if (s != null) {
            b.header("Cookie", s.cookie).header(CsrfTokens.HEADER, s.csrf);
        }
        HttpRequest.BodyPublisher pub = jsonBody == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(jsonBody);
        if (jsonBody != null) {
            b.header("Content-Type", "application/json");
        }
        b.method(method, pub);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> bearer(String method, String path, String token, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> heartbeat(String token, String clientId) throws Exception {
        return bearer("POST", "/api/heartbeat", token, Map.of(
                "clientId", clientId,
                "status", "ONLINE",
                "tasks", List.of(Map.of("id", "t1", "name", "早上", "status", "SCHEDULED",
                        "targetTime", "2026-12-18 08:00:00"))));
    }

    private Map<String, Object> json(String body) {
        return gson.fromJson(body, new TypeToken<Map<String, Object>>() { }.getType());
    }

    @SuppressWarnings("unchecked")
    private List<String> statusIds(Session s) throws Exception {
        HttpResponse<String> res = send("GET", "/api/status", s, null);
        assertEquals(res.body(), 200, res.statusCode());
        List<String> ids = new ArrayList<>();
        for (Object o : (List<Object>) json(res.body()).get("clients")) {
            ids.add(String.valueOf(((Map<String, Object>) o).get("clientId")));
        }
        return ids;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> statusClient(Session s, String id) throws Exception {
        HttpResponse<String> res = send("GET", "/api/status", s, null);
        for (Object o : (List<Object>) json(res.body()).get("clients")) {
            Map<String, Object> c = (Map<String, Object>) o;
            if (id.equals(c.get("clientId"))) {
                return c;
            }
        }
        return null;
    }

    private String createAccount(Session admin, String username, String password) throws Exception {
        HttpResponse<String> res = send("POST", "/api/admin/accounts", admin,
                gson.toJson(Map.of("username", username, "password", password)));
        assertEquals(res.body(), 200, res.statusCode());
        Object token = json(res.body()).get("heartbeatToken");
        assertNotNull(token);
        return String.valueOf(token);
    }

    // ---------- tests ----------

    @Test
    public void adminLoginWithUsernameAndLegacyPasswordOnly() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        assertEquals("admin", admin.body.get("username"));
        assertEquals(Boolean.TRUE, admin.body.get("admin"));
        Session legacy = login(null, ADMIN_PASSWORD);
        assertEquals("admin", legacy.body.get("username"));
        assertEquals(401, loginRaw("admin", "wrong-password").statusCode());
        HttpResponse<String> page = send("GET", "/console", admin, null);
        assertTrue(page.body().contains("is-authenticated is-admin"));
        assertTrue(page.body().contains("window.PUNCHCLOCK_IS_ADMIN = true"));
        String loginPage = http.send(HttpRequest.newBuilder(URI.create(base + "/login")).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).body();
        assertTrue(loginPage.contains("name=\"username\""));
        assertFalse(loginPage.contains("打卡"));
    }

    @Test
    public void adminManagesAccountsAndMemberLogsIn() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        createAccount(admin, "amy", "amy-password");
        HttpResponse<String> list = send("GET", "/api/admin/accounts", admin, null);
        assertEquals(200, list.statusCode());
        assertTrue(list.body().contains("\"amy\""));
        assertFalse("列表不洩漏雜湊或 Token", list.body().contains("passwordHash") || list.body().contains("tokenHash"));
        assertEquals(409, send("POST", "/api/admin/accounts", admin,
                gson.toJson(Map.of("username", "amy", "password", "amy-password"))).statusCode());
        assertEquals("沒帶 CSRF 擋下", 403, send("POST", "/api/admin/accounts",
                new Session(admin.cookie, "bad", admin.body),
                gson.toJson(Map.of("username", "bob", "password", "bob-password"))).statusCode());

        Session amy = login("amy", "amy-password");
        assertEquals(Boolean.FALSE, amy.body.get("admin"));
        Map<String, Object> session = json(send("GET", "/api/auth/session", amy, null).body());
        assertEquals("amy", session.get("username"));
        assertEquals(Boolean.FALSE, session.get("admin"));
        String page = send("GET", "/console", amy, null).body();
        assertTrue(page.contains("is-authenticated is-member"));
        assertTrue(page.contains("window.PUNCHCLOCK_IS_ADMIN = false"));

        // 重設密碼：舊 session 失效、新密碼可登入
        assertEquals(200, send("POST", "/api/admin/accounts/amy/password", admin,
                gson.toJson(Map.of("password", "amy-new-password"))).statusCode());
        assertEquals(Boolean.FALSE, json(send("GET", "/api/auth/session", amy, null).body()).get("authenticated"));
        assertEquals(401, loginRaw("amy", "amy-password").statusCode());
        login("amy", "amy-new-password");
    }

    @Test
    public void membersGet403OnAdminOnlyApis() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        createAccount(admin, "amy", "amy-password");
        Session amy = login("amy", "amy-password");
        assertEquals(403, send("GET", "/api/admin/accounts", amy, null).statusCode());
        assertEquals(403, send("POST", "/api/admin/accounts", amy,
                gson.toJson(Map.of("username", "eve", "password", "eve-password"))).statusCode());
        assertEquals(403, send("DELETE", "/api/admin/accounts/amy", amy, null).statusCode());
        assertEquals(403, send("GET", "/api/admin/home-about", amy, null).statusCode());
        assertEquals(403, send("PUT", "/api/admin/home-about", amy, gson.toJson(Map.of("text", "x"))).statusCode());
        assertEquals(403, send("DELETE", "/api/admin/home-photo", amy, null).statusCode());
        assertEquals(403, send("DELETE", "/api/admin/illustrations/abc", amy, null).statusCode());
        assertFalse(accounts.exists("eve"));
        // admin 仍可用
        assertEquals(200, send("GET", "/api/admin/home-about", admin, null).statusCode());
    }

    @Test
    public void exclusiveTokenOwnsDevicesAndBlocksHijack() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");
        String bobToken = createAccount(admin, "bob", "bob-password");

        assertEquals(200, heartbeat(GLOBAL_SECRET, "office").statusCode());
        assertEquals(200, heartbeat(amyToken, "amy-pc").statusCode());
        assertEquals("一個帳號多台裝置", 200, heartbeat(amyToken, "amy-laptop").statusCode());
        assertEquals(200, heartbeat(bobToken, "bob-pc").statusCode());
        assertEquals(401, heartbeat("not-a-token", "x").statusCode());

        HttpResponse<String> hijack = heartbeat(bobToken, "amy-pc");
        assertEquals(403, hijack.statusCode());
        assertTrue(hijack.body().contains("DEVICE_OWNED"));
        assertEquals("admin Token 也不能蓋掉別人的裝置", 403, heartbeat(GLOBAL_SECRET, "amy-pc").statusCode());
        assertEquals(403, heartbeat(amyToken, "office").statusCode());

        Session amy = login("amy", "amy-password");
        List<String> amySees = statusIds(amy);
        assertEquals(2, amySees.size());
        assertTrue(amySees.contains("amy-pc") && amySees.contains("amy-laptop"));
        List<String> adminSees = statusIds(admin);
        assertTrue(adminSees.containsAll(List.of("office", "amy-pc", "amy-laptop", "bob-pc")));
        assertEquals("amy", statusClient(admin, "amy-pc").get("owner"));
        assertEquals("admin", statusClient(admin, "office").get("owner"));

        // 單台裝置操作：只能動自己的
        assertEquals(200, send("POST", "/api/clients/amy-pc/cancel-task/t1", amy, null).statusCode());
        assertEquals(403, send("POST", "/api/clients/office/cancel-task/t1", amy, null).statusCode());
        assertEquals(403, send("POST", "/api/clients/bob-pc/cancel-schedule", amy, null).statusCode());
        assertEquals(403, send("DELETE", "/api/clients/office", amy, null).statusCode());
        assertEquals(403, send("DELETE", "/api/clients/never-seen", amy, null).statusCode());
        assertEquals("admin 可以操作所有裝置", 200, send("POST", "/api/clients/bob-pc/cancel-schedule", admin, null).statusCode());
        assertTrue(statusIds(admin).contains("office"));
        assertEquals(401, send("GET", "/api/status", null, null).statusCode());
    }

    @Test
    public void crossAccountChatWorksButSenderSpoofingIsBlocked() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");
        heartbeat(GLOBAL_SECRET, "office");
        heartbeat(amyToken, "amy-pc");
        HttpResponse<String> ok = bearer("POST", "/api/peer/message", amyToken,
                Map.of("toClientId", "office", "fromClientId", "amy-pc", "text", "午安"));
        assertEquals(ok.body(), 200, ok.statusCode());
        HttpResponse<String> back = bearer("POST", "/api/peer/message", GLOBAL_SECRET,
                Map.of("toClientId", "amy-pc", "fromClientId", "office", "text", "收到"));
        assertEquals(200, back.statusCode());
        HttpResponse<String> spoof = bearer("POST", "/api/peer/message", amyToken,
                Map.of("toClientId", "amy-pc", "fromClientId", "office", "text", "假冒"));
        assertEquals(403, spoof.statusCode());
    }

    @Test
    public void disablingAccountRevokesSessionTokenChatAndRelayUntilReenabled() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");
        heartbeat(GLOBAL_SECRET, "office");
        assertEquals(200, heartbeat(amyToken, "amy-pc").statusCode());
        Session amy = login("amy", "amy-password");
        assertEquals(200, send("GET", "/api/status", amy, null).statusCode());

        assertEquals(200, send("POST", "/api/admin/accounts/amy/enabled", admin,
                gson.toJson(Map.of("enabled", false))).statusCode());
        assertEquals(Boolean.FALSE, json(send("GET", "/api/auth/session", amy, null).body()).get("authenticated"));
        assertEquals(401, send("GET", "/api/status", amy, null).statusCode());
        assertEquals(401, loginRaw("amy", "amy-password").statusCode());
        assertEquals(401, heartbeat(amyToken, "amy-pc").statusCode());
        assertEquals(401, bearer("POST", "/api/peer/message", amyToken,
                Map.of("toClientId", "office", "fromClientId", "amy-pc", "text", "hi")).statusCode());
        assertEquals(401, bearer("POST", "/api/peer/relay", amyToken,
                Map.of("toClientId", "office", "fromClientId", "amy-pc", "filename", "a.txt", "size", 3)).statusCode());
        assertEquals(401, bearer("GET", "/api/client/events?deviceId=amy-pc", amyToken, null).statusCode());
        assertFalse("裝置從清單消失", statusIds(admin).contains("amy-pc"));
        HttpResponse<String> toDisabled = bearer("POST", "/api/peer/message", GLOBAL_SECRET,
                Map.of("toClientId", "amy-pc", "fromClientId", "office", "text", "hi"));
        assertEquals("不再送訊息給停用帳號的裝置", 403, toDisabled.statusCode());
        assertEquals("停用仍保留歸屬", 403, heartbeat(GLOBAL_SECRET, "amy-pc").statusCode());

        assertEquals(200, send("POST", "/api/admin/accounts/amy/enabled", admin,
                gson.toJson(Map.of("enabled", true))).statusCode());
        assertEquals(200, heartbeat(amyToken, "amy-pc").statusCode());
        assertTrue(statusIds(admin).contains("amy-pc"));
        assertEquals("舊 session 不會復活，要重新登入", 401, send("GET", "/api/status", amy, null).statusCode());
        login("amy", "amy-password");
    }

    @Test
    public void resetTokenAndDeleteAccount() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String oldToken = createAccount(admin, "amy", "amy-password");
        assertEquals(200, heartbeat(oldToken, "amy-pc").statusCode());
        HttpResponse<String> reset = send("POST", "/api/admin/accounts/amy/token", admin, null);
        assertEquals(200, reset.statusCode());
        String newToken = String.valueOf(json(reset.body()).get("heartbeatToken"));
        assertEquals(401, heartbeat(oldToken, "amy-pc").statusCode());
        assertEquals(200, heartbeat(newToken, "amy-pc").statusCode());

        Session amy = login("amy", "amy-password");
        assertEquals(200, send("DELETE", "/api/admin/accounts/amy", admin, null).statusCode());
        assertEquals(401, send("GET", "/api/status", amy, null).statusCode());
        assertEquals(401, heartbeat(newToken, "amy-pc").statusCode());
        assertEquals(401, loginRaw("amy", "amy-password").statusCode());
        assertFalse(statusIds(admin).contains("amy-pc"));
        assertEquals("刪除後裝置 ID 釋出", 200, heartbeat(GLOBAL_SECRET, "amy-pc").statusCode());
        assertEquals(404, send("DELETE", "/api/admin/accounts/amy", admin, null).statusCode());
    }

    @Test
    public void memberLoginFailuresShareExistingLockout() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        createAccount(admin, "amy", "amy-password");
        for (int i = 0; i < 4; i++) {
            assertEquals(401, loginRaw("amy", "wrong-" + i).statusCode());
        }
        HttpResponse<String> fifth = loginRaw("amy", "wrong-5");
        assertEquals(403, fifth.statusCode());
        assertTrue(fifth.body().contains("locked"));
        assertEquals("鎖定中連正確密碼也不行", 403, loginRaw("amy", "amy-password").statusCode());
        assertEquals(403, loginRaw("admin", ADMIN_PASSWORD).statusCode());
    }

    @Test
    public void deletingDeviceReleasesOwnershipSoAnotherAccountCanUseSameId() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");
        String bobToken = createAccount(admin, "bob", "bob-password");

        assertEquals(200, heartbeat(GLOBAL_SECRET, "company-worker").statusCode());
        assertEquals("admin", accounts.ownerOf("company-worker"));

        // 同事改貼自己的新 Token，但裝置 ID 還是舊的 → 403 DEVICE_OWNED
        HttpResponse<String> owned = heartbeat(amyToken, "company-worker");
        assertEquals(403, owned.statusCode());
        assertTrue(owned.body().contains("DEVICE_OWNED"));

        // 別的一般帳號不能移除不屬於自己的裝置，歸屬也不會被釋放
        Session bob = login("bob", "bob-password");
        assertEquals(403, send("DELETE", "/api/clients/company-worker", bob, null).statusCode());
        assertEquals("admin", accounts.ownerOf("company-worker"));

        // admin 在裝置管理移除舊裝置 → 一併釋放歸屬
        assertEquals(200, send("DELETE", "/api/clients/company-worker", admin, null).statusCode());
        assertNull(accounts.ownerOf("company-worker"));
        assertEquals("新帳號用原本的裝置 ID 就能連上", 200, heartbeat(amyToken, "company-worker").statusCode());
        assertEquals("amy", accounts.ownerOf("company-worker"));
        assertEquals(403, heartbeat(bobToken, "company-worker").statusCode());

        // 一般帳號移除自己的裝置後，也能讓別的帳號接手
        Session amy = login("amy", "amy-password");
        assertEquals(200, send("DELETE", "/api/clients/company-worker", amy, null).statusCode());
        assertNull(accounts.ownerOf("company-worker"));
        assertEquals(200, heartbeat(bobToken, "company-worker").statusCode());
        assertEquals("bob", accounts.ownerOf("company-worker"));

        // 移除沒登記過的裝置 ID 也不會出錯
        assertEquals(200, send("DELETE", "/api/clients/never-seen", admin, null).statusCode());
    }
}
