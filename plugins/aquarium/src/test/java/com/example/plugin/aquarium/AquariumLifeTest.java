package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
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

/** #1440 放魚選單、階段外觀與剩餘壽命、死亡（翻白肚→水面→骨頭→消失）。 */
public class AquariumLifeTest {

    private static final long H = 3_600_000L;
    private static final long NOW = 1_800_000_000_000L;

    private HttpServer server;

    @After
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static AquariumState.Creature fish(String id, String species, String stage, long bornAt, double life) {
        return new AquariumState.Creature(id, species, stage, 0.4, false, false, 7, bornAt, life, null, 0L);
    }

    private static AquariumState.Creature body(String id, String species, String phase) {
        return new AquariumState.Creature(id, species, "adult", 1.0, false, false, 7, NOW - 100 * H, 100, phase, NOW - 1_000L);
    }

    private static AquariumState stateOf(List<AquariumState.Creature> list) {
        return new AquariumState(list, true, 14, 92, 0L, java.util.Map.of());
    }

    // ---------------------------------------------------------------- 解析與說明

    @Test
    public void parseReadsLifespanDeathAndSpeciesCaps() {
        String json = "{\"now\":" + NOW + ",\"cap\":14,\"water\":{\"clarity\":90,\"clear\":true},\"creatures\":["
                + "{\"id\":\"c1\",\"species\":\"clown\",\"stage\":\"adult\",\"bornAt\":" + (NOW - 70 * H)
                + ",\"lifespanHours\":118,\"variantSeed\":3},"
                + "{\"id\":\"c2\",\"species\":\"tang\",\"stage\":\"elder\",\"bornAt\":" + (NOW - 100 * H)
                + ",\"lifespanHours\":100,\"phase\":\"dying\",\"diedAt\":" + (NOW - 5000)
                + ",\"removeAt\":" + (NOW + H) + "},"
                + "{\"id\":\"c3\",\"species\":\"tetra\",\"stage\":\"adult\",\"phase\":\"nonsense\"}],"
                + "\"species\":[{\"id\":\"clown\",\"cap\":3,\"count\":1},{\"id\":\"tang\",\"cap\":2,\"count\":0}]}";
        AquariumState s = AquariumState.parse(json);
        assertEquals(3, s.creatures.size());
        AquariumState.Creature clown = s.creatures.get(0);
        assertEquals(NOW - 70 * H, clown.bornAt);
        assertEquals(118.0, clown.lifespanHours, 1e-9);
        assertFalse(clown.dead());
        AquariumState.Creature dead = s.creatures.get(1);
        assertTrue(dead.dead());
        assertEquals("dying", dead.phase);
        assertEquals(NOW - 5000, dead.diedAt);
        assertNull("不認得的階段當活著", s.creatures.get(2).phase);
        assertEquals("活的常駐只算 clown 與 tetra", 2, s.residentCount());
        assertEquals(1, s.countSpecies("clown"));
        assertEquals(0, s.countSpecies("tang"));
        assertEquals(3, s.speciesCaps.get("clown")[0]);
        assertTrue("時差是伺服器時間減本機時間", Math.abs(s.serverNowMs() - NOW) < 5_000L
                || Math.abs(s.skewMs - (NOW - System.currentTimeMillis())) < 5_000L);
    }

