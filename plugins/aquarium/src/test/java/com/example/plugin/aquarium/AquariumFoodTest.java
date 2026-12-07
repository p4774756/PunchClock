package com.example.plugin.aquarium;

import com.example.ui.CandyButton;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1435 餵食外觀與選中狀態、拿掉重新整理、水質混濁濃度。 */
public class AquariumFoodTest {

    @Test
    public void foodsSinkAndDriftDifferently() {
        AquariumSim flake = seeded(AquariumSim.FLAKE);
        AquariumSim shrimp = seeded(AquariumSim.SHRIMP);
        AquariumSim algae = seeded(AquariumSim.ALGAE);
        double flakeY = flake.food().get(0).y;
        double shrimpY = shrimp.food().get(0).y;
        double algaeY = algae.food().get(0).y;
        double flakeX0 = flake.food().get(0).x;
        double algaeX0 = algae.food().get(0).x;
        for (int i = 0; i < 20; i++) {
            flake.step(0.05);
            shrimp.step(0.05);
            algae.step(0.05);
        }
        assertTrue("薄片下沉最慢", flake.food().get(0).y - flakeY < shrimp.food().get(0).y - shrimpY);
        assertTrue("海藻錠下沉最快", algae.food().get(0).y - algaeY > shrimp.food().get(0).y - shrimpY);
        assertTrue("薄片會左右晃", Math.abs(flake.food().get(0).x - flakeX0) > 0.4);
        assertEquals("海藻錠幾乎直直落下", algaeX0, algae.food().get(0).x, 0.01);
        assertFalse(flake.food().get(0).settled);
        // 海藻錠約 1 秒就該接近或到達沙面（從 y=20、沉速 18）
        assertTrue(algae.food().get(0).y > flake.food().get(0).y + 8);
    }

    @Test
    public void algaeTabletsRestOnTheSandLongerThanFlakes() {
        AquariumSim flake = new AquariumSim(1);
        flake.dropFood(40, 10, AquariumSim.FLAKE);
        AquariumSim algae = new AquariumSim(1);
        // #1473 缸底的蘋果螺／寄居蟹會吃剩飼料；這裡只看飼料本身停留多久
        algae.critters().active = false;
        algae.dropFood(40, 10, AquariumSim.ALGAE);
        for (int i = 0; i < 130; i++) {
            flake.step(0.2);
            algae.step(0.2);
        }
        assertTrue("薄片約 25 秒後消失", flake.food().isEmpty());
        assertFalse("海藻錠會在沙上多留一會兒", algae.food().isEmpty());
        assertTrue(algae.food().get(0).settled);
        for (int i = 0; i < 50; i++) {
            algae.step(0.2);
        }
        assertTrue(algae.food().isEmpty());
    }

    @Test
    public void foodPixelsHaveDistinctShapesAndColors() {
        AquariumSim.Food flake = food(AquariumSim.FLAKE, 10, 10, 0);
        AquariumSim.Food shrimp = food(AquariumSim.SHRIMP, 10, 10, 0);
        AquariumSim.Food algae = food(AquariumSim.ALGAE, 10, 10, 0);
        int[] flakeBox = box(paint(flake, 0));
        int[] shrimpBox = box(paint(shrimp, 0));
        int[] algaeBox = box(paint(algae, 0.2));
        assertTrue("薄片是扁的（寬大於高）", flakeBox[2] - flakeBox[0] > flakeBox[3] - flakeBox[1]);
        assertTrue("豐年蝦至少 3 像素寬", shrimpBox[2] - shrimpBox[0] >= 2);
        assertTrue("海藻錠比薄片佔更多像素或更高",
                (algaeBox[3] - algaeBox[1]) >= (flakeBox[3] - flakeBox[1])
                        && (algaeBox[2] - algaeBox[0] + 1) * (algaeBox[3] - algaeBox[1] + 1)
                        >= (flakeBox[2] - flakeBox[0] + 1) * (flakeBox[3] - flakeBox[1] + 1));
        assertTrue("薄片是淺黃／橘", hasHue(paint(flake, 0), 0xF2C45A, 0xFFF0B0, 0xC98A3C));
        assertTrue("豐年蝦是粉紅／紅", hasHue(paint(shrimp, 0), 0xF25A5A, 0xFFD0C0));
        assertTrue("海藻錠是深綠", hasHue(paint(algae, 0), 0x2F6A1E, 0x4F8A2E, 0x8FCB4E));
        // 豐年蝦擺尾：兩個時間點畫出來不該完全一樣
        assertFalse("豐年蝦會擺尾", samePixels(paint(shrimp, 0), paint(shrimp, 3 * Math.PI / 16)));
    }

