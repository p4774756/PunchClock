package com.example.server.auth;

import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 登入失敗 IP 紀錄：過期清理與上限，鎖定行為不變。 */
public class AuthServiceLoginAttemptCleanupTest {

    private static final class MutableClock extends Clock {
        private long millis = 1_700_000_000_000L;

        void advance(long ms) {
            millis += ms;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }

    private static AuthService newAuth(MutableClock clock) {
        return new AuthService(AuthConfig.from(Map.of("ADMIN_PASSWORD", "cleanup-pw")), clock);
    }

    @Test
    public void staleNonLockedEntriesArePrunedOnNextFailure() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        auth.recordLoginFailure("10.0.0.1");
        auth.recordLoginFailure("10.0.0.1");
        auth.recordLoginFailure("10.0.0.2");
        assertEquals(2, auth.trackedLoginIpCount());
        assertEquals(2, auth.getLoginLockStatus("10.0.0.1").attempts);

        clock.advance(AuthService.FAILURE_WINDOW_MS + 1);
        // 另一個 IP 失敗時，順手清掉已過期、從未鎖定的紀錄
        auth.recordLoginFailure("10.0.0.3");
        assertEquals(1, auth.trackedLoginIpCount());
    }

    @Test
    public void staleNonLockedEntryResetsWhenChecked() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        for (int i = 0; i < 4; i++) {
            auth.recordLoginFailure("10.0.0.9");
        }
        assertEquals(4, auth.getLoginLockStatus("10.0.0.9").attempts);
        clock.advance(AuthService.FAILURE_WINDOW_MS);
        AuthService.LoginLockStatus st = auth.getLoginLockStatus("10.0.0.9");
        assertFalse(st.isLocked());
        assertEquals(0, st.attempts);
        assertEquals(0, auth.trackedLoginIpCount());

        // 過期後再失敗從 1 開始，不會因為舊的 4 次直接鎖定
        auth.recordLoginFailure("10.0.0.9");
        assertEquals(1, auth.getLoginLockStatus("10.0.0.9").attempts);
        assertFalse(auth.getLoginLockStatus("10.0.0.9").isLocked());
    }

    @Test
    public void lockoutBehaviorUnchangedWithinWindow() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        String ip = "192.0.2.10";
        for (int i = 0; i < 4; i++) {
            auth.recordLoginFailure(ip);
            clock.advance(60_000L);
            assertFalse(auth.getLoginLockStatus(ip).isLocked());
        }
        auth.recordLoginFailure(ip);
        AuthService.LoginLockStatus locked = auth.getLoginLockStatus(ip);
        assertTrue(locked.isLocked());
        assertEquals(5, locked.attempts);

        // 鎖定期間紀錄不會被當成過期清掉
        clock.advance(14L * 60_000L);
        auth.recordLoginFailure("192.0.2.11");
        assertTrue(auth.getLoginLockStatus(ip).isLocked());

        // 鎖定 15 分鐘到期後解除
        clock.advance(2L * 60_000L);
        assertFalse(auth.getLoginLockStatus(ip).isLocked());
    }

    @Test
    public void successfulLoginClearsRecord() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        auth.recordLoginFailure("192.0.2.20");
        assertEquals(1, auth.trackedLoginIpCount());
        auth.clearLoginAttempt("192.0.2.20");
        assertEquals(0, auth.trackedLoginIpCount());
    }

    @Test
    public void mapStaysBoundedUnderFloodOfDistinctIps() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        String locked = "198.51.100.7";
        for (int i = 0; i < 5; i++) {
            auth.recordLoginFailure(locked);
        }
        assertTrue(auth.getLoginLockStatus(locked).isLocked());

        int flood = AuthService.MAX_TRACKED_LOGIN_IPS * 3;
        for (int i = 0; i < flood; i++) {
            auth.recordLoginFailure("flood-" + i);
            clock.advance(1L);
        }
        assertTrue("size=" + auth.trackedLoginIpCount(),
                auth.trackedLoginIpCount() <= AuthService.MAX_TRACKED_LOGIN_IPS);
        // 淘汰優先挑未鎖定的，鎖定中的 IP 仍維持鎖定
        assertTrue(auth.getLoginLockStatus(locked).isLocked());
    }

    @Test
    public void expiredEntriesArePrunedBeforeEvictingLiveOnes() {
        MutableClock clock = new MutableClock();
        AuthService auth = newAuth(clock);
        for (int i = 0; i < AuthService.MAX_TRACKED_LOGIN_IPS; i++) {
            auth.recordLoginFailure("old-" + i);
        }
        assertEquals(AuthService.MAX_TRACKED_LOGIN_IPS, auth.trackedLoginIpCount());
        clock.advance(AuthService.FAILURE_WINDOW_MS + 1);
        auth.recordLoginFailure("fresh");
        assertEquals(1, auth.trackedLoginIpCount());
        assertEquals(1, auth.getLoginLockStatus("fresh").attempts);
    }
}
