package com.example.plugin.aquarium;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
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
        assertTrue(d.creatures.size() >= 12);
        assertTrue(d.creatures.stream().anyMatch(AquariumState.Creature::bottomDweller));
        java.util.Set<String> kinds = d.creatures.stream().map(c -> c.species)
                .collect(java.util.stream.Collectors.toSet());
        for (String need : new String[] {"tetra", "clown", "angelfish", "puffer", "tang",
                "jelly", "seahorse", "crab", "snail", "shrimp"}) {
            assertTrue("展示缸要有 " + need, kinds.contains(need));
        }
        assertTrue("燈魚要成群", d.creatures.stream().filter(c -> "tetra".equals(c.species)).count() >= 3);
        assertTrue("蝸牛要標成繁中", d.creatures.stream().anyMatch(c -> c.label().contains("蝸牛")));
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
        java.util.List<Object> first = new java.util.ArrayList<>(sim.bubbles());
        for (int i = 0; i < 160; i++) {
            sim.step(0.2);
        }
        // #1573 潛水員會一直冒呼吸泡泡，所以只看一開始那顆有沒有浮上去消失
        for (Object b : first) {
            assertFalse("氣泡浮到水面就消失", sim.bubbles().contains(b));
        }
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
            assertTrue(p.statusTextForTests(), p.statusTextForTests().contains("水質 40"));
            assertFalse(p.statusTextForTests().contains("混濁"));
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

    @Test
    public void hash2MatchesWebSamples() {
        // 與 pixel-aquarium-art.js 的 hash2 以及匯出的 hash2-samples.json 對齊
        assertEquals(0.7459264500066638, AquariumBackdrop.hash2(0, 0, 7), 1e-12);
        assertEquals(0.550046639284119, AquariumBackdrop.hash2(11, 23, 5), 1e-12);
        assertEquals(0.013653115835040808, AquariumBackdrop.hash2(80, 40, 31), 1e-12);
        assertEquals(0.880331803811714, AquariumBackdrop.hash2(-3, 9, 101), 1e-12);
        assertEquals(0.6993895061314106, AquariumBackdrop.hash2(319, 179, 7), 1e-12);
    }

    @Test
    public void demoCreaturesStaySpreadOut() {
        AquariumSim sim = new AquariumSim(42);
        sim.sync(AquariumState.demo());
        assertMinSeparation(sim, 10);
        for (int i = 0; i < 400; i++) {
            sim.step(0.05);
        }
        assertMinSeparation(sim, 8);
    }

    @Test
    public void resizeKeepsCreaturesInsideTheNewTank() {
        AquariumSim sim = new AquariumSim(3);
        sim.sync(AquariumState.demo());
        sim.resize(200, 240);
        assertEquals(200, sim.width());
        assertEquals(240, sim.height());
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            assertTrue(s.x >= 0 && s.x <= sim.width());
            assertTrue(s.y >= 0 && s.y <= sim.floor() + 1);
        }
    }

    @Test
    public void panelFillsTheTabAndWritesScreenshots() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                AquariumPanel p = new AquariumPanel(() -> null);
                writeAquariumShot(p, 360, 400, "aquarium-default.png");
                writeAquariumShot(p, 700, 480, "aquarium-wide.png");
                p.dispose();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void writeAquariumShot(AquariumPanel p, int w, int h, String name) throws Exception {
        if (!p.isDisplayable()) {
            p.addNotify();
        }
        p.setSize(w, h);
        p.validate();
        p.doLayout();
        for (int i = 0; i < 24; i++) {
            p.advance(0.08);
        }
        p.validate();
        p.doLayout();
        p.fitCanvas();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        p.paint(img.getGraphics());
        int toolbar = Math.max(8, p.getComponent(0).getHeight());
        assertTrue("工具列要留在缸上方", toolbar < h / 3);
        // 四角（工具列下方與缸底）必須是水族箱像素，不能留下置中黑邊
        int[][] corners = {{2, toolbar + 2}, {w - 3, toolbar + 2}, {2, h - 3}, {w - 3, h - 3}};
        for (int[] c : corners) {
            int rgb = img.getRGB(c[0], c[1]) & 0xffffff;
            assertTrue("邊角不該是未繪製的黑", rgb != 0);
            assertFalse("不該留下置中信箱黑邊 " + Integer.toHexString(rgb),
                    rgb == 0x10243A);
        }
        java.util.Set<Integer> colors = new java.util.HashSet<>();
        for (int y = toolbar + 2; y < h - 2; y += 3) {
            for (int x = 2; x < w - 2; x += 3) {
                colors.add(img.getRGB(x, y));
            }
        }
        assertTrue("升級後的缸要有豐富的水色、礁石與生物", colors.size() > 40);
        Path dir = shotDir();
        Files.createDirectories(dir);
        Path dest = dir.resolve(name);
        assertTrue(ImageIO.write(img, "png", dest.toFile()));
        Path extra = Paths.get("/workspace/batch3/shots/client5/after");
        if (Files.isDirectory(extra.getParent()) || Files.isDirectory(extra)) {
            Files.createDirectories(extra);
            Files.copy(dest, extra.resolve(name), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static Path shotDir() {
        String ov = System.getProperty("client5.shots");
        return ov == null || ov.isEmpty() ? Paths.get("target", "client5-shots") : Paths.get(ov);
    }

    private static void assertMinSeparation(AquariumSim sim, double min) {
        java.util.List<AquariumSim.Swimmer> mid = new java.util.ArrayList<>();
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            if (!s.creature.bottomDweller() && !s.creature.drifter()
                    && !"seahorse".equals(s.creature.species) && !"fry".equals(s.creature.stage)) {
                mid.add(s);
            }
        }
        assertTrue(mid.size() >= 4);
        double worst = Double.MAX_VALUE;
        for (int i = 0; i < mid.size(); i++) {
            for (int j = i + 1; j < mid.size(); j++) {
                worst = Math.min(worst, Math.hypot(mid.get(i).x - mid.get(j).x, mid.get(i).y - mid.get(j).y));
            }
        }
        assertTrue("成魚不該擠成一坨，最近距離=" + worst, worst >= min);
    }


    @Test
    public void waterTextShowsClarityNumberOrClear() {
        java.util.List<AquariumState.Creature> none = new ArrayList<>();
        assertEquals("水質 64", AquariumPanel.waterText(new AquariumState(none, false, 14, 64.7)));
        assertEquals("水質清澈", AquariumPanel.waterText(new AquariumState(none, true, 14, 92)));
        assertEquals("水質偏混濁", AquariumPanel.waterText(new AquariumState(none, false, 14)));
        AquariumState parsed = AquariumState.parse("{\"water\":{\"clarity\":85.2},\"creatures\":[]}");
        assertTrue("沒有 clear 欄位時用 80 門檻", parsed.clear);
        assertEquals(85.2, parsed.clarity, 0.001);
    }

    /** #1368 主程式夜間主題套上去後，標題列字仍是淺色；順便輸出截圖。 */
    @Test
    public void headerStaysLightUnderNightThemeAndWritesShot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                String json = STATE_JSON.replace("\"clarity\":40.0", "\"clarity\":64.3");
                AquariumPanel murky = new AquariumPanel(() -> null);
                murky.applyStateForTests(AquariumState.parse(json));
                AquariumPanel clear = new AquariumPanel(() -> null);
                clear.applyStateForTests(AquariumState.parse(
                        json.replace("\"clarity\":64.3,\"clear\":false", "\"clarity\":91.0,\"clear\":true")));
                assertTrue(clear.statusTextForTests(), clear.statusTextForTests().endsWith("水質清澈"));
                assertTrue(murky.statusTextForTests().endsWith("水質 64"));
                java.io.File dir = new java.io.File("/workspace/batch3/shots/1368");
                if (!dir.isDirectory()) {
                    dir = new java.io.File("target/shots-1368");
                    dir.mkdirs();
                }
                int i = 0;
                for (AquariumPanel p : new AquariumPanel[] {murky, clear}) {
                    com.example.ui.NightTheme.apply(p);
                    p.addNotify();
                    p.setSize(520, 330);
                    p.validate();
                    assertLightLabels(p);
                    String tag = i++ == 0 ? "murky" : "clear";
                    for (int w : new int[] {520, 360}) {
                        p.setSize(w, 330);
                        p.validate();
                        p.advance(0.1);
                        BufferedImage img = new BufferedImage(w, 330, BufferedImage.TYPE_INT_RGB);
                        java.awt.Graphics2D g = img.createGraphics();
                        p.paint(g);
                        g.dispose();
                        javax.imageio.ImageIO.write(img, "png",
                                new java.io.File(dir, "aquarium-header-" + tag + "-" + w + ".png"));
                    }
                    p.dispose();
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void assertLightLabels(java.awt.Container c) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.JLabel) {
                assertTrue("標題字要淺色", luminance(k.getForeground()) > 150);
            } else if (k instanceof java.awt.Container) {
                assertLightLabels((java.awt.Container) k);
            }
        }
    }

    private static double luminance(java.awt.Color c) {
        return 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
    }
}
