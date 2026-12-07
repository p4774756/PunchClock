package com.example.server.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1513 潛水艇對戰：伺服器判定命中、無敵、擊沉重生、今日計分、和平模式、限速。 */
public class AquariumBattleTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String IP = "8.8.4.4";

    /** 2026-12-07 12:00 台北。 */
    private final AtomicLong ms = new AtomicLong(ZonedDateTime.parse("2026-12-07T12:00:00+08:00").toInstant().toEpochMilli());
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final AquariumSubControl c = new AquariumSubControl(ms::get);

    @SuppressWarnings("unchecked")
    private static Map<String, Object> boat(AquariumSubControl c, String viewer, boolean mine) {
        for (Map<String, Object> s : (List<Map<String, Object>>) c.snapshotFor(viewer).get("subs")) {
            if (Boolean.valueOf(mine).equals(s.get("mine"))) {
                return s;
            }
        }
        return null;
    }

    private void face() {
        // Alice 在左邊朝右，Bob 在右邊一點、同一深度、靜止
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ALICE, true, 0.30, 0.5, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, 0.42, 0.5, 0, 0, -1));
    }

    /** 每 50ms 推一次，最多 3 秒；回傳收到的事件。 */
    private List<Map<String, Object>> runFor(long totalMs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (long t = 0; t < totalMs; t += 50) {
            ms.addAndGet(50);
            out.addAll(c.battleTick());
            // 兩台都「有在操作」，不會被閒置收起
            c.pose(ALICE, 0.30, 0.5, 0, 0, 1, true);
            c.pose(BOB, 0.42, 0.5, 0, 0, -1, true);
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

    @Test
    public void torpedoHitsTheBoatInFrontAndCostsOneHeart() {
        face();
        assertEquals(6, ((Number) boat(c, BOB, true).get("hp")).intValue());
        assertEquals(AquariumSubControl.FireOutcome.OK, c.fire(ALICE));
        List<Map<String, Object>> hits = of(runFor(1500), "hit");
        assertEquals(1, hits.size());
        Map<String, Object> h = hits.get(0);
        assertEquals(boat(c, BOB, true).get("id"), h.get("id"));
        assertEquals(boat(c, ALICE, true).get("id"), h.get("by"));
        assertEquals(4, h.get("hp"));
        assertEquals(Boolean.TRUE, h.get("damaged"));
        assertEquals(0, c.liveTorpedoes());
        // 射手自己不會被自己打到
        assertEquals(6, ((Number) boat(c, ALICE, true).get("hp")).intValue());
    }

    @Test
    public void passesBehindWhenFrontBackDepthDiffers() {
        // #1516 景深：同一高度但 Bob 潛在缸的深處，魚雷擦身而過；游回同一層才打得到
        face();
        assertTrue(c.setDepth(BOB, 0.9));
        c.fire(ALICE);
        assertTrue(of(runFor(1500), "hit").isEmpty());
        assertTrue(c.setDepth(BOB, 0.1));
        c.fire(ALICE);
        assertEquals(1, of(runFor(1500), "hit").size());
    }

    @Test
    public void missesWhenDepthIsDifferentOrFacingAway() {
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(ALICE, true, 0.30, 0.1, 0, 0, 1));
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, 0.42, 0.9, 0, 0, -1));
        c.fire(ALICE);
        List<Map<String, Object>> events = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            ms.addAndGet(50);
            events.addAll(c.battleTick());
        }
        assertTrue(of(events, "hit").isEmpty());
        assertEquals("射程到了就消失", 0, c.liveTorpedoes());
    }

    @Test
    public void invulnerabilityThenSinkRespawnAndTodaysScore() {
        face();
        c.fire(ALICE);
        runFor(1000);
        // 剛被打中的 1 秒內再中只震開不扣血：讓魚雷在 0.4 秒內抵達
        assertEquals(AquariumSubControl.Outcome.OK, c.claim(BOB, true, 0.36, 0.5, 0, 0, -1));
        Map<String, Object> b = boat(c, BOB, true);
        assertEquals(4, ((Number) b.get("hp")).intValue());
        ms.addAndGet(-900); // 回到剛被打中後不久（測試時鐘）
        c.fire(ALICE);
        List<Map<String, Object>> quick = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ms.addAndGet(50);
            quick.addAll(c.battleTick());
        }
        List<Map<String, Object>> qh = of(quick, "hit");
        assertEquals(1, qh.size());
        assertEquals(Boolean.FALSE, qh.get(0).get("damaged"));
        assertEquals(4, qh.get(0).get("hp"));

        ms.addAndGet(2000);
        c.fire(ALICE);
        assertEquals(2, of(runFor(1500), "hit").get(0).get("hp"));
        ms.addAndGet(1500);
        c.fire(ALICE);
        List<Map<String, Object>> last = of(runFor(1500), "hit");
        assertEquals(0, last.get(0).get("hp"));
        assertEquals(Boolean.TRUE, last.get(0).get("sunk"));
        assertTrue(c.isSunk(BOB));
        assertEquals("沉了不能射", AquariumSubControl.FireOutcome.SUNK, c.fire(BOB));
        assertEquals(1, ((Number) boat(c, ALICE, true).get("sinks")).intValue());
        assertEquals(Boolean.TRUE, boat(c, ALICE, false).get("sunk"));
        // 沉著的時候打不到
        c.fire(ALICE);
        assertTrue(of(runFor(1500), "hit").isEmpty());
        // 約 5 秒後重生、補滿
        List<Map<String, Object>> later = runFor(3000);
        assertEquals(1, of(later, "respawn").size());
        assertFalse(c.isSunk(BOB));
        assertEquals(6, ((Number) boat(c, BOB, true).get("hp")).intValue());
        assertEquals(Boolean.TRUE, boat(c, BOB, true).get("invul"));
    }

    @Test
    public void scoreResetsTheNextDayInTaipei() {
        face();
        for (int i = 0; i < 3; i++) {
            c.fire(ALICE);
            runFor(1500);
        }
        assertTrue(c.isSunk(BOB));
        assertEquals(1, ((Number) boat(c, ALICE, true).get("sinks")).intValue());
        // 台北隔天凌晨
        ms.set(ZonedDateTime.parse("2026-12-08T00:00:05+08:00").toInstant().toEpochMilli());
        c.pose(ALICE, 0.30, 0.5, 0, 0, 1, true);
        c.pose(BOB, 0.42, 0.5, 0, 0, -1, true);
        assertEquals(0, ((Number) boat(c, ALICE, true).get("sinks")).intValue());
    }

    @Test
    public void peaceModeCannotHitOrBeHit() {
        face();
        assertTrue(c.setPeace(BOB, true));
        assertEquals(Boolean.TRUE, boat(c, ALICE, false).get("peace"));
        c.fire(ALICE);
        assertTrue("打不到和平模式的艇", of(runFor(1500), "hit").isEmpty());
        // 和平模式的人射出去也不判定
        int before = c.liveTorpedoes();
        assertEquals(AquariumSubControl.FireOutcome.OK, c.fire(BOB));
        assertEquals(before, c.liveTorpedoes());
        runFor(1500);
        assertTrue(c.setPeace(BOB, false));
        c.fire(ALICE);
        assertEquals(1, of(runFor(1500), "hit").size());
        assertFalse("沒開艇不能切換", c.setPeace("nobody-tab-01", true));
    }

    // ---------------------------------------------------------------- Hub

    private static final class FakeSub implements AquariumSyncHub.Subscriber {
        final String clientId;
        final List<String[]> events = Collections.synchronizedList(new ArrayList<>());

        FakeSub(String clientId) {
            this.clientId = clientId;
        }

        @Override
        public String clientId() {
            return clientId;
        }

        @Override
        public void sendEvent(String event, String data) {
            events.add(new String[] {event, data});
        }

        @Override
        public void sendComment(String comment) {
        }

        @Override
        public void close() {
        }

        List<JsonObject> of(String name) {
            List<JsonObject> out = new ArrayList<>();
            synchronized (events) {
                for (String[] e : events) {
                    if (name.equals(e[0])) {
                        out.add(new Gson().fromJson(e[1], JsonObject.class));
                    }
                }
            }
            return out;
        }
    }

    @Test
    public void hubBroadcastsHitsToEveryoneAndKeepsRateLimits() {
        AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, c);
        FakeSub a = new FakeSub(ALICE);
        FakeSub b = new FakeSub(BOB);
        hub.register(a);
        hub.register(b);
        face();
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, 1.0).outcome);
        int sent = 0;
        for (int i = 0; i < 30; i++) {
            ms.addAndGet(50);
            sent += hub.battleTick();
        }
        assertEquals(1, sent);
        assertEquals(1, a.of("battle").size());
        JsonObject hit = b.of("battle").get(0);
        assertEquals("hit", hit.get("type").getAsString());
        assertEquals(4, hit.get("hp").getAsInt());
        JsonObject snap = b.of("sub").get(b.of("sub").size() - 1);
        assertTrue(snap.has("maxHp"));
        // 狂按：伺服器每秒最多 2 發
        int ok = 0;
        for (int i = 0; i < 10; i++) {
            if (hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, 1.0).outcome == AquariumSyncHub.Outcome.OK) {
                ok++;
            }
        }
        assertTrue(ok <= AquariumSyncHub.TORPEDO_PER_SECOND);
        // 和平模式走 sub 動作，需要 on
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST,
                hub.peaceAction(BOB, null, IP).outcome);
        AquariumSyncHub.Result peace = hub.peaceAction(BOB, true, IP);
        assertEquals(AquariumSyncHub.Outcome.OK, peace.outcome);
        assertNotNull(peace.sub);
    }

    @Test
    public void sunkBoatCannotFireThroughTheHub() {
        AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, c);
        face();
        for (int i = 0; i < 3; i++) {
            c.fire(ALICE);
            runFor(1500);
        }
        assertTrue(c.isSunk(BOB));
        nanos.addAndGet(2_000_000_000L);
        assertEquals(AquariumSyncHub.Outcome.CONFLICT, hub.publish(BOB, "torpedo", 0.4, 0.5, IP, null, -1.0).outcome);
    }
}
