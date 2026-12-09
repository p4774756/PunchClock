package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1572 清潔生物：另計數量、狀態列「清潔 n/6」、清道夫爬玻璃啃青苔、螺啃沙地青苔、鼠魚翻沙、螺和米蝦只能放沙地。 */
public class Issue1572CleanerTest {

    private static AquariumState.Creature cr(String id, String species) {
        return new AquariumState.Creature(id, species, "adult", 0.4, false, false, id.hashCode(),
                System.currentTimeMillis() - 3_600_000L, 120, null, 0L);
    }

    static AquariumState tankWithCleaners() {
        List<AquariumState.Creature> l = new ArrayList<>();
        String[] fish = {"tetra", "tetra", "tetra", "clown", "angelfish", "tang", "puffer", "shrimp", "crab", "turtle"};
        for (int i = 0; i < fish.length; i++) {
            l.add(cr("f" + i, fish[i]));
        }
        l.add(cr("k1", "pleco"));
        l.add(cr("k2", "nerite"));
        l.add(cr("k3", "amano"));
        l.add(cr("k4", "cory"));
        return new AquariumState(l, false, 14, 61, 0L, 6);
    }

    @Test
    public void parseCountsCleanersSeparatelyAndOldServerStillWorks() {
        String json = "{\"now\":0,\"cap\":14,\"count\":2,\"water\":{\"clarity\":45,\"clear\":false},"
                + "\"cleaners\":{\"count\":2,\"cap\":6},\"creatures\":["
                + "{\"id\":\"a\",\"species\":\"tetra\"},{\"id\":\"b\",\"species\":\"clown\"},"
                + "{\"id\":\"c\",\"species\":\"pleco\"},{\"id\":\"d\",\"species\":\"nerite\"}]}";
        AquariumState s = AquariumState.parse(json);
        assertEquals(2, s.residentCount());
        assertEquals(2, s.aliveCount());
        assertEquals(2, s.cleanerCount());
        assertEquals(6, s.cleanerCap);
        assertFalse(s.cleanersFull());
        assertEquals("清潔 2/6", AquariumPanel.cleanerText(s));
        assertEquals("清道夫・成魚", s.creatures.get(2).label());
        assertEquals("斑馬螺・成魚", s.creatures.get(3).label());
        assertTrue(s.creatures.get(2).bottomDweller());

        // 舊伺服器沒有 cleaners 欄：用預設上限，不出錯
        AquariumState old = AquariumState.parse("{\"cap\":14,\"creatures\":[{\"id\":\"a\",\"species\":\"tetra\"}]}");
        assertEquals(AquariumState.DEFAULT_CLEANER_CAP, old.cleanerCap);
        assertEquals(0, old.cleanerCount());
    }

    @Test
    public void unknownSpeciesFromNewerServerFallsBackWithoutError() {
        AquariumState s = AquariumState.parse("{\"cap\":14,\"creatures\":[{\"id\":\"a\",\"species\":\"axolotl\"}]}");
        AquariumSim sim = new AquariumSim(1L);
        sim.sync(s);
        for (int i = 0; i < 50; i++) {
            sim.step(0.1);
        }
        assertNotNull(AquariumIcons.speciesImage("axolotl"));
    }

    @Test
    public void cleanerSpritesAndIconsExist() {
        for (String k : new String[] {"pleco", "nerite", "amano", "cory"}) {
            assertNotNull(k, AquariumSprites.sprite(k, 0, 1));
            assertNotNull(k, AquariumSprites.sprite(k, 1, -1));
            BufferedImage up = AquariumSprites.onGlass(AquariumSprites.sprite(k, 0, 1), -1);
            assertEquals(AquariumSprites.sprite(k, 0, 1).getHeight(), up.getWidth());
        }
    }

    @Test
    public void plecoClimbsGlassAndEatsAlgaeAndSnailCleansLowAlgae() {
        AquariumSim sim = new AquariumSim(3L);
        sim.critters().active = false;
        List<AquariumState.Creature> l = new ArrayList<>();
        l.add(cr("k1", "pleco"));
        sim.sync(new AquariumState(l, true, 14, 80, 0L, 6));
        AquariumSim.Swimmer p = sim.swimmers().get(0);
        AquariumSim.Algae wall = new AquariumSim.Algae(6, sim.floor() - 60);
        sim.algae().clear();
        sim.algae().add(wall);
        double maxLift = 0;
        for (int i = 0; i < 1200 && sim.algae().contains(wall); i++) {
            sim.step(0.1);
            maxLift = Math.max(maxLift, p.lift);
            sim.algae().removeIf(a -> a != wall);
        }
        assertFalse("清道夫把玻璃上的青苔啃掉了", sim.algae().contains(wall));
        assertTrue("有爬上玻璃 " + maxLift, maxLift > 40);
        for (int i = 0; i < 300; i++) {
            sim.step(0.1);
            sim.algae().clear();
        }
        assertEquals("吃完會爬回沙地", 0, p.lift, 1e-9);

        AquariumSim sim2 = new AquariumSim(4L);
        sim2.critters().active = false;
        List<AquariumState.Creature> l2 = new ArrayList<>();
        l2.add(cr("k2", "nerite"));
        sim2.sync(new AquariumState(l2, true, 14, 80, 0L, 6));
        AquariumSim.Algae low = new AquariumSim.Algae(sim2.width() / 2.0, sim2.floor() - 8);
        AquariumSim.Algae high = new AquariumSim.Algae(5, sim2.floor() - 70);
        sim2.algae().clear();
        sim2.algae().add(low);
        sim2.algae().add(high);
        for (int i = 0; i < 3000 && sim2.algae().contains(low); i++) {
            sim2.step(0.1);
            sim2.algae().removeIf(a -> a != low && a != high);
        }
        assertFalse("斑馬螺啃掉沙地上方的青苔", sim2.algae().contains(low));
        assertTrue("螺不會爬玻璃去吃高處的", sim2.algae().contains(high));
        assertEquals(0, sim2.swimmers().get(0).lift, 1e-9);
    }

