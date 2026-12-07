package com.example.plugin.aquarium;

import com.google.gson.JsonObject;
import org.junit.Test;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1516 2D 動態景深：魚與潛水艇的連續深度 z、縮放／霧化／減速／上移、遮擋分層、點擊與魚雷判定、深度同步。 */
public class Issue1516DynamicDepthTest {

    private static String creature(String id, String species, int seed) {
        return "{\"id\":\"" + id + "\",\"species\":\"" + species + "\",\"stage\":\"adult\",\"age\":0.4,"
                + "\"shiny\":false,\"visitor\":false,\"variantSeed\":" + seed + "}";
    }

    private static AquariumState state(String... creatures) {
        return AquariumState.parse("{\"success\":true,\"now\":1,\"cap\":14,\"count\":" + creatures.length
                + ",\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":[" + String.join(",", creatures)
                + "],\"species\":[]}");
    }

    private static AquariumSim sim(AquariumState st) {
        AquariumSim sim = new AquariumSim(3);
        sim.resize(320, 180);
        sim.sync(st);
        sim.step(0.01);
        return sim;
    }

    @Test
    public void depthMathScalesFogsAndBands() {
        assertEquals(1.0, AquariumZ.scale(0), 1e-9);
        assertEquals(AquariumZ.MIN_SCALE, AquariumZ.scale(1), 1e-9);
        assertEquals("超出範圍夾住", AquariumZ.MIN_SCALE, AquariumZ.scale(3), 1e-9);
        assertEquals(1.0, AquariumZ.scale(Double.NaN), 1e-9);
        assertEquals(0, AquariumZ.fogStep(0, false));
        assertEquals(AquariumZ.FOG_STEPS, AquariumZ.fogStep(1, false));
        assertEquals(0.0, AquariumZ.fogAmount(0), 1e-9);
        assertEquals(AquariumZ.FOG_MAX, AquariumZ.fogAmount(AquariumZ.FOG_STEPS), 1e-9);
        // 省電：霧只分三階，不做漸變
        java.util.Set<Integer> reduced = new java.util.HashSet<>();
        java.util.Set<Integer> full = new java.util.HashSet<>();
        for (int i = 0; i <= 100; i++) {
            reduced.add(AquariumZ.fogStep(i / 100.0, true));
            full.add(AquariumZ.fogStep(i / 100.0, false));
        }
        assertEquals(3, reduced.size());
        assertEquals(AquariumZ.FOG_STEPS + 1, full.size());
        assertEquals(0, AquariumZ.band(0.1));
        assertEquals(1, AquariumZ.band(0.45));
        assertEquals(2, AquariumZ.band(0.9));
        assertTrue(AquariumZ.sameLane(0.2, 0.4));
        assertFalse(AquariumZ.sameLane(0.1, 0.9));
        assertTrue("遠端魚雷不知道深度就不擋", AquariumZ.sameLane(Double.NaN, 0.9));
        assertEquals(0.0, AquariumZ.lift(0, 6, 150), 1e-9);
        assertTrue(AquariumZ.lift(1, 6, 150) > 20);
        assertEquals("不轉身時不壓扁", 1.0, AquariumZ.turnSquash(0, 0.2, false), 1e-9);
        assertTrue(AquariumZ.turnSquash(0.2, 0.2, false) < 0.7);
        assertEquals("省電不轉身", 1.0, AquariumZ.turnSquash(0.2, 0.2, true), 1e-9);
    }

    @Test
    public void initialDepthFollowsTheOldLevels() {
        for (int seed = 0; seed < 200; seed++) {
            double z = AquariumZ.initialZ(seed);
            int lv = AquariumShade.depthLevelOf(seed);
            assertTrue(z >= 0 && z <= 1);
            assertEquals("舊的近／中／遠等級當初始深度", lv, AquariumZ.band(z));
        }
    }

    @Test
    public void fishDriftDeepAndComeBackOverTime() {
        AquariumSim sim = sim(state(creature("a", "clown", 1), creature("b", "tang", 2), creature("c", "puffer", 3),
                creature("d", "angelfish", 4)));
        double minZ = 1;
        double maxZ = 0;
        boolean wentDeepThenBack = false;
        boolean[] seenDeep = new boolean[4];
        for (int i = 0; i < 20 * 240; i++) {
            sim.step(0.05);
            for (int k = 0; k < sim.swimmers().size(); k++) {
                AquariumSim.Swimmer s = sim.swimmers().get(k);
                assertTrue(s.z >= 0 && s.z <= 1);
                minZ = Math.min(minZ, s.z);
                maxZ = Math.max(maxZ, s.z);
                if (s.z > 0.7) {
                    seenDeep[k] = true;
                }
                if (seenDeep[k] && s.z < 0.2) {
                    wentDeepThenBack = true;
                }
                assertTrue("越深游動範圍越往上收", s.y <= sim.swimBottom(s.z) + 0.5);
            }
        }
        assertTrue(maxZ > 0.7);
        assertTrue(minZ < 0.2);
        assertTrue("有魚游到深處後又游回前面", wentDeepThenBack);
    }

    @Test
    public void depthChangesAreSmooth() {
        AquariumSim sim = sim(state(creature("a", "clown", 1)));
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        double prev = s.z;
        for (int i = 0; i < 2000; i++) {
            sim.step(0.05);
            assertTrue("每格變化不超過速率上限", Math.abs(s.z - prev) <= AquariumZ.FOOD_RATE * 0.05 + 1e-9);
            prev = s.z;
        }
    }

    @Test
    public void deepFishSwimSlowerSideways() {
        AquariumSim front = sim(state(creature("a", "clown", 1)));
        AquariumSim deep = sim(state(creature("a", "clown", 1)));
        double[] speeds = new double[2];
        AquariumSim[] sims = {front, deep};
        for (int k = 0; k < 2; k++) {
            AquariumSim.Swimmer s = sims[k].swimmers().get(0);
            double sum = 0;
            for (int i = 0; i < 400; i++) {
                s.z = k == 0 ? 0 : 1;
                s.zTarget = s.z;
                s.zRethink = 99;
                sims[k].step(0.05);
                sum += Math.abs(s.vx);
            }
            speeds[k] = sum / 400;
        }
        assertTrue("深處水平速度較慢：" + speeds[0] + " vs " + speeds[1], speeds[1] < speeds[0] * 0.8);
    }

    @Test
    public void bottomDwellersStayInFront() {
        AquariumSim sim = sim(state(creature("a", "crab", 5), creature("b", "snail", 9)));
        for (int i = 0; i < 400; i++) {
            sim.step(0.05);
        }
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            assertEquals(0.0, s.z, 1e-9);
        }
    }

