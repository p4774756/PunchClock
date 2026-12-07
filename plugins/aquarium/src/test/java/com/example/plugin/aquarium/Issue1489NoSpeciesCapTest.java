package com.example.plugin.aquarium;

import org.junit.Test;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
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
                for (AquariumPanel.ReleaseOption o : p.releaseOptions()) {
                    assertTrue(n + " 隻海龜時 " + o.id + " 還能放", o.enabled());
                    assertEquals(o.label, o.text());
                }
            }
            p.applyStateForTests(tank("turtle", 14));
            assertTrue(p.tankFull());
            for (AquariumPanel.ReleaseOption o : p.releaseOptions()) {
                assertEquals("full", o.reason);
                assertFalse(o.enabled());
            }
            JPopupMenu menu = p.buildReleaseMenu();
            JMenuItem head = (JMenuItem) menu.getComponent(0);
            assertTrue(head.getText().contains("魚缸已滿"));
            assertFalse(head.isEnabled());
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
            AqShots.write(dir, "release-menu-open.png", menuImage(p.buildReleaseMenu()));
            p.applyStateForTests(tank("clown", 14));
            AqShots.write(dir, "release-menu-full.png", menuImage(p.buildReleaseMenu()));
            p.dispose();
        });
    }

    private static BufferedImage menuImage(JPopupMenu menu) {
        menu.setSize(menu.getPreferredSize());
        int itemY = 0;
        for (java.awt.Component k : menu.getComponents()) {
            int ih = k.getPreferredSize().height;
            k.setBounds(0, itemY, menu.getWidth(), ih);
            itemY += ih;
        }
        BufferedImage m = new BufferedImage(menu.getWidth(), menu.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = m.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, m.getWidth(), m.getHeight());
        menu.paint(g);
        g.dispose();
        return m;
    }
}
