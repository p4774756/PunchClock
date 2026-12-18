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
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * #1970 管理員直接移除仍在線（最近有心跳、還沒過 5 分鐘離線門檻）的裝置，
 * 立刻釋放帳號歸屬，新 Token 用同一個裝置 ID 不必等 5 分鐘就能連上。
 */
public class RemoveOnlineDeviceTest {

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

    private static final class Session {
        final String cookie;
        final String csrf;

        Session(String cookie, String csrf) {
            this.cookie = cookie;
            this.csrf = csrf;
        }
    }

    private Session login(String username, String password) throws Exception {
        String form = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(base + "/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals("login " + username + " -> " + res.body(), 200, res.statusCode());
        String cookie = null;
        for (String h : res.headers().allValues("Set-Cookie")) {
            if (h.startsWith("auth=")) {
                cookie = h.split(";", 2)[0];
            }
        }
        assertNotNull(cookie);
        Map<String, Object> body = json(res.body());
        return new Session(cookie, String.valueOf(body.get("csrfToken")));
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

    private HttpResponse<String> heartbeat(String token, String clientId) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + "/api/heartbeat"))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(Map.of(
                        "clientId", clientId, "status", "ONLINE", "tasks", List.of()))));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String createAccount(Session admin, String username, String password) throws Exception {
        HttpResponse<String> res = send("POST", "/api/admin/accounts", admin,
                gson.toJson(Map.of("username", username, "password", password)));
        assertEquals(res.body(), 200, res.statusCode());
        Object token = json(res.body()).get("heartbeatToken");
        assertNotNull(token);
        return String.valueOf(token);
    }

    private Map<String, Object> json(String body) {
        return gson.fromJson(body, new TypeToken<Map<String, Object>>() { }.getType());
    }

    private String status(Session s) throws Exception {
        return send("GET", "/api/status", s, null).body();
    }

    @Test
    public void adminRemovesOnlineDeviceAndNewTokenConnectsImmediately() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");

        // 舊裝置剛用心跳連上，仍在線（遠不到 5 分鐘離線門檻），歸屬 admin
        assertEquals(200, heartbeat(GLOBAL_SECRET, "AA123").statusCode());
        assertEquals("admin", accounts.ownerOf("AA123"));
        assertTrue(status(admin).contains("AA123"));

        // 換成 amy 的新 Token，同一個裝置 ID 被擋
        assertEquals(403, heartbeat(amyToken, "AA123").statusCode());

        // admin 直接移除仍在線的裝置
        HttpResponse<String> del = send("DELETE", "/api/clients/AA123", admin, null);
        assertEquals(del.body(), 200, del.statusCode());
        assertEquals(Boolean.TRUE, json(del.body()).get("success"));
        assertNull("歸屬立刻釋放", accounts.ownerOf("AA123"));
        assertFalse("裝置立刻從清單消失", status(admin).contains("\"AA123\""));

        // 新 Token 立刻可用，不必等 5 分鐘
        assertEquals(200, heartbeat(amyToken, "AA123").statusCode());
        assertEquals("amy", accounts.ownerOf("AA123"));
    }

    @Test
    public void unauthenticatedAndOtherAccountsCannotRemove() throws Exception {
        Session admin = login("admin", ADMIN_PASSWORD);
        String amyToken = createAccount(admin, "amy", "amy-password");
        createAccount(admin, "bob", "bob-password");
        assertEquals(200, heartbeat(amyToken, "amy-pc").statusCode());

        HttpResponse<String> anon = send("DELETE", "/api/clients/amy-pc", null, null);
        assertEquals(401, anon.statusCode());

        Session bob = login("bob", "bob-password");
        assertEquals(403, send("DELETE", "/api/clients/amy-pc", bob, null).statusCode());
        assertEquals("amy", accounts.ownerOf("amy-pc"));
        assertTrue(status(admin).contains("amy-pc"));

        // 沒有 CSRF 的 admin 寫入也會被擋
        HttpResponse<String> noCsrf = http.send(HttpRequest.newBuilder(URI.create(base + "/api/clients/amy-pc"))
                .header("Cookie", admin.cookie).DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, noCsrf.statusCode());
        assertEquals("amy", accounts.ownerOf("amy-pc"));
    }
}
