package com.example.server.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** 開發筆電心跳（記憶體）；重啟後清空。 */
public final class DevMachineStore {

    public static final long ONLINE_WINDOW_MS = 3L * 60L * 1000L;
    /** 心跳空窗或剛結束鏈腳本時，辦公室狀態仍視為工作中的寬限。 */
    public static final long WORKING_GRACE_MS = 12L * 60L * 1000L;
    /** 超過此時間未回報的機器不再出現在清單（長於在線窗）。 */
    public static final long STALE_WINDOW_MS = 72L * 60L * 60L * 1000L;
    public static final long MIN_REPORT_INTERVAL_MS = 10L * 1000L;
    public static final int MAX_BODY_BYTES = 8192;
    public static final int MAX_RUNS = 12;
    public static final int MAX_QUEUED = 12;

    private static final Pattern MACHINE_ASCII = Pattern.compile("^[a-z][a-z0-9-]{0,31}$");
    private static final Pattern MACHINE_UNICODE = Pattern.compile("^[\\p{L}\\p{N}]{1,32}$");
    private static final int MAX_MACHINE_CHARS = 32;
    private static final Pattern DISPLAY_PATTERN = Pattern.compile("^[\\p{L}\\p{N}\\s._·-]{1,24}$");
    private static final Pattern BRANCH_PATTERN = Pattern.compile("^[A-Za-z0-9._/-]{1,64}$");
    private static final Pattern COMMIT_PATTERN = Pattern.compile("^[0-9a-fA-F]{7,40}$");
    private static final Pattern WORKTREE_PATTERN = Pattern.compile("^[A-Za-z0-9._/~-]{1,128}$");
    private static final Pattern ROLE_PATTERN = Pattern.compile("^(dev|review)$");
    private static final Pattern VERDICT_PATTERN = Pattern.compile("^(PASS|FAIL|UNKNOWN)$");
    private static final Pattern STAGE_PATTERN = Pattern.compile(
            "^(開發中|等 CI|審查中|修正中|合併中|有衝突)$");
    private static final Pattern CHAIN_PATTERN = Pattern.compile("^(青龍|白虎|朱雀|玄武)$");
    private static final Pattern MODEL_PATTERN = Pattern.compile("^[A-Za-z0-9._+-]{1,64}$");

    @FunctionalInterface
    public interface Clock {
        long now();
    }

    public static final class QueuedEntry {
        public final int issue;
        public final Integer afterIssue;
        public final String title;
        public final String chain;

        QueuedEntry(int issue, Integer afterIssue) {
            this(issue, afterIssue, null, null);
        }

        QueuedEntry(int issue, Integer afterIssue, String title) {
            this(issue, afterIssue, title, null);
        }

        QueuedEntry(int issue, Integer afterIssue, String title, String chain) {
            this.issue = issue;
            this.afterIssue = afterIssue;
            this.title = title;
            this.chain = chain;
        }
    }

    public static final class RunEntry {
        public final int issue;
        public final int round;
        public final String branch;
        public final Long startedAt;
        public final String worktree;
        public final String commit;
        public final String role;
        public final String model;
        public final String verdict;
        public final String stage;
        public final Long stageStartedAt;
        public final String chain;

        RunEntry(int issue, int round, String branch, Long startedAt, String worktree, String commit,
                 String role, String model, String verdict, String stage, Long stageStartedAt, String chain) {
            this.issue = issue;
            this.round = round;
            this.branch = branch;
            this.startedAt = startedAt;
            this.worktree = worktree;
            this.commit = commit;
            this.role = role;
            this.model = model;
            this.verdict = verdict;
            this.stage = stage;
            this.stageStartedAt = stageStartedAt;
            this.chain = chain;
        }
    }

    public static final class Snapshot {
        public final String machine;
        public final String displayName;
        public final String location;
        public final long lastSeen;
        public final Integer issue;
        public final String branch;
        public final Long runStartedAt;
        public final boolean agentRunning;
        public final String commit;
        public final Integer battery;
        public final Boolean charging;
        public final Double cpuPercent;
        public final Double ramUsedGb;
        public final Double ramTotalGb;
        public final Integer ramPercent;
        public final List<RunEntry> runs;
        public final String role;
        public final Integer round;
        public final String model;
        public final String verdict;
        public final List<QueuedEntry> queued;
        public final String stage;
        public final Long stageStartedAt;
        public final String chain;

        Snapshot(String machine, String displayName, String location, long lastSeen, Integer issue, String branch,
                 Long runStartedAt, boolean agentRunning, String commit, Integer battery, Boolean charging,
                 List<RunEntry> runs, String role, Integer round, String model, String verdict,
                 List<QueuedEntry> queued) {
            this(machine, displayName, location, lastSeen, issue, branch, runStartedAt, agentRunning, commit,
                    battery, charging, null, null, null, null, runs, role, round, model, verdict, queued,
                    null, null, null);
        }