    @Test
    public void clickAndHoverUseTheScaledSize() {
        AquariumSim sim = sim(state(creature("a", "clown", 1)));
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        s.x = 100;
        s.y = 60;
        s.z = 1;
        double r = AquariumSim.POKE_HIT_RADIUS;
        assertSame("縮小後仍點得到身上", s, sim.pokeTarget(100 + r * AquariumZ.MIN_SCALE * 0.8, 60));
        assertNull("深處的魚比較小，原本邊緣點不到", sim.pokeTarget(100 + r * 0.9, 60));
        s.z = 0;
        assertSame(s, sim.pokeTarget(100 + r * 0.9, 60));
        assertSame(s, sim.swimmerAt(108, 60, 12));
        s.z = 1;
        assertNull(sim.swimmerAt(108, 60, 12));
    }

    @Test
    public void overlappingFishPreferTheFrontOne() {
        AquariumSim sim = sim(state(creature("a", "clown", 1), creature("b", "tang", 2)));
        AquariumSim.Swimmer deep = sim.swimmers().get(0);
        AquariumSim.Swimmer front = sim.swimmers().get(1);
        deep.x = 100;
        deep.y = 60;
        deep.z = 0.9;
        front.x = 101;
        front.y = 60;
        front.z = 0.05;
        assertSame(front, sim.pokeTarget(100, 60));
        assertSame(front, sim.swimmerAt(100, 60, 12));
    }

