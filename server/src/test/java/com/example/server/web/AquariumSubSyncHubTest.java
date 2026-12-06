package com.example.server.web;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1360／#1466：hub 的潛水艇動作（一人一台）（驗證、頻率限制、依角色廣播、連線快照、斷線釋放、逾時交還）。 */
public class AquariumSubSyncHubTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String IP = "9.9.9.9";

    private static final class FakeSub implements AquariumSyncHub.Subscriber {
        final String clientId;
        final List<String> subs = Collections.synchronizedList(new ArrayList<>());

        FakeSub(String clientId) {
            this.clientId = clientId;
        }

        @Override
        public String clientId() {
            return clientId;
        }

        @Override
        public void sendEvent(String event, String data) {
            if ("sub".equals(event)) {
                subs.add(data);
            }
        }

        @Override
        public void sendComment(String comment) {
        }

        @Override
        public void close() {
        }

        JsonObject last() {
            return subs.isEmpty() ? null : new Gson().fromJson(subs.get(subs.size() - 1), JsonObject.class);
        }
    }

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final AtomicLong ms = new AtomicLong(50_000_000L);
    private final AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, new AquariumSubControl(ms::get));

    private AquariumSyncHub.Result act(String id, String action, double nx, boolean input) {
        return hub.subAction(id, action, nx, 0.5, 0.1, 0.0, 1, input, IP);
    }

    @Test
    public void newConnectionGetsCurrentSnapshotWithItsRole() {
        FakeSub a = new FakeSub(ALICE);
        hub.register(a);
        assertEquals("free", a.last().get("role").getAsString());
        assertFalse(a.last().get("hasPose").getAsBoolean());

        assertEquals(AquariumSyncHub.Outcome.OK, act(ALICE, "claim", 0.3, true).outcome);
        FakeSub b = new FakeSub(BOB);
        hub.register(b);
        assertEquals("other", b.last().get("role").getAsString());
        assertEquals(0.3, b.last().get("nx").getAsDouble(), 1e-9);
        assertEquals("me", a.last().get("role").getAsString());
    }

    @Test
    public void eachClientDrivesItsOwnSubAndPosesReachEveryoneElse() {
        FakeSub a = new FakeSub(ALICE);
        FakeSub b = new FakeSub(BOB);
        hub.register(a);
        hub.register(b);
        act(ALICE, "claim", 0.2, true);
        assertEquals(AquariumSyncHub.Outcome.OK, act(BOB, "claim", 0.9, true).outcome);
        assertEquals(2, b.last().getAsJsonArray("subs").size());
        int aBefore = a.subs.size();
        int bBefore = b.subs.size();
        AquariumSyncHub.Result r = act(ALICE, "pose", 0.6, true);
        assertEquals(AquariumSyncHub.Outcome.OK, r.outcome);
        assertEquals("me", r.sub.get("role"));
        assertEquals("發送者不重複收到自己的位置", aBefore, a.subs.size());
        assertEquals(bBefore + 1, b.subs.size());
        JsonObject bv = b.last();
        assertEquals("me", bv.get("role").getAsString());
        assertEquals("舊欄位仍是 Bob 自己那台", 0.9, bv.get("nx").getAsDouble(), 1e-9);
        boolean sawAlice = false;
        for (com.google.gson.JsonElement e : bv.getAsJsonArray("subs")) {
            JsonObject s = e.getAsJsonObject();
            if (!s.get("mine").getAsBoolean()) {
                assertEquals(0.6, s.get("nx").getAsDouble(), 1e-9);
                sawAlice = true;
            }
        }
        assertTrue(sawAlice);
        assertFalse("不帶 clientId", b.subs.get(b.subs.size() - 1).contains(ALICE));
    }

    @Test
    public void fifthSubIsRejectedAsFull() {
        String[] ids = {"c1-tab-000001", "c2-tab-000002", "c3-tab-000003", "c4-tab-000004"};
        for (String id : ids) {
            assertEquals(AquariumSyncHub.Outcome.OK, act(id, "claim", 0.5, true).outcome);
        }
        AquariumSyncHub.Result r = act("c5-tab-000005", "claim", 0.5, true);
        assertEquals(AquariumSyncHub.Outcome.FULL, r.outcome);
        assertTrue(r.message.contains("滿"));
        assertEquals(4, ((java.util.List<?>) r.sub.get("subs")).size());
    }

    @Test
    public void driverDisconnectReleasesButOtherTabsOfSameClientKeepIt() {
        FakeSub a1 = new FakeSub(ALICE);
        FakeSub a2 = new FakeSub(ALICE);
        FakeSub b = new FakeSub(BOB);
        hub.register(a1);
        hub.register(a2);
        hub.register(b);
        act(ALICE, "claim", 0.2, true);
        hub.unregister(a1);
        assertEquals(ALICE, hub.subControl().driver());
        hub.unregister(a2);
        assertNull(hub.subControl().driver());
        assertEquals("free", b.last().get("role").getAsString());
    }

    @Test
    public void explicitReleaseFreesTheSub() {
        FakeSub b = new FakeSub(BOB);
        hub.register(b);
        act(ALICE, "claim", 0.2, true);
        assertEquals(AquariumSyncHub.Outcome.OK, act(ALICE, "release", 0, false).outcome);
        assertEquals("free", b.last().get("role").getAsString());
        assertNull(hub.subControl().driver());
    }

    @Test
    public void validatesInputAndRateLimitsPoses() {
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, act("x", "claim", 0.3, true).outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, act(ALICE, "teleport", 0.3, true).outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.subAction(ALICE, "pose", null, 0.5, 0.0, 0.0, 1, true, IP).outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.subAction(ALICE, "pose", Double.NaN, 0.5, 0.0, 0.0, 1, true, IP).outcome);
        act(ALICE, "claim", 0.3, true);
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 30; i++) {
            AquariumSyncHub.Result r = act(ALICE, "pose", 0.3, true);
            if (r.outcome == AquariumSyncHub.Outcome.OK) {
                ok++;
            } else if (r.outcome == AquariumSyncHub.Outcome.RATE_LIMITED) {
                limited++;
            }
        }
        assertTrue("12/s 上限內放行", ok >= 10 && ok <= 12);
        assertTrue(limited > 0);
        nanos.addAndGet(1_100_000_000L);
        assertEquals(AquariumSyncHub.Outcome.OK, act(ALICE, "pose", 0.3, true).outcome);
        assertNotNull(hub.subControl());
    }
}
