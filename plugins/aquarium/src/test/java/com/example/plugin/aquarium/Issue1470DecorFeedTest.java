package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1470 點寶箱／珊瑚／貝殼燈，以及吃飼料冒愛心與吃飽慢游。 */
public class Issue1470DecorFeedTest {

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

    @Test
    public void chestOpensWithGoldBubblesThenCoolsDown() {
        AquariumSim sim = new AquariumSim(1);
        int[] b = sim.decorBox(AquariumSim.CHEST);
        assertEquals(AquariumSim.CHEST, sim.decorAt(b[0], b[1] - 4));
        assertEquals("open", sim.clickDecor(AquariumSim.CHEST));
        assertTrue(sim.decorFx().chestOpen > 2);
        assertTrue(sim.bubbles().stream().filter(x -> x.gold).count() >= 6);
        assertEquals("cooldown", sim.clickDecor(AquariumSim.CHEST));
        for (int i = 0; i < 14; i++) {
            sim.step(0.2);
        }
        assertEquals("寶箱 2.6 秒後關上", 0, sim.decorFx().chestOpen, 1e-9);
        assertEquals("cooldown", sim.clickDecor(AquariumSim.CHEST));
        for (int i = 0; i < 30; i++) {
            sim.step(0.2);
        }
        assertEquals("冷卻 8 秒後可再開", "open", sim.clickDecor(AquariumSim.CHEST));
    }

    @Test
    public void chestSometimesDropsAPearl() {
        int pearls = 0;
        for (int seed = 0; seed < 40; seed++) {
            AquariumSim sim = new AquariumSim(seed);
            sim.clickDecor(AquariumSim.CHEST);
            pearls += sim.decorFx().pearls.size();
        }
        assertTrue("約三成會有珍珠：" + pearls, pearls >= 4 && pearls <= 24);
    }

    @Test
    public void coralPulsesAndLampTogglesNight() {
        AquariumSim sim = new AquariumSim(3);
        assertEquals("pulse", sim.clickDecor(AquariumSim.CORAL));
        assertEquals(AquariumSim.CORAL_PULSE_TIME, sim.decorFx().coralPulse, 1e-9);
        sim.step(0.2);
        sim.step(0.2);
        assertTrue(sim.decorFx().coralPulse < AquariumSim.CORAL_PULSE_TIME);
        assertEquals("night", sim.clickDecor(AquariumSim.LAMP));
        assertTrue(sim.decorFx().night);
        assertEquals("day", sim.clickDecor(AquariumSim.LAMP));
        assertFalse(sim.decorFx().night);
        assertNull(sim.decorAt(2, 20));
    }

    @Test
    public void eatingSpawnsHeartsAndThreeMealsMakeAFishFullAndSlow() {
        AquariumSim sim = simWith("clown");
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        sim.feedSwimmerForTests(s, AquariumSim.SHRIMP);
        assertTrue("豐年蝦每口冒愛心", sim.hearts().size() >= 1);
        assertFalse(s.isFull());
        sim.feedSwimmerForTests(s, AquariumSim.FLAKE);
        assertTrue("連吃兩口開心", s.happy > 0);
        sim.feedSwimmerForTests(s, AquariumSim.SHRIMP);
        assertTrue("30 秒內第三口吃飽", s.isFull());
        assertTrue(s.full >= AquariumSim.FULL_TIME_MIN && s.full <= AquariumSim.FULL_TIME_MAX);
        // 吃飽後不再追飼料
        sim.dropFood(s.x, s.y + 1, AquariumSim.FLAKE);
        int before = sim.eaten();
        for (int i = 0; i < 20; i++) {
            sim.step(0.1);
        }
        assertEquals("吃飽不搶食", before, sim.eaten());
        // 吃飽一陣子會吐泡
        int bubbles = 0;
        for (int i = 0; i < 80; i++) {
            sim.step(0.1);
            bubbles = Math.max(bubbles, sim.bubbles().size());
        }
        assertTrue(bubbles > 0);
        for (int i = 0; i < 250; i++) {
            sim.step(0.2);
        }
        assertFalse("過一陣子恢復", s.isFull());
    }

    @Test
    public void mealsSpreadOverMoreThanThirtySecondsDoNotFill() {
        AquariumSim sim = simWith("tetra");
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        sim.feedSwimmerForTests(s, AquariumSim.FLAKE);
        for (int i = 0; i < 80; i++) {
            sim.step(0.2);
        }
        sim.feedSwimmerForTests(s, AquariumSim.FLAKE);
        for (int i = 0; i < 80; i++) {
            sim.step(0.2);
        }
        sim.feedSwimmerForTests(s, AquariumSim.FLAKE);
        assertFalse(s.isFull());
    }

    @Test
    public void heartsFloatUpAndFade() {
        AquariumSim sim = new AquariumSim(5);
        sim.spawnHearts(100, 100, 4);
        double y0 = sim.hearts().get(0).y;
        sim.step(0.2);
        assertTrue(sim.hearts().get(0).y < y0);
        for (int i = 0; i < 10; i++) {
            sim.step(0.2);
        }
        assertTrue(sim.hearts().isEmpty());
    }

    @Test
    public void nightLightIsRememberedLocally() throws Exception {
        Preferences prefs = Preferences.userRoot().node("com/example/punchclock/aquarium-test-1470/" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = AqShots.panel(640, 400, prefs);
                assertFalse(p.simForTests().decorFx().night);
                assertEquals("night", p.clickDecor(AquariumSim.LAMP));
                p.dispose();
                AquariumPanel q = AqShots.panel(640, 400, prefs);
                assertTrue("重開仍是夜燈", q.simForTests().decorFx().night);
                assertEquals("day", q.clickDecor(AquariumSim.LAMP));
                q.dispose();
                AquariumPanel r = AqShots.panel(640, 400, prefs);
                assertFalse(r.simForTests().decorFx().night);
                r.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void writesScreenshots() throws Exception {
        Path dir = AqShots.dir("1470");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(AquariumState.demo());
            p.advance(0.1);
            AquariumSim sim = p.simForTests();
            // 1) 寶箱打開冒金泡＋珍珠、珊瑚發光
            sim.clickDecor(AquariumSim.CHEST);
            if (sim.decorFx().pearls.isEmpty()) {
                int[] b = sim.decorBox(AquariumSim.CHEST);
                sim.decorFx().pearls.add(new AquariumSim.Pearl(b[0], b[1] - b[3] + 1));
            }
            sim.clickDecor(AquariumSim.CORAL);
            for (int i = 0; i < 7; i++) {
                p.advance(0.1);
            }
            AqShots.write(dir, "chest-coral.png", AqShots.paintPanel(p));
            // 2) 魚吃到最愛冒愛心、吃飽
            for (AquariumSim.Swimmer s : sim.swimmers()) {
                if (!s.creature.bottomDweller() && !"jelly".equals(s.creature.species)) {
                    sim.feedSwimmerForTests(s, AquariumSim.SHRIMP);
                    sim.feedSwimmerForTests(s, AquariumSim.SHRIMP);
                    sim.feedSwimmerForTests(s, AquariumSim.SHRIMP);
                    break;
                }
            }
            p.advance(0.25);
            AqShots.write(dir, "hearts-full.png", AqShots.paintPanel(p));
            // 3) 貝殼燈夜燈
            sim.clickDecor(AquariumSim.LAMP);
            for (int i = 0; i < 30; i++) {
                p.advance(0.1);
            }
            AqShots.write(dir, "night-lamp.png", AqShots.paintPanel(p));
            p.dispose();
        });
    }
}