    @Test
    public void torpedoesOnlyHitFishAtASimilarDepth() {
        AquariumSim sim = sim(state(creature("a", "clown", 7)));
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        fish.x = 150;
        fish.y = 70;
        AquariumTorpedo t = sim.launchTorpedo(130, 70, 1, null);
        t.z = 0.05;
        for (int i = 0; i < 10; i++) {
            fish.z = 0.95;
            fish.zTarget = 0.95;
            fish.x = 150;
            fish.y = 70;
            sim.step(0.05);
        }
        assertEquals("深度差太多：魚雷從前面飛過去", 0, sim.torpedoFishHits);
        sim.torpedoes().clear();
        AquariumTorpedo t2 = sim.launchTorpedo(130, 70, 1, null);
        t2.z = 0.9;
        for (int i = 0; i < 10 && sim.torpedoFishHits == 0; i++) {
            fish.z = 0.95;
            fish.x = 150;
            fish.y = 70;
            sim.step(0.05);
        }
        assertEquals(1, sim.torpedoFishHits);
    }

    @Test
    public void fishComeForwardToEat() {
        AquariumSim sim = sim(state(creature("a", "clown", 1)));
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        s.z = 1;
        s.zTarget = 1;
        s.x = 80;
        s.y = 40;
        sim.dropFood(80, 40);
        boolean ateWhileDeep = false;
        for (int i = 0; i < 400 && sim.eaten() == 0; i++) {
            sim.step(0.05);
            if (sim.eaten() > 0 && s.z > AquariumZ.EAT_Z) {
                ateWhileDeep = true;
            }
        }
        assertEquals("游到前面吃到飼料", 1, sim.eaten());
        assertFalse(ateWhileDeep);
        assertTrue(s.z <= AquariumZ.EAT_Z);
    }

    @Test
    public void subDivesWithQAndEAndShrinks() {
        AquariumSim sim = sim(state());
        AquariumSubmarine sub = sim.sub();
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        double z0 = sub.z;
        sim.subInput().deeper = true;
        assertTrue("Q／E 也算駕駛輸入", sim.subInput().active());
        for (int i = 0; i < 40; i++) {
            sim.step(0.05);
        }
        assertTrue("E 往深處潛", sub.z > z0 + 0.5);
        assertTrue(sub.z <= 1);
        double cx = sub.x;
        double cy = sub.y;
        assertTrue(sub.hit(cx, cy, 0));
        assertFalse("深處艇身變小，原本的艇尾點不到", sub.hit(cx + AquariumSubmarine.W / 2 - 0.5, cy, 0));
        sim.subInput().deeper = false;
        sim.subInput().shallower = true;
        for (int i = 0; i < 60; i++) {
            sim.step(0.05);
        }
        assertTrue("Q 往前浮", sub.z < 0.1);
        sim.subInput().clear();
        assertFalse(sim.subInput().shallower);
    }

    @Test
    public void torpedoKeepsTheShootersDepth() {
        AquariumSim sim = sim(state());
        AquariumSubmarine sub = sim.sub();
        sim.step(0.05);
        sub.z = 0.8;
        AquariumTorpedo t = sim.fireFrom(sub);
        assertNotNull(t);
        assertEquals(0.8, t.z, 1e-9);
    }

