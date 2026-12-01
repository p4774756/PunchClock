package com.example.server.store;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 施工進度「進行中」判斷：存活中的開發心跳（Oki direct 與四聖獸），
 * 以及同一批 GitHub /issues 回應裡的 open PR 所引用的 issue。
 */
public final class RoadmapProgress {

    public static final String IN_PROGRESS = RoadmapModels.STATUS_IN_PROGRESS;
    public static final String QUEUED = RoadmapModels.STATUS_QUEUED;
    public static final String CLOSED = RoadmapModels.STATUS_CLOSED;

    private static final Pattern HASH_ISSUE = Pattern.compile("#(\\d+)");
    private static final Pattern ISSUE_BRANCH = Pattern.compile(
            "(?i)(?:^|/)(?:ai/)?issue-(\\d+)(?:\\b|[-_/]|$)");

    private RoadmapProgress() {
    }

    /** 從標題、正文或分支名取出 #N / Closes #N / issue-N。 */
    public static Set<Integer> issueNumbersFromPr(String title, String body, String headRef) {
        Set<Integer> out = new LinkedHashSet<>();
        addIssueNumbers(out, title);
        addIssueNumbers(out, body);
        addIssueNumbers(out, headRef);
        return out;
    }

    static void addIssueNumbers(Set<Integer> out, String text) {
        if (text == null || text.isEmpty() || out == null) {
            return;
        }
        Matcher hash = HASH_ISSUE.matcher(text);
        while (hash.find()) {
            addPositive(out, hash.group(1));
        }
        Matcher branch = ISSUE_BRANCH.matcher(text);
        while (branch.find()) {
            addPositive(out, branch.group(1));
        }
    }

    private static void addPositive(Set<Integer> out, String raw) {
        try {
            int n = Integer.parseInt(raw);
            if (n > 0) {
                out.add(n);
            }
        } catch (NumberFormatException ignored) {
            // 略過超出 int 的編號
        }
    }

    /**
     * 目前正在開發的單號：Oki 現場活著的槽，以及線上四聖獸機的任務／分支。
     * 排隊中、已離線的不算。
     */
    public static Set<Integer> fromHeartbeats(DevMachineStore store, long now) {
        Set<Integer> out = new LinkedHashSet<>();
        if (store == null) {
            return out;
        }
        OkiDirectStore direct = store.okiDirect();
        if (direct != null) {
            Set<Integer> live = direct.liveIssueSlots(now);
            if (live != null) {
                for (Integer n : live) {
                    if (n != null && n > 0) {
                        out.add(n);
                    }
                }
            }
        }
        List<DevMachineStore.Snapshot> machines = store.machineSnapshots();
        if (machines == null) {
            return out;
        }
        for (DevMachineStore.Snapshot row : machines) {
            if (row == null || !store.isOnline(row.machine, now)) {
                continue;
            }
            if (row.issue != null && row.issue > 0) {
                out.add(row.issue);
            }
            addIssueNumbers(out, row.branch);
            if (row.runs != null) {
                for (DevMachineStore.RunEntry run : row.runs) {
                    if (run != null && run.issue > 0) {
                        out.add(run.issue);
                    }
                    if (run != null) {
                        addIssueNumbers(out, run.branch);
                    }
                }
            }
        }
        return out;
    }

    /** 心跳與 open PR 引用的聯集，用來幫每張 open issue 標上進行中或待開發。 */
    public static RoadmapModels.Document annotate(RoadmapModels.Document document, Set<Integer> heartbeatIssues) {
        Set<Integer> active = new LinkedHashSet<>();
        if (document != null && document.openPrLinkedIssues != null) {
            active.addAll(document.openPrLinkedIssues);
        }
        if (heartbeatIssues != null) {
            for (Integer n : heartbeatIssues) {
                if (n != null && n > 0) {
                    active.add(n);
                }
            }
        }
        List<RoadmapModels.Issue> issues = document == null || document.issues == null
                ? Collections.emptyList()
                : document.issues;
        List<RoadmapModels.Issue> annotated = new ArrayList<>(issues.size());
        for (int i = 0; i < issues.size(); i++) {
            RoadmapModels.Issue issue = issues.get(i);
            if (issue == null) {
                continue;
            }
            boolean inProgress = issue.isOpen() && active.contains(issue.number);
            annotated.add(issue.withActive(inProgress));
        }
        Set<Integer> prLinks = document == null || document.openPrLinkedIssues == null
                ? Collections.emptySet()
                : document.openPrLinkedIssues;
        return new RoadmapModels.Document(annotated, prLinks);
    }
}
