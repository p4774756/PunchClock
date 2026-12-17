package com.example.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * 心跳連線失敗時的日誌去重、退避間隔與恢復摘要（可注入 {@link Clock} 供單元測試）。
 */
class HeartbeatFailurePolicy {

    static final int[] BACKOFF_INTERVAL_SECONDS = {30, 60, 120, 300};
    static final long STILL_OFFLINE_LOG_INTERVAL_MS = TimeUnit.MINUTES.toMillis(5);

    /** 斷線原因：本機沒網路，或有網路但伺服器連不上（#1307）。 */
    enum Cause { NONE, LOCAL_NETWORK, SERVER }

    private final Clock clock;
    private final LocalNetworkProbe network;

    private int backoffIndex;
    private boolean inFailureStreak;
    private int failureAttemptCount;
    private Instant failureStreakStart;
    private Instant lastPeriodicOfflineLogAt;
    private String firstFailureDetail;
    private boolean initialFailureLogged;
    private volatile Cause currentCause = Cause.NONE;
    private Cause loggedCause = Cause.NONE;
    private boolean sawLocalOutage;
    private boolean sawServerFailure;

    HeartbeatFailurePolicy() {
        this(Clock.systemDefaultZone(), LocalNetworkProbe.system());
    }

    HeartbeatFailurePolicy(Clock clock) {
        this(clock, LocalNetworkProbe.system());
    }

    HeartbeatFailurePolicy(Clock clock, LocalNetworkProbe network) {
        this.clock = clock;
        this.network = network == null ? LocalNetworkProbe.system() : network;
    }

    /** 最近一次失敗是不是本機沒網路。 */
    boolean isLocalNetworkOutage() {
        return currentCause == Cause.LOCAL_NETWORK;
    }

    Cause currentCause() {
        return currentCause;
    }

    boolean isLocalNetworkUp() {
        return network.isUp();
    }

    void reset() {
        backoffIndex = 0;
        inFailureStreak = false;
        failureAttemptCount = 0;
        failureStreakStart = null;
        lastPeriodicOfflineLogAt = null;
        firstFailureDetail = null;
        initialFailureLogged = false;
        resetCause();
    }

    private void resetCause() {
        currentCause = Cause.NONE;
        loggedCause = Cause.NONE;
        sawLocalOutage = false;
        sawServerFailure = false;
    }

    int currentIntervalSeconds() {
        return BACKOFF_INTERVAL_SECONDS[backoffIndex];
    }

    int backoffStepIndex() {
        return backoffIndex;
    }

    /**
     * 成功回應；若先前在失敗期間會回傳恢復日誌一行。
     */
    Optional<String> onSuccess() {
        backoffIndex = 0;
        if (!inFailureStreak) {
            return Optional.empty();
        }
        Instant start = failureStreakStart;
        String reason = recoveryReason();
        boolean localOnly = sawLocalOutage && !sawServerFailure;
        clearFailureStreak();
        if (start == null) {
            return Optional.empty();
        }
        long minutes = Math.max(1, Duration.between(start, clock.instant()).toMinutes());
        if (localOnly) {
            return Optional.of("[連線] 網路恢復，已重新連線（斷線約 " + minutes + " 分鐘，原因：" + reason + "）");
        }
        return Optional.of("[連線] 已恢復連線，斷線約 " + minutes + " 分鐘（原因：" + reason + "）");
    }

