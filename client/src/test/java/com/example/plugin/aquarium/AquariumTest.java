package com.example.plugin.aquarium;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AquariumTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":3,"
            + "\"water\":{\"clarity\":40.0,\"clear\":false},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"tetra\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7},"
            + "{\"id\":\"c2\",\"species\":\"crab\",\"stage\":\"fry\",\"age\":0.05,\"shiny\":false,\"visitor\":false,\"variantSeed\":1},"
            + "{\"id\":\"c3\",\"species\":\"jelly\",\"stage\":\"elder\",\"age\":0.9,\"shiny\":true,\"visitor\":true,\"variantSeed\":3},"
            + "{\"species\":\"broken\"}],\"species\":[]}";

    private HttpServer server;

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // ---------------------------------------------------------------- 狀態解析

    @Test
    public void parseReadsCreaturesAndSkipsBrokenEntries() {
        AquariumState s = AquariumState.parse(STATE_JSON);
        assertEquals(3, s.creatures.size());
        assertFalse("water.clear=false", s.clear);
        assertEquals(14, s.cap);
        AquariumState.Creature jelly = s.creatures.get(2);
        assertTrue(jelly.shiny && jelly.visitor && jelly.drifter());
        assertTrue(s.creatures.get(1).bottomDweller());
        assertTrue(jelly.label().contains("水母"));
        assertTrue(jelly.label().contains("稀客"));
    }

    @Test
    public void parseToleratesMissingFieldsAndRejectsNonObjects() {
        AquariumState s = AquariumState.parse("{}");
        assertTrue(s.creatures.isEmpty());
        assertTrue(s.clear);
        try {
            AquariumState.parse("[1,2]");
            fail();
        } catch (RuntimeException expected) {
            // ok
        }
    }

    @Test
    public void demoTankHasFishAndBottomDwellers() {
        AquariumState d = AquariumState.demo();
        assertTrue(d.creatures.size() >= 6);
        assertTrue(d.creatures.stream().anyMatch(AquariumState.Creature::bottomDweller));
    }

    // ---------------------------------------------------------------- 模擬

    @Test
    public void syncKeepsExistingPositionsAndDropsRemovedCreatures() {
        AquariumSim sim = new AquariumSim(1);
        sim.sync(AquariumState.parse(STATE_JSON));
        assertEquals(3, sim.swimmers().size());
        AquariumSim.Swimmer first = sim.swimmers().get(0);
        sim.step(0.1);
        double x = first.x;
        sim.sync(AquariumState.parse(STATE_JSON));
        assertEquals(3, sim.swimmers().size());
        assertEquals("同步不得讓魚瞬移", x, sim.swimmers().get(0).x, 0.0001);
        sim.sync(new AquariumState(new ArrayList<>(), true, 14));
        assertTrue(sim.swimmers().isEmpty());
    }

    @Test
    public void swimmersStayInsideTheTankAndBottomDwellersStayOnTheFloor() {
        AquariumSim sim = new AquariumSim(2);
        sim.sync(AquariumState.demo());
        for (int i = 0; i < 1500; i++) {
            sim.step(0.1);
            for (AquariumSim.Swimmer s : sim.swimmers()) {
                assertTrue(s.x >= 0 && s.x <= AquariumSim.W);
                assertTrue(s.y >= 0 && s.y <= AquariumSim.FLOOR + 1);
                if (s.creature.bottomDweller()) {
                    assertEquals(AquariumSim.FLOOR, s.y, 0.0001);
                }
            }
        }
    }

    @Test
    public void fishEatFoodButJellyfishIgnoreIt() {
        List<AquariumState.Creature> only = new ArrayList<>();
        only.add(new AquariumState.Creature("a", "tetra", "adult", 0.3, false, false, 0));
        AquariumSim sim = new AquariumSim(3);
        sim.sync(new AquariumState(only, true, 14));
        sim.dropFood(80, 20);
        for (int i = 0; i < 600 && sim.eaten() == 0; i++) {
            sim.step(0.1);
        }
        assertEquals(1, sim.eaten());
        assertTrue(sim.food().isEmpty());

        List<AquariumState.Creature> jelly = new ArrayList<>();
        jelly.add(new AquariumState.Creature("j", "jelly", "adult", 0.3, false, false, 0));
        AquariumSim sim2 = new AquariumSim(4);
        sim2.sync(new AquariumState(jelly, true, 14));
        sim2.dropFood(80, 20);
        for (int i = 0; i < 100; i++) {
            sim2.step(0.1);
        }
        assertEquals(0, sim2.eaten());
    }

    @Test
    public void foodSettlesThenDecaysAndBubblesPopAtTheTop() {
        AquariumSim sim = new AquariumSim(5);
        sim.dropFood(10, 5);
        sim.bubble(50, 40);
        assertFalse(sim.bubbles().isEmpty());
        for (int i = 0; i < 160; i++) {
            sim.step(0.2);
        }
        assertTrue("氣泡浮到水面就消失", sim.bubbles().isEmpty());
        assertTrue("飼料過期會消失", sim.food().isEmpty());
        for (int i = 0; i < 100; i++) {
            sim.dropFood(i, 5);
        }
        assertTrue(sim.food().size() <= AquariumSim.MAX_FOOD);
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    public void forUrlRejectsNonHttpAddresses() {
        assertNull(AquariumApi.forUrl(null));
        assertNull(AquariumApi.forUrl("  "));
        assertNull(AquariumApi.forUrl("ftp://x"));
        assertNull(AquariumApi.forUrl("file:///etc/passwd"));
        assertNotNull(AquariumApi.forUrl("https://example.onrender.com/"));
        assertEquals("https://example.onrender.com", AquariumApi.forUrl("https://example.onrender.com//").baseUrl());
    }

    @Test
    public void fetchStateAndFeedTalkToTheAquariumRoutes() throws Exception {
        List<String> posts = new CopyOnWriteArrayList<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/aquarium/state", ex -> {
            byte[] b = STATE_JSON.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/api/aquarium/events", ex -> {
            posts.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.start();
        AquariumApi api = AquariumApi.forUrl("http://127.0.0.1:" + server.getAddress().getPort());
        assertEquals(3, api.fetchState().creatures.size());
        assertTrue(api.feed(0.5, 2.0));
        assertEquals(1, posts.size());
        String body = posts.get(0);
        assertTrue(body, body.contains("\"type\":\"feed\""));
        assertTrue(body, body.contains("\"foodType\":\"flake\""));
        assertTrue("y 要夾在 0~1", body.contains("\"y\":1.0000"));
        assertTrue(body, body.contains("\"clientId\":\"" + api.clientId() + "\""));
        assertTrue("clientId 要符合伺服器規則", api.clientId().matches("^[A-Za-z0-9_-]{8,64}$"));
    }

    @Test
    public void serverErrorsBecomeIoExceptionAndFeedFailsQuietly() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            ex.sendResponseHeaders(500, -1);
            ex.close();
        });
        server.start();
        AquariumApi api = AquariumApi.forUrl("http://127.0.0.1:" + server.getAddress().getPort());
        try {
            api.fetchState();
            fail();
        } catch (IOException expected) {
            // ok
        }
        assertFalse(api.feed(0.1, 0.1));
        server.stop(0);
        server = null;
        assertFalse("連不上也不丟例外", api.bubble(0.1, 0.1));
    }

    // ---------------------------------------------------------------- 面板

    @Test
    public void panelIsIdleWhenNotShownAndPaintsOffscreen() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            assertFalse("沒顯示時不能有計時器在跑", p.isAnimatingForTests());
            assertEquals(AquariumPanel.OFFLINE_TEXT, p.statusTextForTests());
            p.setSize(520, 330);
            p.doLayout();
            p.advance(0.1);
            BufferedImage img = new BufferedImage(520, 330, BufferedImage.TYPE_INT_RGB);
            p.paint(img.getGraphics());
            java.util.Set<Integer> colors = new java.util.HashSet<>();
            for (int y = 40; y < 300; y += 3) {
                for (int x = 10; x < 510; x += 3) {
                    colors.add(img.getRGB(x, y));
                }
            }
            assertTrue("應畫出水、沙與魚等多種顏色", colors.size() > 8);
            p.dispose();
        });
    }

    @Test
    public void liveStateShowsCountAndFallsBackToDemoWhenNeverConnected() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            p.applyStateForTests(AquariumState.parse(STATE_JSON));
            assertTrue(p.statusTextForTests(), p.statusTextForTests().contains("3/14"));
            assertTrue(p.statusTextForTests().contains("混濁"));
            assertEquals(3, p.simForTests().swimmers().size());
            p.applyStateForTests(null);
            assertTrue("連線失敗要留著上次的魚", p.statusTextForTests().contains("暫時失敗"));
            assertEquals(3, p.simForTests().swimmers().size());
            p.dispose();

            AquariumPanel q = new AquariumPanel(() -> null);
            q.applyStateForTests(null);
            assertTrue(q.statusTextForTests().contains("離線展示缸"));
            assertTrue(q.simForTests().swimmers().size() >= 6);
            q.dispose();
        });
    }

    @Test
    public void offlineFeedingStaysLocal() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> {
                throw new AssertionError("離線灑飼料不應該去讀伺服器網址");
            });
            p.dropFood(40, 20);
            assertEquals(1, p.simForTests().food().size());
            p.dispose();
        });
    }
}