    @Test
    public void labelShowsStageAndRemainingLifeLikeTheWeb() {
        AquariumState.Creature clown = fish("c1", "clown", "adult", NOW - 70 * H, 118);
        assertEquals("小丑魚・成魚・還能活約 2 天", clown.label(NOW));
        assertEquals("沒給時間不加剩餘壽命", "小丑魚・成魚", clown.label());
        assertEquals("小丑魚・老魚・還能活約 5 小時", fish("c2", "clown", "elder", NOW - 100 * H, 105).label(NOW));
        assertTrue(fish("c3", "tetra", "fry", NOW - 2 * H, 40).label(NOW).startsWith("燈魚・幼魚・還能活約 2 天"));
        assertEquals("小丑魚・翻白肚了", body("c4", "clown", "dying").label(NOW));
        assertEquals("黃倒吊・安息在水面", body("c5", "tang", "surface").label(NOW));
        assertEquals("小蟹・只剩骨頭了", body("c6", "crab", "bones").label(NOW));
        assertEquals("約 2 天", AquariumState.remainingLabel(2 * 24 * H));
        assertEquals("約 1 天", AquariumState.remainingLabel(30 * H));
        assertEquals("約 5 小時", AquariumState.remainingLabel(5 * H));
        assertEquals("不到 1 小時", AquariumState.remainingLabel(H / 2));
        assertEquals("快走完一生了", AquariumState.remainingLabel(0));
    }

    @Test
    public void stageLookScaleAndSpeedFollowTheWebRules() {
        AquariumState.Creature fry = fish("a", "clown", "fry", NOW, 80);
        AquariumState.Creature adult = fish("b", "clown", "adult", NOW, 80);
        AquariumState.Creature elder = fish("c", "clown", "elder", NOW, 80);
        assertEquals("pale", fry.look());
        assertNull(adult.look());
        assertEquals("dark", elder.look());
        assertTrue(fry.stageScale() < adult.stageScale() && adult.stageScale() <= elder.stageScale());
        assertEquals(0.62, fry.stageScale(), 1e-9);
        assertTrue(elder.speedMul() < 1 && fry.speedMul() > 1 && adult.speedMul() == 1.0);
    }

    // ---------------------------------------------------------------- 精靈外觀

