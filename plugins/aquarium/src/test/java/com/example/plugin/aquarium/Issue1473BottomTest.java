package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1473 寄居蟹、會爬玻璃的蘋果螺、缸壁青苔與刷青苔。 */
public class Issue1473BottomTest {

    private static AquariumState.Creature fish(String id, String species) {
        return new AquariumState.Creature(id, species, "adult", 0.4, false, false, 7,
                System.currentTimeMillis() - 3_600_000L, 90, null, 0L);
    }

    private static AquariumSim simWith(String... species) {
        AquariumSim sim = new AquariumSim(42);
        List<AquariumState.Creature> list = new ArrayList<>();
        for (int i = 0; i < species.length; i++) {
            list.add(fish("f" + i, species[i]));
        }
        sim.sync(new AquariumState(list, true, 14, 92));
        return sim;
    }

    private static void run(AquariumSim sim, double seconds) {
        for (double t = 0; t < seconds; t += 0.1) {
            sim.step(0.1);
        }
    }

    /** 把潛水艇停到遠處，免得剛好開過罐子把寄居蟹嚇回去。 */
    private static void parkSub(AquariumSim sim) {
        sim.sub().x = sim.width() - 10;
        sim.sub().y = 12;
    }

    @Test
    public void hermitPeeksThenComesOutForNearbyFoodAndEatsIt() {
        AquariumSim sim = simWith();
        sim.step(0.1);
        AquariumCritters c = sim.critters();
        assertEquals(AquariumCritters.HermitMode.PEEK, c.hermitMode);
        double[] home = AquariumCritters.home(sim);
        parkSub(sim);
        sim.dropFood(home[0] + 10, sim.floor() - 1);
        boolean claimed = false;
        for (int i = 0; i < 200 && c.hermitMeals == 0; i++) {
            parkSub(sim);
            sim.step(0.1);
            claimed |= !sim.food().isEmpty() && sim.food().get(0).hermitClaim;
        }
        assertTrue("夾定飼料時，魚不搶", claimed);
        assertEquals(1, c.hermitMeals);
        assertTrue(sim.food().isEmpty());
        for (int i = 0; i < 100 && c.hermitMode != AquariumCritters.HermitMode.PEEK; i++) {
            parkSub(sim);
            sim.step(0.1);
        }
        assertEquals("吃完回罐子探頭", AquariumCritters.HermitMode.PEEK, c.hermitMode);
    }

    @Test
    public void farFoodDoesNotLureTheHermit() {
        AquariumSim sim = simWith();
        sim.step(0.1);
        double[] home = AquariumCritters.home(sim);
        double far = home[0] > sim.width() / 2.0 ? 4 : sim.width() - 4;
        parkSub(sim);
        sim.dropFood(far, sim.floor() - 1);
        for (int i = 0; i < 30; i++) {
            parkSub(sim);
            sim.step(0.1);
        }
        assertEquals(AquariumCritters.HermitMode.PEEK, sim.critters().hermitMode);
    }

    @Test
    public void claimedFoodIsSkippedByFish() {
        AquariumSim.Food f = new AquariumSim.Food();
        f.type = AquariumSim.FLAKE;
        assertTrue(AquariumSim.canEat(fish("a", "clownfish"), f));
        f.hermitClaim = true;
        assertFalse(AquariumSim.canEat(fish("a", "clownfish"), f));
    }