    @Test
    public void corySiftsSandAndCleanersEatAlgaeWafers() {
        AquariumSim sim = new AquariumSim(5L);
        sim.critters().active = false;
        List<AquariumState.Creature> l = new ArrayList<>();
        l.add(cr("k4", "cory"));
        sim.sync(new AquariumState(l, true, 14, 80, 0L, 6));
        for (int i = 0; i < 200; i++) {
            sim.step(0.1);
        }
        assertTrue(sim.corySifts >= 2);
        AquariumSim.Food f = new AquariumSim.Food();
        f.type = AquariumSim.ALGAE;
        for (String k : new String[] {"pleco", "nerite", "amano", "cory"}) {
            assertTrue(k, AquariumSim.canEat(cr("x", k), f));
            assertTrue(k, AquariumSim.isFavoriteFood(cr("x", k), AquariumSim.ALGAE));
        }
    }

    @Test
    public void floorOnlyKindsSnapToSand() {
        assertTrue(AquariumReleaseCoords.floorOnly("nerite"));
        assertTrue(AquariumReleaseCoords.floorOnly("amano"));
        assertFalse(AquariumReleaseCoords.floorOnly("pleco"));
        double[] p = AquariumReleaseCoords.worldFromNorm(0.5, 0.3, 320, 180, 157, 12, "amano");
        assertTrue(p[1] >= 12);
    }

    @Test
    public void statusShowsCleanerCountAndCleanerCapBlocksOnlyCleaners() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(tankWithCleaners());
            assertTrue(p.statusTextForTests(), p.statusTextForTests().contains("清潔 4/6"));
            assertTrue(p.statusTextForTests(), p.statusTextForTests().contains("10/14"));
            assertFalse(p.fullFor("pleco"));
            List<AquariumState.Creature> l = new ArrayList<>(tankWithCleaners().creatures);
            l.add(cr("k5", "pleco"));
            l.add(cr("k6", "cory"));
            p.applyStateForTests(new AquariumState(l, false, 14, 61, 0L, 6));
            assertTrue(p.fullFor("amano"));
            assertFalse(p.fullFor("tetra"));
            p.dispose();
        });
    }

    @Test
    public void writesCleanerScreenshots() throws Exception {
        Path dir = AqShots.dir("1572");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(960, 600, null);
            p.applyStateForTests(tankWithCleaners());
            AquariumSim sim = p.simForTests();
            sim.critters().active = false;
            sim.algae().clear();
            AquariumSim.Algae wall = new AquariumSim.Algae(sim.width() - 7, sim.floor() - 45);
            sim.algae().add(wall);
            for (int i = 0; i < 3000; i++) {
                p.advance(0.1);
                sim.algae().removeIf(a -> a != wall);
                if (sim.swimmers().stream().anyMatch(s -> s.lift > 30)) {
                    break;
                }
            }
            BufferedImage full = AqShots.paintPanel(p);
            AqShots.write(dir, "tank-cleaners.png", full);
            // 每隻清潔生物附近放大 3 倍
            double kx = p.viewForTests().getWidth() / (double) sim.width();
            java.awt.Point origin = SwingUtilities.convertPoint(p.viewForTests(), 0, 0, p);
            BufferedImage sheet = new BufferedImage(4 * 300, 180, BufferedImage.TYPE_INT_RGB);
            Graphics2D sg = sheet.createGraphics();
            int col = 0;
            for (AquariumSim.Swimmer s : sim.swimmers()) {
                if (!s.creature.cleaner() || col >= 4) {
                    continue;
                }
                int cx = origin.x + (int) Math.round(s.x * kx);
                int cy = origin.y + (int) Math.round(s.y * kx);
                int x0 = Math.max(0, Math.min(full.getWidth() - 100, cx - 50));
                int y0 = Math.max(0, Math.min(full.getHeight() - 60, cy - 40));
                sg.drawImage(full.getSubimage(x0, y0, 100, 60), col * 300, 0, 300, 180, null);
                col++;
            }
            sg.dispose();
            AqShots.write(dir, "cleaners-closeup.png", sheet);
            // 四種清潔生物放大圖
            AqShots.write(dir, "cleaner-sprites.png", spriteSheet());
            // 放置預覽：斑馬螺貼著沙地
            p.toggleReleaseModeForTests();
            p.setReleaseGhostForTests(sim.width() * 0.4, sim.height() * 0.35, "nerite");
            AqShots.write(dir, "release-ghost-nerite.png", AqShots.paintPanel(p));
            p.setReleaseGhostForTests(sim.width() * 0.6, sim.height() * 0.4, "pleco");
            AqShots.write(dir, "release-ghost-pleco.png", AqShots.paintPanel(p));
            p.dispose();
        });
    }

    private static BufferedImage spriteSheet() {
        String[] kinds = {"pleco", "nerite", "amano", "cory"};
        int k = 10;
        BufferedImage out = new BufferedImage(4 * 22 * k, 2 * 18 * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(new java.awt.Color(0x1B6090));
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        for (int i = 0; i < kinds.length; i++) {
            for (int f = 0; f < 2; f++) {
                BufferedImage s = AquariumSprites.sprite(kinds[i], f, 1);
                g.drawImage(s, i * 22 * k + k, f * 18 * k + k, s.getWidth() * k, s.getHeight() * k, null);
            }
        }
        g.dispose();
        return out;
    }
}
