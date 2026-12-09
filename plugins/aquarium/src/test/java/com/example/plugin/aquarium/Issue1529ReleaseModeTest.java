package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 放魚改為點擊放置模式：進入／離開、座標換算、滿缸提示。 */
public class Issue1529ReleaseModeTest {

    @Test
    public void releaseModeTogglesSouthBarAndExitsWithEscOrButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, null);
            assertFalse(p.releaseModeForTests());
            p.toggleReleaseModeForTests();
            assertTrue(p.releaseModeForTests());
            assertEquals(AquariumPanel.RELEASE_SPECIES.length, p.releaseSpeciesButtonsForTests().size());
            p.exitReleaseModeForTests();
            assertFalse(p.releaseModeForTests());
            p.toggleReleaseModeForTests();
            p.toggleReleaseModeForTests();
            assertFalse(p.releaseModeForTests());
            p.dispose();
        });
    }

    @Test
    public void normAndWorldCoordsRoundTripWithinTank() {
        int w = 320;
        int h = 180;
        int floor = 160;
        int surface = 12;
        double[] norm = AquariumPanel.normFromWorldForTests(80, 90, w, h);
        assertEquals(0.25, norm[0], 0.001);
        assertEquals(0.5, norm[1], 0.001);
        double[] world = AquariumPanel.worldFromNormForTests(0.25, 0.5, w, h, floor, surface, "clown");
        assertEquals(80, world[0], 0.5);
        assertTrue(world[1] >= surface + 6);
        double[] sand = AquariumPanel.worldFromNormForTests(0.4, 0.85, w, h, floor, surface, "shrimp");
        assertTrue(sand[1] <= floor - 2);
    }

    @Test
    public void fullTankShowsQuietHintWithoutApiCall() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> "http://127.0.0.1:9", null);
            List<AquariumState.Creature> crowd = new ArrayList<>();
            for (int i = 0; i < 14; i++) {
                crowd.add(new AquariumState.Creature("f" + i, "tetra", "adult", 0.4, false, false, i));
            }
            p.applyStateForTests(new AquariumState(crowd, true, 14, 92, 0L));
            p.toggleReleaseModeForTests();
            p.placeReleaseAt(100, 80);
            assertEquals("魚缸滿了（14/14 隻），等有空位再放", p.quietTextForTests());
            p.dispose();
        });
    }

    @Test
    public void stateParseKeepsOptionalSpawnCoords() {
        String json = "{\"cap\":14,\"creatures\":[{\"id\":\"n1\",\"species\":\"clown\",\"spawnX\":0.25,\"spawnY\":0.5}]}";
        AquariumState s = AquariumState.parse(json);
        assertEquals(1, s.creatures.size());
        assertEquals(0.25, s.creatures.get(0).spawnNx, 0.001);
        assertEquals(0.5, s.creatures.get(0).spawnNy, 0.001);
    }

    @Test
    public void clickingASpeciesButtonSelectsItAndKeepsTheSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = new AquariumPanel(() -> null, null);
            p.toggleReleaseModeForTests();
            assertEquals("tetra", p.selectedReleaseForTests());
            p.releaseSpeciesButtonsForTests().get(1).doClick();
            assertEquals("clown", p.selectedReleaseForTests());
            p.releaseSpeciesButtonsForTests().get(9).doClick();
            assertEquals("crab", p.selectedReleaseForTests());
            p.releaseSpeciesButtonsForTests().get(0).doClick();
            assertEquals("tetra", p.selectedReleaseForTests());
            assertTrue(p.releaseModeForTests());
            p.dispose();
        });
    }

    @Test
    public void everyReleaseSpeciesHasAGhostSprite() {
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            assertTrue(sp[0], AquariumArt.ghostImage(sp[0]) != null);
        }
    }

    @Test
    public void creatureWithSpawnCoordsAppearsAtThatSpot() {
        AquariumSim sim = new AquariumSim(1L);
        sim.resize(320, 180);
        List<AquariumState.Creature> l = new ArrayList<>();
        l.add(new AquariumState.Creature("n1", "clown", "juvenile", 0.1, false, false, 1,
                0L, 0.0, null, 0L, 0.25, 0.5));
        sim.sync(new AquariumState(l, true, 14, 92, 0L));
        AquariumSim.Swimmer s = sim.swimmers().get(0);
        assertEquals(80, s.x, 1.0);
    }
}