    @Test
    public void murkAlphaScalesWithClarityAndStopsAtClear() {
        assertEquals(0, AquariumArt.murkAlpha(80));
        assertEquals(0, AquariumArt.murkAlpha(100));
        assertEquals(0, AquariumArt.murkAlpha(Double.NaN));
        assertEquals(AquariumArt.MURK_MAX_ALPHA, AquariumArt.murkAlpha(0));
        assertEquals(AquariumArt.MURK_MAX_ALPHA / 2, AquariumArt.murkAlpha(40));
        assertTrue(AquariumArt.murkAlpha(20) > AquariumArt.murkAlpha(60));
        List<AquariumState.Creature> none = new ArrayList<>();
        assertEquals(0, AquariumArt.murkAlpha(new AquariumState(none, true, 14, 40)));
        assertEquals(AquariumArt.MURK_MAX_ALPHA / 2,
                AquariumArt.murkAlpha(new AquariumState(none, false, 14, 40)));
        assertTrue(AquariumArt.murkAlpha(new AquariumState(none, false, 14)) > 0);
    }

    @Test
    public void foodButtonsRememberSelectionAndWaterDropsThatType() throws Exception {
        Preferences prefs = Preferences.userRoot()
                .node("com/example/punchclock/aquarium-test-1435/" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = new AquariumPanel(() -> null, prefs);
                assertEquals(AquariumSim.FLAKE, p.selectedFoodForTests());
                assertTrue(p.foodButtonsForTests().get(0).isSelected());
                assertFalse(p.foodButtonsForTests().get(1).isSelected());
                p.selectFood(AquariumSim.SHRIMP);
                assertEquals(AquariumSim.SHRIMP, p.selectedFoodForTests());
                assertTrue(p.foodButtonsForTests().get(1).isSelected());
                assertTrue(p.foodButtonsForTests().get(1).getModel().isPressed());
                p.simForTests().food().clear();
                p.dropFood(40, 16);
                assertEquals(1, p.simForTests().food().size());
                assertEquals(AquariumSim.SHRIMP, p.simForTests().food().get(0).type);
                p.dispose();

                AquariumPanel q = new AquariumPanel(() -> null, prefs);
                assertEquals("重新開啟記住上次選的", AquariumSim.SHRIMP, q.selectedFoodForTests());
                assertTrue(q.foodButtonsForTests().get(1).isSelected());
                q.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void topBarKeepsBubblesAndDropsTheRefreshButton() throws Exception {
        Preferences prefs = Preferences.userRoot()
                .node("com/example/punchclock/aquarium-test-1435/" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                AquariumPanel p = new AquariumPanel(() -> null, prefs);
                List<String> texts = p.buttonTextsForTests();
                assertFalse("#1515 吐泡泡改用滑鼠，不再有按鈕", texts.contains("吐泡泡"));
                assertFalse(texts.toString(), texts.contains("重新整理"));
                assertTrue(texts.contains("薄片"));
                assertTrue(texts.contains("豐年蝦"));
                assertTrue(texts.contains("海藻錠"));
                p.dispose();
            });
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void writesFoodAndButtonAndMurkScreenshots() throws Exception {
        Path dir = shotDir();
        Files.createDirectories(dir);
        Preferences prefs = Preferences.userRoot()
                .node("com/example/punchclock/aquarium-test-1435/" + UUID.randomUUID());
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    AquariumPanel p = new AquariumPanel(() -> null, prefs);
                    p.addNotify();
                    p.setSize(640, 400);
                    p.validate();
                    p.doLayout();
                    p.fitCanvas();
                    AquariumState emptyClear = new AquariumState(new ArrayList<>(), true, 14, 92);
                    p.applyStateForTests(emptyClear);
                    writeFoodFall(p, AquariumSim.FLAKE, 1.6, dir.resolve("flake-falling.png"));
                    writeFoodFall(p, AquariumSim.SHRIMP, 1.2, dir.resolve("shrimp-falling.png"));
                    writeFoodFall(p, AquariumSim.ALGAE, 0.7, dir.resolve("algae-falling.png"));
                    writeFoodFall(p, AquariumSim.ALGAE, 9.0, dir.resolve("algae-settled.png"));
                    for (int i = 0; i < AquariumPanel.FOODS.length; i++) {
                        p.selectFood(AquariumPanel.FOODS[i][0]);
                        p.validate();
                        p.doLayout();
                        BufferedImage full = paintPanel(p);
                        ImageIO.write(full, "png", dir.resolve("panel-" + AquariumPanel.FOODS[i][0] + ".png").toFile());
                        CandyButton b = p.foodButtonsForTests().get(i);
                        Point loc = SwingUtilities.convertPoint(b, 0, 0, p);
                        int x = Math.max(0, loc.x - 8);
                        int y = Math.max(0, loc.y - 8);
                        int w = Math.min(full.getWidth() - x, b.getWidth() + 16);
                        int h = Math.min(full.getHeight() - y, b.getHeight() + 16);
                        ImageIO.write(full.getSubimage(x, y, Math.max(1, w), Math.max(1, h)), "png",
                                dir.resolve("button-" + AquariumPanel.FOODS[i][0] + ".png").toFile());
                    }
                    p.applyStateForTests(new AquariumState(new ArrayList<>(), false, 14, 28));
                    for (int i = 0; i < 8; i++) {
                        p.advance(0.08);
                    }
                    ImageIO.write(paintPanel(p), "png", dir.resolve("murky-28.png").toFile());
                    p.applyStateForTests(new AquariumState(new ArrayList<>(), true, 14, 92));
                    for (int i = 0; i < 8; i++) {
                        p.advance(0.08);
                    }
                    ImageIO.write(paintPanel(p), "png", dir.resolve("clear-92.png").toFile());
                    p.dispose();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            prefs.removeNode();
        }
        for (String name : new String[] {
                "flake-falling.png", "shrimp-falling.png", "algae-falling.png", "algae-settled.png",
                "button-flake.png", "button-shrimp.png", "button-algae.png",
                "murky-28.png", "clear-92.png"
        }) {
            Path f = dir.resolve(name);
            assertTrue(f.toString(), Files.isRegularFile(f) && Files.size(f) > 200);
        }
        // 混濁畫面應該比清澈畫面更接近那層綠褐薄霧
        BufferedImage murky = ImageIO.read(dir.resolve("murky-28.png").toFile());
        BufferedImage clear = ImageIO.read(dir.resolve("clear-92.png").toFile());
        assertTrue("混濁缸要看得出薄霧", murkTint(murky) < murkTint(clear));
    }

    private static AquariumSim seeded(String type) {
        AquariumSim sim = new AquariumSim(7);
        sim.dropFood(80, 20, type);
        return sim;
    }

    private static AquariumSim.Food food(String type, double x, double y, int variant) {
        AquariumSim.Food f = new AquariumSim.Food();
        f.type = type;
        f.x = x;
        f.y = y;
        f.baseX = x;
        f.variant = variant;
        return f;
    }

    private static BufferedImage paint(AquariumSim.Food f, double time) {
        BufferedImage img = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0, 0, 0, 0));
        g.fillRect(0, 0, 24, 24);
        AquariumArt.paintFood(g, f, time);
        g.dispose();
        return img;
    }

    private static int[] box(BufferedImage img) {
        int minX = img.getWidth();
        int minY = img.getHeight();
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) == 0) {
                    continue;
                }
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }
        }
        return new int[] {minX, minY, maxX, maxY};
    }

    private static boolean hasHue(BufferedImage img, int... colors) {
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int rgb = img.getRGB(x, y);
                if ((rgb >>> 24) == 0) {
                    continue;
                }
                int c = rgb & 0xffffff;
                for (int want : colors) {
                    if (c == (want & 0xffffff)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean samePixels(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return false;
        }
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void writeFoodFall(AquariumPanel p, String type, double seconds, Path dest) throws Exception {
        p.applyStateForTests(new AquariumState(new ArrayList<>(), true, 14, 92));
        p.selectFood(type);
        p.simForTests().food().clear();
        int w = p.simForTests().width();
        for (int i = 0; i < 8; i++) {
            p.simForTests().dropFood(40 + i * Math.max(8, (w - 80) / 8.0), 8 + (i % 3) * 3, type);
        }
        int steps = Math.max(1, (int) Math.round(seconds / 0.08));
        for (int i = 0; i < steps; i++) {
            p.advance(0.08);
        }
        ImageIO.write(paintPanel(p), "png", dest.toFile());
    }

    private static BufferedImage paintPanel(AquariumPanel p) {
        int w = Math.max(1, p.getWidth());
        int h = Math.max(1, p.getHeight());
        p.validate();
        p.doLayout();
        p.fitCanvas();
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        p.paint(img.getGraphics());
        return img;
    }

    private static double murkTint(BufferedImage img) {
        int[] m = {AquariumArt.MURK.getRed(), AquariumArt.MURK.getGreen(), AquariumArt.MURK.getBlue()};
        double sum = 0;
        int n = 0;
        int toolbar = 40;
        for (int y = toolbar; y < img.getHeight() - 40; y += 3) {
            for (int x = 4; x < img.getWidth() - 4; x += 3) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xff;
                int g = (rgb >> 8) & 0xff;
                int b = rgb & 0xff;
                double d = Math.abs(r - m[0]) + Math.abs(g - m[1]) + Math.abs(b - m[2]);
                sum += d;
                n++;
            }
        }
        return n == 0 ? 0 : sum / n;
    }

    static Path shotDir() {
        Path dest = Paths.get("/workspace/batch3/shots/1435");
        try {
            Files.createDirectories(dest);
            return dest;
        } catch (Exception e) {
            return Paths.get("target", "shots-1435");
        }
    }
}