    /**
     * 連線層失敗（逾時、ConnectException 等）；去重後決定要不要寫日誌。
     */
    Optional<String> onConnectionFailure(String detail) {
        registerFailureAttempt();
        advanceBackoff();
        boolean localDown = !network.isUp();
        currentCause = localDown ? Cause.LOCAL_NETWORK : Cause.SERVER;
        if (localDown) {
            sawLocalOutage = true;
        } else {
            sawServerFailure = true;
        }
        if (!initialFailureLogged) {
            initialFailureLogged = true;
            firstFailureDetail = trimDetail(detail);
            loggedCause = currentCause;
            lastPeriodicOfflineLogAt = clock.instant();
            if (localDown) {
                return Optional.of(LOCAL_OUTAGE_LINE);
            }
            String line = "[失敗] 雲端連線中斷";
            if (firstFailureDetail != null && !firstFailureDetail.isEmpty()) {
                line += "（" + firstFailureDetail + "）";
            }
            return Optional.of(line);
        }
        if (currentCause != loggedCause) {
            // 原因換了才再寫一行：網路斷了、或網路回來了但伺服器還是連不上。
            loggedCause = currentCause;
            lastPeriodicOfflineLogAt = clock.instant();
            if (localDown) {
                return Optional.of(LOCAL_OUTAGE_LINE);
            }
            String trimmed = trimDetail(detail);
            return Optional.of("[連線] 網路已恢復，但伺服器仍連不上"
                    + (trimmed.isEmpty() ? "" : "（" + trimmed + "）"));
        }
        if (localDown) {
            // 本機沒網路是已知狀態，不要每 5 分鐘重複寫「仍斷線」。
            return Optional.empty();
        }
        return periodicStillOfflineLine();
    }

    /**
     * 已連上伺服器但 HTTP 狀態非 200；同樣計入失敗退避，日誌去重策略與連線失敗一致（摘要不同）。
     */
    Optional<String> onHttpError(int statusCode) {
        return onHttpError(statusCode, null);
    }

    /**
     * 同上，並帶入伺服器回應內容：401／403 會寫出比較明確的原因（403 多半是裝置 ID 已屬於其他帳號）。
     */
    Optional<String> onHttpError(int statusCode, String responseBody) {
        registerFailureAttempt();
        advanceBackoff();
        currentCause = Cause.SERVER;
        sawServerFailure = true;
        if (!initialFailureLogged || loggedCause == Cause.LOCAL_NETWORK) {
            initialFailureLogged = true;
            firstFailureDetail = null;
            loggedCause = Cause.SERVER;
            lastPeriodicOfflineLogAt = clock.instant();
            return Optional.of(ServerRejectionText.heartbeatErrorLine(statusCode, responseBody));
        }
        return periodicStillOfflineLine();
    }

    static boolean shouldLog401Hint(int statusCode, boolean connectionFailure) {
        return !connectionFailure && statusCode == 401;
    }

    static String unauthorizedHintLine() {
        return "[提示] 若為 401，請先取消「啟用連線」→ 修改 Token / 網址 → 再重新勾選";
    }

    int failureAttemptCount() {
        return failureAttemptCount;
    }

    private void registerFailureAttempt() {
        if (!inFailureStreak) {
            inFailureStreak = true;
            failureStreakStart = clock.instant();
            failureAttemptCount = 0;
        }
        failureAttemptCount++;
    }

    private void advanceBackoff() {
        if (backoffIndex < BACKOFF_INTERVAL_SECONDS.length - 1) {
            backoffIndex++;
        }
    }

    private Optional<String> periodicStillOfflineLine() {
        Instant now = clock.instant();
        if (lastPeriodicOfflineLogAt != null
                && now.toEpochMilli() - lastPeriodicOfflineLogAt.toEpochMilli() < STILL_OFFLINE_LOG_INTERVAL_MS) {
            return Optional.empty();
        }
        lastPeriodicOfflineLogAt = now;
        return Optional.of("[連線] 仍斷線，已重試 " + failureAttemptCount + " 次");
    }

    static final String LOCAL_OUTAGE_LINE = "[連線] 本機無網路，等待網路恢復";

    private String recoveryReason() {
        if (sawLocalOutage && sawServerFailure) {
            return "本機無網路，之後伺服器連不上";
        }
        return sawLocalOutage ? "本機無網路" : "伺服器連不上";
    }

    private void clearFailureStreak() {
        resetCause();
        inFailureStreak = false;
        failureAttemptCount = 0;
        failureStreakStart = null;
        lastPeriodicOfflineLogAt = null;
        firstFailureDetail = null;
        initialFailureLogged = false;
    }

    private static String trimDetail(String detail) {
        if (detail == null) {
            return "";
        }
        String trimmed = detail.trim();
        if (trimmed.length() > 200) {
            return trimmed.substring(0, 200) + "…";
        }
        return trimmed;
    }
}