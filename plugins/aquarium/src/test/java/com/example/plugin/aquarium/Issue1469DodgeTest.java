package com.example.plugin.aquarium;

import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1469 魚閃避潛水艇、碰到輕推冒泡艇身小晃，以及頭燈光錐。 */
public class Issue1469DodgeTest {

    private static final String STATE_JSON = "{\"success\":true,\"now\":1,\"cap\":14,\"count\":1,"
            + "\"water\":{\"clarity\":90.0,\"clear\":true},\"creatures\":["
            + "{\"id\":\"c1\",\"species\":\"clown\",\"stage\":\"adult\",\"age\":0.4,\"shiny\":false,\"visitor\":false,\"variantSeed\":7}"
            + "],\"species\":[]}";

    private static AquariumSim oneFish() {
        AquariumSim sim = new AquariumSim(4);
        sim.sync(AquariumState.parse(STATE_JSON));
        sim.step(0.01);
        return sim;
    }

    @Test
    public void fishNearASubSwimsAway() {
        AquariumSim sim = oneFish();
        AquariumSubmarine sub = sim.sub();
        sub.placeAt(100, 60, 1);
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        fish.x = 125;
        fish.y = 60;
        fish.vx = 0;
        assertEquals(1, sim.dodgeFish(fish, sub, 0.05));
        assertTrue("往外加速", fish.vx > 0);
        assertTrue("換個遠離的目的地", fish.tx > fish.x);
        fish.x = 200;
        assertEquals("太遠不理", 0, sim.dodgeFish(fish, sub, 0.05));
    }

    @Test
    public void touchingASubPushesFishOutBubblesAndWobblesWithCooldown() {
        AquariumSim sim = oneFish();
        AquariumSubmarine sub = sim.sub();
        sub.placeAt(100, 60, 1);
        sub.wobble = 0;
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        fish.x = 103;
        fish.y = 61;
        int bubbles = sim.bubbles().size();
        assertEquals(2, sim.dodgeFish(fish, sub, 0.05));
        double rx = AquariumSubmarine.W / 2 + AquariumSim.FISH_HALF_W;
        double ry = AquariumSubmarine.H / 2 + AquariumSim.FISH_HALF_H;
        double e = Math.pow(fish.x - 100, 2) / (rx * rx) + Math.pow(fish.y - 60, 2) / (ry * ry);
        assertTrue("推到艇身外", e >= 1);
        assertEquals(bubbles + 4, sim.bubbles().size());
        assertEquals(AquariumSim.SUB_WOBBLE_TIME, sub.wobble, 1e-9);
        assertEquals(1, sim.subBumps);
        assertFalse("不傷魚", fish.creature.dead());
        fish.x = 102;
        fish.y = 60;
        sim.dodgeFish(fish, sub, 0.05);
        assertEquals("冷卻中不重複冒泡", 1, sim.subBumps);
    }

    @Test
    public void everyVisibleSubMakesFishDodge() {
        AquariumSim sim = oneFish();
        List<AquariumSubSync.Remote> list = new ArrayList<>();
        list.add(new AquariumSubSync.Remote("r1", 1, "2 號艇", new AquariumSubSync.Norm(0.7, 0.5, 0, 0, -1)));
        sim.syncRemoteSubs(list);
        sim.step(0.01);
        AquariumSubmarine other = sim.remoteSubs().iterator().next();
        sim.sub().placeAt(20, 20, 1);
        AquariumSim.Swimmer fish = sim.swimmers().get(0);
        int before = sim.subDodges + sim.subBumps;
        fish.x = other.x - 18;
        fish.y = other.y;
        // #1573 閃避要看深度：讓魚跟別人的潛水員在同一層
        fish.z = other.z;
        fish.zTarget = other.z;
        sim.step(0.05);
        assertTrue("別人的艇也會讓魚閃開", sim.subDodges + sim.subBumps > before);
        assertTrue("往遠離別人艇的方向", fish.tx < other.x);
    }

    @Test
    public void headlightFadesInWhenDrivingAndIsBrighterAtNight() {
        AquariumSim sim = oneFish();
        AquariumSubmarine sub = sim.sub();
        sub.mode = AquariumSubmarine.Mode.DRIVE;
        sub.vx = 0;
        sub.vy = 0;
        sub.beam = 0;
        for (int i = 0; i < 20; i++) {
            sub.stepBeam(0.05);
        }
        assertTrue(sub.beam > 0.95);
        sim.setClockNight(false);
        sim.setNightLight(false);
        double day = sim.beamStrength(sub);
        assertEquals(AquariumSim.BEAM_DAY, day, 0.03);
        sim.setNightLight(true);
        assertEquals(AquariumSim.BEAM_NIGHT, sim.beamStrength(sub), 0.03);
        sim.setNightLight(false);
        sim.setClockNight(true);
        assertEquals(AquariumSim.BEAM_NIGHT, sim.beamStrength(sub), 0.03);
        sub.mode = AquariumSubmarine.Mode.CRUISE;
        for (int i = 0; i < 80; i++) {
            sub.stepBeam(0.05);
        }
        assertEquals("停下來慢慢收", 0, sim.beamStrength(sub), 1e-9);
    }

    @Test
    public void nightHoursFollowLocalClock() {
        assertTrue(AquariumSim.isNightHour(20));
        assertTrue(AquariumSim.isNightHour(2));
        assertFalse(AquariumSim.isNightHour(6));
        assertFalse(AquariumSim.isNightHour(14));
    }

    @Test
    public void beamConeIsDitheredFadesOutAndShrinksOnSmallCanvas() {
        AquariumSim sim = oneFish();
        assertEquals(54, sim.beamLength());
        sim.resize(120, 90);
        assertTrue("縮小畫布減料", sim.beamLength() < 54);
        BufferedImage img = AquariumArt.beamImage(54);
        int mid = (img.getHeight() - 1) / 2;
        int near = img.getRGB(2, mid) >>> 24;
        int far = img.getRGB(48, mid) >>> 24;
        assertTrue("越遠越淡", near > far);
        boolean hole = false;
        int i = 40;
        int half = (int) Math.round(1 + (i + 1) * 0.32);
        for (int dy = -half; dy <= half; dy++) {
            if (Math.abs(dy) / (double) half > 0.55 && (img.getRGB(i, mid + dy) >>> 24) == 0) {
                hole = true;
            }
        }
        assertTrue("外圈棋盤抖色", hole);
        assertTrue("同長度快取同一張", img == AquariumArt.beamImage(54));
    }
}