    @Test
    public void clickOrSubScaresHermitBackIntoThePot() {
        AquariumSim sim = simWith();
        sim.step(0.1);
        AquariumCritters c = sim.critters();
        double[] home = AquariumCritters.home(sim);
        assertTrue("探頭的眼睛點得到", c.hitHermit(sim, home[0], home[4]));
        c.scareHermit();
        assertEquals(AquariumCritters.HermitMode.HIDE, c.hermitMode);
        assertFalse("縮進去就點不到", c.hitHermit(sim, home[0], home[4]));
        parkSub(sim);
        sim.dropFood(home[0] + 8, sim.floor() - 1);
        run(sim, 2);
        assertEquals("躲著時不理飼料", AquariumCritters.HermitMode.HIDE, c.hermitMode);
        for (int i = 0; i < 40 && c.hermitMode == AquariumCritters.HermitMode.HIDE; i++) {
            parkSub(sim);
            sim.step(0.1);
        }
        assertTrue(c.hermitMode != AquariumCritters.HermitMode.HIDE);
        // 潛水艇開到罐子旁邊 → 再嚇一次
        sim.sub().x = home[0];
        sim.sub().y = sim.floor() - 6;
        sim.step(0.1);
        assertTrue(c.hermitMode == AquariumCritters.HermitMode.HIDE || c.hermitMode == AquariumCritters.HermitMode.FLEE);
        assertTrue(c.hermitHide > 3);
    }

    @Test
    public void otherSubmarinesAndTorpedoesAlsoScareTheHermit() {
        AquariumSim sim = simWith();
        sim.step(0.1);
        AquariumCritters c = sim.critters();
        double[] home = AquariumCritters.home(sim);
        parkSub(sim);
        sim.step(0.1);
        assertEquals(AquariumCritters.HermitMode.PEEK, c.hermitMode);
        // 同缸別人的潛水艇開到罐子旁
        List<AquariumSubSync.Remote> list = new ArrayList<>();
        list.add(new AquariumSubSync.Remote("r1", 1, "2 號艇", new AquariumSubSync.Norm(
                home[0] / sim.width(), (sim.floor() - 6) / (double) sim.height(), 0, 0, -1)));
        sim.syncRemoteSubs(list);
        parkSub(sim);
        sim.step(0.1);
        assertEquals("別人的艇靠近也縮回去", AquariumCritters.HermitMode.HIDE, c.hermitMode);
        // 艇走了、躲完再探頭；這次換魚雷飛過來
        sim.syncRemoteSubs(new ArrayList<>());
        for (int i = 0; i < 60 && c.hermitMode == AquariumCritters.HermitMode.HIDE; i++) {
            parkSub(sim);
            sim.step(0.1);
        }
        assertEquals(AquariumCritters.HermitMode.PEEK, c.hermitMode);
        sim.launchTorpedo(home[0] + 6, sim.floor() - 4, -1, null);
        parkSub(sim);
        sim.step(0.05);
        assertEquals("魚雷飛近也縮回去", AquariumCritters.HermitMode.HIDE, c.hermitMode);
    }

    @Test
    public void algaeGrowsSlowlyAndCapsAtFour() {
        AquariumSim sim = simWith();
        run(sim, 27);
        assertEquals(0, sim.algae().size());
        run(sim, 2);
        assertTrue(sim.algae().size() >= 1);
        // 蘋果螺會啃，這裡多放幾塊確認上限
        for (int i = 0; i < 10; i++) {
            sim.spawnAlgae();
        }
        assertEquals(AquariumSim.MAX_ALGAE, sim.algae().size());
        for (AquariumSim.Algae a : sim.algae()) {
            assertTrue(a.x >= 2 && a.x <= sim.width() - 3);
            assertTrue(a.y > AquariumBackdrop.SURFACE && a.y < sim.height());
        }
    }

    @Test
    public void scrubbingAlgaeMakesBubblesHeartsAndHappyFish() {
        AquariumSim sim = simWith("clownfish");
        sim.step(0.1);
        AquariumSim.Algae a = sim.spawnAlgae();
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        s.x = a.x + 8;
        s.y = a.y;
        assertNotNull(sim.algaeAt(a.x + 3, a.y + 2));
        assertNull(sim.algaeAt(a.x + 30, a.y + 30));
        int bubbles = sim.bubbles().size();
        assertTrue(sim.scrubAlgae(a));
        assertFalse(sim.algae().contains(a));
        assertTrue(sim.bubbles().size() >= bubbles + 6);
        assertTrue(sim.hearts().size() >= 6);
        assertTrue(s.happy > 0);
        assertFalse("刷過的不能再刷", sim.scrubAlgae(a));
    }