    @Test
    public void lookedSpritesAreRecoloredButKeepOutlineAndShape() {
        BufferedImage base = AquariumSprites.sprite("clown", 0, 1);
        BufferedImage pale = AquariumSprites.sprite("clown", 0, 1, "pale");
        BufferedImage dark = AquariumSprites.sprite("clown", 0, 1, "dark");
        BufferedImage ghost = AquariumSprites.sprite("clown", 0, 1, "ghost");
        assertNotNull(base);
        assertTrue("原樣回傳", AquariumSprites.sprite("clown", 0, 1, null) == base);
        assertTrue("有快取", AquariumSprites.sprite("clown", 0, 1, "pale") == pale);
        for (BufferedImage img : new BufferedImage[] {pale, dark, ghost}) {
            assertEquals(base.getWidth(), img.getWidth());
            assertEquals(base.getHeight(), img.getHeight());
            for (int y = 0; y < base.getHeight(); y++) {
                for (int x = 0; x < base.getWidth(); x++) {
                    assertEquals("透明處不變", base.getRGB(x, y) >>> 24 == 0, img.getRGB(x, y) >>> 24 == 0);
                }
            }
        }
        assertTrue("幼魚更亮", brightness(pale) > brightness(base));
        assertTrue("幼魚彩度更低", saturation(pale) < saturation(base));
        assertTrue("長老魚更暗", brightness(dark) < brightness(base));
        assertTrue("翻白肚幾乎沒有色彩", saturation(ghost) < saturation(base) * 0.4);
        // 長老魚有深色小斑點：有一些像素比整體暗很多
        int spots = 0;
        for (int y = 0; y < dark.getHeight(); y++) {
            for (int x = 0; x < dark.getWidth(); x++) {
                int a = dark.getRGB(x, y) >>> 24;
                if (a == 0) {
                    continue;
                }
                double lb = lum(dark.getRGB(x, y));
                double lo = lum(base.getRGB(x, y));
                if (lo > 0.25 && lb < lo * 0.62) {
                    spots++;
                }
            }
        }
        assertTrue("斑點：" + spots, spots >= 2);
        // 輪廓（很暗的像素）不動
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int rgb = base.getRGB(x, y);
                if ((rgb >>> 24) != 0 && lum(rgb) < 0.12) {
                    assertEquals(rgb, pale.getRGB(x, y));
                    assertEquals(rgb, dark.getRGB(x, y));
                }
            }
        }
    }

    private static double lum(int argb) {
        double[] hsl = AquariumSprites.rgbToHsl((argb >> 16) & 0xff, (argb >> 8) & 0xff, argb & 0xff);
        return hsl[2];
    }

    private static double brightness(BufferedImage img) {
        double sum = 0;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                if ((argb >>> 24) != 0) {
                    sum += lum(argb);
                    n++;
                }
            }
        }
        return sum / Math.max(1, n);
    }

    private static double saturation(BufferedImage img) {
        double sum = 0;
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                if ((argb >>> 24) != 0) {
                    sum += AquariumSprites.rgbToHsl((argb >> 16) & 0xff, (argb >> 8) & 0xff, argb & 0xff)[1];
                    n++;
                }
            }
        }
        return sum / Math.max(1, n);
    }

    // ---------------------------------------------------------------- 模擬

    @Test
    public void elderSwimsSlowerThanAdult() {
        double[] moved = new double[2];
        String[] stages = {"adult", "elder"};
        for (int k = 0; k < 2; k++) {
            AquariumSim sim = new AquariumSim(5);
            List<AquariumState.Creature> list = new ArrayList<>();
            list.add(fish("c1", "tang", stages[k], NOW, 80));
            sim.sync(stateOf(list));
            AquariumSim.Swimmer s = sim.swimmers().get(0);
            s.x = 40;
            s.y = 60;
            double x0 = 0;
            double dist = 0;
            for (int i = 0; i < 100; i++) {
                double px = s.x;
                double py = s.y;
                sim.step(0.05);
                dist += Math.hypot(s.x - px, s.y - py);
            }
            moved[k] = dist;
        }
        assertTrue("長老魚較慢：" + moved[1] + " vs " + moved[0], moved[1] < moved[0] * 0.9);
    }

    @Test
    public void deathTimelineFlipsRisesRestsAsBonesAndDisappears() {
        AquariumSim sim = new AquariumSim(9);
        List<AquariumState.Creature> alive = new ArrayList<>();
        alive.add(fish("c1", "clown", "adult", NOW - 70 * H, 118));
        alive.add(fish("c2", "crab", "adult", NOW - 70 * H, 118));
        sim.sync(stateOf(alive));
        AquariumSim.Swimmer clown = sim.swimmers().get(0);
        clown.x = 100;
        clown.y = sim.floor() - 20;
        double y0 = clown.y;

        List<AquariumState.Creature> dying = new ArrayList<>();
        dying.add(body("c1", "clown", "dying"));
        dying.add(fish("c2", "crab", "adult", NOW - 70 * H, 118));
        sim.sync(stateOf(dying));
        AquariumSim.Swimmer corpse = sim.swimmers().stream().filter(s -> "c1".equals(s.creature.id)).findFirst().get();
        assertTrue(corpse.creature.dead());
        assertEquals("從死去的位置開始", 100, corpse.x, 1e-9);
        assertEquals(y0, corpse.y, 1e-9);
        assertEquals(0, corpse.flip, 1e-9);
        for (int i = 0; i < 30; i++) {
            sim.step(0.1);
        }
        assertEquals("翻成肚皮朝上", 1.0, corpse.flip, 1e-9);
        assertTrue("往上浮", corpse.y < y0);
        for (int i = 0; i < 300; i++) {
            sim.step(0.1);
        }
        assertEquals("停在水面", sim.surfaceY(), corpse.y, 1.0);
        assertTrue("遺體不會再游去吃", sim.food().isEmpty());

        List<AquariumState.Creature> surface = new ArrayList<>();
        surface.add(body("c1", "clown", "surface"));
        surface.add(fish("c2", "crab", "adult", NOW - 70 * H, 118));
        sim.sync(stateOf(surface));
        AquariumSim.Swimmer atSurface = sim.swimmers().stream().filter(s -> "c1".equals(s.creature.id)).findFirst().get();
        assertEquals("surface", atSurface.creature.phase);
        assertEquals("換階段保留位置", corpse.x, atSurface.x, 1e-9);

        List<AquariumState.Creature> bones = new ArrayList<>();
        bones.add(body("c1", "clown", "bones"));
        bones.add(fish("c2", "crab", "adult", NOW - 70 * H, 118));
        sim.sync(stateOf(bones));
        AquariumSim.Swimmer skeleton = sim.swimmers().stream().filter(s -> "c1".equals(s.creature.id)).findFirst().get();
        double top = skeleton.y;
        sim.step(0.5);
        assertTrue("骨頭開始下沉", skeleton.y > top + 3);
        for (int i = 0; i < 300; i++) {
            sim.step(0.1);
        }
        assertTrue("躺在沙上：" + skeleton.y + " / " + sim.floor(),
                skeleton.y >= sim.floor() + 2 && skeleton.y <= sim.floor() + 5);
        double rest = skeleton.y;
        sim.step(1);
        assertEquals("躺著不動", rest, skeleton.y, 1e-9);

        List<AquariumState.Creature> gone = new ArrayList<>();
        gone.add(fish("c2", "crab", "adult", NOW - 70 * H, 118));
        sim.sync(stateOf(gone));
        assertEquals("躺夠久伺服器移除後就消失", 1, sim.swimmers().size());
    }

    @Test
    public void firstSightOfBodiesPlacesThemAtTheirPhase() {
        AquariumSim sim = new AquariumSim(3);
        List<AquariumState.Creature> list = new ArrayList<>();
        list.add(body("c1", "tetra", "bones"));
        list.add(body("c2", "tang", "surface"));
        list.add(body("c3", "crab", "dying"));
        sim.sync(stateOf(list));
        AquariumSim.Swimmer bones = sim.swimmers().get(0);
        AquariumSim.Swimmer surface = sim.swimmers().get(1);
        AquariumSim.Swimmer dying = sim.swimmers().get(2);
        assertTrue(bones.y >= sim.floor() + 2);
        assertEquals(sim.surfaceY(), surface.y, 1e-9);
        assertEquals(1.0, dying.flip, 1e-9);
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            sim.step(0.2);
            assertTrue(s.creature.dead());
        }
    }

    @Test
    public void bonesAreDrawnAndMirrorWithDirection() {
        BufferedImage img = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        int n = AquariumArt.drawBones(g, 20, 10, 14, 1);
        assertTrue("脊椎、肋骨、頭骨、尾鰭：" + n, n >= 10);
        int right = leftmostPixel(img, AquariumArt.BONE_EYE.getRGB());
        img = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        g = img.createGraphics();
        AquariumArt.drawBones(g, 20, 10, 14, -1);
        int left = leftmostPixel(img, AquariumArt.BONE_EYE.getRGB());
        assertTrue("頭朝右時眼洞在右半邊、朝左時在左半邊：" + right + " / " + left, right > 20 && left < 20);
        g.dispose();
    }

    private static int leftmostPixel(BufferedImage img, int rgb) {
        for (int x = 0; x < img.getWidth(); x++) {
            for (int y = 0; y < img.getHeight(); y++) {
                if ((img.getRGB(x, y) & 0xffffff) == (rgb & 0xffffff) && (img.getRGB(x, y) >>> 24) != 0) {
                    return x;
                }
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- 放魚

    @Test
    public void releaseMenuIsDisabledOfflineFullOrSpeciesFullAndTheButtonExists() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, null);
            assertTrue(p.buttonTextsForTests().toString(), p.buttonTextsForTests().contains("放魚"));
            assertTrue(p.buttonTextsForTests().contains("吐泡泡"));
            for (AquariumPanel.ReleaseOption o : p.releaseOptions()) {
                assertEquals("離線不能放：" + o.id, "offline", o.reason);
            }
            assertEquals(10, p.releaseOptions().size());
            p.release("clown");
            assertEquals("連上魚缸後就能放魚", p.quietTextForTests());

            // 連線：物種上限 clown 3，已有 3 隻 → clown 停用；其他可放
            List<AquariumState.Creature> list = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                list.add(fish("c" + i, "clown", "adult", NOW, 90));
            }
            list.add(body("dead1", "tetra", "bones"));
            java.util.Map<String, int[]> caps = new java.util.LinkedHashMap<>();
            caps.put("clown", new int[] {3, 3});
            caps.put("tetra", new int[] {6, 0});
            p.applyStateForTests(new AquariumState(list, true, 14, 90, 0L, caps));
            AquariumPanel.ReleaseOption clown = option(p, "clown");
            assertEquals("species", clown.reason);
            assertEquals("小丑魚  3/3", clown.text());
            assertEquals("小丑魚已經夠多了", clown.tip());
            AquariumPanel.ReleaseOption tetra = option(p, "tetra");
            assertTrue("遺體不佔名額", tetra.enabled());
            assertEquals(0, tetra.count);
            assertEquals("放一隻燈魚幼魚", tetra.tip());

            // 缸滿：全部停用
            List<AquariumState.Creature> crowd = new ArrayList<>();
            String[] kinds = {"tetra", "tetra", "tetra", "tetra", "tetra", "tetra", "shrimp", "shrimp", "shrimp",
                "tang", "tang", "turtle", "turtle", "puffer"};
            for (int i = 0; i < kinds.length; i++) {
                crowd.add(fish("f" + i, kinds[i], "adult", NOW, 90));
            }
            p.applyStateForTests(new AquariumState(crowd, true, 14, 90, 0L, java.util.Map.of()));
            for (AquariumPanel.ReleaseOption o : p.releaseOptions()) {
                assertEquals("缸滿：" + o.id, "full", o.reason);
            }
            JPopupMenu menu = p.buildReleaseMenu();
            assertEquals(10, menu.getComponentCount());
            p.dispose();
        });
    }

    private static AquariumPanel.ReleaseOption option(AquariumPanel p, String id) {
        return p.releaseOptions().stream().filter(o -> o.id.equals(id)).findFirst().get();
    }

    @Test
    public void releaseResultsApplyStateOrShowTheServerReasonQuietly() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, null);
            p.applyStateForTests(stateOf(new ArrayList<>()));
            List<AquariumState.Creature> after = new ArrayList<>();
            after.add(fish("c9", "clown", "fry", NOW, 80));
            p.handleReleaseResult(new AquariumApi.ReleaseResult(201, "第 2 代小丑魚幼魚游進魚缸了", stateOf(after)));
            assertEquals(1, p.simForTests().swimmers().size());
            assertEquals("第 2 代小丑魚幼魚游進魚缸了", p.quietTextForTests());
            p.handleReleaseResult(new AquariumApi.ReleaseResult(409, "魚缸滿了，等等再放", null));
            assertEquals("魚缸滿了，等等再放", p.quietTextForTests());
            p.handleReleaseResult(new AquariumApi.ReleaseResult(429, "放魚太快了，讓牠們先適應一下", null));
            assertEquals("放魚太快了，讓牠們先適應一下", p.quietTextForTests());
            p.handleReleaseResult(null);
            assertEquals("目前連不上魚缸", p.quietTextForTests());
            assertEquals("失敗不會動到缸", 1, p.simForTests().swimmers().size());
            p.dispose();
        });
    }

    @Test
    public void releaseTalksToTheSameFishRouteAsTheWeb() throws Exception {
        List<String> posts = new CopyOnWriteArrayList<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/aquarium/fish", ex -> {
            posts.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean ok = posts.size() == 1;
            String body = ok
                    ? "{\"success\":true,\"id\":\"c9\",\"generation\":2,\"message\":\"第 2 代小丑魚幼魚游進魚缸了\","
                    + "\"state\":{\"now\":" + NOW + ",\"cap\":14,\"water\":{\"clarity\":90,\"clear\":true},"
                    + "\"creatures\":[{\"id\":\"c9\",\"species\":\"clown\",\"stage\":\"fry\",\"bornAt\":" + NOW
                    + ",\"lifespanHours\":80}],\"species\":[]}}"
                    : "{\"success\":false,\"message\":\"魚缸滿了，等等再放\",\"reason\":\"tank_full\"}";
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(ok ? 201 : 409, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        AquariumApi api = AquariumApi.forUrl("http://127.0.0.1:" + server.getAddress().getPort());
        AquariumApi.ReleaseResult r = api.release("clown");
        assertTrue(r.ok());
        assertEquals(201, r.status);
        assertEquals("第 2 代小丑魚幼魚游進魚缸了", r.message);
        assertNotNull(r.state);
        assertEquals("c9", r.state.creatures.get(0).id);
        assertTrue(posts.get(0), posts.get(0).contains("\"species\":\"clown\""));
        assertTrue(posts.get(0), posts.get(0).contains("\"clientId\":\"" + api.clientId() + "\""));
        AquariumApi.ReleaseResult full = api.release("tetra");
        assertFalse(full.ok());
        assertEquals(409, full.status);
        assertEquals("魚缸滿了，等等再放", full.message);
        assertNull(full.state);
        server.stop(0);
        server = null;
        assertNull("連不上回傳 null，不丟例外", api.release("clown"));
        assertFalse(AquariumApi.parseRelease(500, "not json").ok());
    }

    // ---------------------------------------------------------------- 截圖

    @Test
    public void writesLifecycleScreenshots() throws Exception {
        Path dir = shotDir();
        Files.createDirectories(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                // 1) 三個階段並排放大：同一種魚的幼魚（小、淡）、成魚、長老魚（深、斑點、鬍鬚）
                writeStageCompare(dir.resolve("app-stages-compare.png"));

                AquariumPanel p = new AquariumPanel(() -> null, null);
                p.addNotify();
                p.setSize(760, 460);
                p.validate();
                p.doLayout();
                p.fitCanvas();

                // 2) 缸裡的三個階段（同物種放同一排，方便比較）
                List<AquariumState.Creature> stages = new ArrayList<>();
                stages.add(fish("s1", "clown", "fry", NOW - 2 * H, 80));
                stages.add(fish("s2", "clown", "adult", NOW - 30 * H, 80));
                stages.add(fish("s3", "clown", "elder", NOW - 70 * H, 80));
                stages.add(fish("s4", "tang", "fry", NOW - 2 * H, 80));
                stages.add(fish("s5", "tang", "adult", NOW - 30 * H, 80));
                stages.add(fish("s6", "tang", "elder", NOW - 70 * H, 80));
                stages.add(fish("s7", "angelfish", "adult", NOW - 30 * H, 80));
                stages.add(fish("s8", "puffer", "elder", NOW - 80 * H, 90));
                p.applyStateForTests(new AquariumState(stages, true, 14, 92, 0L, java.util.Map.of()));
                double[][] spots = {{0.12, 0.20}, {0.28, 0.20}, {0.44, 0.20}, {0.12, 0.36}, {0.28, 0.36}, {0.44, 0.36},
                    {0.80, 0.20}, {0.80, 0.34}};
                placeAll(p, spots);
                p.advance(0.001);
                ImageIO.write(paintPanel(p), "png", dir.resolve("app-three-stages.png").toFile());

                // 3) 死亡時間軸：翻白肚、水面、骨頭躺在沙上
                List<AquariumState.Creature> alive = new ArrayList<>();
                alive.add(fish("d1", "clown", "adult", NOW - 70 * H, 118));
                alive.add(fish("d2", "tang", "adult", NOW - 70 * H, 118));
                alive.add(fish("d3", "tetra", "adult", NOW - 70 * H, 118));
                alive.add(fish("d4", "crab", "adult", NOW - 70 * H, 118));
                alive.add(fish("d5", "angelfish", "adult", NOW - 70 * H, 118));
                alive.add(fish("d6", "seahorse", "adult", NOW - 70 * H, 118));
                p.applyStateForTests(new AquariumState(alive, true, 14, 92, 0L, java.util.Map.of()));
                placeAll(p, new double[][] {{0.25, 0.42}, {0.45, 0.42}, {0.6, 0.3}, {0.8, 0.9}, {0.35, 0.65}, {0.8, 0.5}});
                List<AquariumState.Creature> dead = new ArrayList<>();
                dead.add(body("d1", "clown", "dying"));
                dead.add(body("d2", "tang", "surface"));
                dead.add(body("d3", "tetra", "bones"));
                dead.add(body("d4", "crab", "bones"));
                dead.add(body("d5", "angelfish", "dying"));
                dead.add(body("d6", "seahorse", "bones"));
                p.applyStateForTests(new AquariumState(dead, true, 14, 92, 0L, java.util.Map.of()));
                // 剛翻身（0.5 秒）：還在半途
                for (int i = 0; i < 6; i++) {
                    p.advance(0.08);
                }
                ImageIO.write(paintPanel(p), "png", dir.resolve("app-belly-up-flipping.png").toFile());
                // 翻完並浮上去一陣子；d2 在水面；骨頭已沉到沙上
                for (int i = 0; i < 90; i++) {
                    p.advance(0.1);
                }
                BufferedImage death = paintPanel(p);
                ImageIO.write(death, "png", dir.resolve("app-belly-up-surface-bones.png").toFile());
                // 骨頭特寫（放大 6 倍）
                writeBonesCloseup(p, dir.resolve("app-bones-on-sand-closeup.png"));

                // 4) 放魚入口：上排有「放魚」鈕，點開選單（連線狀態、其中一種已滿）
                AquariumPanel q = new AquariumPanel(() -> null, null);
                q.addNotify();
                q.setSize(760, 460);
                List<AquariumState.Creature> some = new ArrayList<>();
                String[] kinds = {"tetra", "tetra", "clown", "clown", "clown", "tang", "shrimp", "jelly"};
                for (int i = 0; i < kinds.length; i++) {
                    some.add(fish("m" + i, kinds[i], "adult", NOW - 20 * H, 90));
                }
                java.util.Map<String, int[]> caps = new java.util.LinkedHashMap<>();
                for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
                    int cap = "tetra".equals(sp[0]) ? 6 : ("clown".equals(sp[0]) || "shrimp".equals(sp[0])) ? 3 : 2;
                    caps.put(sp[0], new int[] {cap, 0});
                }
                q.applyStateForTests(new AquariumState(some, true, 14, 92, 0L, caps));
                q.validate();
                q.doLayout();
                q.fitCanvas();
                q.advance(0.001);
                BufferedImage panel = paintPanel(q);
                JPopupMenu menu = q.buildReleaseMenu();
                menu.setSize(menu.getPreferredSize());
                // 沒有真的顯示的彈出選單不會自己排版：手動依各項的偏好高度由上而下排
                int itemY = 0;
                for (java.awt.Component k : menu.getComponents()) {
                    int ih = k.getPreferredSize().height;
                    k.setBounds(0, itemY, menu.getWidth(), ih);
                    itemY += ih;
                }
                CandyButton b = q.releaseButtonForTests();
                Point loc = SwingUtilities.convertPoint(b, 0, b.getHeight(), q);
                BufferedImage menuImg = new BufferedImage(menu.getWidth(), menu.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D mg = menuImg.createGraphics();
                mg.setColor(Color.WHITE);
                mg.fillRect(0, 0, menu.getWidth(), menu.getHeight());
                menu.paint(mg);
                mg.dispose();
                Graphics2D pg = panel.createGraphics();
                pg.drawImage(menuImg, Math.min(loc.x, panel.getWidth() - menu.getWidth() - 4), loc.y, null);
                pg.setColor(new Color(0x8FB3CC));
                pg.drawRect(Math.min(loc.x, panel.getWidth() - menu.getWidth() - 4), loc.y, menu.getWidth(), menu.getHeight());
                pg.dispose();
                ImageIO.write(panel, "png", dir.resolve("app-release-entry.png").toFile());
                // 上排特寫
                BufferedImage top = panel.getSubimage(0, 0, panel.getWidth(), Math.min(60, panel.getHeight()));
                ImageIO.write(top, "png", dir.resolve("app-release-button-bar.png").toFile());
                q.dispose();
                p.dispose();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        assertTrue(Files.isRegularFile(dir.resolve("app-three-stages.png")));
    }

    private static void placeAll(AquariumPanel p, double[][] fractions) {
        AquariumSim sim = p.simForTests();
        List<AquariumSim.Swimmer> list = sim.swimmers();
        for (int i = 0; i < list.size() && i < fractions.length; i++) {
            AquariumSim.Swimmer s = list.get(i);
            s.x = fractions[i][0] * sim.width();
            s.y = fractions[i][1] * sim.height();
            if (s.creature.bottomDweller() && !s.creature.dead()) {
                s.y = sim.floor();
            }
            s.dir = 1;
        }
    }

    private static void writeStageCompare(Path dest) throws Exception {
        String[] looks = {"pale", null, "dark"};
        double[] scales = {0.62, 1.0, 1.08};
        String[] kinds = {"clown", "tang", "angelfish", "puffer"};
        int zoom = 8;
        BufferedImage out = new BufferedImage(3 * 20 * zoom + 40, kinds.length * 18 * zoom + 20, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new Color(0x14507A));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        for (int r = 0; r < kinds.length; r++) {
            for (int c = 0; c < 3; c++) {
                BufferedImage img = AquariumSprites.sprite(kinds[r], 0, 1, looks[c]);
                int w = (int) Math.round(img.getWidth() * scales[c] * zoom);
                int h = (int) Math.round(img.getHeight() * scales[c] * zoom);
                int cx = 20 + c * 20 * zoom + 10 * zoom;
                int cy = 10 + r * 18 * zoom + 9 * zoom;
                g.drawImage(img, cx - w / 2, cy - h / 2, w, h, null);
                if (c == 2) {
                    int d = 1;
                    int hx = cx + (w / 2) - zoom;
                    int hy = cy + (int) Math.round(h * 0.12);
                    g.setColor(AquariumArt.WHISKER);
                    g.fillRect(hx, hy, 2 * zoom, zoom);
                    g.fillRect(hx + zoom, hy + 2 * zoom, 2 * zoom, zoom);
                }
            }
        }
        g.dispose();
        ImageIO.write(out, "png", dest.toFile());
    }

    private static void writeBonesCloseup(AquariumPanel p, Path dest) throws Exception {
        AquariumSim sim = p.simForTests();
        int x0 = 0;
        int x1 = sim.width();
        BufferedImage full = new BufferedImage(sim.width(), sim.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = full.createGraphics();
        AquariumArt.paint(g, sim, AquariumState.demo(), sim.clock());
        g.dispose();
        int y0 = Math.max(0, sim.floor() - 10);
        int h = Math.min(sim.height() - y0, 24);
        BufferedImage strip = full.getSubimage(x0, y0, x1 - x0, h);
        int zoom = 4;
        BufferedImage big = new BufferedImage(strip.getWidth() * zoom, strip.getHeight() * zoom, BufferedImage.TYPE_INT_RGB);
        Graphics2D bg = big.createGraphics();
        bg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        bg.drawImage(strip, 0, 0, big.getWidth(), big.getHeight(), null);
        bg.dispose();
        ImageIO.write(big, "png", dest.toFile());
    }

    private static BufferedImage paintPanel(AquariumPanel p) {
        int w = Math.max(1, p.getWidth());
        int h = Math.max(1, p.getHeight());
        p.validate();
        p.doLayout();
        p.fitCanvas();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        p.paint(img.getGraphics());
        return img;
    }

    static Path shotDir() {
        Path dest = Paths.get("/workspace/batch3/shots/1440");
        try {
            Files.createDirectories(dest);
            return dest;
        } catch (Exception e) {
            return Paths.get("target", "shots-1440");
        }
    }
}
