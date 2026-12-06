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

/** #1474 燈魚群游、點魚逗弄、稀客／閃亮光暈、陶罐進場與金泡離場。 */
public class Issue1474LifeTest {

    private static AquariumState.Creature fish(String id, String species) {
        return fish(id, species, false, false);
    }

    private static AquariumState.Creature fish(String id, String species, boolean shiny, boolean visitor) {
        return new AquariumState.Creature(id, species, shiny ? "elder" : "adult", 0.4, shiny, visitor, 8,
                System.currentTimeMillis() - 3_600_000L, 90, null, 0L);
    }

    private static AquariumState tank(AquariumState.Creature... cs) {
        List<AquariumState.Creature> list = new ArrayList<>();
        for (AquariumState.Creature c : cs) {
            list.add(c);
        }
        return new AquariumState(list, true, 14, 92);
    }

    private static AquariumSim sim(AquariumState.Creature... cs) {
        AquariumSim sim = new AquariumSim(42);
        sim.critters().active = false;
        sim.sync(tank(cs));
        return sim;
    }

    @Test
    public void tetrasSwimTogetherAroundTheSchoolCenter() {
        AquariumState.Creature[] cs = new AquariumState.Creature[5];
        for (int i = 0; i < cs.length; i++) {
            cs[i] = fish("t" + i, "tetra");
        }
        AquariumSim sim = sim(cs);
        for (int i = 0; i < 300; i++) {
            // 潛水艇停在角落，免得 #1469 的閃避把燈魚推散
            sim.sub().x = 4;
            sim.sub().y = 4;
            sim.step(0.1);
        }
        AquariumSim.School sc = sim.school();
        double maxD = 0;
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            maxD = Math.max(maxD, Math.hypot(s.x - sc.x, s.y - sc.y));
        }
        assertTrue("燈魚都貼著魚群中心：" + maxD, maxD < 34);
        // 魚群中心會移動
        double x0 = sc.x;
        double y0 = sc.y;
        for (int i = 0; i < 100; i++) {
            sim.sub().x = 4;
            sim.sub().y = 4;
            sim.step(0.1);
        }
        assertTrue(Math.hypot(sc.x - x0, sc.y - y0) > 3);
    }

    @Test
    public void pokingAPufferPuffsItUp() {
        AquariumSim sim = sim(fish("p", "puffer"));
        sim.step(0.1);
        AquariumSim.Swimmer p = sim.swimmers().get(0);
        assertEquals(p, sim.pokeTarget(p.x + 2, p.y));
        sim.poke(p, p.x + 2);
        assertEquals(AquariumSim.PUFF_TIME, p.puff, 1e-9);
        sim.step(0.3);
        assertTrue(AquariumArt.pokeScale(p) > 1.3);
        for (int i = 0; i < 12; i++) {
            sim.step(0.1);
        }
        assertEquals(0, p.puff, 1e-9);
        assertEquals(1, AquariumArt.pokeScale(p), 1e-9);
    }

    @Test
    public void pokingATurtleBoostsItWithHearts() {
        AquariumSim sim = sim(fish("u", "turtle"));
        sim.step(0.1);
        AquariumSim.Swimmer t = sim.swimmers().get(0);
        sim.poke(t, t.x);
        assertEquals(AquariumSim.TURTLE_BOOST_TIME, t.boost, 1e-9);
        assertTrue(sim.hearts().size() >= 2);
    }

    @Test
    public void pokingOtherFishTurnsAndDashesAway() {
        AquariumSim sim = sim(fish("c", "clown"));
        sim.step(0.1);
        AquariumSim.Swimmer c = sim.swimmers().get(0);
        c.dir = 1;
        int bubbles = sim.bubbles().size();
        sim.poke(c, c.x + 3);
        assertEquals("從前面點會轉身", -1, c.dir);
        assertTrue(c.vx < -20);
        assertTrue(sim.bubbles().size() > bubbles);
        assertNull("離太遠點不到", sim.pokeTarget(c.x + 30, c.y + 30));
    }

    @Test
    public void newFishComeOutOfThePotButNotOnFirstLoad() {
        AquariumSim sim = new AquariumSim(7);
        sim.critters().active = false;
        sim.sync(tank(fish("a", "clown"), fish("b", "tetra")));
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            assertEquals("第一次載入不播進場", 0, s.enter, 1e-9);
        }
        assertEquals(0, sim.hearts().size());
        sim.step(0.1);
        sim.sync(tank(fish("a", "clown"), fish("b", "tetra"), fish("n", "angelfish")));
        AquariumSim.Swimmer n = null;
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            if ("n".equals(s.creature.id)) {
                n = s;
            }
        }
        assertNotNull(n);
        double[] m = sim.potMouth();
        assertEquals(m[0], n.x, 1e-9);
        assertTrue(n.enter > 0);
        assertTrue(sim.hearts().size() >= 2);
        assertTrue(AquariumArt.pokeScale(n) < 1);
        for (int i = 0; i < 20; i++) {
            sim.step(0.1);
        }
        assertTrue("游出罐口", Math.abs(n.x - m[0]) > 4);
        assertEquals(1, AquariumArt.pokeScale(n), 1e-9);
    }

    @Test
    public void leavingFishTurnToGoldBubblesVisitorsToPlainOnes() {
        AquariumSim sim = sim(fish("a", "clown"), fish("v", "angelfish", false, true), fish("b", "tetra"));
        sim.step(0.1);
        sim.bubbles().clear();
        sim.sync(tank(fish("a", "clown"), fish("b", "tetra")));
        assertTrue(sim.bubbles().size() >= 4);
        assertFalse("稀客回家只冒普通泡泡", sim.bubbles().stream().anyMatch(b -> b.gold));
        sim.bubbles().clear();
        sim.sync(tank(fish("b", "tetra")));
        assertTrue("一般魚離開化成金泡", sim.bubbles().stream().filter(b -> b.gold).count() >= 5);
    }

    @Test
    public void bigSwapLikeDemoToLiveHasNoFireworks() {
        AquariumSim sim = new AquariumSim(9);
        sim.critters().active = false;
        sim.sync(AquariumState.demo());
        sim.step(0.1);
        sim.bubbles().clear();
        sim.sync(tank(fish("x1", "clown"), fish("x2", "tetra"), fish("x3", "puffer"), fish("x4", "tang")));
        assertEquals(0, sim.bubbles().size());
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            assertEquals(0, s.enter, 1e-9);
        }
    }

    @Test
    public void remotePokeUsesTheSameReaction() {
        AquariumSim sim = sim(fish("p", "puffer"));
        sim.step(0.1);
        AquariumSim.Swimmer p = sim.swimmers().get(0);
        assertEquals(p, sim.remotePoke(p.x, p.y));
        assertTrue(p.puff > 0);
    }

    @Test
    public void panelTapOnFishPokesAndSendsEvent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(640, 400, null);
            p.applyStateForTests(tank(fish("c", "clown")));
            p.advance(0.1);
            AquariumSim sim = p.simForTests();
            List<String> sent = new ArrayList<>();
            p.setInteractionProbeForTests(sent::add);
            AquariumSim.Swimmer c = sim.swimmers().get(0);
            int food = sim.food().size();
            p.tapAt(c.x, c.y);
            assertEquals(1, sent.size());
            assertTrue(sent.get(0).startsWith("poke "));
            assertEquals("點魚不灑飼料", food, sim.food().size());
            assertTrue(c.happy > 0);
            p.dispose();
        });
    }

    private static BufferedImage render(AquariumSim sim, AquariumState st, double t) {
        BufferedImage img = new BufferedImage(sim.width(), sim.height(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        AquariumArt.paint(g, sim, st, t);
        g.dispose();
        return img;
    }

    private static BufferedImage zoom(BufferedImage src, int x, int y, int w, int h, int k) {
        w = Math.min(w, src.getWidth());
        h = Math.min(h, src.getHeight());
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
        Path dir = AqShots.dir("1474");
        if (dir == null) {
            return;
        }
        // 1) 燈魚群
        AquariumState.Creature[] ts = new AquariumState.Creature[6];
        for (int i = 0; i < ts.length; i++) {
            ts[i] = fish("t" + i, "tetra");
        }
        AquariumSim a = sim(ts);
        for (int i = 0; i < 200; i++) {
            a.step(0.1);
        }
        AquariumSim.School sc = a.school();
        AqShots.write(dir, "tetra-school.png", zoom(render(a, tank(ts), 20), (int) sc.x - 40, (int) sc.y - 22, 80, 44, 6));
        // 2) 河豚鼓氣、海龜加速
        AquariumSim b = sim(fish("p", "puffer"), fish("u", "turtle"));
        b.step(0.1);
        AquariumSim.Swimmer p = b.swimmers().get(0);
        AquariumSim.Swimmer u = b.swimmers().get(1);
        p.x = 90;
        p.y = b.floor() - 22;
        u.x = 150;
        u.y = 64;
        int cy = b.floor() - 40;
        BufferedImage before = zoom(render(b, tank(fish("p", "puffer"), fish("u", "turtle")), 1), 70, cy, 110, 44, 5);
        b.poke(p, p.x + 2);
        b.poke(u, u.x);
        b.step(0.3);
        p.x = 90;
        p.y = b.floor() - 22;
        u.x = 150;
        u.y = 64;
        BufferedImage after = zoom(render(b, tank(fish("p", "puffer"), fish("u", "turtle")), 1.3), 70, cy, 110, 44, 5);
        BufferedImage both = new BufferedImage(before.getWidth(), before.getHeight() * 2 + 6, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = both.createGraphics();
        g.drawImage(before, 0, 0, null);
        g.drawImage(after, 0, before.getHeight() + 6, null);
        g.dispose();
        AqShots.write(dir, "poke-puffer-turtle.png", both);
        // 3) 稀客淡青光暈、閃亮長老淡金光暈
        AquariumState.Creature v = fish("v", "angelfish", false, true);
        AquariumState.Creature s = fish("s", "clown", true, false);
        AquariumSim c = sim(v, s);
        c.step(0.1);
        c.swimmers().get(0).x = 100;
        c.swimmers().get(0).y = 60;
        c.swimmers().get(1).x = 150;
        c.swimmers().get(1).y = 60;
        AqShots.write(dir, "visitor-shiny-glow.png", zoom(render(c, tank(v, s), 2), 76, 40, 100, 40, 6));
        // 4) 新魚從陶罐游出；5) 魚離開化成金泡
        AquariumSim d = sim(fish("a", "puffer"), fish("b", "tetra"));
        d.step(0.1);
        d.sync(tank(fish("a", "puffer"), fish("b", "tetra"), fish("n", "clown")));
        double[] m = d.potMouth();
        AquariumState three = tank(fish("a", "puffer"), fish("b", "tetra"), fish("n", "clown"));
        BufferedImage strip = new BufferedImage(64 * 5 * 3 + 12, 40 * 5, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = strip.createGraphics();
        double[] at = {0.3, 0.9, 1.8};
        double t = 0;
        for (int k = 0; k < at.length; k++) {
            while (t < at[k] - 1e-9) {
                d.step(0.1);
                t += 0.1;
            }
            sg.drawImage(zoom(render(d, three, 3 + t), (int) m[0] - 36, (int) m[1] - 24, 64, 40, 5), k * (64 * 5 + 6), 0, null);
        }
        sg.dispose();
        AqShots.write(dir, "enter-from-pot.png", strip);
        AquariumSim.Swimmer leaving = d.swimmers().get(0);
        leaving.x = 120;
        leaving.y = 60;
        d.sync(tank(fish("b", "tetra"), fish("n", "clown")));
        d.step(0.5);
        AqShots.write(dir, "leave-gold-bubbles.png", zoom(render(d, tank(fish("b", "tetra"), fish("n", "clown")), 3),
                95, 36, 56, 36, 6));
    }
}
