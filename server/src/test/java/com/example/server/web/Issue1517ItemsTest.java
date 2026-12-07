package com.example.server.web;

import org.junit.Test;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1517 撿道具武器：生成、撿取、雷射蓄力、追蹤泡泡、水雷、聲納、護盾，判定都在伺服器。 */
public class Issue1517ItemsTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String IP = "8.8.4.4";

    private final AtomicLong ms = new AtomicLong(ZonedDateTime.parse("2026-12-07T14:00:00+08:00").toInstant().toEpochMilli());
    private final AquariumSubControl c = new AquariumSubControl(ms::get);
    private double aliceNx = 0.30;
    private double bobNx = 0.45;
    private double bobU = 0.5;

    @SuppressWarnings("unchecked")
    private Map<String, Object> boat(String viewer, boolean mine) {
        for (Map<String, Object> s : (List<Map<String, Object>>) c.snapshotFor(viewer).get("subs")) {
            if (Boolean.valueOf(mine).equals(s.get("mine"))) {
                return s;
            }
        }
        return null;
    }

    private int hp(String who) {
        return ((Number) boat(who, true).get("hp")).intValue();
    }

    private void setup() {
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ALICE, true, aliceNx, 0.5, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, bobNx, bobU, 0, 0, -1));
    }

    private List<Map<String, Object>> runFor(long totalMs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (long t = 0; t < totalMs; t += 50) {
            ms.addAndGet(50);
            c.pose(ALICE, aliceNx, 0.5, 0, 0, 1, true);
            c.pose(BOB, bobNx, bobU, 0, 0, -1, true);
            out.addAll(c.battleTick());
        }
        return out;
    }

    private static List<Map<String, Object>> of(List<Map<String, Object>> events, String type) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> e : events) {
            if (type.equals(e.get("type"))) {
                out.add(e);
            }
        }
        return out;
    }

    private void give(String who, String kind, double nx) {
        c.spawnItemForTests(kind, nx, 0.5);
        List<Map<String, Object>> picks = of(runFor(100), "item_pick");
        assertEquals(1, picks.size());
        assertEquals(kind, boat(who, true).get("item"));
    }

    @Test
    public void itemsSpawnEvery25To40SecondsAtMostTwoAndPopAfter20() {
        setup();
        aliceNx = 0.02;
        bobNx = 0.98;
        bobU = 0.98;
        runFor(100);
        long next = c.battleForTests().nextSpawnAtForTests() - ms.get();
        assertTrue("排在 25–40 秒後：" + next, next >= 24_000 && next <= 40_000);
        List<Map<String, Object>> events = runFor(85_000);
        List<Map<String, Object>> spawns = of(events, "item_spawn");
        assertTrue("85 秒內冒了 2 顆以上", spawns.size() >= 2);
        assertTrue(c.battleForTests().itemsForTests().size() <= AquariumBattle.MAX_ITEMS);
        assertFalse("20 秒沒人撿就破", of(events, "item_pop").isEmpty());
        assertTrue(AquariumBattle.KINDS.contains(spawns.get(0).get("kind")));
    }

    @Test
    public void pickUpOneKindAtATimeAndPeaceCannotPick() {
        setup();
        give(ALICE, AquariumBattle.HOMING, aliceNx);
        assertEquals(3, ((Number) boat(ALICE, true).get("charges")).intValue());
        // 手上已經有：碰到別的撿不起來
        c.spawnItemForTests(AquariumBattle.SHIELD, aliceNx, 0.5);
        assertTrue(of(runFor(100), "item_pick").isEmpty());
        assertEquals(AquariumBattle.HOMING, boat(ALICE, true).get("item"));
        // 和平模式撿不到
        c.setPeace(BOB, true);
        c.spawnItemForTests(AquariumBattle.SHIELD, bobNx, 0.5);
        assertTrue(of(runFor(100), "item_pick").isEmpty());
        assertNull(boat(BOB, true).get("item"));
    }

    @Test
    public void laserNeedsAFullChargeAndHitsEveryoneInFront() {
        setup();
        give(ALICE, AquariumBattle.LASER, aliceNx);
        List<Map<String, Object>> ev = c.useItem(ALICE, true).events;
        assertEquals("charge", ev.get(0).get("type"));
        assertEquals(Boolean.TRUE, boat(ALICE, true).get("charging"));
        ms.addAndGet(400);
        AquariumSubControl.UseResult early = c.useItem(ALICE, false);
        assertEquals("NOT_CHARGED", early.outcome);
        assertEquals("charge_cancel", early.events.get(0).get("type"));
        assertEquals("沒蓄滿不消耗", AquariumBattle.LASER, boat(ALICE, true).get("item"));
        c.useItem(ALICE, true);
        ms.addAndGet(1000);
        AquariumSubControl.UseResult fire = c.useItem(ALICE, false);
        assertEquals("OK", fire.outcome);
        assertEquals("laser", fire.events.get(0).get("type"));
        assertEquals("事件附發射那台的深度", 0.0, ((Number) fire.events.get(0).get("z")).doubleValue(), 1e-9);
        List<Map<String, Object>> hits = of(fire.events, "hit");
        assertEquals(1, hits.size());
        assertEquals(AquariumBattle.LASER, hits.get(0).get("weapon"));
        assertEquals(4, hp(BOB));
        assertNull("用完就沒了", boat(ALICE, true).get("item"));
    }

    @Test
    public void depthMattersForLaserAndMinesButHomingFollows() {
        // #1516 景深：雷射與水雷只打得到前後差不多深的艇；追蹤泡泡會慢慢對準目標的深度
        setup();
        assertTrue(c.setDepth(BOB, 0.9));
        give(ALICE, AquariumBattle.LASER, aliceNx);
        c.useItem(ALICE, true);
        ms.addAndGet(1000);
        AquariumSubControl.UseResult fire = c.useItem(ALICE, false);
        assertEquals("OK", fire.outcome);
        assertTrue("深處的艇雷射打不到", of(fire.events, "hit").isEmpty());
        give(ALICE, AquariumBattle.MINE, aliceNx);
        ms.addAndGet(600);
        assertEquals("OK", c.useItem(ALICE, true).outcome);
        bobNx = aliceNx;
        assertTrue("深處開過水雷不會爆", of(runFor(300), "hit").isEmpty());
        assertEquals(1, c.battleForTests().minesForTests());
        bobNx = 0.40;
        bobU = 0.55;
        ms.addAndGet(600);
        c.useItem(ALICE, true);
        assertNull("兩顆水雷放完", boat(ALICE, true).get("item"));
        aliceNx = 0.20;
        runFor(200);
        give(ALICE, AquariumBattle.HOMING, aliceNx);
        ms.addAndGet(600);
        assertEquals("OK", c.useItem(ALICE, true).outcome);
        assertEquals("追蹤泡泡追到深處", 1, of(runFor(4000), "hit").size());
    }

    @Test
    public void homingBubblesChaseAndCostHalfAHeart() {
        setup();
        bobNx = 0.40;
        bobU = 0.62;
        give(ALICE, AquariumBattle.HOMING, aliceNx);
        assertEquals("OK", c.useItem(ALICE, true).outcome);
        assertEquals("TOO_SOON", c.useItem(ALICE, true).outcome);
        List<Map<String, Object>> hits = of(runFor(3000), "hit");
        assertEquals("轉彎追上不同深度的艇", 1, hits.size());
        assertEquals(AquariumBattle.HOMING, hits.get(0).get("weapon"));
        assertEquals(5, hp(BOB));
        assertEquals(2, ((Number) boat(ALICE, true).get("charges")).intValue());
    }

    @Test
    public void minesHurtOthersOnlyAndOldestPopsAfterTwo() {
        setup();
        give(ALICE, AquariumBattle.MINE, aliceNx);
        c.useItem(ALICE, true);
        assertEquals(1, c.battleForTests().minesForTests());
        assertTrue("自己撞不到自己的", of(runFor(500), "hit").isEmpty());
        // Bob 開到水雷上
        bobNx = aliceNx;
        List<Map<String, Object>> hits = of(runFor(200), "hit");
        assertEquals(1, hits.size());
        assertEquals(AquariumBattle.MINE, hits.get(0).get("weapon"));
        assertEquals(4, hp(BOB));
        assertEquals(0, c.battleForTests().minesForTests());
    }

    @Test
    public void minesExpireAfterThirtySeconds() {
        setup();
        bobNx = 0.95;
        give(ALICE, AquariumBattle.MINE, aliceNx);
        c.useItem(ALICE, true);
        ms.addAndGet(400);
        c.useItem(ALICE, true);
        assertEquals(2, c.battleForTests().minesForTests());
        assertEquals(2, of(runFor(31_000), "mine_pop").size());
    }

    @Test
    public void sonarPushesNearbyBoatsWithoutDamage() {
        setup();
        give(ALICE, AquariumBattle.SONAR, aliceNx);
        AquariumSubControl.UseResult r = c.useItem(ALICE, true);
        Map<String, Object> e = of(r.events, "sonar").get(0);
        assertTrue(((List<?>) e.get("pushed")).contains(boat(ALICE, false).get("id")));
        assertEquals(Boolean.TRUE, boat(BOB, true).get("stunned"));
        assertEquals(6, hp(BOB));
        ms.addAndGet(600);
        assertEquals(Boolean.FALSE, boat(BOB, true).get("stunned"));
    }

    @Test
    public void shieldBlocksOneHit() {
        setup();
        give(BOB, AquariumBattle.SHIELD, bobNx);
        c.useItem(BOB, true);
        assertEquals(Boolean.TRUE, boat(BOB, true).get("shield"));
        c.fire(ALICE);
        List<Map<String, Object>> hits = of(runFor(1500), "hit");
        assertEquals(Boolean.TRUE, hits.get(0).get("blocked"));
        assertEquals(6, hp(BOB));
        assertEquals(Boolean.FALSE, boat(BOB, true).get("shield"));
        c.fire(ALICE);
        assertEquals(4, of(runFor(1500), "hit").get(0).get("hp"));
    }

    @Test
    public void hubValidatesPhaseAndNeedsABoat() {
        AtomicLong nanos = new AtomicLong(1_000_000_000L);
        AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, c);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.itemAction(ALICE, "tap", IP).outcome);
        assertEquals(AquariumSyncHub.Outcome.CONFLICT, hub.itemAction(ALICE, "press", IP).outcome);
        setup();
        AquariumSyncHub.Result r = hub.itemAction(ALICE, "press", IP);
        assertEquals(AquariumSyncHub.Outcome.OK, r.outcome);
        assertEquals("no_item", r.message);
        assertTrue(c.snapshotFor(ALICE).containsKey("objects"));
    }
}