    @Test
    public void depthIsSentAndReadFromTheServer() {
        AtomicLong clock = new AtomicLong(9_000_000);
        List<JsonObject> sent = new ArrayList<>();
        AquariumSubSync sync = new AquariumSubSync(clock::get, (a, p) -> sent.add(p), null);
        long now = clock.get();
        String snap = "{\"role\":\"me\",\"seq\":3,\"hasPose\":true,\"nx\":0.5,\"u\":0.5,\"vx\":0,\"vy\":0,\"dir\":1,\"z\":0.4,"
                + "\"at\":" + now + ",\"releasedAt\":0,\"now\":" + now + ",\"idleMs\":25000,\"max\":4,\"subs\":["
                + "{\"id\":\"aa1\",\"slot\":0,\"label\":\"1 號艇\",\"mine\":true,\"hasPose\":true,\"nx\":0.5,\"u\":0.5,\"vx\":0,\"vy\":0,\"dir\":1,\"z\":0.4,\"at\":" + now + "},"
                + "{\"id\":\"bb2\",\"slot\":1,\"label\":\"2 號艇\",\"mine\":false,\"hasPose\":true,\"nx\":0.2,\"u\":0.3,\"vx\":0,\"vy\":0,\"dir\":-1,\"z\":0.85,\"at\":" + now + "},"
                + "{\"id\":\"cc3\",\"slot\":2,\"label\":\"3 號艇\",\"mine\":false,\"hasPose\":true,\"nx\":0.7,\"u\":0.3,\"vx\":0,\"vy\":0,\"dir\":1,\"at\":" + now + "}"
                + "]}";
        assertTrue(sync.applySnapshot(AquariumSubSync.parse(snap)));
        List<AquariumSubSync.Remote> others = sync.others();
        assertEquals(2, others.size());
        assertEquals(0.85, others.get(0).pose.z, 1e-9);
        assertEquals("舊版沒送 z 當作 0", 0.0, others.get(1).pose.z, 1e-9);
        AquariumSubSync.Norm pose = AquariumSubSync.toNorm(80, 60, 1, 0, 1, 0.66, 320, 6, 157);
        assertEquals(0.66, pose.z, 1e-9);
        sync.frame(clock.get() + 5000, pose, true, true);
        assertFalse(sent.isEmpty());
        assertEquals(0.66, sent.get(sent.size() - 1).get("z").getAsDouble(), 1e-9);
        assertEquals("舊的五參數建構子深度為 0", 0.0, new AquariumSubSync.Norm(0.1, 0.1, 0, 0, 1).z, 1e-9);
    }

    @Test
    public void remoteSubsFollowTheSyncedDepth() {
        AquariumSim sim = sim(state());
        List<AquariumSubSync.Remote> list = new ArrayList<>();
        list.add(new AquariumSubSync.Remote("aaa111", 1, "2 號艇", new AquariumSubSync.Norm(0.6, 0.4, 0, 0, -1, 0.9)));
        sim.syncRemoteSubs(list);
        for (int i = 0; i < 30; i++) {
            sim.step(0.05);
        }
        AquariumSubmarine m = sim.remoteSubs().iterator().next();
        assertEquals("兩人同連看得到對方深度", 0.9, m.z, 0.02);
    }

    @Test
    public void foggedSpritesAreCachedAndDiffer() {
        BufferedImage near = AquariumSprites.creatureAtFog("clown", 0, 1, null, 0);
        BufferedImage far = AquariumSprites.creatureAtFog("clown", 0, 1, null, AquariumZ.FOG_STEPS);
        assertNotNull(near);
        assertNotNull(far);
        assertNotSame(near, far);
        assertSame("有快取", far, AquariumSprites.creatureAtFog("clown", 0, 1, null, AquariumZ.FOG_STEPS));
        BufferedImage sub0 = AquariumZ.subSprite(0, 1, -1, 0);
        BufferedImage sub8 = AquariumZ.subSprite(0, 1, -1, AquariumZ.FOG_STEPS);
        assertNotSame(sub0, sub8);
        assertSame(sub8, AquariumZ.subSprite(0, 1, -1, AquariumZ.FOG_STEPS));
    }

    /** 深處的魚會被擺飾／水草擋住：同一位置，深的那隻畫出來的像素比前面那隻少（被遮住、而且變小）。 */
    @Test
    public void deepFishDrawBehindSceneryAndAreSmaller() {
        AquariumSim sim = sim(state(creature("a", "clown", 1)));
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        AquariumSim empty = sim(state());
        int[] diff = new int[2];
        for (int k = 0; k < 2; k++) {
            double z = k == 0 ? 0 : 1;
            for (AquariumSim m : new AquariumSim[] {sim, empty}) {
                m.sub().x = -100;
            }
            s.z = z;
            s.vz = 0;
            BufferedImage with = render(sim, s, z);
            BufferedImage without = render(empty, null, z);
            diff[k] = countDiff(with, without);
        }
        assertTrue("前面的魚看得到", diff[0] > 20);
        assertTrue("深處的魚畫出來比較少：" + diff[0] + " vs " + diff[1], diff[1] < diff[0] * 0.75);
    }

