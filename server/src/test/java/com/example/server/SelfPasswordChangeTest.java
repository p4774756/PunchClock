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
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 一般帳號自助改密碼：POST /api/account/password。 */
public class SelfPasswordChangeTest {

    private static final String ADMIN_PASSWORD = "admin-test-password";
    private static final String PATH = "/api/account/password";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Gson gson = new Gson();
    private Javalin app;
    private String base;
    private AccountStore accounts;
    private Path accountsDir;

    @Before
    public void start() throws Exception {
        AuthService auth = new AuthService(AuthConfig.from(Map.of(
                "ADMIN_PASSWORD", ADMIN_PASSWORD,
                "HEARTBEAT_SECRET", "global-heartbeat-secret")));
        accountsDir = tmp.newFolder("accounts").toPath();
        accounts = new AccountStore(accountsDir);
        app = new ServerApp(ClientReleaseService.fixed(ClientRelease.NONE), auth, accounts).start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @After
    public void stop() {
        if (app != null) {
            app.stop();
        }
    }

    private static final class Session {
        final String cookie;
        final String csrf;

        Session(String cookie, String csrf) {
            this.cookie = cookie;
            this.csrf = csrf;
        }
    }

    private HttpResponse<String> loginRaw(String username, String password) throws Exception {
        String form = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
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
        Map<String, Object> body = gson.fromJson(res.body(), new TypeToken<Map<String, Object>>() { }.getType());
        return new Session(cookie, String.valueOf(body.get("csrfToken")));
    }

    private HttpResponse<String> send(String method, String path, Session s, String jsonBody, boolean csrf) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("Accept", "application/json");
        if (s != null) {
            b.header("Cookie", s.cookie);
            if (csrf) {
                b.header(CsrfTokens.HEADER, s.csrf);
            }
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json");
        }
        b.method(method, jsonBody == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(jsonBody));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> change(Session s, String current, String next) throws Exception {
        return send("POST", PATH, s, gson.toJson(Map.of("currentPassword", current, "newPassword", next)), true);
    }

    private void createAccount(String username, String password) throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        HttpResponse<String> res = send("POST", "/api/admin/accounts", admin,
                gson.toJson(Map.of("username", username, "password", password)), true);
        assertEquals(res.body(), 200, res.statusCode());
    }

    @Test
    public void memberChangesOwnPasswordAndSessionStays() throws Exception {
        createAccount("amy", "amy-password");
        Session amy = login("amy", "amy-password");
        HttpResponse<String> res = change(amy, "amy-password", "amy-new-password");
        assertEquals(res.body(), 200, res.statusCode());
        assertTrue(res.body().contains("密碼已更新"));

        // 目前的登入維持不變
        HttpResponse<String> session = send("GET", "/api/auth/session", amy, null, false);
        assertEquals(200, session.statusCode());
        assertTrue(session.body().contains("\"authenticated\":true"));
        assertTrue(session.body().contains("\"amy\""));

        assertEquals(401, loginRaw("amy", "amy-password").statusCode());
        assertEquals(200, loginRaw("amy", "amy-new-password").statusCode());

        // 已寫進磁碟：重新載入也是新密碼
        AccountStore reloaded = new AccountStore(accountsDir);
        assertFalse(reloaded.checkPassword("amy", "amy-password"));
        assertTrue(reloaded.checkPassword("amy", "amy-new-password"));
    }

    @Test
    public void wrongCurrentPasswordRejected() throws Exception {
        createAccount("amy", "amy-password");
        Session amy = login("amy", "amy-password");
        HttpResponse<String> res = change(amy, "not-my-password", "amy-new-password");
        assertEquals(400, res.statusCode());
        assertTrue(res.body().contains("目前密碼不正確"));
        HttpResponse<String> missing = send("POST", PATH, amy, gson.toJson(Map.of("newPassword", "amy-new-password")), true);
        assertEquals(400, missing.statusCode());
        assertTrue(accounts.checkPassword("amy", "amy-password"));
        assertFalse(accounts.checkPassword("amy", "amy-new-password"));
    }

    @Test
    public void tooShortOrSameNewPasswordRejected() throws Exception {
        createAccount("amy", "amy-password");
        Session amy = login("amy", "amy-password");
        HttpResponse<String> shortPwd = change(amy, "amy-password", "short");
        assertEquals(400, shortPwd.statusCode());
        assertTrue(shortPwd.body().contains("至少 8 個字"));
        HttpResponse<String> empty = change(amy, "amy-password", "");
        assertEquals(400, empty.statusCode());
        HttpResponse<String> same = change(amy, "amy-password", "amy-password");
        assertEquals(400, same.statusCode());
        assertTrue(accounts.checkPassword("amy", "amy-password"));
    }

    @Test
    public void unauthenticatedRejected() throws Exception {
        createAccount("amy", "amy-password");
        HttpResponse<String> res = change(null, "amy-password", "amy-new-password");
        assertEquals(401, res.statusCode());
        assertTrue(accounts.checkPassword("amy", "amy-password"));
    }

    @Test
    public void adminRejectedAndMissingCsrfRejected() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        HttpResponse<String> res = change(admin, ADMIN_PASSWORD, "another-admin-password");
        assertEquals(403, res.statusCode());
        assertTrue(res.body().contains("管理員密碼"));
        assertEquals(200, loginRaw("admin", ADMIN_PASSWORD).statusCode());

        createAccount("amy", "amy-password");
        Session amy = login("amy", "amy-password");
        HttpResponse<String> noCsrf = send("POST", PATH, amy,
                gson.toJson(Map.of("currentPassword", "amy-password", "newPassword", "amy-new-password")), false);
        assertEquals(403, noCsrf.statusCode());
        assertTrue(accounts.checkPassword("amy", "amy-password"));
    }

    @Test
    public void consoleShowsChangePasswordButtonOnlyMarkupForMembers() throws Exception {
        HttpResponse<String> page = send("GET", "/console", null, null, false);
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("data-change-password"));
        assertTrue(page.body().contains("data-member-only"));
        assertFalse(page.body().contains("打卡"));
    }
}
