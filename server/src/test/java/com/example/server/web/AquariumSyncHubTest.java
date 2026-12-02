package com.example.server.web;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1234：水族箱同步 hub（驗證、夾限、頻率限制、廣播、人數、清理）。 */
public class AquariumSyncHubTest {

    private static final String ALICE = "alice-tab-0001";
    private static final String BOB = "bob-tab-00002";

    private static final class FakeSub implements AquariumSyncHub.Subscriber {
        final String clientId;
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final List<String> comments = Collections.synchronizedList(new ArrayList<>());
        volatile boolean broken;
        volatile boolean closed;

        FakeSub(String clientId) {
            this.clientId = clientId;
        }

        @Override
        public String clientId() {
            return clientId;
        }

        @Override
        public void sendEvent(String event, String data) throws Exception {
            if (broken) {
                throw new java.io.IOException("broken pipe");
            }
            events.add(event + " " + data);
        }

        @Override
        public void sendComment(String comment) throws Exception {
            if (broken) {
                throw new java.io.IOException("broken pipe");
            }
            comments.add(comment);
        }

        @Override
        public void close() {
            closed = true;
        }

        String last() {
            return events.isEmpty() ? null : events.get(events.size() - 1);
        }
    }

    private final AtomicLong clock = new AtomicLong(1_000_000_000L);

    private AquariumSyncHub hub() {
        return new AquariumSyncHub(200, 8, 40, clock::get);
    }

    @Test
    public void validatesClientIdWhitelistTypeAndCoordinates() {
        AquariumSyncHub hub = hub();
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "feed", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "BUBBLE", 0.1, 0.9, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, "explode", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, null, 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(null, "feed", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish("short", "feed", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish("bad id with spaces!", "feed", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish("a".repeat(65), "feed", 0.5, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, "feed", null, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, "feed", Double.NaN, 0.5, "1.1.1.1").outcome);
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, "feed", 0.5, Double.POSITIVE_INFINITY, "1.1.1.1").outcome);
        assertTrue(AquariumSyncHub.isValidClientId("3f2b8c1e-9d4a-4b7e-8a11-0c5d6e7f8a90"));
        assertFalse(AquariumSyncHub.isValidClientId("../../etc/passwd"));
    }