    @Test
    public void remoteScrubCleansTheNearestLocalAlgae() {
        AquariumSim sim = simWith("clownfish");
        sim.step(0.1);
        AquariumSim.Algae a = sim.spawnAlgae();
        sim.remoteScrub(a.x + 20, a.y + 10);
        assertFalse("別人刷苔時，本機附近那塊也刷掉", sim.algae().contains(a));
        assertTrue(sim.hearts().size() >= 6);
        AquariumSim.Algae b = sim.spawnAlgae();
        b.x = 6;
        b.y = 40;
        sim.remoteScrub(sim.width() - 6, sim.floor() - 4);
        assertTrue("太遠的不動", sim.algae().contains(b));
    }

    @Test
    public void ambientSnailClimbsTheGlassToEatAlgae() {
        AquariumSim sim = simWith("clownfish");
        sim.step(0.1);
        AquariumCritters c = sim.critters();
        assertFalse(sim.hasSnailCreature());
        double startX = c.snailX;
        AquariumSim.Algae a = sim.spawnAlgae();
        a.x = 6;
        a.y = sim.floor() - 30;
        assertNotNull("爬得到", AquariumCritters.reachable(sim, a));
        boolean wall = false;
        for (int i = 0; i < 4000 && c.snailCleaned == 0; i++) {
            sim.step(0.1);
            wall |= c.snailOnWall;
        }
        assertTrue("爬上玻璃", wall);
        assertEquals(1, c.snailCleaned);
        assertFalse(sim.algae().contains(a));
        assertTrue(Math.abs(c.snailX - startX) > 1 || c.snailOnWall);
    }

    @Test
    public void snailEatsSettledLeftovers() {
        AquariumSim sim = simWith();
        sim.step(0.1);
        AquariumCritters c = sim.critters();
        double[] home = AquariumCritters.home(sim);
        double away = home[0] > c.snailX ? -1 : 1;
        double x = c.snailX + away * 30;
        if (x < 6 || x > sim.width() - 6) {
            x = c.snailX - away * 30;
        }
        assertTrue("離罐子夠遠，寄居蟹不會搶", Math.abs(x - home[0]) > AquariumCritters.lureRadius(sim));
        sim.dropFood(x, sim.floor() - 1);
        for (int i = 0; i < 3000 && c.snailMeals == 0; i++) {
            sim.step(0.1);
        }
        assertEquals(1, c.snailMeals);
    }

    @Test
    public void noAmbientSnailWhenTankAlreadyHasOne() {
        AquariumSim sim = simWith("snail");
        sim.step(0.1);
        assertTrue(sim.hasSnailCreature());
        double x = sim.critters().snailX;
        run(sim, 20);
        assertEquals(x, sim.critters().snailX, 1e-9);
    }

    @Test
    public void wallSpriteIsRotated() {
        AquariumSprites.ensureLoaded();
        BufferedImage src = AquariumSprites.sprite("snail", 0, 1);
        BufferedImage wall = AquariumCrittersArt.wallSprite(0, -1, true);
        assertNotNull(wall);
        assertEquals(src.getWidth(), wall.getHeight());
        assertEquals(src.getHeight(), wall.getWidth());
    }

