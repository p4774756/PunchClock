package com.example.server.web;

import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1360／#1466：潛水艇一人一台（上限、閒置收起、斷線收起、相容舊欄位）。 */
public class AquariumSubControlTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String CAROL = "carol-tab-0003";
    private static final String DAVE = "dave-tab-00004";
    private static final String ERIN = "erin-tab-00005";

    private final AtomicLong ms = new AtomicLong(10_000_000L);
    private final AquariumSubControl c = new AquariumSubControl(ms::get);

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> subs(Map<String, Object> snap) {
        return (List<Map<String, Object>>) snap.get("subs");
    }

    @Test
    public void everyoneGetsTheirOwnSubUpToTheLimit() {
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ALICE, true, 0.2, 0.5, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, 0.8, 0.3, 0, 0, -1));
        assertEquals(AquariumSubControl.Outcome.OK, c.pose(CAROL, 0.5, 0.5, 0, 0, 1, true));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(DAVE, false, 0, 0, 0, 0, 1));
        assertEquals(4, c.boatCount());
        assertEquals(AquariumSubControl.Outcome.FULL, c.claim(ERIN, true, 0.1, 0.1, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.FULL, c.pose(ERIN, 0.1, 0.1, 0, 0, 1, true));
        assertFalse(c.hasBoat(ERIN));
        assertEquals("me", c.roleFor(ALICE));
        assertEquals("me", c.roleFor(BOB));
        assertEquals("other", c.roleFor(ERIN));
        // 收起一台就空出位子，而且用掉最小的色號
        assertTrue(c.release(BOB));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ERIN, true, 0.1, 0.1, 0, 0, 1));
        Map<String, Object> mine = null;
        for (Map<String, Object> s : subs(c.snapshotFor(ERIN))) {
            if (Boolean.TRUE.equals(s.get("mine"))) {
                mine = s;
            }
        }
        assertEquals(1, mine.get("slot"));
        assertEquals("2 號艇", mine.get("label"));
    }

    @Test
    public void poseOnlyMovesYourOwnSubAndClampsValues() {
        c.claim(ALICE, true, 0.2, 0.2, 0, 0, 1);
        c.claim(BOB, true, 0.7, 0.7, 0, 0, 1);
        assertEquals(AquariumSubControl.Outcome.OK, c.pose(ALICE, 1.7, -3, 99, -99, -5, true));
        Map<String, Object> s = c.snapshotFor(ALICE);
        assertEquals("me", s.get("role"));
        assertEquals(1.0, (double) s.get("nx"), 1e-9);
        assertEquals(0.0, (double) s.get("u"), 1e-9);
        assertEquals(AquariumSubControl.MAX_SPEED, (double) s.get("vx"), 1e-9);
        assertEquals(-AquariumSubControl.MAX_SPEED, (double) s.get("vy"), 1e-9);
        assertEquals(-1, s.get("dir"));
        Map<String, Object> bobs = c.snapshotFor(BOB);
        assertEquals("自己那台的舊欄位", 0.7, (double) bobs.get("nx"), 1e-9);
        List<Map<String, Object>> list = subs(bobs);
        assertEquals(2, list.size());
        assertEquals(1.0, (double) list.get(0).get("nx"), 1e-9);
        assertEquals(false, list.get(0).get("mine"));
        assertEquals(true, list.get(1).get("mine"));
    }

    @Test
    public void legacyFieldsShowTheOldestSubToViewersWithoutOne() {
        Map<String, Object> free = c.snapshotFor(CAROL);
        assertEquals("free", free.get("role"));
        assertEquals(false, free.get("hasPose"));
        assertTrue(subs(free).isEmpty());
        assertEquals(AquariumSubControl.MAX_SUBS, free.get("max"));
        c.claim(ALICE, true, 0.25, 0.4, 0, 0, 1);
        c.claim(BOB, true, 0.75, 0.6, 0, 0, 1);
        Map<String, Object> v = c.snapshotFor(CAROL);
        assertEquals("other", v.get("role"));
        assertEquals(0.25, (double) v.get("nx"), 1e-9);
        assertEquals(true, v.get("hasPose"));
        assertEquals(0L, (long) v.get("releasedAt"));
    }

    @Test
    public void idleSubsAreRemovedIndividually() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        ms.addAndGet(10_000);
        c.claim(BOB, true, 0.6, 0.6, 0, 0, 1);
        ms.addAndGet(AquariumSubControl.IDLE_MS - 10_000);
        assertTrue(c.expire());
        assertFalse(c.hasBoat(ALICE));
        assertTrue(c.hasBoat(BOB));
        ms.addAndGet(10_000);
        assertTrue(c.expire());
        assertEquals(0, c.boatCount());
        Map<String, Object> s = c.snapshotFor(ALICE);
        assertEquals("free", s.get("role"));
        assertEquals(ms.get(), (long) s.get("releasedAt"));
        assertEquals("最後位置留給舊版 App 開回停泊點", 0.6, (double) s.get("nx"), 1e-9);
    }

    @Test
    public void onlyRealInputKeepsYourSubAlive() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        for (int i = 0; i < 60; i++) {
            ms.addAndGet(500);
            c.pose(ALICE, 0.4, 0.4, 0.1, 0, 1, false); // 滑行：不算操作
        }
        c.expire();
        assertFalse("只有滑行位置、沒有操作：超過閒置時間就收起", c.hasBoat(ALICE));

        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        for (int i = 0; i < 40; i++) {
            ms.addAndGet(1000);
            c.pose(ALICE, 0.4, 0.4, 0.1, 0, 1, true);
            assertFalse(c.expire());
        }
        assertTrue(c.hasBoat(ALICE));
    }

    @Test
    public void lateGlidePoseAfterReleaseCannotRelaunch() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        assertTrue(c.release(ALICE));
        assertEquals(AquariumSubControl.Outcome.CONFLICT, c.pose(ALICE, 0.5, 0.5, 0, 0, 1, false));
        assertNull(c.driver());
        assertEquals(AquariumSubControl.Outcome.OK, c.pose(ALICE, 0.5, 0.5, 0, 0, 1, true));
        assertEquals(ALICE, c.driver());
    }

    @Test
    public void releaseAndDisconnectOnlyAffectYourOwnSub() {
        c.claim(ALICE, true, 0.4, 0.4, 0.2, 0.1, 1);
        c.claim(BOB, true, 0.6, 0.4, 0.2, 0.1, 1);
        assertFalse(c.release(CAROL));
        assertTrue(c.disconnected(ALICE));
        assertTrue(c.hasBoat(BOB));
        assertEquals(1, c.boatCount());
    }

    @Test
    public void snapshotNeverContainsClientIds() {
        c.claim(ALICE, true, 0.4, 0.4, 0, 0, 1);
        c.claim(BOB, true, 0.4, 0.4, 0, 0, 1);
        String s = c.snapshotFor(CAROL).toString() + c.snapshotFor(ALICE);
        assertFalse(s.contains(ALICE));
        assertFalse(s.contains(BOB));
        String key = (String) subs(c.snapshotFor(CAROL)).get(0).get("id");
        assertTrue(key.matches("[0-9a-f]{6}"));
    }
}
