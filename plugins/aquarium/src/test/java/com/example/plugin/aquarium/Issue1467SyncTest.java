package com.example.plugin.aquarium;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1467 共養同步：套用別人的餵食／吐泡／逗魚／刷苔、notice 提示、本機吐泡送出、長按吐泡引魚。 */
public class Issue1467SyncTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":2,"
            + "\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"tetra\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7},"
            + "{\"id\":\"c2\",\"species\":\"clown\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":1}"
            + "],\"species\":[]}";

    private HttpServer server;
    private final List<String> events = new CopyOnWriteArrayList<>();

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String startEventServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/aquarium/events", ex -> {
            events.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> c) throws Exception {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw err.get();
        }
        return out.get();
    }

    private static JsonObject action(String type, double x, double y) {
        JsonObject o = new JsonObject();
        o.addProperty("clientId", "web-abcdef123456");
        o.addProperty("type", type);
        o.addProperty("x", x);
        o.addProperty("y", y);
        return o;
    }

    @Test
    public void remoteFeedDropsFoodWhereTheOtherPersonClicked() throws Exception {
        onEdt(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            AquariumSim sim = p.simForTests();
            JsonObject o = action("feed", 0.5, 0.1);
            o.addProperty("foodType", "shrimp");
            int before = sim.food().size();
            assertEquals("feed", p.applyRemoteAction(o));
            assertTrue(sim.food().size() > before);
            AquariumSim.Food f = sim.food().get(sim.food().size() - 1);
            assertEquals(AquariumSim.SHRIMP, f.type);
            assertEquals(0.5 * sim.width(), f.x, 8);
            p.dispose();
            return null;
        });
    }

    @Test
    public void remoteBubblePokeAndScrubPlayEffectsAndUnknownTypesAreIgnored() throws Exception {
        onEdt(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            AquariumSim sim = p.simForTests();
            int b0 = sim.bubbles().size();
            assertEquals("bubble", p.applyRemoteAction(action("bubble", 0.3, 0.5)));
            assertTrue(sim.bubbles().size() > b0);
            int b1 = sim.bubbles().size();
            assertEquals("poke", p.applyRemoteAction(action("poke", 0.9, 0.9)));
            assertTrue("沒魚也要冒泡", sim.bubbles().size() > b1);
            int b2 = sim.bubbles().size();
            assertEquals("scrub", p.applyRemoteAction(action("scrub", 0.2, 0.7)));
            assertTrue(sim.bubbles().size() > b2);
            assertNull(p.applyRemoteAction(action("explode", 0.2, 0.7)));
            JsonObject bad = new JsonObject();
            bad.addProperty("type", "feed");
            assertNull("缺座標就略過", p.applyRemoteAction(bad));
            p.dispose();
            return null;
        });
    }

    @Test
    public void streamActionAndNoticeEventsAreApplied() throws Exception {
        onEdt(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            AquariumSim sim = p.simForTests();
            int before = sim.food().size();
            p.handleStreamEvent("action", "{\"clientId\":\"web-xyz12345\",\"type\":\"feed\",\"x\":0.4,\"y\":0.2,\"foodType\":\"flake\"}");
            assertTrue(sim.food().size() > before);
            p.handleStreamEvent("notice", "{\"kind\":\"birth\",\"text\":\"一隻小丑魚來到缸裡\"}");
            assertEquals("一隻小丑魚來到缸裡", p.quietTextForTests());
            p.handleStreamEvent("notice", "not json");
            p.handleStreamEvent("action", "[1,2]");
            p.dispose();
            return null;
        });
    }

    @Test
    public void remotePokeStartlesTheNearestFish() {
        AquariumSim sim = new AquariumSim(3);
        sim.sync(AquariumState.parse(STATE_JSON));
        sim.step(0.05);
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        double vx = s.vx;
        AquariumSim.Swimmer hit = sim.remotePoke(s.x - 2, s.y);
        assertNotNull(hit);
        assertTrue("往遠離點的方向竄", hit.vx > vx);
    }

    @Test
    public void blowBubblesAttractsNearbyFish() {
        AquariumSim sim = new AquariumSim(5);
        sim.sync(AquariumState.parse(STATE_JSON));
        sim.step(0.05);
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        double tx = s.x + 20;
        double ty = Math.max(20, Math.min(sim.floor() - 20, s.y));
        int n = sim.blowBubbles(tx, ty, 2);
        assertTrue(n >= 1);
        double d0 = Math.hypot(s.x - tx, s.y - ty);
        for (int i = 0; i < 20; i++) {
            sim.step(0.05);
        }
        assertTrue("魚往泡泡靠近", Math.hypot(s.x - tx, s.y - ty) < d0);
    }

    @Test
    public void pointerTapHoldAndDrag() {
        List<double[]> blows = new ArrayList<>();
        AquariumPointer ptr = new AquariumPointer((x, y) -> blows.add(new double[] {x, y}));
        ptr.begin(10, 10, 100, 100, 0);
        ptr.tick(100);
        assertEquals(AquariumPointer.End.TAP, ptr.end(150));
        assertTrue("短點不吐泡", blows.isEmpty());

        ptr.begin(10, 10, 100, 100, 1000);
        ptr.tick(1000 + AquariumPointer.HOLD_MS);
        assertEquals(AquariumPointer.Mode.BUBBLES, ptr.mode());
        ptr.tick(1000 + AquariumPointer.HOLD_MS + AquariumPointer.BLOW_EVERY_MS);
        assertEquals(2, blows.size());
        assertEquals(AquariumPointer.End.BUBBLES, ptr.end(2000));

        blows.clear();
        ptr.begin(10, 10, 100, 100, 5000);
        ptr.move(12, 11, 106, 102, 5010);
        assertEquals("拖曳超過 5px 就開始吐泡", AquariumPointer.Mode.BUBBLES, ptr.mode());
        assertEquals(1, blows.size());
        ptr.cancel();
        assertEquals(AquariumPointer.End.NONE, ptr.end(5100));
    }

    @Test
    public void localBubblesAreSentThrottledAndOnlyWhenLive() throws Exception {
        String url = startEventServer();
        AtomicLong clock = new AtomicLong(10_000);
        AquariumPanel p = onEdt(() -> {
            AquariumPanel q = new AquariumPanel(() -> url);
            q.setClockForTests(clock::get);
            return q;
        });
        assertFalse("離線不送", onEdt(() -> p.sendAction("bubble", 20, 40)));
        onEdt(() -> {
            p.applyStateForTests(AquariumState.parse(STATE_JSON));
            return null;
        });
        assertTrue(onEdt(() -> p.sendAction("bubble", 20, 40)));
        assertFalse("160ms 內不重送", onEdt(() -> p.sendAction("bubble", 21, 40)));
        clock.addAndGet(AquariumPanel.BUBBLE_SEND_GAP_MS);
        onEdt(() -> {
            p.holdBubble(30, 50);
            return null;
        });
        assertTrue(onEdt(() -> p.sendAction("poke", 30, 50)));
        long end = System.currentTimeMillis() + 5000;
        while (events.size() < 3 && System.currentTimeMillis() < end) {
            Thread.sleep(30);
        }
        assertEquals(events.toString(), 3, events.size());
        assertTrue(events.get(0), events.get(0).contains("\"type\":\"bubble\""));
        assertTrue(events.stream().anyMatch(b -> b.contains("\"type\":\"poke\"")));
        onEdt(() -> {
            p.dispose();
            return null;
        });
    }
}
