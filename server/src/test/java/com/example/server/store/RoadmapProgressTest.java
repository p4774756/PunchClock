package com.example.server.store;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RoadmapProgressTest {

    @Test
    public void extractsIssueNumbersFromTitleBodyAndHead() {
        Set<Integer> fromCloses = RoadmapProgress.issueNumbersFromPr(
                "feat(web): 施工進度狀態 (#1225)",
                "Closes #1225\nAlso mentions Fixes #1190.",
                null);
        assertTrue(fromCloses.contains(1225));
        assertTrue(fromCloses.contains(1190));

        Set<Integer> fromHead = RoadmapProgress.issueNumbersFromPr(
                "misc",
                "",
                "ai/issue-1204");
        assertEquals(Set.of(1204), fromHead);

        Set<Integer> fromFeatHead = RoadmapProgress.issueNumbersFromPr(
                null,
                null,
                "feat/issue-1200-meridian-share");
        assertEquals(Set.of(1200), fromFeatHead);
    }

    @Test
    public void heartbeatsOnlyCountLiveOkiSlotsAndOnlineMachines() {
        AtomicLong clock = new AtomicLong(1_000_000L);
        DevMachineStore store = new DevMachineStore(clock::get);
        store.okiDirect().beat("#1225 施工進度狀態與手機分頁");
        store.okiDirect().queueAdd("#1199 還在排隊");

        Map<String, Object> online = payload("home", 1210, "ai/issue-1210", 900_000L);
        online.put("runs", List.of(Map.of(
                "issue", 1204,
                "round", 1,
                "branch", "ai/issue-1204",
                "startedAt", 900_000L,
                "role", "dev",
                "model", "x",
                "verdict", "PASS"
        )));
        online.put("queued", List.of(Map.of("issue", 1197, "afterIssue", 1210)));
        assertEquals(DevMachineStore.ApplyResult.OK, store.applyHeartbeat("home", online));

        Set<Integer> live = RoadmapProgress.fromHeartbeats(store, clock.get());
        assertTrue(live.contains(1225));
        assertTrue(live.contains(1210));
        assertTrue(live.contains(1204));
        assertFalse("排隊中的單不算進行中", live.contains(1199));
        assertFalse("四聖獸排隊不算進行中", live.contains(1197));
    }

    @Test
    public void offlineMachinesAndStaleOkiBeatsAreIgnored() {
        AtomicLong clock = new AtomicLong(1_000_000L);
        DevMachineStore store = new DevMachineStore(clock::get);
        store.okiDirect().beat("#1220 舊單");
        store.applyHeartbeat("bear", payload("bear", 1188, "ai/issue-1188", 1L));

        clock.set(1_000_000L + DevMachineStore.ONLINE_WINDOW_MS + OkiDirectStore.ACTIVE_WINDOW_MS + 1);
        Set<Integer> live = RoadmapProgress.fromHeartbeats(store, clock.get());
        assertTrue(live.isEmpty());
    }

    @Test
    public void annotateMarksHeartbeatOrOpenPrIssuesInProgress() {
        RoadmapModels.Document raw = new RoadmapModels.Document(Arrays.asList(
                new RoadmapModels.Issue(1225, "進行中單", "open", "2026-12-02T00:00:00Z", "https://x/1225"),
                new RoadmapModels.Issue(1220, "有 PR", "open", "2026-12-02T00:00:00Z", "https://x/1220"),
                new RoadmapModels.Issue(1199, "還沒做", "open", "2026-12-01T00:00:00Z", "https://x/1199"),
                new RoadmapModels.Issue(1200, "已完成", "closed", "2026-12-01T00:00:00Z", "https://x/1200")
        ), Set.of(1220));
        RoadmapModels.Document annotated = RoadmapProgress.annotate(raw, Set.of(1225));
        assertEquals(2, annotated.inProgressCount);
        assertEquals(1, annotated.queuedCount);
        assertEquals(1, annotated.closedCount);
        assertEquals(3, annotated.openCount);
        assertEquals(RoadmapModels.STATUS_IN_PROGRESS, annotated.issues.get(0).status);
        assertTrue(annotated.issues.get(0).active);
        assertEquals(RoadmapModels.STATUS_IN_PROGRESS, annotated.issues.get(1).status);
        assertEquals(RoadmapModels.STATUS_QUEUED, annotated.issues.get(2).status);
        assertFalse(annotated.issues.get(2).active);
        assertEquals(RoadmapModels.STATUS_CLOSED, annotated.issues.get(3).status);
        assertEquals("closed", annotated.issues.get(3).state);
    }

    private static Map<String, Object> payload(String machine, Integer issue, String branch, long runStartedAt) {
        Map<String, Object> m = new HashMap<>();
        m.put("machine", machine);
        m.put("issue", issue);
        m.put("branch", branch);
        m.put("runStartedAt", runStartedAt);
        m.put("agentRunning", true);
        m.put("commit", "abcdef1");
        m.put("battery", 80);
        m.put("charging", false);
        return m;
    }
}
