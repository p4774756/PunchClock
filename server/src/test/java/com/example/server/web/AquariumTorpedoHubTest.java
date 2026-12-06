package com.example.server.web;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1468 泡泡魚雷事件：要有自己的艇、更嚴的限速、廣播帶 dir、不回送給發射者。 */
public class AquariumTorpedoHubTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";
    private static final String IP = "8.8.4.4";

    private static final class FakeSub implements AquariumSyncHub.Subscriber {
        final String clientId;
        final List<String> actions = Collections.synchronizedList(new ArrayList<>());

        FakeSub(String clientId) {
            this.clientId = clientId;
        }

        @Override
        public String clientId() {
            return clientId;
        }

        @Override
        public void sendEvent(String event, String data) {
            if ("action".equals(event)) {
                actions.add(data);
            }
        }

        @Override
        public void sendComment(String comment) {
        }

        @Override
        public void close() {
        }
    }

    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final AtomicLong ms = new AtomicLong(70_000_000L);
    private final AquariumSyncHub hub = new AquariumSyncHub(200, 8, 40, nanos::get, new AquariumSubControl(ms::get));

    @Test
    public void torpedoNeedsYourOwnSubAndIsBroadcastWithDirection() {
        FakeSub a = new FakeSub(ALICE);
        FakeSub b = new FakeSub(BOB);
        hub.register(a);
        hub.register(b);
        assertEquals(AquariumSyncHub.Outcome.CONFLICT, hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, -1.0).outcome);
        assertTrue(b.actions.isEmpty());
        hub.subAction(ALICE, "claim", 0.3, 0.5, 0.0, 0.0, 1, true, IP);
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, -1.0).outcome);
        assertEquals(1, b.actions.size());
        String ev = b.actions.get(0);
        assertTrue(ev, ev.contains("\"type\":\"torpedo\""));
        assertTrue(ev, ev.contains("\"dir\":-1"));
        assertFalse(ev, ev.contains("foodType"));
        assertTrue("不回送給發射者", a.actions.isEmpty());
    }

    @Test
    public void torpedoesAreRateLimitedHarderThanOtherEvents() {
        hub.subAction(ALICE, "claim", 0.3, 0.5, 0.0, 0.0, 1, true, IP);
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 6; i++) {
            AquariumSyncHub.Outcome o = hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, 1.0).outcome;
            if (o == AquariumSyncHub.Outcome.OK) {
                ok++;
            } else if (o == AquariumSyncHub.Outcome.RATE_LIMITED) {
                limited++;
            }
        }
        assertEquals(AquariumSyncHub.TORPEDO_PER_SECOND, ok);
        assertEquals(6 - AquariumSyncHub.TORPEDO_PER_SECOND, limited);
        assertEquals("吐泡不受魚雷限速影響", AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "bubble", 0.3, 0.5, IP).outcome);
        nanos.addAndGet(1_100_000_000L);
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, 1.0).outcome);
    }

    @Test
    public void firingKeepsYourSubFromIdling() {
        hub.subAction(ALICE, "claim", 0.3, 0.5, 0.0, 0.0, 1, true, IP);
        ms.addAndGet(AquariumSubControl.IDLE_MS - 1000);
        hub.publish(ALICE, "torpedo", 0.3, 0.5, IP, null, 1.0);
        ms.addAndGet(2000);
        hub.subTick();
        assertTrue(hub.subControl().hasBoat(ALICE));
    }
}
