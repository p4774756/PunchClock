package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1468 泡泡魚雷：飛行與尾跡、命中魚只嚇散、命中他艇震開、撞壁爆泡、冷卻、空白鍵與遠端事件。 */
public class Issue1468TorpedoTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":1,"
            + "\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"clown\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7}"
            + "],\"species\":[]}";

    private static AquariumSim emptySim() {
        AquariumSim sim = new AquariumSim(2);
        sim.sync(AquariumState.parse("{\"success\":true,\"now\":1,\"cap\":14,\"count\":0,\"creatures\":[],\"species\":[]}"));
        sim.step(0.01);
        return sim;
    }

    @Test
    public void torpedoFliesLeavesATrailAndPopsAtTheWall() {
        AquariumSim sim = emptySim();
        AquariumTorpedo t = sim.launchTorpedo(sim.width() - 40, 60, 1, null);
        assertNotNull(t);
        int bubbles = sim.bubbles().size();
        for (int i = 0; i < 3; i++) {
            sim.step(0.05);
        }
        assertTrue("往右飛", t.x > sim.width() - 40);
        assertTrue("有尾跡泡泡", sim.bubbles().size() > bubbles);
        for (int i = 0; i < 20; i++) {
            sim.step(0.05);
        }
        assertTrue(sim.torpedoes().isEmpty());
        assertEquals(1, sim.torpedoWallPops);
    }

    @Test
    public void torpedoHasLimitedRange() {
        AquariumSim sim = emptySim();
        sim.resize(2000, 300);
        sim.launchTorpedo(20, 60, 1, null);
        for (int i = 0; i < 60; i++) {
            sim.step(0.05);
        }
        assertTrue("射程用完自己爆開", sim.torpedoes().isEmpty());
    }

    @Test
    public void hittingAFishOnlyScaresIt() {
        AquariumSim sim = new AquariumSim(4);
        sim.sync(AquariumState.parse(STATE_JSON));
        sim.step(0.01);
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        fish.x = 150;
        fish.y = 70;
        sim.launchTorpedo(130, 70, 1, null);
        for (int i = 0; i < 10 && sim.torpedoFishHits == 0; i++) {
            sim.step(0.05);
            fish.y = 70;
        }
        assertEquals(1, sim.torpedoFishHits);
        assertEquals("魚還在，沒被刪", 1, sim.swimmers().size());
        assertFalse(fish.creature.dead());
        assertTrue("被嚇得往前竄", fish.tx > fish.x);
    }

    @Test
    public void hittingAnotherSubKnocksItAway() {
        AquariumSim sim = emptySim();
        List<AquariumSubSync.Remote> list = new ArrayList<>();
        list.add(new AquariumSubSync.Remote("r1", 2, "3 號艇", new AquariumSubSync.Norm(0.6, 0.5, 0, 0, -1)));
        sim.syncRemoteSubs(list);
        sim.step(0.01);
        AquariumSubmarine other = sim.remoteSubs().iterator().next();
        sim.launchTorpedo(other.x - 30, other.y, 1, sim.sub());
        for (int i = 0; i < 12 && sim.torpedoSubHits == 0; i++) {
            sim.step(0.05);
        }
        assertEquals(1, sim.torpedoSubHits);
        assertTrue("往魚雷方向震開", other.kickVx > 0 || other.kickX > 0);
        assertTrue(other.wobble > 0);
        for (int i = 0; i < 40; i++) {
            sim.step(0.05);
        }
        assertEquals("震完會彈回來", 0, other.kickX, 0.5);
    }

    @Test
    public void ownTorpedoDoesNotHitTheLauncher() {
        AquariumSim sim = emptySim();
        AquariumSubmarine me = sim.sub();
        AquariumTorpedo t = sim.fireFrom(me);
        assertNotNull(t);
        sim.step(0.05);
        assertEquals(0, sim.torpedoSubHits);
    }

    @Test
    public void spaceFiresWhileDrivingWithCooldownAndRemoteTorpedoesAreShown() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicLong clock = new AtomicLong(1_000_000);
            AquariumPanel p = new AquariumPanel(() -> null);
            p.setClockForTests(clock::get);
            p.handleKeyForTests(KeyEvent.VK_SPACE, true);
            assertTrue("沒在開時空白鍵不做事", p.simForTests().torpedoes().isEmpty());
            p.handleKeyForTests(KeyEvent.VK_RIGHT, true);
            p.advance(0.05);
            assertTrue(p.isDrivingForTests());
            p.handleKeyForTests(KeyEvent.VK_SPACE, true);
            assertEquals(1, p.simForTests().torpedoes().size());
            p.handleKeyForTests(KeyEvent.VK_SPACE, true);
            assertEquals("冷卻中不連發", 1, p.simForTests().torpedoes().size());
            clock.addAndGet(AquariumTorpedo.COOLDOWN_MS);
            assertTrue(p.fireTorpedo());
            assertEquals(2, p.simForTests().torpedoes().size());

            p.handleStreamEvent("action", "{\"clientId\":\"web-xyz12345\",\"type\":\"torpedo\",\"x\":0.5,\"y\":0.5,\"dir\":-1}");
            AquariumTorpedo remote = p.simForTests().torpedoes().get(2);
            assertEquals(-1, remote.dir);
            p.dispose();
        });
    }

    @Test
    public void buttonFiresEvenWhenNotDrivingYet() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null);
            assertFalse("#1515 沒在駕駛時不顯示「魚雷」", p.buttonTextsForTests().contains("泡泡槍"));
            assertTrue(p.fireTorpedo());
            assertTrue("按鈕會先開出自己的艇", p.isDrivingForTests());
            assertEquals(1, p.simForTests().torpedoes().size());
            p.dispose();
        });
    }
}
