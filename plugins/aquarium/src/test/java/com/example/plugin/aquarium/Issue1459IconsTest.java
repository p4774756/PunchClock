package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import org.junit.Test;

import javax.swing.Icon;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1459 餵食鈕與放魚選單改成 Q 版像素圖示。 */
public class Issue1459IconsTest {

    @Test
    public void everyFoodAndSpeciesHasAVisiblePixelIcon() {
        for (String[] food : AquariumPanel.FOODS) {
            Icon icon = AquariumIcons.food(food[0], 2);
            assertEquals(16, icon.getIconWidth());
            assertEquals(16, icon.getIconHeight());
            assertTrue(food[0], opaquePixels(AquariumIcons.outline(AquariumIcons.fromGrid(grid(food[0])))) > 12);
        }
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            BufferedImage img = AquariumIcons.speciesImage(sp[0]);
            assertEquals(AquariumIcons.SPECIES_W, img.getWidth());
            assertEquals(AquariumIcons.SPECIES_H, img.getHeight());
            assertTrue(sp[0] + " 圖示要有內容", opaquePixels(img) > 20);
            Icon icon = AquariumIcons.species(sp[0], 2);
            assertEquals(AquariumIcons.SPECIES_W * 2, icon.getIconWidth());
        }
    }

    @Test
    public void iconsUseIntegerPixelScaling() {
        BufferedImage one = AquariumIcons.outline(AquariumIcons.fromGrid(AquariumIcons.SHRIMP));
        BufferedImage two = AquariumIcons.scaleUp(one, 2);
        for (int y = 0; y < one.getHeight(); y++) {
            for (int x = 0; x < one.getWidth(); x++) {
                int c = one.getRGB(x, y);
                assertEquals(c, two.getRGB(x * 2, y * 2));
                assertEquals(c, two.getRGB(x * 2 + 1, y * 2 + 1));
            }
        }
    }

    @Test
    public void foodButtonsAreIconsWithNamesInTooltipAndAccessibleName() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(640, 400, null);
            List<CandyButton> buttons = p.foodButtonsForTests();
            assertEquals(3, buttons.size());
            for (int i = 0; i < buttons.size(); i++) {
                CandyButton b = buttons.get(i);
                assertNotNull(b.getIcon());
                assertTrue(b.getText().isEmpty());
                assertTrue(b.getToolTipText().startsWith(AquariumPanel.FOODS[i][1]));
                assertEquals(AquariumPanel.FOODS[i][1], b.getAccessibleContext().getAccessibleName());
                assertFalse(b.isFocusable());
            }
            p.dispose();
        });
    }

    @Test
    public void releaseMenuShowsSpeciesIconsAndGreysOutFullOnes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(menuState());
            JPopupMenu menu = p.buildReleaseMenu();
            assertEquals(10, menu.getComponentCount());
            for (int i = 0; i < menu.getComponentCount(); i++) {
                JMenuItem item = (JMenuItem) menu.getComponent(i);
                assertNotNull(item.getIcon());
                assertEquals(AquariumPanel.RELEASE_SPECIES[i][1], item.getAccessibleContext().getAccessibleName());
            }
            JMenuItem clown = (JMenuItem) menu.getComponent(1);
            assertFalse("小丑魚已滿要停用", clown.isEnabled());
            assertTrue(((JMenuItem) menu.getComponent(0)).isEnabled());
            p.dispose();
        });
    }

    @Test
    public void writesIconScreenshots() throws Exception {
        Path dir = AqShots.dir("1459");
        if (dir == null) {
            return;
        }
        SwingUtilities.invokeAndWait(() -> {
            AquariumPanel p = AqShots.panel(760, 460, null);
            p.applyStateForTests(menuState());
            for (int i = 0; i < 6; i++) {
                p.advance(0.1);
            }
            p.selectFood(AquariumSim.SHRIMP);
            BufferedImage full = AqShots.paintPanel(p);
            AqShots.write(dir, "panel.png", full);
            CandyButton b0 = p.foodButtonsForTests().get(0);
            Point loc = SwingUtilities.convertPoint(b0, 0, 0, p);
            int y = Math.max(0, loc.y - 6);
            AqShots.write(dir, "food-bar.png", zoom(full.getSubimage(0, y, Math.min(320, full.getWidth()),
                    Math.min(full.getHeight() - y, b0.getHeight() + 12)), 2));
            JPopupMenu menu = p.buildReleaseMenu();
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
            AqShots.write(dir, "release-menu.png", m);
            // 圖示總表（放大 4 倍）
            int n = AquariumPanel.RELEASE_SPECIES.length;
            BufferedImage sheet = new BufferedImage((n + 3) * 22 * 4, 22 * 4, BufferedImage.TYPE_INT_RGB);
            Graphics2D sg = sheet.createGraphics();
            sg.setColor(new Color(0xD9DEE6));
            sg.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            int x = 8;
            for (String[] food : AquariumPanel.FOODS) {
                sg.drawImage(AquariumIcons.scaleUp(AquariumIcons.outline(AquariumIcons.fromGrid(grid(food[0]))), 8), x, 24, null);
                x += 22 * 4;
            }
            for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
                sg.drawImage(AquariumIcons.scaleUp(AquariumIcons.speciesImage(sp[0]), 4), x, 12, null);
                x += 22 * 4;
            }
            sg.dispose();
            AqShots.write(dir, "icon-sheet.png", sheet);
            p.dispose();
        });
    }

    private static String[] grid(String food) {
        return AquariumSim.SHRIMP.equals(food) ? AquariumIcons.SHRIMP
                : AquariumSim.ALGAE.equals(food) ? AquariumIcons.ALGAE : AquariumIcons.FLAKE;
    }

    private static AquariumState menuState() {
        List<AquariumState.Creature> some = new ArrayList<>();
        String[] kinds = {"tetra", "tetra", "clown", "clown", "clown", "tang", "shrimp", "jelly"};
        for (int i = 0; i < kinds.length; i++) {
            some.add(new AquariumState.Creature("m" + i, kinds[i], "adult", 0.4, false, false, 7,
                    System.currentTimeMillis() - 3_600_000L, 90, null, 0L));
        }
        Map<String, int[]> caps = new LinkedHashMap<>();
        for (String[] sp : AquariumPanel.RELEASE_SPECIES) {
            int cap = "tetra".equals(sp[0]) ? 6 : ("clown".equals(sp[0]) || "shrimp".equals(sp[0])) ? 3 : 2;
            caps.put(sp[0], new int[] {cap, 0});
        }
        return new AquariumState(some, true, 14, 92, 0L, caps);
    }

    private static int opaquePixels(BufferedImage img) {
        int n = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    n++;
                }
            }
        }
        return n;
    }

    private static BufferedImage zoom(BufferedImage src, int k) {
        BufferedImage out = new BufferedImage(src.getWidth() * k, src.getHeight() * k, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, out.getWidth(), out.getHeight(), null);
        g.dispose();
        return out;
    }
}