    @Test
    public void clampsCoordinatesIntoUnitRange() {
        AquariumSyncHub hub = hub();
        FakeSub bob = new FakeSub(BOB);
        assertTrue(hub.register(bob));
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "poke", -3.0, 7.5, "1.1.1.1").outcome);
        String got = bob.last();
        assertTrue(got, got.startsWith("action "));
        assertTrue(got, got.contains("\"x\":0.0"));
        assertTrue(got, got.contains("\"y\":1.0"));
        assertTrue(got, got.contains("\"type\":\"poke\""));
        assertTrue(got, got.contains("\"clientId\":\"" + ALICE + "\""));
        assertEquals(0.3333, AquariumSyncHub.clamp01(1.0 / 3.0), 0.0);
    }

    @Test
    public void rateLimitsPerClientPerSecondThenRecovers() {
        AquariumSyncHub hub = hub();
        for (int i = 0; i < AquariumSyncHub.EVENTS_PER_SECOND; i++) {
            assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "bubble", 0.5, 0.5, "1.1.1.1").outcome);
        }
        assertEquals(AquariumSyncHub.Outcome.RATE_LIMITED, hub.publish(ALICE, "bubble", 0.5, 0.5, "1.1.1.1").outcome);
        // 其他 client 不受影響
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(BOB, "bubble", 0.5, 0.5, "1.1.1.1").outcome);
        clock.addAndGet(1_000_000_001L);
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "bubble", 0.5, 0.5, "1.1.1.1").outcome);
    }

    @Test
    public void rateLimitsPerIpEvenWhenClientIdsRotate() {
        AquariumSyncHub hub = hub();
        int ok = 0;
        int limited = 0;
        for (int i = 0; i < 60; i++) {
            AquariumSyncHub.Result r = hub.publish("rotating-id-" + i, "feed", 0.5, 0.5, "9.9.9.9");
            if (r.outcome == AquariumSyncHub.Outcome.OK) {
                ok++;
            } else if (r.outcome == AquariumSyncHub.Outcome.RATE_LIMITED) {
                limited++;
            }
        }
        assertEquals(AquariumSyncHub.IP_EVENTS_PER_SECOND, ok);
        assertEquals(60 - AquariumSyncHub.IP_EVENTS_PER_SECOND, limited);
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish("other-ip-client", "feed", 0.5, 0.5, "8.8.8.8").outcome);
    }

    @Test
    public void rejectedEventsAreNotBroadcast() {
        AquariumSyncHub hub = hub();
        FakeSub bob = new FakeSub(BOB);
        hub.register(bob);
        int before = bob.events.size();
        hub.publish(ALICE, "nope", 0.5, 0.5, "1.1.1.1");
        hub.publish("x", "feed", 0.5, 0.5, "1.1.1.1");
        assertEquals(before, bob.events.size());
    }

    @Test
    public void broadcastsToOthersButNotBackToSender() {
        AquariumSyncHub hub = hub();
        FakeSub alice = new FakeSub(ALICE);
        FakeSub bob = new FakeSub(BOB);
        FakeSub anon = new FakeSub(null);
        hub.register(alice);
        hub.register(bob);
        hub.register(anon);
        int aliceBefore = alice.events.size();
        hub.publish(ALICE, "feed", 0.25, 0.75, "1.1.1.1");
        assertEquals(aliceBefore, alice.events.size());
        assertTrue(bob.last(), bob.last().startsWith("action ") && bob.last().contains("\"type\":\"feed\""));
        assertTrue(anon.last(), anon.last().startsWith("action "));
    }

    @Test
    public void viewerCountIsSentOnRegisterAndUpdatedOnUnregister() {
        AquariumSyncHub hub = hub();
        FakeSub alice = new FakeSub(ALICE);
        FakeSub bob = new FakeSub(BOB);
        assertTrue(hub.register(alice));
        assertEquals("viewers {\"count\":1}", alice.last());
        assertEquals(1, hub.viewerCount());
        assertTrue(hub.register(bob));
        assertEquals("viewers {\"count\":2}", bob.last());
        assertEquals("viewers {\"count\":2}", alice.last());
        hub.unregister(bob);
        hub.unregister(bob); // 重複關閉無害
        assertEquals(1, hub.viewerCount());
        assertEquals("viewers {\"count\":1}", alice.last());
    }

    @Test
    public void capsConcurrentSubscribers() {
        AquariumSyncHub hub = new AquariumSyncHub(3, 8, 40, clock::get);
        assertTrue(hub.register(new FakeSub("client-aaaa-01")));
        assertTrue(hub.register(new FakeSub("client-aaaa-02")));
        assertFalse(hub.isFull());
        assertTrue(hub.register(new FakeSub("client-aaaa-03")));
        assertTrue(hub.isFull());
        FakeSub extra = new FakeSub("client-aaaa-04");
        assertFalse(hub.register(extra));
        assertEquals(3, hub.viewerCount());
        assertTrue(extra.events.isEmpty());
        assertEquals(200, AquariumSyncHub.MAX_SUBSCRIBERS);
    }

    @Test
    public void heartbeatSendsKeepaliveCommentAndDropsBrokenEmitters() {
        AquariumSyncHub hub = hub();
        FakeSub alice = new FakeSub(ALICE);
        FakeSub bob = new FakeSub(BOB);
        hub.register(alice);
        hub.register(bob);
        hub.sendHeartbeat();
        assertEquals(List.of("keepalive"), alice.comments);
        assertEquals(List.of("keepalive"), bob.comments);

        bob.broken = true;
        hub.sendHeartbeat();
        assertEquals(1, hub.viewerCount());
        assertTrue(bob.closed);
        assertEquals("viewers {\"count\":1}", alice.last());
    }

    @Test
    public void failedBroadcastWriteCleansEmitterAndUpdatesViewers() {
        AquariumSyncHub hub = hub();
        FakeSub alice = new FakeSub(ALICE);
        FakeSub bob = new FakeSub(BOB);
        FakeSub carol = new FakeSub("carol-tab-0003");
        hub.register(alice);
        hub.register(bob);
        hub.register(carol);
        bob.broken = true;
        assertEquals(AquariumSyncHub.Outcome.OK, hub.publish(ALICE, "scrub", 0.4, 0.4, "1.1.1.1").outcome);
        assertEquals(2, hub.viewerCount());
        assertTrue(bob.closed);
        assertEquals("viewers {\"count\":2}", carol.last());
    }

    @Test
    public void shutdownClosesEveryone() {
        AquariumSyncHub hub = hub();
        hub.startHeartbeat();
        FakeSub alice = new FakeSub(ALICE);
        hub.register(alice);
        hub.shutdown();
        assertTrue(alice.closed);
        assertEquals(0, hub.viewerCount());
    }

    @Test
    public void limiterForgetsIdleKeysSoMemoryStaysBounded() {
        AquariumSyncHub.SlidingWindowLimiter limiter = new AquariumSyncHub.SlidingWindowLimiter(8, clock::get);
        for (int i = 0; i < 2100; i++) {
            limiter.tryAcquire("k" + i);
        }
        clock.addAndGet(2_000_000_000L);
        limiter.tryAcquire("fresh");
        assertTrue("tracked=" + limiter.trackedKeys(), limiter.trackedKeys() < 50);
    }

    @Test
    public void feedCarriesFoodTypeWhitelistAndOtherTypesIgnoreIt() {
        AquariumSyncHub hub = hub();
        FakeSub bob = new FakeSub(BOB);
        assertTrue(hub.register(bob));
        AquariumSyncHub.Result shrimp = hub.publish(ALICE, "feed", 0.5, 0.5, "1.1.1.1", "Shrimp");
        assertEquals(AquariumSyncHub.Outcome.OK, shrimp.outcome);
        assertEquals("shrimp", shrimp.foodType);
        assertTrue(bob.last(), bob.last().contains("\"foodType\":\"shrimp\""));
        AquariumSyncHub.Result plain = hub.publish(ALICE, "feed", 0.5, 0.5, "1.1.1.1", null);
        assertEquals("flake", plain.foodType);
        assertTrue(bob.last().contains("\"foodType\":\"flake\""));
        assertEquals(AquariumSyncHub.Outcome.BAD_REQUEST, hub.publish(ALICE, "feed", 0.5, 0.5, "1.1.1.1", "gold").outcome);
        AquariumSyncHub.Result poke = hub.publish(ALICE, "poke", 0.5, 0.5, "1.1.1.1", "algae");
        assertEquals(AquariumSyncHub.Outcome.OK, poke.outcome);
        assertEquals(null, poke.foodType);
        assertFalse(bob.last().contains("foodType"));
        assertEquals(AquariumSyncHub.FOOD_TYPES.size(), 3);
    }

    @Test
    public void broadcastAllReachesEveryoneIncludingSender() {
        AquariumSyncHub hub = hub();
        FakeSub alice = new FakeSub(ALICE);
        FakeSub bob = new FakeSub(BOB);
        hub.register(alice);
        hub.register(bob);
        hub.broadcastAll("notice", "{\"text\":\"hi\"}");
        assertEquals("notice {\"text\":\"hi\"}", alice.last());
        assertEquals("notice {\"text\":\"hi\"}", bob.last());
    }
}
