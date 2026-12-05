package com.example.plugin.peers;

import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class HeartbeatFailurePolicyTest {

    @Test
    public void backoff_advancesOnFailureAndResetsOnSuccess() {
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(Clock.systemDefaultZone(), () -> true);
        assertEquals(30, policy.currentIntervalSeconds());
        policy.onConnectionFailure("x");
        assertEquals(60, policy.currentIntervalSeconds());
        policy.onConnectionFailure("x");
        assertEquals(120, policy.currentIntervalSeconds());
        policy.onConnectionFailure("x");
        assertEquals(300, policy.currentIntervalSeconds());
        policy.onConnectionFailure("x");
        assertEquals(300, policy.currentIntervalSeconds());
        policy.onConnectionFailure("x");
        assertEquals(300, policy.currentIntervalSeconds());
        policy.onSuccess();
        assertEquals(30, policy.currentIntervalSeconds());
    }

    @Test
    public void connectionFailure_dedupAndFiveMinuteSummaryWithMutableClock() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> true);

        assertTrue(policy.onConnectionFailure("refused").isPresent());
        assertFalse(policy.onConnectionFailure("refused").isPresent());

        clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(4));
        assertFalse(policy.onConnectionFailure("refused").isPresent());

        clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(2));
        Optional<String> summary = policy.onConnectionFailure("refused");
        assertTrue(summary.isPresent());
        assertEquals("[連線] 仍斷線，已重試 4 次", summary.get());
    }

    @Test
    public void recovery_reportsOfflineDuration() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> true);

        policy.onConnectionFailure("down");
        clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(7));
        Optional<String> recovered = policy.onSuccess();
        assertTrue(recovered.isPresent());
        assertEquals("[連線] 已恢復連線，斷線約 7 分鐘（原因：伺服器連不上）", recovered.get());
        assertFalse(policy.onSuccess().isPresent());
    }

    @Test
    public void reset_clearsBackoff() {
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(Clock.systemDefaultZone(), () -> true);
        policy.onConnectionFailure("x");
        assertEquals(60, policy.currentIntervalSeconds());
        policy.reset();
        assertEquals(30, policy.currentIntervalSeconds());
    }

    @Test
    public void shouldLog401Hint_onlyForHttp401() {
        assertFalse(HeartbeatFailurePolicy.shouldLog401Hint(0, true));
        assertFalse(HeartbeatFailurePolicy.shouldLog401Hint(403, false));
        assertTrue(HeartbeatFailurePolicy.shouldLog401Hint(401, false));
    }

    @Test
    public void localNetworkDown_logsOnceAndNeverRepeatsStillOffline() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        boolean[] up = {false};
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> up[0]);

        Optional<String> first = policy.onConnectionFailure("java.net.ConnectException");
        assertEquals("[連線] 本機無網路，等待網路恢復", first.get());
        assertTrue(policy.isLocalNetworkOutage());

        for (int i = 0; i < 6; i++) {
            clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(5));
            assertFalse("本機沒網路期間不重複寫「仍斷線」", policy.onConnectionFailure("x").isPresent());
        }

        up[0] = true;
        Optional<String> recovered = policy.onSuccess();
        assertEquals("[連線] 網路恢復，已重新連線（斷線約 30 分鐘，原因：本機無網路）", recovered.get());
        assertFalse(policy.isLocalNetworkOutage());
    }

    @Test
    public void serverUnreachableWithNetwork_keepsExistingRetryLogging() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> true);

        assertEquals("[失敗] 雲端連線中斷（refused）", policy.onConnectionFailure("refused").get());
        assertFalse(policy.isLocalNetworkOutage());
        assertEquals(HeartbeatFailurePolicy.Cause.SERVER, policy.currentCause());
        clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(6));
        assertEquals("[連線] 仍斷線，已重試 2 次", policy.onConnectionFailure("refused").get());
    }

    @Test
    public void causeChange_networkBackButServerStillDown_logsNewReason() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        boolean[] up = {false};
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> up[0]);

        assertTrue(policy.onConnectionFailure("a").get().contains("本機無網路"));
        up[0] = true;
        Optional<String> next = policy.onConnectionFailure("refused");
        assertEquals("[連線] 網路已恢復，但伺服器仍連不上（refused）", next.get());
        assertFalse(policy.onConnectionFailure("refused").isPresent());

        clock.advanceSeconds(TimeUnit.MINUTES.toSeconds(3));
        String recovered = policy.onSuccess().get();
        assertTrue(recovered, recovered.contains("原因：本機無網路，之後伺服器連不上"));
    }

    @Test
    public void httpErrorAfterLocalOutage_isLoggedAsServerProblem() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
        boolean[] up = {false};
        HeartbeatFailurePolicy policy = new HeartbeatFailurePolicy(clock, () -> up[0]);
        policy.onConnectionFailure("a");
        up[0] = true;
        assertTrue(policy.onHttpError(502).get().contains("502"));
        assertEquals(HeartbeatFailurePolicy.Cause.SERVER, policy.currentCause());
    }

    @Test
    public void systemProbe_doesNotThrow() {
        // 結果依機器而定；只確認不會丟例外、也不會對外連線。
        LocalNetworkProbe.systemHasUsableInterface();
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone = ZoneId.systemDefault();

        MutableClock(Instant start) {
            this.instant = start;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}