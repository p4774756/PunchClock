package com.example.server.store;

import java.time.Instant;
import java.time.ZoneId;
import java.util.regex.Pattern;

/**
 * Oki 親自在小秘書上開發的訊號（OKI-225）。
 * 與四聖獸開發鏈的 /api/dev-machines/heartbeat 分開：只記最後一次心跳時間，10 分鐘沒有新心跳就自動失效。
 * 只存在記憶體，伺服器重開後等下一次心跳即可恢復。
 */
public final class OkiDirectStore {

    /** 超過這段時間沒心跳就視為沒有在親自開發。 */
    public static final long ACTIVE_WINDOW_MS = 10L * 60L * 1000L;
    /** 同一段連續工作中，心跳間隔超過這段時間就重算開始時間。 */
    public static final long SESSION_GAP_MS = ACTIVE_WINDOW_MS;
    /** 白班（F）開始、結束的台北整點；其餘時間是夜班（G）。 */
    public static final int DAY_SHIFT_START_HOUR = 8;
    public static final int DAY_SHIFT_END_HOUR = 20;
    public static final String STAFF_DAY = "f";
    public static final String STAFF_NIGHT = "g";

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");
    private static final Pattern NOTE_PATTERN = Pattern.compile("^[\\p{L}\\p{N}\\s._·:#()+-]{1,24}$");

    private final DevMachineStore.Clock clock;
    private long lastBeatMs;
    private long sinceMs;
    private String note = "";

    public OkiDirectStore(DevMachineStore.Clock clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public enum BeatResult { OK, BAD_NOTE }

    /** 記一次心跳；note 可為 null（顯示預設字樣）。 */
    public synchronized BeatResult beat(String rawNote) {
        String trimmed = rawNote == null ? "" : rawNote.trim();
        if (!trimmed.isEmpty() && !NOTE_PATTERN.matcher(trimmed).matches()) {
            return BeatResult.BAD_NOTE;
        }
        long now = clock.now();
        if (lastBeatMs <= 0 || now - lastBeatMs > SESSION_GAP_MS || now < lastBeatMs) {
            sinceMs = now;
        }
        lastBeatMs = now;
        note = trimmed;
        return BeatResult.OK;
    }

    /** 明確結束（腳本 stop）：立即隱藏。 */
    public synchronized void stop() {
        lastBeatMs = 0;
        sinceMs = 0;
        note = "";
    }

    public synchronized boolean isActive(long now) {
        return lastBeatMs > 0 && now >= lastBeatMs && now - lastBeatMs <= ACTIVE_WINDOW_MS;
    }

    public synchronized long sinceMs() {
        return sinceMs;
    }

    public synchronized String note() {
        return note;
    }

    /** 依台北時間輪班：08:00–19:59 白班 F，其餘夜班 G。 */
    public static String staffForTime(long nowMs) {
        int hour = Instant.ofEpochMilli(nowMs).atZone(TAIPEI).getHour();
        return hour >= DAY_SHIFT_START_HOUR && hour < DAY_SHIFT_END_HOUR ? STAFF_DAY : STAFF_NIGHT;
    }
}