        Snapshot(String machine, String displayName, String location, long lastSeen, Integer issue, String branch,
                 Long runStartedAt, boolean agentRunning, String commit, Integer battery, Boolean charging,
                 Double cpuPercent, Double ramUsedGb, Double ramTotalGb, Integer ramPercent,
                 List<RunEntry> runs, String role, Integer round, String model, String verdict,
                 List<QueuedEntry> queued, String stage, Long stageStartedAt, String chain) {
            this.machine = machine;
            this.displayName = displayName;
            this.location = location;
            this.lastSeen = lastSeen;
            this.issue = issue;
            this.branch = branch;
            this.runStartedAt = runStartedAt;
            this.agentRunning = agentRunning;
            this.commit = commit;
            this.battery = battery;
            this.charging = charging;
            this.cpuPercent = cpuPercent;
            this.ramUsedGb = ramUsedGb;
            this.ramTotalGb = ramTotalGb;
            this.ramPercent = ramPercent;
            this.runs = runs == null ? List.of() : List.copyOf(runs);
            this.role = role;
            this.round = round;
            this.model = model;
            this.verdict = verdict;
            this.queued = queued == null ? List.of() : List.copyOf(queued);
            this.stage = stage;
            this.stageStartedAt = stageStartedAt;
            this.chain = chain;
        }
    }

    public static final class GraceHold {
        public final List<RunEntry> runs;
        public final List<QueuedEntry> queued;
        public final boolean agentRunning;
        public final long graceUntil;

        GraceHold(List<RunEntry> runs, List<QueuedEntry> queued, boolean agentRunning, long graceUntil) {
            this.runs = runs == null ? List.of() : List.copyOf(runs);
            this.queued = queued == null ? List.of() : List.copyOf(queued);
            this.agentRunning = agentRunning;
            this.graceUntil = graceUntil;
        }

        private static GraceHold empty() {
            return new GraceHold(List.of(), List.of(), false, 0);
        }
    }

    public enum ApplyResult {
        OK,
        BAD_MACHINE,
        BAD_BODY
    }

    private final ConcurrentHashMap<String, Snapshot> byMachine = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, GraceHold> graceByMachine = new ConcurrentHashMap<>();
    private static final long AGENT_SESSION_RESTART_MS = 5_000L;

    private final Clock clock;
    private final OfficeDevStartStore devStartStore;
    private final OfficeIssueAgentWorkStore agentWorkStore;
    private final ConcurrentHashMap<String, OpenAgentWork> openAgentByMachine = new ConcurrentHashMap<>();

    static final class OpenAgentWork {
        final int issue;
        final long startMs;

        OpenAgentWork(int issue, long startMs) {
            this.issue = issue;
            this.startMs = startMs;
        }
    }

    private final OkiDirectStore okiDirect;

    public DevMachineStore() {
        this(System::currentTimeMillis,
                new OfficeDevStartStore(OfficeDevStartStore.defaultFile()),
                new OfficeIssueAgentWorkStore(OfficeIssueAgentWorkStore.defaultFile()),
                OkiDirectStore.defaultFile());
    }

    public DevMachineStore(Clock clock) {
        this(clock, new OfficeDevStartStore(null), new OfficeIssueAgentWorkStore(null), null);
    }

    DevMachineStore(Clock clock, OfficeDevStartStore devStartStore) {
        this(clock, devStartStore, new OfficeIssueAgentWorkStore(null), null);
    }

    DevMachineStore(Clock clock, OfficeDevStartStore devStartStore, OfficeIssueAgentWorkStore agentWorkStore) {
        this(clock, devStartStore, agentWorkStore, null);
    }