    private static BufferedImage render(AquariumSim sim, AquariumSim.Swimmer s, double z) {
        if (s != null) {
            s.x = 160;
            s.y = sim.swimBottom(z) - 10;
            s.dir = 1;
        }
        BufferedImage img = new BufferedImage(sim.width(), sim.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            AquariumArt.paint(g, sim, state(), 0);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static int countDiff(BufferedImage a, BufferedImage b) {
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 截圖：只有帶 -Daq.shots 時才寫檔。正常與省電各一張、一隻魚游向深處再游回來的連續格。 */
    @Test
    public void shots() {
        Path dir = AqShots.dir("1516");
        if (dir == null) {
            return;
        }
        AquariumState st = state(creature("a", "clown", 1), creature("b", "tang", 2), creature("c", "puffer", 3),
                creature("d", "angelfish", 4), creature("e", "tetra", 5), creature("f", "tetra", 6),
                creature("g", "seahorse", 8), creature("h", "crab", 5));
        AquariumSim sim = new AquariumSim(5);
        sim.resize(320, 180);
        sim.sync(st);
        for (int i = 0; i < 200; i++) {
            sim.step(0.05);
        }
        AquariumDepth depth = new AquariumDepth(320, 180);
        for (boolean reduced : new boolean[] {false, true}) {
            depth.setReduced(reduced);
            AqShots.write(dir, reduced ? "tank-lowpower.png" : "tank.png", upscale(paint(sim, st, depth, 10)));
        }
        depth.setReduced(false);
        // 連續格：clown 從前面游到最深、再游回前面
        AquariumSim.Swimmer hero = sim.swimmers().get(0);
        hero.z = 0;
        hero.zTarget = 1;
        hero.zRethink = 999;
        hero.x = 60;
        hero.tx = 300;
        hero.retarget = 999;
        int frame = 0;
        double time = 10;
        for (int i = 0; i < 260; i++) {
            if (i == 130) {
                hero.zTarget = 0;
                hero.tx = 40;
                hero.retarget = 999;
            }
            hero.zRethink = 999;
            // 貼著水草與擺飾的高度游，才看得出深處被擋住
            hero.ty = sim.swimBottom(hero.z) - 6;
            sim.step(0.05);
            time += 0.05;
            if (i % 13 == 0) {
                AqShots.write(dir, String.format("seq-%02d-z%.2f-x%d-y%d.png", frame++, hero.z, (int) hero.x, (int) hero.y),
                        upscale(paint(sim, st, depth, time)));
            }
        }
        // 遮擋：同一個位置（陶罐前、左邊水草間），z 前／中／深各一張（不推模擬）
        int[][] spots = {{272, 142}, {40, 118}};
        for (int k = 0; k < spots.length; k++) {
            for (double z : new double[] {0.05, 0.45, 0.95}) {
                hero.x = spots[k][0];
                hero.y = spots[k][1];
                hero.z = z;
                hero.vz = 0;
                hero.dir = 1;
                AqShots.write(dir, String.format("occl-%d-z%.2f.png", k, z), upscale(paint(sim, st, depth, time)));
            }
        }
        // 潛水艇：前面與深處
        sim.setSubMode(AquariumSubmarine.Mode.DRIVE, null);
        sim.sub().x = 200;
        sim.sub().y = 70;
        sim.sub().z = 0.9;
        sim.step(0.01);
        AqShots.write(dir, "sub-deep.png", upscale(paint(sim, st, depth, time)));
    }

    private static BufferedImage paint(AquariumSim sim, AquariumState st, AquariumDepth depth, double time) {
        BufferedImage img = new BufferedImage(sim.width(), sim.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            AquariumArt.paint(g, sim, st, time, null, depth);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static BufferedImage upscale(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth() * 3, src.getHeight() * 3, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, 0, 0, out.getWidth(), out.getHeight(), null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
