package com.example.server.auth;

import com.example.server.store.AccountStore;
import io.javalin.http.Context;
import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class AuthService {

    private static final int MAX_ATTEMPTS = 5;
    private static final int GLOBAL_MAX_ATTEMPTS = 25;
    private static final long LOCK_MS = 15L * 60L * 1000L;
    private static final long SESSION_MS = 24L * 60L * 60L * 1000L;
    /** 未達鎖定門檻的失敗紀錄，距離最後一次失敗超過這個時間就視為過期並清掉。 */
    static final long FAILURE_WINDOW_MS = 15L * 60L * 1000L;
    /** 登入失敗 IP 紀錄的上限；超過時先清過期，再淘汰最久沒動作的（優先未鎖定的）。 */
    static final int MAX_TRACKED_LOGIN_IPS = 10_000;

    private final String adminPasswordHash;
    private final String heartbeatSecret;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Map<String, LoginAttempt> loginAttempts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SessionRecord> sessionsByTokenHash = new ConcurrentHashMap<>();

    /** #1926 一般帳號與裝置歸屬；沒接上時只有 admin（舊行為）。 */
    private volatile AccountStore accounts;

    private final Object globalLock = new Object();
    private int globalAttempts;
    private long globalLockUntil;

    public AuthService() {
        this(AuthConfig.fromEnv());
    }

    public AuthService(AuthConfig config) {
        this(config, Clock.systemUTC());
    }

    public AuthService(AuthConfig config, Clock clock) {
        this.adminPasswordHash = config.adminPasswordHash();
        this.heartbeatSecret = config.heartbeatSecret();
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public static final String ADMIN = AccountStore.ADMIN;

    /** #1926 接上一般帳號資料。 */
    public void attachAccountStore(AccountStore store) {
        this.accounts = store;
    }

    public AccountStore accounts() {
        return accounts;
    }

    /** 登入成功後發行的 session 票（明文僅出現在 Set-Cookie，伺服器只存雜湊）。 */
    public String createSessionToken() {
        return createSessionToken(ADMIN);
    }

    /** #1926 發給指定帳號的 session。 */
    public String createSessionToken(String username) {
        byte[] tokenBytes = new byte[32];
        secureRandom.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        String tokenHash = sha256Hex(token);
        long expiresAt = clock.millis() + SESSION_MS;
        String user = AccountStore.normalizeUsername(username);
        sessionsByTokenHash.put(tokenHash, new SessionRecord(expiresAt, user.isEmpty() ? ADMIN : user));
        purgeExpiredSessions();
        return token;
    }

    /**
     * 站長（admin）已登入。#1926 起一般帳號也能登入，但所有站長功能（關於我、圖庫、帳號、日誌…）
     * 仍以這個判斷為準，所以一般帳號的 session 在這裡一律回 false。
     */
    public boolean isAuth(Context ctx) {
        return ADMIN.equals(sessionUser(ctx));
    }

    public boolean isAuthFromCookieHeader(String cookieHeader) {
        return ADMIN.equals(sessionUserFromCookieHeader(cookieHeader));
    }

    /** #1926 目前登入的帳號（admin 或啟用中的一般帳號）；沒登入回 null。 */
    public String sessionUser(Context ctx) {
        String user = sessionUserForToken(ctx.cookie("auth"));
        if (user != null) {
            return user;
        }
        return sessionUserFromCookieHeader(ctx.header("Cookie"));
    }

    public String sessionUserFromCookieHeader(String cookieHeader) {
        return sessionUserForToken(parseCookieHeader(cookieHeader).get("auth"));
    }

    /** session 票對應的帳號；過期、被撤銷或帳號已停用回 null。 */
    public String sessionUserForToken(String token) {
        SessionRecord record = validSession(token);
        if (record == null) {
            return null;
        }
        if (ADMIN.equals(record.username)) {
            return ADMIN;
        }
        AccountStore store = accounts;
        if (store == null || !store.isActive(record.username)) {
            return null;
        }
        return record.username;
    }

    /** #1926 停用／刪除帳號時立刻踢掉它所有網頁登入。 */
    public int revokeSessionsFor(String username) {
        String user = AccountStore.normalizeUsername(username);
        int removed = 0;
        Iterator<Map.Entry<String, SessionRecord>> it = sessionsByTokenHash.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().username.equals(user)) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    /**
     * #1926 帳號＋密碼登入：{@code admin}（或沒填帳號，相容舊的只有密碼表單）比對 ADMIN_PASSWORD，
     * 其他帳號比對一般帳號的 bcrypt 雜湊。成功回正規化後的帳號，失敗回 null。
     */
    public String authenticate(String username, String password) {
        String user = AccountStore.normalizeUsername(username);
        if (user.isEmpty() || ADMIN.equals(user)) {
            return checkAdminPassword(password) ? ADMIN : null;
        }
        AccountStore store = accounts;
        if (store == null) {
            return null;
        }
        return store.checkPassword(user, password) ? user : null;
    }

    public void revokeSession(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        sessionsByTokenHash.remove(sha256Hex(token));
    }

    public void invalidateAllSessions() {
        sessionsByTokenHash.clear();
    }

    public String csrfTokenForSession(String sessionToken) {
        return CsrfTokens.tokenForSession(sessionToken, heartbeatSecret);
    }

    public boolean isHeartbeatAuthorized(Context ctx) {
        return heartbeatOwner(ctx) != null;
    }

    /**
     * #1926 心跳 Token 的擁有者：全域 {@code HEARTBEAT_SECRET} 是 {@code admin}，
     * 啟用中一般帳號的專屬 Token 是該帳號；都不是回 null。舊版 App 只要把專屬 Token 貼進原本的欄位就能用。
     */
    public String heartbeatOwner(Context ctx) {
        String authHeader = ctx.header("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring(7);
        if (constantTimeEquals(heartbeatSecret, token)) {
            return ADMIN;
        }
        AccountStore store = accounts;
        return store == null ? null : store.ownerForToken(token);
    }

    /** #1926 這個帳號能不能用這個裝置 ID（沒歸屬或本來就是它的）。 */
    public boolean canUseDevice(String owner, String deviceId) {
        AccountStore store = accounts;
        return store == null || store.canUseDevice(deviceId, owner);
    }

    /** #1926 裝置屬於已停用的帳號。 */
    public boolean isDeviceSuspended(String deviceId) {
        AccountStore store = accounts;
        return store != null && store.isDeviceSuspended(deviceId);
    }

    static boolean constantTimeEquals(String expected, String provided) {
        if (expected == null || provided == null) {
            return false;
        }
        byte[] a = expected.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] b = provided.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (a.length != b.length) {
            java.security.MessageDigest.isEqual(a, a);
            return false;
        }
        return java.security.MessageDigest.isEqual(a, b);
    }

    public LoginLockStatus getLoginLockStatus(String ip) {
        LoginLockStatus global = globalLockStatus();
        if (global.locked) {
            return global;
        }
        if (ip == null) {
            return new LoginLockStatus(false, 0, 0);
        }
        synchronized (loginAttempts) {
            long now = clock.millis();
            LoginAttempt record = loginAttempts.get(ip);
            if (record == null) {
                return new LoginLockStatus(false, 0, 0);
            }
            if (record.lockUntil > 0 && record.lockUntil > now) {
                int remainingSec = (int) Math.ceil((record.lockUntil - now) / 1000.0);
                return new LoginLockStatus(true, remainingSec, record.attempts);
            }
            if (isStale(record, now)) {
                // 鎖定已到期，或未達門檻但已超過失敗計算期間：清掉，下次從 0 開始算。
                loginAttempts.remove(ip);
                return new LoginLockStatus(false, 0, 0);
            }
            return new LoginLockStatus(false, 0, record.attempts);
        }
    }

    public void recordLoginFailure(String ip) {
        if (ip != null) {
            synchronized (loginAttempts) {
                long now = clock.millis();
                pruneStaleLoginAttempts(now);
                LoginAttempt record = loginAttempts.get(ip);
                if (record != null && isStale(record, now)) {
                    loginAttempts.remove(ip);
                    record = null;
                }
                if (record == null) {
                    record = new LoginAttempt();
                }
                record.attempts += 1;
                record.lastFailureAt = now;
                if (record.attempts >= MAX_ATTEMPTS) {
                    record.lockUntil = now + LOCK_MS;
                }
                loginAttempts.put(ip, record);
                enforceLoginAttemptCap(ip);
            }
        }
        recordGlobalFailure();
    }

    /** 測試用：目前保留的登入失敗 IP 紀錄數。 */
    int trackedLoginIpCount() {
        return loginAttempts.size();
    }

    /** 紀錄已失效：鎖定到期，或從未鎖定且最後一次失敗已超過計算期間。 */
    private static boolean isStale(LoginAttempt record, long now) {
        if (record.lockUntil > 0) {
            return record.lockUntil <= now;
        }
        return now - record.lastFailureAt >= FAILURE_WINDOW_MS;
    }

    private void pruneStaleLoginAttempts(long now) {
        Iterator<Map.Entry<String, LoginAttempt>> it = loginAttempts.entrySet().iterator();
        while (it.hasNext()) {
            if (isStale(it.next().getValue(), now)) {
                it.remove();
            }
        }
    }

    /**
     * 超過上限時淘汰：先淘汰未鎖定、最久沒失敗的紀錄（不影響任何鎖定中的 IP），
     * 若仍超過（全部都鎖定中）才淘汰最早解鎖的。不會淘汰剛寫入的 {@code keepIp}。
     */
    private void enforceLoginAttemptCap(String keepIp) {
        while (loginAttempts.size() > MAX_TRACKED_LOGIN_IPS) {
            String victim = null;
            LoginAttempt victimRecord = null;
            for (Map.Entry<String, LoginAttempt> e : loginAttempts.entrySet()) {
                if (e.getKey().equals(keepIp)) {
                    continue;
                }
                LoginAttempt r = e.getValue();
                if (victimRecord == null || evictionBefore(r, victimRecord)) {
                    victim = e.getKey();
                    victimRecord = r;
                }
            }
            if (victim == null) {
                return;
            }
            loginAttempts.remove(victim);
        }
    }

    private static boolean evictionBefore(LoginAttempt a, LoginAttempt b) {
        boolean aLocked = a.lockUntil > 0;
        boolean bLocked = b.lockUntil > 0;
        if (aLocked != bLocked) {
            return !aLocked;
        }
        if (aLocked) {
            return a.lockUntil < b.lockUntil;
        }
        return a.lastFailureAt < b.lastFailureAt;
    }

    public void clearLoginAttempt(String ip) {
        if (ip != null) {
            synchronized (loginAttempts) {
                loginAttempts.remove(ip);
            }
        }
        synchronized (globalLock) {
            globalAttempts = 0;
            globalLockUntil = 0;
        }
    }

    public boolean checkAdminPassword(String password) {
        if (password == null) {
            return false;
        }
        try {
            return BCrypt.checkpw(password, adminPasswordHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public boolean isHttps(Context ctx) {
        if (ctx.scheme().equalsIgnoreCase("https")) {
            return true;
        }
        String proto = ctx.header("X-Forwarded-Proto");
        if (proto != null) {
            return proto.split(",")[0].trim().equalsIgnoreCase("https");
        }
        return false;
    }

    private LoginLockStatus globalLockStatus() {
        synchronized (globalLock) {
            long now = clock.millis();
            if (globalLockUntil > 0 && globalLockUntil > now) {
                int remainingSec = (int) Math.ceil((globalLockUntil - now) / 1000.0);
                return new LoginLockStatus(true, remainingSec, globalAttempts);
            }
            if (globalLockUntil > 0 && globalLockUntil <= now) {
                globalAttempts = 0;
                globalLockUntil = 0;
            }
            return new LoginLockStatus(false, 0, globalAttempts);
        }
    }

    private void recordGlobalFailure() {
        synchronized (globalLock) {
            long now = clock.millis();
            if (globalLockUntil > 0 && globalLockUntil <= now) {
                globalAttempts = 0;
                globalLockUntil = 0;
            }
            globalAttempts += 1;
            if (globalAttempts >= GLOBAL_MAX_ATTEMPTS) {
                globalLockUntil = now + LOCK_MS;
            }
        }
    }

    private SessionRecord validSession(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        String tokenHash = sha256Hex(token);
        SessionRecord record = sessionsByTokenHash.get(tokenHash);
        if (record == null) {
            return null;
        }
        long now = clock.millis();
        if (record.expiresAt <= now) {
            sessionsByTokenHash.remove(tokenHash);
            return null;
        }
        return record;
    }

    private void purgeExpiredSessions() {
        long now = clock.millis();
        Iterator<Map.Entry<String, SessionRecord>> it = sessionsByTokenHash.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, SessionRecord> entry = it.next();
            if (entry.getValue().expiresAt <= now) {
                it.remove();
            }
        }
    }

    /** #1926 從 Cookie 標頭取出 session 票（WebSocket 連線記住它，推送前重新驗證）。 */
    public static String sessionTokenFromCookieHeader(String cookieHeader) {
        return parseCookieHeader(cookieHeader).get("auth");
    }

    private static Map<String, String> parseCookieHeader(String cookieHeader) {
        Map<String, String> out = new HashMap<>();
        if (cookieHeader == null || cookieHeader.isEmpty()) {
            return out;
        }
        for (String part : cookieHeader.split(";")) {
            int idx = part.indexOf('=');
            if (idx < 0) {
                continue;
            }
            String key = part.substring(0, idx).trim();
            String value = part.substring(idx + 1).trim();
            out.put(key, value);
        }
        return out;
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return bytesToHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static final class LoginAttempt {
        int attempts;
        long lockUntil;
        long lastFailureAt;
    }

    private static final class SessionRecord {
        final long expiresAt;
        final String username;

        SessionRecord(long expiresAt, String username) {
            this.expiresAt = expiresAt;
            this.username = username;
        }
    }

    public static final class LoginLockStatus {
        public final boolean locked;
        public final int remainingSec;
        public final int attempts;

        public LoginLockStatus(boolean locked, int remainingSec, int attempts) {
            this.locked = locked;
            this.remainingSec = remainingSec;
            this.attempts = attempts;
        }

        public boolean isLocked() {
            return locked;
        }
    }
}