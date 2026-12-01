package com.example.server.store;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RoadmapServiceTest {

    private static RoadmapModels.Document sampleDoc() {
        return new RoadmapModels.Document(Arrays.asList(
                new RoadmapModels.Issue(
                        1213, "施工進度改接即時 GitHub Issues", "open",
                        "2026-12-01T14:42:18Z",
                        "https://github.com/p4774756/PunchClock/issues/1213"),
                new RoadmapModels.Issue(
                        1207, "收合指針桌鐘", "closed",
                        "2026-12-01T14:00:00Z",
                        "https://github.com/p4774756/PunchClock/issues/1207")
        ));
    }

    @Test
    public void cachesForNinetySecondsThenRefetches() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        RoadmapService service = new RoadmapService(repo -> {
            calls.incrementAndGet();
            assertEquals("p4774756/PunchClock", repo);
            return sampleDoc();
        }, "p4774756/PunchClock");

        RoadmapService.View first = service.get(1_000L);
        assertFalse(first.stale);
        assertEquals(1, first.openCount);
        assertEquals(1, first.closedCount);
        assertEquals(2, first.issues.size());
        assertEquals(1_000L, first.fetchedAt);
        assertEquals("https://github.com/p4774756/PunchClock/issues", first.source);
        assertNull(first.message);
        assertEquals(1, calls.get());

        RoadmapService.View cached = service.get(1_000L + RoadmapService.TTL_MS - 1);
        assertFalse(cached.stale);
        assertEquals(1_000L, cached.fetchedAt);
        assertEquals(1, calls.get());

        RoadmapService.View again = service.get(1_000L + RoadmapService.TTL_MS);
        assertFalse(again.stale);
        assertEquals(1_000L + RoadmapService.TTL_MS, again.fetchedAt);
        assertEquals(2, calls.get());
    }

    @Test
    public void failureKeepsLastSuccessAndMarksStale() {
        AtomicInteger calls = new AtomicInteger();
        RoadmapService service = new RoadmapService(repo -> {
            if (calls.incrementAndGet() == 1) {
                return sampleDoc();
            }
            throw new IOException("rate limit");
        }, "p4774756/PunchClock");

        assertEquals(1, service.get(5_000L).openCount);
        RoadmapService.View stale = service.get(5_000L + RoadmapService.TTL_MS);
        assertTrue(stale.stale);
        assertEquals(1, stale.openCount);
        assertEquals(5_000L, stale.fetchedAt);
        assertEquals(2, stale.issues.size());
        assertNull(stale.message);
    }

    @Test
    public void firstFailureReturnsEmptyListAndMessage() {
        RoadmapService service = new RoadmapService(repo -> {
            throw new IOException("down");
        }, "p4774756/PunchClock");

        RoadmapService.View view = service.get(9L);
        assertFalse(view.stale);
        assertTrue(view.issues.isEmpty());
        assertEquals(0, view.openCount);
        assertEquals(RoadmapService.UNAVAILABLE, view.message);
        assertEquals(9L, view.fetchedAt);
    }

    @Test
    public void failureBackoffDoesNotCallFetcherAgain() {
        AtomicInteger calls = new AtomicInteger();
        RoadmapService service = new RoadmapService(repo -> {
            calls.incrementAndGet();
            throw new IOException("rate limit");
        }, "p4774756/PunchClock");

        RoadmapService.View first = service.get(1_000L);
        assertEquals(RoadmapService.UNAVAILABLE, first.message);
        assertEquals(1, calls.get());

        RoadmapService.View held = service.get(1_000L + RoadmapService.FAILURE_BACKOFF_MS - 1);
        assertEquals(RoadmapService.UNAVAILABLE, held.message);
        assertFalse(held.stale);
        assertTrue(held.issues.isEmpty());
        assertEquals(1, calls.get());

        service.get(1_000L + RoadmapService.FAILURE_BACKOFF_MS);
        assertEquals(2, calls.get());
    }

    @Test
    public void staleResultIsHeldThroughFailureBackoff() {
        AtomicInteger calls = new AtomicInteger();
        RoadmapService service = new RoadmapService(repo -> {
            if (calls.incrementAndGet() == 1) {
                return sampleDoc();
            }
            throw new IOException("rate limit");
        }, "p4774756/PunchClock");

        assertEquals(1, service.get(5_000L).openCount);
        long failedAt = 5_000L + RoadmapService.TTL_MS;
        RoadmapService.View stale = service.get(failedAt);
        assertTrue(stale.stale);
        assertEquals(2, calls.get());

        RoadmapService.View held = service.get(failedAt + RoadmapService.FAILURE_BACKOFF_MS - 1);
        assertTrue(held.stale);
        assertEquals(1, held.openCount);
        assertEquals(5_000L, held.fetchedAt);
        assertNull(held.message);
        assertEquals(2, calls.get());

        service.get(failedAt + RoadmapService.FAILURE_BACKOFF_MS);
        assertEquals(3, calls.get());
    }

    @Test
    public void emptySuccessIsCached() {
        AtomicInteger calls = new AtomicInteger();
        RoadmapService service = new RoadmapService(repo -> {
            calls.incrementAndGet();
            return new RoadmapModels.Document(Collections.emptyList());
        }, "p4774756/PunchClock");
        RoadmapService.View view = service.get(10L);
        assertEquals(0, view.openCount);
        assertNull(view.message);
        service.get(20L);
        assertEquals(1, calls.get());
    }
}
