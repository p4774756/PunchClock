package com.example.server.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

/**
 * Oki 親自在小秘書上開發的訊號（OKI-225）。
 * 與四聖獸開發鏈的 /api/dev-machines/heartbeat 分開。
 * 現場心跳 10 分鐘沒更新就視為下班／待命（公開小卡不顯示進行中槽）。
 * 帳本可同時多筆進行中單，但超過 {@link #ACTIVE_SLOT_TTL_MS} 沒心跳會移除；
 * 已合併／剛停槽的單記入 {@link #FINISHED_GRACE_MS} 寬限。全域 stop 清掉所有進行中槽；
 * stopIssue 只停指定槽。
 */
public final class OkiDirectStore {

    private static final Logger LOG = Logger.getLogger(OkiDirectStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern ISSUE_IN_NOTE = Pattern.compile("#(\\d+)");

    /** 超過這段時間沒心跳就視為沒有在親自打指令。 */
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
    /** 排隊中的單超過這段時間沒再登記就移除。 */
    public static final long QUEUE_TTL_MS = 72L * 60L * 60L * 1000L;
    /** 帳本裡進行中的槽超過這段時間沒心跳就移除（公開逾時與幽靈槽清理）。 */
    public static final long ACTIVE_SLOT_TTL_MS = 15L * 60L * 1000L;
    /** 剛完成／剛停槽的單，在這段時間內仍視為特助歸屬（需長過 GitHub 快取 TTL）。 */
    public static final long FINISHED_GRACE_MS = 15L * 60L * 1000L;

    private static final ZoneId TAIPEI = ZoneId.of("Asia/Taipei");

    private final DevMachineStore.Clock clock;
    private final Path file;
    private long lastBeatMs;
    /** 最後一次收到心跳的時間；stop 不會清掉，給公開小卡顯示「最後心跳」（#1326）。 */
    private long lastSeenBeatMs;
    private long sinceMs;
    private String note = "";
    private String lastNote = "";
    private long lastSinceMs;
    private final LinkedHashMap<Integer, LedgerItem> ledger = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, QueueItem> queue = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, Long> recentlyFinished = new LinkedHashMap<>();

    public static final class LedgerItem {
        public final int issue;
        public final String note;
        public final long sinceMs;
        public final long lastBeatMs;

        public LedgerItem(int issue, String note, long sinceMs, long lastBeatMs) {
            this.issue = issue;
            this.note = note == null ? "" : note;
            this.sinceMs = sinceMs;
            this.lastBeatMs = lastBeatMs;
        }
    }

    public static final class QueueItem {
        public final int issue;
        public final String note;
        public final long sinceMs;
        public final long lastBeatMs;

        public QueueItem(int issue, String note, long sinceMs, long lastBeatMs) {
            this.issue = issue;
            this.note = note == null ? "" : note;
            this.sinceMs = sinceMs;
            this.lastBeatMs = lastBeatMs;
        }
    }

    public OkiDirectStore(DevMachineStore.Clock clock) {
        this(clock, null);
    }

    public OkiDirectStore(DevMachineStore.Clock clock, Path file) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.file = file;
        if (file != null) {
            load();
        }
    }