    DevMachineStore(Clock clock, OfficeDevStartStore devStartStore, OfficeIssueAgentWorkStore agentWorkStore,
                    java.nio.file.Path okiLedgerFile) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.devStartStore = devStartStore == null ? new OfficeDevStartStore(null) : devStartStore;
        this.agentWorkStore = agentWorkStore == null ? new OfficeIssueAgentWorkStore(null) : agentWorkStore;
        this.okiDirect = new OkiDirectStore(this.clock, okiLedgerFile);
    }

    /** Oki 親自開發訊號（與開發鏈心跳分開，OKI-225）。 */
    public OkiDirectStore okiDirect() {
        return okiDirect;
    }

    public Long recordedDevStart(int issue) {
        return devStartStore == null ? null : devStartStore.earliestDevStart(issue);
    }

    public Long recordedAgentWorkMinutes(int issue) {
        return agentWorkStore == null ? null : agentWorkStore.agentWorkMinutes(issue);
    }

    public void closeOpenAgentWorkForIssue(int issue, long endMs) {
        if (agentWorkStore == null || issue <= 0 || endMs <= 0) {
            return;
        }
        long end = normalizeAgentEpochMillis(endMs);
        List<String> done = new ArrayList<>();
        for (Map.Entry<String, OpenAgentWork> entry : openAgentByMachine.entrySet()) {
            OpenAgentWork open = entry.getValue();
            if (open != null && open.issue == issue) {
                agentWorkStore.addClosedSegment(issue, open.startMs, end);
                done.add(entry.getKey());
            }
        }
        for (String machine : done) {
            openAgentByMachine.remove(machine);
        }
    }

    public static boolean isAllowedMachine(String machine) {
        if (machine == null || machine.isEmpty()) {
            return false;
        }
        if (machine.length() > MAX_MACHINE_CHARS) {
            return false;
        }
        for (int i = 0; i < machine.length(); ) {
            int cp = machine.codePointAt(i);
            if (Character.isISOControl(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        if (MACHINE_ASCII.matcher(machine).matches()) {
            return true;
        }
        if (machine.codePoints().allMatch(cp -> cp < 128)) {
            return false;
        }
        return MACHINE_UNICODE.matcher(machine).matches();
    }

    public static String labelFor(Snapshot snap) {
        if (snap != null && snap.displayName != null && !snap.displayName.isEmpty()) {
            return snap.displayName;
        }
        return snap == null ? "" : snap.machine;
    }

    public ApplyResult applyHeartbeat(String machine, Map<String, Object> fields) {
        if (!isAllowedMachine(machine)) {
            return ApplyResult.BAD_MACHINE;
        }
        long now = clock.now();
        Snapshot previous = byMachine.get(machine);
        if (previous != null && now - previous.lastSeen < MIN_REPORT_INTERVAL_MS) {
            // 10 秒內重複回報：仍更新欄位，不做額外處理
        }
        Parsed parsed = Parsed.from(fields);
        if (!parsed.valid) {
            return ApplyResult.BAD_BODY;
        }
        updateGrace(machine, now, parsed);
        String displayName = parsed.displayName != null ? parsed.displayName
                : (previous != null ? previous.displayName : null);
        String location = parsed.location != null ? parsed.location
                : (previous != null ? previous.location : null);
        Snapshot next = new Snapshot(
                machine,
                displayName,
                location,
                now,
                parsed.issue,
                parsed.branch,
                parsed.runStartedAt,
                parsed.agentRunning,
                parsed.commit,
                parsed.battery,
                parsed.charging,
                parsed.cpuPercent,
                parsed.ramUsedGb,
                parsed.ramTotalGb,
                parsed.ramPercent,
                parsed.runs,
                parsed.role,
                parsed.round,
                parsed.model,
                parsed.verdict,
                parsed.queued,
                parsed.stage,
                parsed.stageStartedAt,
                parsed.chain
        );
        byMachine.put(machine, next);
        recordDevStarts(parsed);
        recordAgentWork(machine, now, previous, parsed);
        return ApplyResult.OK;
    }

    private void recordAgentWork(String machine, long now, Snapshot previous, Parsed parsed) {
        if (agentWorkStore == null || parsed == null) {
            return;
        }
        OpenAgentWork open = openAgentByMachine.get(machine);
        boolean wasRunning = previous != null && previous.agentRunning;
        Integer issue = resolveAgentIssue(parsed);
        Long sessionStart = sessionStartMs(parsed, issue);
        if (parsed.agentRunning && issue != null && issue > 0) {
            boolean fresh = !wasRunning;
            if (!fresh && open != null && open.issue != issue) {
                closeOpenAgentWork(machine, open, now);
                open = null;
                fresh = true;
            }
            if (!fresh && open != null && sessionStart != null) {
                long normStart = normalizeAgentEpochMillis(sessionStart);
                if (normStart > open.startMs + AGENT_SESSION_RESTART_MS) {
                    closeOpenAgentWork(machine, open, now);
                    open = null;
                    fresh = true;
                }
            }
            if (fresh) {
                long start = sessionStart != null ? normalizeAgentEpochMillis(sessionStart) : now;
                if (start > now) {
                    start = now;
                }
                openAgentByMachine.put(machine, new OpenAgentWork(issue, start));
            }
            return;
        }
        if (open != null) {
            closeOpenAgentWork(machine, open, now);
            openAgentByMachine.remove(machine);
        } else if (wasRunning && issue != null && issue > 0) {
            Long start = sessionStart != null ? normalizeAgentEpochMillis(sessionStart) : null;
            if (start == null && previous != null) {
                start = previous.runStartedAt != null ? normalizeAgentEpochMillis(previous.runStartedAt)
                        : previous.lastSeen;
            }
            if (start != null && start < now) {
                agentWorkStore.addClosedSegment(issue, start, now);
            }
        }
    }

    private void closeOpenAgentWork(String machine, OpenAgentWork open, long endMs) {
        if (open == null || agentWorkStore == null) {
            return;
        }
        agentWorkStore.addClosedSegment(open.issue, open.startMs, endMs);
    }

    private static Integer resolveAgentIssue(Parsed parsed) {
        if (parsed.issue != null && parsed.issue > 0) {
            return parsed.issue;
        }
        if (parsed.runs == null || parsed.runs.isEmpty()) {
            return null;
        }
        int picked = 0;
        long latestStart = Long.MIN_VALUE;
        for (RunEntry run : parsed.runs) {
            if (run == null || run.issue <= 0) {
                continue;
            }
            long st = run.startedAt == null ? 0L : run.startedAt;
            if (st >= latestStart) {
                latestStart = st;
                picked = run.issue;
            }
        }
        return picked > 0 ? picked : null;
    }

    private static Long sessionStartMs(Parsed parsed, Integer issue) {
        if (parsed.stageStartedAt != null && parsed.stageStartedAt > 0) {
            return parsed.stageStartedAt;
        }
        if (parsed.runStartedAt != null && parsed.runStartedAt > 0) {
            return parsed.runStartedAt;
        }
        if (parsed.runs == null || parsed.runs.isEmpty()) {
            return null;
        }
        long best = Long.MAX_VALUE;
        for (RunEntry run : parsed.runs) {
            if (run == null || run.startedAt == null || run.startedAt <= 0) {
                continue;
            }
            if (issue != null && issue > 0 && run.issue != issue) {
                continue;
            }
            best = Math.min(best, run.startedAt);
        }
        return best == Long.MAX_VALUE ? null : best;
    }

    private static long normalizeAgentEpochMillis(long value) {
        if (value <= 0) {
            return value;
        }
        if (value >= 1_000_000_000_000L) {
            return value;
        }
        if (value >= 1_000_000_000L) {
            return value * 1000L;
        }
        return value;
    }

    private void recordDevStarts(Parsed parsed) {
        if (devStartStore == null || parsed == null) {
            return;
        }
        if (parsed.runs != null) {
            for (RunEntry run : parsed.runs) {
                if (run == null || run.issue <= 0) {
                    continue;
                }
                devStartStore.noteRun(run.issue, run.role, run.startedAt, run.stageStartedAt);
            }
        }
        if (parsed.issue != null && parsed.issue > 0) {
            devStartStore.noteMachineIssue(parsed.issue, parsed.role, parsed.runStartedAt, parsed.stageStartedAt);
        }
    }

    private void updateGrace(String machine, long now, Parsed parsed) {
        boolean working = parsed.agentRunning
                || (parsed.runs != null && !parsed.runs.isEmpty())
                || (parsed.queued != null && !parsed.queued.isEmpty());
        GraceHold prev = graceByMachine.get(machine);
        if (working) {
            graceByMachine.put(machine, new GraceHold(parsed.runs, parsed.queued, parsed.agentRunning,
                    now + WORKING_GRACE_MS));
            return;
        }
        if (prev != null && now < prev.graceUntil) {
            return;
        }
        graceByMachine.put(machine, GraceHold.empty());
    }

    /** 寬限內沿用上次的 runs／排隊（心跳空窗或部署後尚未回報）。 */
    public GraceHold graceFor(String machine, long now) {
        if (machine == null || machine.isEmpty()) {
            return null;
        }
        GraceHold hold = graceByMachine.get(machine);
        if (hold == null || now >= hold.graceUntil) {
            return null;
        }
        return hold;
    }

    public List<Map<String, Object>> listForApi(long now, IssueTitleResolver titles) {
        List<Map<String, Object>> out = new ArrayList<>();
        List<Snapshot> snaps = new ArrayList<>(byMachine.values());
        snaps.sort(Comparator.comparing((Snapshot s) -> labelFor(s), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(s -> s.machine));
        for (Snapshot snap : snaps) {
            if (snap == null || snap.lastSeen <= 0 || now - snap.lastSeen > STALE_WINDOW_MS) {
                continue;
            }
            String machine = snap.machine;
            boolean online = now - snap.lastSeen <= ONLINE_WINDOW_MS;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("machine", machine);
            row.put("label", labelFor(snap));
            if (snap.location != null && !snap.location.isEmpty()) {
                row.put("location", snap.location);
            }
            row.put("online", online);
            row.put("lastSeen", snap.lastSeen);
            if (online) {
                row.put("issue", snap.issue);
                if (snap.issue != null) {
                    String title = titles == null ? "" : titles.title(snap.issue);
                    if (title != null && !title.isEmpty()) {
                        row.put("issueTitle", title);
                    }
                }
                row.put("branch", snap.branch);
                row.put("runStartedAt", snap.runStartedAt);
                row.put("agentRunning", snap.agentRunning);
                if (snap.commit != null) {
                    row.put("commit", snap.commit);
                }
                if (snap.battery != null) {
                    row.put("battery", snap.battery);
                }
                if (snap.charging != null) {
                    row.put("charging", snap.charging);
                }
                if (snap.cpuPercent != null) {
                    row.put("cpuPercent", snap.cpuPercent);
                }
                if (snap.ramUsedGb != null) {
                    row.put("ramUsedGb", snap.ramUsedGb);
                }
                if (snap.ramTotalGb != null) {
                    row.put("ramTotalGb", snap.ramTotalGb);
                }
                if (snap.ramPercent != null) {
                    row.put("ramPercent", snap.ramPercent);
                }
                if (snap.role != null) {
                    row.put("role", snap.role);
                }
                if (snap.round != null) {
                    row.put("round", snap.round);
                }
                if (snap.model != null) {
                    row.put("model", snap.model);
                }
                if (snap.verdict != null) {
                    row.put("verdict", snap.verdict);
                }
                row.put("runs", runsForApi(snap.runs, titles));
            }
            out.add(row);
        }
        return Collections.unmodifiableList(out);
    }

    private static List<Map<String, Object>> runsForApi(List<RunEntry> runs, IssueTitleResolver titles) {
        List<RunEntry> sorted = new ArrayList<>(runs == null ? List.of() : runs);
        sorted.sort(Comparator.comparing(
                (RunEntry r) -> r.startedAt == null ? Long.MAX_VALUE : r.startedAt));
        List<Map<String, Object>> out = new ArrayList<>();
        for (RunEntry run : sorted) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("issue", run.issue);
            row.put("round", run.round);
            row.put("branch", run.branch);
            row.put("startedAt", run.startedAt);
            if (run.worktree != null) {
                row.put("worktree", run.worktree);
            }
            if (run.commit != null) {
                row.put("commit", run.commit);
            }
            if (run.role != null) {
                row.put("role", run.role);
            }
            if (run.model != null) {
                row.put("model", run.model);
            }
            if (run.verdict != null) {
                row.put("verdict", run.verdict);
            }
            if (run.stage != null) {
                row.put("stage", run.stage);
            }
            if (run.stageStartedAt != null) {
                row.put("stageStartedAt", run.stageStartedAt);
            }
            if (run.chain != null) {
                row.put("chain", run.chain);
            }
            String title = titles == null ? "" : titles.title(run.issue);
            if (title != null && !title.isEmpty()) {
                row.put("issueTitle", title);
            }
            out.add(row);
        }
        return out;
    }

    public long currentTimeMillis() {
        return clock.now();
    }

    /** 內部快照列表（供公開辦公室狀態推算；不含 issue 標題等 API 欄位）。 */
    public List<Snapshot> machineSnapshots() {
        long now = clock.now();
        List<Snapshot> out = new ArrayList<>();
        for (Snapshot snap : byMachine.values()) {
            if (snap != null && snap.lastSeen > 0 && now - snap.lastSeen <= STALE_WINDOW_MS) {
                out.add(snap);
            }
        }
        return Collections.unmodifiableList(out);
    }

    public boolean isOnline(String machine, long now) {
        Snapshot snap = byMachine.get(machine);
        return snap != null && now - snap.lastSeen <= ONLINE_WINDOW_MS;
    }

    @FunctionalInterface
    public interface IssueTitleResolver {
        String title(int issue);
    }

    static String worktreeBasename(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == '/') {
            end--;
        }
        if (end == 0) {
            return path;
        }
        int start = end - 1;
        while (start >= 0 && path.charAt(start) != '/') {
            start--;
        }
        return path.substring(start + 1, end);
    }

    private static String parseDisplayField(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || !DISPLAY_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static final class Parsed {
        final boolean valid;
        final String displayName;
        final String location;
        final Integer issue;
        final String branch;
        final Long runStartedAt;
        final boolean agentRunning;
        final String commit;
        final Integer battery;
        final Boolean charging;
        final Double cpuPercent;
        final Double ramUsedGb;
        final Double ramTotalGb;
        final Integer ramPercent;
        final List<RunEntry> runs;
        final String role;
        final Integer round;
        final String model;
        final String verdict;
        final List<QueuedEntry> queued;
        final String stage;
        final Long stageStartedAt;
        final String chain;

        private Parsed(boolean valid, String displayName, String location, Integer issue, String branch,
                       Long runStartedAt, boolean agentRunning, String commit, Integer battery, Boolean charging,
                       Double cpuPercent, Double ramUsedGb, Double ramTotalGb, Integer ramPercent,
                       List<RunEntry> runs, String role, Integer round, String model, String verdict,
                       List<QueuedEntry> queued, String stage, Long stageStartedAt, String chain) {
            this.valid = valid;
            this.displayName = displayName;
            this.location = location;
            this.issue = issue;
            this.branch = branch;
            this.runStartedAt = runStartedAt;
            this.agentRunning = agentRunning;
            this.commit = commit;
            this.battery = battery;
            this.charging = charging;
            this.cpuPercent = cpuPercent;
            this.ramUsedGb = ramUsedGb;
            this.ramTotalGb = ramTotalGb;
            this.ramPercent = ramPercent;
            this.runs = runs == null ? List.of() : runs;
            this.role = role;
            this.round = round;
            this.model = model;
            this.verdict = verdict;
            this.queued = queued == null ? List.of() : queued;
            this.stage = stage;
            this.stageStartedAt = stageStartedAt;
            this.chain = chain;
        }

        static Parsed from(Map<String, Object> fields) {
            if (fields == null) {
                return invalid();
            }
            Integer issue = null;
            if (fields.containsKey("issue")) {
                Object raw = fields.get("issue");
                if (raw == null) {
                    issue = null;
                } else if (raw instanceof Number) {
                    Number num = (Number) raw;
                    if (!isWholeNumber(num)) {
                        return invalid();
                    }
                    int n = num.intValue();
                    if (n < 1) {
                        return invalid();
                    }
                    issue = n;
                } else {
                    return invalid();
                }
            }
            String branch = null;
            if (fields.containsKey("branch")) {
                Object raw = fields.get("branch");
                if (raw == null) {
                    branch = null;
                } else {
                    String s = String.valueOf(raw);
                    if (!BRANCH_PATTERN.matcher(s).matches()) {
                        return invalid();
                    }
                    branch = s;
                }
            }
            Long runStartedAt = null;
            if (fields.containsKey("runStartedAt")) {
                Object raw = fields.get("runStartedAt");
                if (raw == null) {
                    runStartedAt = null;
                } else if (raw instanceof Number) {
                    long n = ((Number) raw).longValue();
                    if (n < 0) {
                        return invalid();
                    }
                    runStartedAt = n;
                } else {
                    return invalid();
                }
            }
            boolean agentRunning = false;
            if (fields.containsKey("agentRunning")) {
                Object raw = fields.get("agentRunning");
                if (raw instanceof Boolean) {
                    agentRunning = (Boolean) raw;
                } else {
                    return invalid();
                }
            }
            String commit = null;
            if (fields.containsKey("commit")) {
                Object raw = fields.get("commit");
                if (raw == null) {
                    commit = null;
                } else {
                    String s = String.valueOf(raw);
                    if (!COMMIT_PATTERN.matcher(s).matches()) {
                        return invalid();
                    }
                    commit = s.toLowerCase();
                }
            }
            Integer battery = null;
            if (fields.containsKey("battery")) {
                Object raw = fields.get("battery");
                if (raw instanceof Number) {
                    int n = ((Number) raw).intValue();
                    if (n < 0 || n > 100) {
                        return invalid();
                    }
                    battery = n;
                } else {
                    return invalid();
                }
            }
            Boolean charging = null;
            if (fields.containsKey("charging")) {
                Object raw = fields.get("charging");
                if (raw instanceof Boolean) {
                    charging = (Boolean) raw;
                } else if (raw != null) {
                    return invalid();
                }
            }
            Double cpuPercent = parseBoundedDouble(fields.get("cpuPercent"), 0, 100);
            if (fields.containsKey("cpuPercent") && cpuPercent == null && fields.get("cpuPercent") != null) {
                return invalid();
            }
            Double ramUsedGb = parseBoundedDouble(fields.get("ramUsedGb"), 0, 2048);
            if (fields.containsKey("ramUsedGb") && ramUsedGb == null && fields.get("ramUsedGb") != null) {
                return invalid();
            }
            Double ramTotalGb = parseBoundedDouble(fields.get("ramTotalGb"), 0, 2048);
            if (fields.containsKey("ramTotalGb") && ramTotalGb == null && fields.get("ramTotalGb") != null) {
                return invalid();
            }
            Integer ramPercent = parseBoundedInt(fields.get("ramPercent"), 0, 100);
            if (fields.containsKey("ramPercent") && ramPercent == null && fields.get("ramPercent") != null) {
                return invalid();
            }
            List<RunEntry> runs = List.of();
            if (fields.containsKey("runs")) {
                ParseRuns parsedRuns = parseRuns(fields.get("runs"));
                if (parsedRuns == null) {
                    return invalid();
                }
                runs = parsedRuns.entries;
            }
            String role = parseRole(fields.get("role"));
            if (fields.containsKey("role") && role == null && fields.get("role") != null) {
                return invalid();
            }
            Integer round = parseMachineRound(fields.get("round"));
            if (fields.containsKey("round") && round == null && fields.get("round") != null) {
                return invalid();
            }
            String model = parseModel(fields.get("model"));
            if (fields.containsKey("model") && model == null && fields.get("model") != null) {
                return invalid();
            }
            String verdict = parseVerdict(fields.get("verdict"));
            if (fields.containsKey("verdict") && verdict == null && fields.get("verdict") != null) {
                return invalid();
            }
            String displayName = null;
            if (fields.containsKey("displayName")) {
                displayName = parseDisplayField(fields.get("displayName"));
                if (fields.get("displayName") != null && displayName == null) {
                    return invalid();
                }
            }
            String location = null;
            if (fields.containsKey("location")) {
                location = parseDisplayField(fields.get("location"));
                if (fields.get("location") != null && location == null) {
                    return invalid();
                }
            }
            List<QueuedEntry> queued = List.of();
            if (fields.containsKey("queued")) {
                ParseQueued parsedQueued = parseQueued(fields.get("queued"));
                if (parsedQueued == null) {
                    return invalid();
                }
                queued = parsedQueued.entries;
            }
            String stage = parseStage(fields.get("stage"));
            if (fields.containsKey("stage") && stage == null && fields.get("stage") != null) {
                return invalid();
            }
            Long stageStartedAt = parseEpochMillisField(fields.get("stageStartedAt"));
            if (fields.containsKey("stageStartedAt") && stageStartedAt == null
                    && fields.get("stageStartedAt") != null) {
                return invalid();
            }
            String chain = parseChain(fields.get("chain"));
            if (fields.containsKey("chain") && chain == null && fields.get("chain") != null) {
                return invalid();
            }
            return new Parsed(true, displayName, location, issue, branch, runStartedAt, agentRunning, commit, battery,
                    charging, cpuPercent, ramUsedGb, ramTotalGb, ramPercent, runs, role, round, model, verdict,
                    queued, stage, stageStartedAt, chain);
        }

        static Parsed invalid() {
            return new Parsed(false, null, null, null, null, null, false, null, null, null, null, null, null, null,
                    List.of(), null, null, null, null, List.of(), null, null, null);
        }
    }

    private static Double parseBoundedDouble(Object raw, double min, double max) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number)) {
            return null;
        }
        double n = ((Number) raw).doubleValue();
        if (!Double.isFinite(n) || n < min || n > max) {
            return null;
        }
        return Math.round(n * 10.0) / 10.0;
    }

    private static Integer parseBoundedInt(Object raw, int min, int max) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number)) {
            return null;
        }
        Number num = (Number) raw;
        if (!isWholeNumber(num)) {
            return null;
        }
        int n = num.intValue();
        if (n < min || n > max) {
            return null;
        }
        return n;
    }

    private static final class ParseQueued {
        final List<QueuedEntry> entries;

        ParseQueued(List<QueuedEntry> entries) {
            this.entries = entries;
        }
    }

    private static ParseQueued parseQueued(Object raw) {
        if (raw == null) {
            return new ParseQueued(List.of());
        }
        if (!(raw instanceof List)) {
            return null;
        }
        List<?> list = (List<?>) raw;
        if (list.size() > MAX_QUEUED) {
            return null;
        }
        List<QueuedEntry> out = new ArrayList<>();
        for (Object item : list) {
            QueuedEntry entry = parseQueuedEntry(item);
            if (entry == null) {
                return null;
            }
            out.add(entry);
        }
        return new ParseQueued(out);
    }

    private static Long parseEpochMillisField(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number)) {
            return null;
        }
        long n = ((Number) raw).longValue();
        return n >= 0 ? n : null;
    }

    private static QueuedEntry parseQueuedEntry(Object raw) {
        if (!(raw instanceof Map)) {
            return null;
        }
        Map<?, ?> map = (Map<?, ?>) raw;
        String title = null;
        if (map.containsKey("title")) {
            Object titleRaw = map.get("title");
            if (titleRaw != null) {
                title = SecretarySpeech.sanitizePhrase(String.valueOf(titleRaw));
            }
        }
        int issue = 0;
        Object issueRaw = map.get("issue");
        if (issueRaw instanceof Number) {
            Number issueNum = (Number) issueRaw;
            if (!isWholeNumber(issueNum)) {
                return null;
            }
            issue = issueNum.intValue();
            if (issue < 0) {
                return null;
            }
        } else if (issueRaw != null) {
            return null;
        }
        if (issue < 1 && (title == null || title.isEmpty())) {
            return null;
        }
        Integer afterIssue = null;
        if (map.containsKey("afterIssue")) {
            Object afterRaw = map.get("afterIssue");
            if (afterRaw == null) {
                afterIssue = null;
            } else if (afterRaw instanceof Number) {
                Number afterNum = (Number) afterRaw;
                if (!isWholeNumber(afterNum)) {
                    return null;
                }
                int n = afterNum.intValue();
                if (n < 1) {
                    return null;
                }
                afterIssue = n;
            } else {
                return null;
            }
        }
        String chain = parseQueuedChain(map.get("chain"));
        if (issue < 1) {
            return new QueuedEntry(0, afterIssue, title, chain);
        }
        return new QueuedEntry(issue, afterIssue, title, chain);
    }

    private static String parseQueuedChain(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        if ("青龍".equals(s) || "白虎".equals(s) || "朱雀".equals(s) || "玄武".equals(s)) {
            return s;
        }
        return null;
    }

    private static String parseRole(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw);
        if (!ROLE_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static Integer parseMachineRound(Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number)) {
            return null;
        }
        Number num = (Number) raw;
        if (!isWholeNumber(num)) {
            return null;
        }
        int n = num.intValue();
        if (n < 0 || n > 9) {
            return null;
        }
        return n;
    }

    private static String parseModel(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw);
        if (!MODEL_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static String parseVerdict(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw);
        if (!VERDICT_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static final class ParseRuns {
        final List<RunEntry> entries;

        ParseRuns(List<RunEntry> entries) {
            this.entries = entries;
        }
    }

    private static ParseRuns parseRuns(Object raw) {
        if (raw == null) {
            return new ParseRuns(List.of());
        }
        if (!(raw instanceof List)) {
            return null;
        }
        List<?> list = (List<?>) raw;
        if (list.size() > MAX_RUNS) {
            return null;
        }
        List<RunEntry> out = new ArrayList<>();
        for (Object item : list) {
            RunEntry entry = parseRunEntry(item);
            if (entry == null) {
                return null;
            }
            out.add(entry);
        }
        return new ParseRuns(out);
    }

    private static RunEntry parseRunEntry(Object raw) {
        if (!(raw instanceof Map)) {
            return null;
        }
        Map<?, ?> map = (Map<?, ?>) raw;
        Object issueRaw = map.get("issue");
        if (!(issueRaw instanceof Number)) {
            return null;
        }
        Number issueNum = (Number) issueRaw;
        if (!isWholeNumber(issueNum)) {
            return null;
        }
        int issue = issueNum.intValue();
        if (issue < 1) {
            return null;
        }
        Object roundRaw = map.get("round");
        if (!(roundRaw instanceof Number)) {
            return null;
        }
        Number roundNum = (Number) roundRaw;
        if (!isWholeNumber(roundNum)) {
            return null;
        }
        int round = roundNum.intValue();
        if (round < 0 || round > 9) {
            return null;
        }
        Object branchRaw = map.get("branch");
        if (!(branchRaw instanceof String) && !(branchRaw instanceof Number)) {
            return null;
        }
        String branch = String.valueOf(branchRaw);
        if (!BRANCH_PATTERN.matcher(branch).matches()) {
            return null;
        }
        Long startedAt = null;
        if (map.containsKey("startedAt")) {
            Object startedRaw = map.get("startedAt");
            if (startedRaw == null) {
                startedAt = null;
            } else if (startedRaw instanceof Number) {
                long n = ((Number) startedRaw).longValue();
                if (n < 0) {
                    return null;
                }
                startedAt = n;
            } else {
                return null;
            }
        }
        String worktree = null;
        if (map.containsKey("worktree")) {
            Object wtRaw = map.get("worktree");
            if (wtRaw == null) {
                worktree = null;
            } else {
                String wt = String.valueOf(wtRaw);
                if (!WORKTREE_PATTERN.matcher(wt).matches()) {
                    return null;
                }
                worktree = worktreeBasename(wt);
                if (worktree == null || worktree.isEmpty()) {
                    return null;
                }
            }
        }
        String commit = null;
        if (map.containsKey("commit")) {
            Object commitRaw = map.get("commit");
            if (commitRaw == null) {
                commit = null;
            } else {
                String s = String.valueOf(commitRaw);
                if (!COMMIT_PATTERN.matcher(s).matches()) {
                    return null;
                }
                commit = s.toLowerCase();
            }
        }
        String role = parseRole(map.get("role"));
        if (map.containsKey("role") && role == null && map.get("role") != null) {
            return null;
        }
        String model = parseModel(map.get("model"));
        if (map.containsKey("model") && model == null && map.get("model") != null) {
            return null;
        }
        String verdict = parseVerdict(map.get("verdict"));
        if (map.containsKey("verdict") && verdict == null && map.get("verdict") != null) {
            return null;
        }
        String stage = parseStage(map.get("stage"));
        if (map.containsKey("stage") && stage == null && map.get("stage") != null) {
            return null;
        }
        Long stageStartedAt = null;
        if (map.containsKey("stageStartedAt")) {
            Object stageStartedRaw = map.get("stageStartedAt");
            if (stageStartedRaw instanceof Number) {
                long n = ((Number) stageStartedRaw).longValue();
                if (n >= 0) {
                    stageStartedAt = n;
                }
            }
        }
        String chain = parseChain(map.get("chain"));
        return new RunEntry(issue, round, branch, startedAt, worktree, commit, role, model, verdict, stage,
                stageStartedAt, chain);
    }

    private static String parseStage(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || !STAGE_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static String parseChain(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty() || !CHAIN_PATTERN.matcher(s).matches()) {
            return null;
        }
        return s;
    }

    private static boolean isWholeNumber(Number num) {
        if (num == null) {
            return false;
        }
        double d = num.doubleValue();
        return d == Math.rint(d) && !Double.isInfinite(d) && !Double.isNaN(d);
    }
}