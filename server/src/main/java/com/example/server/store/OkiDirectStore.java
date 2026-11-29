package com.example.server.store;

import java.time.Instant;
import java.time.ZoneId;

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
    /** 公開備註最長字元數（含「#N 標題」）。 */
    public static final int MAX_NOTE_CHARS = 80;

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");

    private final DevMachineStore.Clock clock;
    private long lastBeatMs;
    private long sinceMs;
    private String note = "";
    private String lastNote = "";
    private long lastSinceMs;

    public OkiDirectStore(DevMachineStore.Clock clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public enum BeatResult { OK, BAD_NOTE }

    /** 記一次心跳；note 可為 null（顯示預設字樣）。 */
    public synchronized BeatResult beat(String rawNote) {
        if (rawNote == null) {
            rawNote = "";
        }
        if (!isAllowedNote(rawNote)) {
            return BeatResult.BAD_NOTE;
        }
        String trimmed = trimOuterWhitespace(rawNote);
        long now = clock.now();
        if (lastBeatMs <= 0 || now - lastBeatMs > SESSION_GAP_MS || now < lastBeatMs) {
            sinceMs = now;
        }
        lastBeatMs = now;
        note = trimmed;
        lastNote = trimmed;
        lastSinceMs = sinceMs;
        return BeatResult.OK;
    }

    /** 允許公開顯示的 issue 標題備註；拒絕控制字元、過長，以及路徑／密鑰樣式。 */
    public static boolean isAllowedNote(String raw) {
        if (raw == null) {
            return false;
        }
        String s = trimOuterWhitespace(raw);
        if (s.isEmpty()) {
            return true;
        }
        if (s.codePointCount(0, s.length()) > MAX_NOTE_CHARS) {
            return false;
        }
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isISOControl(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return !looksPrivate(s);
    }

    /** 只去掉兩端空白與換行，不會把控制字元吃掉以致漏判。 */
    static String trimOuterWhitespace(String raw) {
        int start = 0;
        int end = raw.length();
        while (start < end && isOuterWhitespace(raw.charAt(start))) {
            start++;
        }
        while (end > start && isOuterWhitespace(raw.charAt(end - 1))) {
            end--;
        }
        return raw.substring(start, end);
    }

    private static boolean isOuterWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    static boolean looksPrivate(String s) {
        String lower = s.toLowerCase();
        if (s.contains("/Users/") || s.contains("PunchClock-oki/") || lower.contains("ai/issue-")) {
            return true;
        }
        if (s.contains("~/.punchclock") || s.contains("$HOME/") || s.contains("$home/")) {
            return true;
        }
        if (lower.contains("battery") || s.contains("電量") || s.contains("充電")) {
            return true;
        }
        if (lower.contains("dev_status_token")
                || lower.contains("password")
                || lower.contains("passwd")
                || lower.contains("secret")
                || lower.contains("api_key")
                || lower.contains("apikey")
                || lower.contains("bearer ")) {
            return true;
        }
        return lower.contains("token=") || lower.contains("token:");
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

    public synchronized String lastNote() {
        return lastNote;
    }

    public synchronized long lastSinceMs() {
        return lastSinceMs;
    }

    /** 依台北時間輪班：08:00–19:59 白班 F，其餘夜班 G。 */
    public static String staffForTime(long nowMs) {
        int hour = Instant.ofEpochMilli(nowMs).atZone(TAIPEI).getHour();
        return hour >= DAY_SHIFT_START_HOUR && hour < DAY_SHIFT_END_HOUR ? STAFF_DAY : STAFF_NIGHT;
    }
}