    @Test
    public void panelScrubSendsEventAndHermitTapIsHandled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(640, 400, null);
            p.advance(0.1);
            AquariumSim sim = p.simForTests();
            List<String> sent = new ArrayList<>();
            p.setInteractionProbeForTests(sent::add);
            AquariumSim.Algae a = sim.spawnAlgae();
            assertEquals("青苔：點一下刷掉", p.critterTip(a.x, a.y));
            assertTrue(p.tapCritter(a.x, a.y));
            assertEquals(1, sent.size());
            assertTrue(sent.get(0).startsWith("scrub "));
            double[] home = AquariumCritters.home(sim);
            assertTrue(p.critterTip(home[0], home[4]).startsWith("寄居蟹"));
            assertTrue(p.tapCritter(home[0], home[4]));
            assertEquals(AquariumCritters.HermitMode.HIDE, sim.critters().hermitMode);
            assertFalse(p.tapCritter(sim.width() / 2.0, 30));
            assertEquals("點寄居蟹不送事件", 1, sent.size());
            p.dispose();
        });
    }

    private static BufferedImage render(AquariumSim sim, AquariumState st) {
        BufferedImage img = new BufferedImage(sim.width(), sim.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        AquariumArt.paint(g, sim, st, 3.0);
        g.dispose();
        return img;
    }

    private static BufferedImage zoom(BufferedImage src, int x, int y, int w, int h, int k) {
        x = Math.max(0, Math.min(src.getWidth() - w, x));
        y = Math.max(0, Math.min(src.getHeight() - h, y));
        BufferedImage out = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(src.getSubimage(x, y, w, h), 0, 0, w * k, h * k, null);
        g.dispose();
        return out;
    }

    @Test
    public void writesScreenshots() throws Exception {
        Path dir = AqShots.dir("1473");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            List<AquariumState.Creature> list = new ArrayList<>();
            for (String sp : new String[] {"clown", "tetra", "angelfish", "tang"}) {
                list.add(fish("s-" + sp, sp));
            }
            p.applyStateForTests(new AquariumState(list, true, 14, 92));
            p.advance(0.1);
            AquariumSim sim = p.simForTests();
            AquariumCritters c = sim.critters();
            double[] home = AquariumCritters.home(sim);
            sim.sub().x = sim.width() - 12;
            sim.sub().y = 14;
            // 1) 整缸：青苔、探頭的寄居蟹、地上的蘋果螺
            for (int i = 0; i < 4; i++) {
                sim.spawnAlgae();
            }
            for (int i = 0; i < 4; i++) {
                p.advance(0.1);
            }
            BufferedImage full = AqShots.paintPanel(p);
            AqShots.write(dir, "tank-overview.png", full);
            AquariumState st = new AquariumState(list, true, 14, 92);
            AqShots.write(dir, "hermit-peek-zoom.png", zoom(render(sim, st),
                    (int) home[0] - 30, (int) home[4] - 22, 64, 36, 6));
            // 2) 飼料落在罐子附近 → 寄居蟹出來夾
            sim.dropFood(home[0] + 12, sim.floor() - 1);
            for (int i = 0; i < 120 && c.hermitMode != AquariumCritters.HermitMode.EAT; i++) {
                sim.sub().x = sim.width() - 12;
                sim.sub().y = 14;
                p.advance(0.1);
            }
            AqShots.write(dir, "hermit-out-eating.png", zoom(render(sim, st),
                    (int) home[0] - 30, (int) home[4] - 22, 64, 36, 6));
            // 3) 蘋果螺爬在左邊玻璃上、旁邊一塊青苔
            c.snailOnWall = true;
            c.snailSide = -1;
            c.snailX = AquariumCritters.wallX(sim, -1);
            c.snailY = sim.floor() - 22;
            c.snailUp = true;
            AquariumSim.Algae near = sim.algae().isEmpty() ? sim.spawnAlgae() : sim.algae().get(0);
            near.x = 7;
            near.y = sim.floor() - 34;
            AqShots.write(dir, "snail-on-glass.png", zoom(render(sim, st), 0, sim.floor() - 48, 60, 56, 6));
            // 4) 刷掉青苔：冒泡、冒愛心
            AquariumSim.Algae scrub = sim.algae().get(sim.algae().size() - 1);
            double sx = scrub.x;
            double sy = scrub.y;
            p.tapCritter(sx, sy);
            p.advance(0.15);
            AqShots.write(dir, "scrub-hearts.png", zoom(render(sim, st), (int) sx - 30, (int) sy - 26, 64, 40, 6));
            p.dispose();
        });
    }
}
