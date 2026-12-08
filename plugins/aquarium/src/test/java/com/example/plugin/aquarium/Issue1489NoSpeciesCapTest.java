package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1489 放魚沒有單一物種上限，只看整缸 14 隻；選單不顯示 n/上限，整缸滿才全部反灰並提示。 */
public class Issue1489NoSpeciesCapTest {

    private static AquariumState tank(String species, int n) {
        List<AquariumState.Creature> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(new AquariumState.Creature("k" + i, species, "adult", 0.4, false, false, 7,
                    System.currentTimeMillis() - 3_600_000L, 90, null, 0L));
        }
        return new AquariumState(list, true, 14, 92, 0L);
    }

    @Test
    public void oneSpeciesCanBeReleasedUntilTheTankIsFull() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            for (int n = 0; n < 14; n++) {
                p.applyStateForTests(tank("turtle", n));
                assertFalse(p.tankFull());
            }
            p.applyStateForTests(tank("turtle", 14));
            assertTrue(p.tankFull());
            p.toggleReleaseModeForTests();
            p.placeReleaseAt(50, 50);
            assertTrue(p.quietTextForTests().contains("魚缸滿了"));
            p.dispose();
        });
    }

    @Test
    public void serverStateWithOldSpeciesCapIsIgnored() {
        String json = "{\"cap\":14,\"creatures\":[{\"id\":\"a\",\"species\":\"clown\"},{\"id\":\"b\",\"species\":\"clown\"},"
                + "{\"id\":\"c\",\"species\":\"clown\"}],\"species\":[{\"id\":\"clown\",\"cap\":3,\"count\":3}]}";
        AquariumState s = AquariumState.parse(json);
        assertEquals(14, s.cap);
        assertEquals(3, s.countSpecies("clown"));
    }

    @Test
    public void writesMenuScreenshots() throws Exception {
        Path dir = AqShots.dir("1489");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(tank("clown", 6));
            for (int i = 0; i < 6; i++) {
                p.advance(0.1);
            }
            AqShots.write(dir, "panel-6-clowns.png", AqShots.paintPanel(p));
            p.toggleReleaseModeForTests();
            AqShots.write(dir, "release-bar-open.png", AqShots.paintPanel(p));
            p.applyStateForTests(tank("clown", 14));
            AqShots.write(dir, "release-bar-full.png", AqShots.paintPanel(p));
            p.dispose();
        });
    }
}