    public static Path defaultFile() {
        String home = System.getProperty("user.home", ".");
        Path dir = StorageLocation.resolve(
                System.getProperty("punchclock.office.dir"),
                System.getenv("OFFICE_STORAGE_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("office"),
                Paths.get(home, ".punchclock", "office"));
        return dir.resolve("oki-direct-ledger.json");
    }

    public enum BeatResult { OK, BAD_NOTE }

    /** 從公開備註取出 #N。 */
    public static int issueFromNote(String note) {
        if (note == null || note.isEmpty()) {
            return 0;
        }
        Matcher m = ISSUE_IN_NOTE.matcher(note);
        if (!m.find()) {
            return 0;
        }
        try {
            int n = Integer.parseInt(m.group(1));
            return n > 0 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 記一次心跳；note 可為 null（顯示預設字樣）。有單號就寫入帳本。 */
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
        lastSeenBeatMs = now;
        note = trimmed;
        lastNote = trimmed;
        lastSinceMs = sinceMs;
        int issue = issueFromNote(trimmed);
        if (issue > 0) {
            LedgerItem prev = ledger.get(issue);
            long since = prev != null && prev.sinceMs > 0 ? prev.sinceMs : now;
            ledger.remove(issue);
            ledger.put(issue, new LedgerItem(issue, trimmed, since, now));
            if (queue.remove(issue) != null || prev == null) {
                saveQuietly();
            } else {
                saveQuietly();
            }
        }
        return BeatResult.OK;
    }

    public enum QueueResult { OK, BAD_NOTE, MISSING }

    /** 把一張單放到排隊；已在進行中的單維持進行中，不重複排隊。 */
    public synchronized QueueResult queueAdd(String rawNote) {
        if (rawNote == null) {
            rawNote = "";
        }
        if (!isAllowedNote(rawNote)) {
            return QueueResult.BAD_NOTE;
        }
        String trimmed = trimOuterWhitespace(rawNote);
        int issue = issueFromNote(trimmed);
        if (issue < 1) {
            return QueueResult.MISSING;
        }
        if (ledger.containsKey(issue)) {
            return QueueResult.OK;
        }
        long now = clock.now();
        QueueItem prev = queue.get(issue);
        long since = prev != null && prev.sinceMs > 0 ? prev.sinceMs : now;
        queue.remove(issue);
        queue.put(issue, new QueueItem(issue, trimmed, since, now));
        saveQuietly();
        return QueueResult.OK;
    }

    /** 從排隊拿掉一張單。 */
    public synchronized QueueResult queueRemove(int issue) {
        if (issue < 1) {
            return QueueResult.MISSING;
        }
        if (queue.remove(issue) != null) {
            saveQuietly();
        }
        return QueueResult.OK;
    }

    public synchronized QueueResult queueRemoveNote(String rawNote) {
        int issue = issueFromNote(rawNote == null ? "" : rawNote);
        return queueRemove(issue);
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

    /** 明確結束（腳本全域 stop）：清掉帳本裡所有進行中槽、重置現場心跳；排隊不動。 */
    public synchronized void stop() {
        long now = clock.now();
        boolean changed = false;
        for (Integer issue : new ArrayList<>(ledger.keySet())) {
            if (issue != null && issue > 0) {
                rememberFinished(issue, now);
                ledger.remove(issue);
                changed = true;
            }
        }
        lastBeatMs = 0;
        sinceMs = 0;
        note = "";
        if (changed) {
            saveQuietly();
        }
    }

    /**
     * 結束指定單號的槽：從帳本拿掉、記入剛完成寬限，並把現場心跳切到其他還活著的槽。
     * 單號無效時回傳 false；單號有效即使原本不在帳本也會記入寬限（防止過期快取回流）。
     */
    public synchronized boolean stopIssue(int issue) {
        if (issue < 1) {
            return false;
        }
        long now = clock.now();
        ledger.remove(issue);
        queue.remove(issue);
        rememberFinished(issue, now);
        int current = issueFromNote(note);
        if (current == issue || current == 0) {
            if (!retargetLiveSession(now, issue)) {
                lastBeatMs = 0;
                sinceMs = 0;
                note = "";
            }
        }
        saveQuietly();
        return true;
    }

    public synchronized boolean isActive(long now) {
        return lastBeatMs > 0 && now >= lastBeatMs && now - lastBeatMs <= ACTIVE_WINDOW_MS;
    }

    /** 還在心跳視窗內的槽（帳本 lastBeat 或現場心跳單號）。 */
    public synchronized Set<Integer> liveIssueSlots(long now) {
        Set<Integer> out = new LinkedHashSet<>();
        for (LedgerItem item : ledger.values()) {
            if (item != null && item.issue > 0 && isFreshBeat(item.lastBeatMs, now)) {
                out.add(item.issue);
            }
        }
        if (isActive(now)) {
            int cur = issueFromNote(note);
            if (cur > 0) {
                out.add(cur);
            }
        }
        return out;
    }

    /** 特助歸屬的單號：帳本、排隊、現場備註，以及剛完成寬限內的單。 */
    public synchronized Set<Integer> attributedIssues(long now) {
        dropStale(now);
        pruneRecentlyFinished(now);
        Set<Integer> out = new LinkedHashSet<>();
        for (LedgerItem item : ledger.values()) {
            if (item != null && item.issue > 0) {
                out.add(item.issue);
            }
        }
        for (QueueItem item : queue.values()) {
            if (item != null && item.issue > 0) {
                out.add(item.issue);
            }
        }
        int cur = issueFromNote(note);
        if (cur > 0) {
            out.add(cur);
        }
        out.addAll(recentlyFinished.keySet());
        return out;
    }

    public synchronized Set<Integer> recentlyFinishedIssues(long now) {
        pruneRecentlyFinished(now);
        return new LinkedHashSet<>(recentlyFinished.keySet());
    }

    private boolean retargetLiveSession(long now, int exceptIssue) {
        LedgerItem live = null;
        for (LedgerItem item : ledger.values()) {
            if (item == null || item.issue <= 0 || item.issue == exceptIssue) {
                continue;
            }
            if (isFreshBeat(item.lastBeatMs, now)) {
                live = item;
            }
        }
        if (live == null) {
            return false;
        }
        lastBeatMs = live.lastBeatMs;
        sinceMs = live.sinceMs > 0 ? live.sinceMs : live.lastBeatMs;
        note = live.note;
        lastNote = live.note;
        lastSinceMs = sinceMs;
        return true;
    }

    private static boolean isFreshBeat(long beatMs, long now) {
        return beatMs > 0 && now >= beatMs && now - beatMs <= ACTIVE_WINDOW_MS;
    }

    private void rememberFinished(int issue, long now) {
        if (issue <= 0) {
            return;
        }
        recentlyFinished.remove(issue);
        recentlyFinished.put(issue, now);
        pruneRecentlyFinished(now);
    }

    private void pruneRecentlyFinished(long now) {
        Iterator<Map.Entry<Integer, Long>> it = recentlyFinished.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Long> entry = it.next();
            Long at = entry.getValue();
            if (entry.getKey() == null || entry.getKey() <= 0 || at == null
                    || now < at || now - at > FINISHED_GRACE_MS) {
                it.remove();
            }
        }
    }

    /** 還有現場心跳，或帳本裡仍有未完成的單。 */
    public synchronized boolean hasOpenWork() {
        return !ledger.isEmpty() || !queue.isEmpty();
    }

    public synchronized List<LedgerItem> ledgerItems() {
        return Collections.unmodifiableList(new ArrayList<>(ledger.values()));
    }

    public synchronized String noteForIssue(int issue) {
        LedgerItem item = ledger.get(issue);
        if (item != null) {
            return item.note;
        }
        QueueItem queued = queue.get(issue);
        return queued == null ? "" : queued.note;
    }

    public synchronized List<QueueItem> queueItems() {
        return Collections.unmodifiableList(new ArrayList<>(queue.values()));
    }

    public synchronized long sinceForIssue(int issue) {
        LedgerItem item = ledger.get(issue);
        return item == null ? 0L : item.sinceMs;
    }

    /** 拿掉已合併或已關閉的單。 */
    public synchronized void dropFinished(IntPredicate finished) {
        if (finished == null || ledger.isEmpty()) {
            return;
        }
        boolean changed = false;
        Iterator<Map.Entry<Integer, LedgerItem>> it = ledger.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, LedgerItem> entry = it.next();
            if (entry.getKey() != null && finished.test(entry.getKey())) {
                rememberFinished(entry.getKey(), clock.now());
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            saveQuietly();
        }
    }

    /** 拿掉過期的排隊與帳本單。 */
    public synchronized void dropStale(long now) {
        boolean changed = false;
        Iterator<Map.Entry<Integer, QueueItem>> qit = queue.entrySet().iterator();
        while (qit.hasNext()) {
            QueueItem item = qit.next().getValue();
            if (item == null || now - item.lastBeatMs > QUEUE_TTL_MS || now < item.lastBeatMs) {
                qit.remove();
                changed = true;
            }
        }
        Iterator<Map.Entry<Integer, LedgerItem>> it = ledger.entrySet().iterator();
        while (it.hasNext()) {
            LedgerItem item = it.next().getValue();
            if (item == null || now - item.lastBeatMs > ACTIVE_SLOT_TTL_MS || now < item.lastBeatMs) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            saveQuietly();
        }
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

    public synchronized long lastSeenBeatMs() {
        return lastSeenBeatMs;
    }

    public synchronized long lastSinceMs() {
        return lastSinceMs;
    }

    /** 帳本裡最近一筆（後寫的在後面）。 */
    public synchronized LedgerItem latestLedgerItem() {
        LedgerItem last = null;
        for (LedgerItem item : ledger.values()) {
            last = item;
        }
        return last;
    }

    /** 依台北時間輪班：08:00–19:59 白班 F，其餘夜班 G。 */
    public static String staffForTime(long nowMs) {
        int hour = Instant.ofEpochMilli(nowMs).atZone(TAIPEI).getHour();
        return hour >= DAY_SHIFT_START_HOUR && hour < DAY_SHIFT_END_HOUR ? STAFF_DAY : STAFF_NIGHT;
    }

    private void load() {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            Saved saved = GSON.fromJson(raw, Saved.class);
            if (saved == null) {
                return;
            }
            if (saved.items != null) {
                for (SavedItem row : saved.items) {
                    if (row == null || row.issue <= 0) {
                        continue;
                    }
                    String n = row.note == null ? "" : row.note;
                    if (!n.isEmpty() && !isAllowedNote(n)) {
                        n = "#" + row.issue;
                    }
                    ledger.put(row.issue, new LedgerItem(row.issue, n, row.sinceMs, row.lastBeatMs));
                }
            }
            if (saved.queue != null) {
                for (SavedItem row : saved.queue) {
                    if (row == null || row.issue <= 0 || ledger.containsKey(row.issue)) {
                        continue;
                    }
                    String n = row.note == null ? "" : row.note;
                    if (!n.isEmpty() && !isAllowedNote(n)) {
                        n = "#" + row.issue;
                    }
                    queue.put(row.issue, new QueueItem(row.issue, n, row.sinceMs, row.lastBeatMs));
                }
            }
            if (saved.finished != null) {
                long now = clock.now();
                for (SavedFinished row : saved.finished) {
                    if (row == null || row.issue <= 0 || row.atMs <= 0) {
                        continue;
                    }
                    recentlyFinished.put(row.issue, row.atMs);
                }
                pruneRecentlyFinished(now);
            }
            dropStale(clock.now());
        } catch (Exception e) {
            LOG.log(Level.WARNING, "無法讀取特助進行中帳本：" + file, e);
        }
    }

    private void saveQuietly() {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Saved saved = new Saved();
            saved.items = new ArrayList<>();
            for (LedgerItem item : ledger.values()) {
                SavedItem row = new SavedItem();
                row.issue = item.issue;
                row.note = item.note;
                row.sinceMs = item.sinceMs;
                row.lastBeatMs = item.lastBeatMs;
                saved.items.add(row);
            }
            saved.queue = new ArrayList<>();
            for (QueueItem item : queue.values()) {
                SavedItem row = new SavedItem();
                row.issue = item.issue;
                row.note = item.note;
                row.sinceMs = item.sinceMs;
                row.lastBeatMs = item.lastBeatMs;
                saved.queue.add(row);
            }
            saved.finished = new ArrayList<>();
            for (Map.Entry<Integer, Long> entry : recentlyFinished.entrySet()) {
                if (entry.getKey() == null || entry.getKey() <= 0 || entry.getValue() == null) {
                    continue;
                }
                SavedFinished row = new SavedFinished();
                row.issue = entry.getKey();
                row.atMs = entry.getValue();
                saved.finished.add(row);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "無法寫入特助進行中帳本：" + file, e);
        }
    }

    private static final class Saved {
        List<SavedItem> items;
        List<SavedItem> queue;
        List<SavedFinished> finished;
    }

    private static final class SavedItem {
        int issue;
        String note;
        long sinceMs;
        long lastBeatMs;
    }

    private static final class SavedFinished {
        int issue;
        long atMs;
    }
}
