package com.example.server.web;

import org.junit.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1360：潛水艇駕駛權（單人駕駛、閒置交還、斷線釋放）。 */
public class AquariumSubControlTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";

    private final AtomicLong ms = new AtomicLong(10_000_000L);
    private final AquariumSubControl c = new AquariumSubControl(ms::get);

    @Test
    public void firstClaimWinsAndSecondDriverIsBlocked() {
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ALICE, true, 0.2, 0.5, 0, 0, 1));
        assertEquals(ALICE, c.driver());
        assertEquals(AquariumSubControl.Outcome.CONFLICT, c.claim(BOB, false, 0, 0, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.CONFLICT, c.pose(BOB, 0.9, 0.9, 0, 0, 1, true));
        assertEquals(ALICE, c.driver());
        assertEquals("me", c.roleFor(ALICE));
        assertEquals("other", c.roleFor(BOB));
    }

    @Test
    public void poseUpdatesPositionAndClampsValues() {
        c.claim(ALICE, false, 0, 0, 0, 0, 1);
        assertEquals(AquariumSubControl.Outcome.OK, c.pose(ALICE, 1.7, -3, 99, -99, -5, true));
        Map<String, Object> s = c.snapshot("other");
        assertEquals(1.0, (double) s.get("nx"), 1e-9);
        assertEquals(0.0, (double) s.get("u"), 1e-9);
        assertEquals(AquariumSubControl.MAX_SPEED, (double) s.get("vx"), 1e-9);
        assertEquals(-AquariumSubControl.MAX_SPEED, (double) s.get("vy"), 1e-9);
        assertEquals(-1, s.get("dir"));
        assertEquals(true, s.get("hasPose"));
    }

    @Test
    public void idleDriverIsReleasedAfterTimeoutAndNextPersonCanTakeOver() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        ms.addAndGet(AquariumSubControl.IDLE_MS - 1);
        assertFalse(c.expire());
        assertEquals(ALICE, c.driver());
        ms.addAndGet(1);
        assertTrue(c.expire());
        assertNull(c.driver());
        assertEquals("free", c.roleFor(BOB));
        long released = (long) c.snapshot("free").get("releasedAt");
        assertEquals(ms.get(), released);
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, 0.4, 0.4, 0, 0, 1));
        assertEquals(BOB, c.driver());
        assertEquals(0L, (long) c.snapshot("me").get("releasedAt"));
    }

    @Test
    public void claimAfterIdleTimeoutSucceedsEvenWithoutTick() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        ms.addAndGet(AquariumSubControl.IDLE_MS + 5);
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, false, 0, 0, 0, 0, 1));
        assertEquals(BOB, c.driver());
    }

    @Test
    public void onlyRealInputKeepsDriverAlive() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        for (int i = 0; i < 60; i++) {
            ms.addAndGet(500);
            c.pose(ALICE, 0.4, 0.4, 0.1, 0, 1, false); // 滑行：不算操作
        }
        c.expire();
        assertNull("只有滑行位置、沒有操作：超過閒置時間就交還", c.driver());

        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        for (int i = 0; i < 40; i++) {
            ms.addAndGet(1000);
            c.pose(ALICE, 0.4, 0.4, 0.1, 0, 1, true); // 有操作：一直保留
            assertFalse(c.expire());
        }
        assertEquals(ALICE, c.driver());
    }

    @Test
    public void lateGlidePoseAfterReleaseCannotReclaim() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        assertTrue(c.release(ALICE));
        assertEquals(AquariumSubControl.Outcome.CONFLICT, c.pose(ALICE, 0.5, 0.5, 0, 0, 1, false));
        assertNull(c.driver());
        // 有操作的 pose 視同重新領取
        assertEquals(AquariumSubControl.Outcome.OK, c.pose(ALICE, 0.5, 0.5, 0, 0, 1, true));
        assertEquals(ALICE, c.driver());
    }

    @Test
    public void releaseAndDisconnectOnlyAffectTheDriver() {
        c.claim(ALICE, true, 0.4, 0.4, 0.2, 0.1, 1);
        assertFalse(c.release(BOB));
        assertFalse(c.disconnected(BOB));
        assertEquals(ALICE, c.driver());
        assertTrue(c.disconnected(ALICE));
        assertNull(c.driver());
        assertEquals(0.0, (double) c.snapshot("free").get("vx"), 1e-9);
    }

    @Test
    public void snapshotNeverContainsClientIds() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        assertFalse(c.snapshot("other").toString().contains(ALICE));
    }
}
