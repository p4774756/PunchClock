package com.example.plugin.aquarium;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/** #1473 畫青苔、寄居蟹（探頭眼睛／整隻）、蘋果螺（地板／玻璃上）。 */
final class AquariumCrittersArt {

    static final Color ALGAE_A = new Color(0x8FD46A);
    static final Color ALGAE_B = new Color(0x4E8A3A);
    static final Color HERMIT_EYE = Color.WHITE;
    static final Color HERMIT_PUPIL = new Color(0x14161C);
    static final Color HERMIT_STALK = new Color(0x8E2416);
    static final Color HERMIT_FEELER = new Color(0xFF9A7A);

    private static final String[][] ALGAE_ROWS = {
        {".A..B.", "ABAA..", ".AAAB.", "BAABA.", "..A.B."},
        {"..A.B.", ".ABA..", "BAAAB.", ".AABAB", "..BA.."},
    };

    private static final Map<String, BufferedImage> WALL = new HashMap<>();

    private AquariumCrittersArt() {
    }

    static void drawAlgae(Graphics2D g, AquariumSim sim) {
        if (sim.algae().isEmpty()) {
            return;
        }
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
        for (AquariumSim.Algae a : sim.algae()) {
            String[] rows = ALGAE_ROWS[(int) Math.floor(a.age * 0.6) & 1];
            int x0 = (int) Math.round(a.x) - 3;
            int y0 = (int) Math.round(a.y) - 2;
            for (int r = 0; r < rows.length; r++) {
                for (int c = 0; c < rows[r].length(); c++) {
                    char ch = rows[r].charAt(c);
                    if (ch == '.') {
                        continue;
                    }
                    g.setColor(ch == 'A' ? ALGAE_A : ALGAE_B);
                    g.fillRect(x0 + c, y0 + r, 1, 1);
                }
            }
        }
        g.setComposite(old);
    }

    static void drawHermit(Graphics2D g, AquariumSim sim, double time) {
        AquariumCritters c = sim.critters();
        if (c.hermitMode == AquariumCritters.HermitMode.HIDE || Double.isNaN(c.hermitX)) {
            return;
        }
        if (c.hermitMode == AquariumCritters.HermitMode.PEEK) {
            double[] h = AquariumCritters.home(sim);
            int x = (int) Math.round(h[0]);
            int y = (int) Math.round(h[4]);
            int sway = (int) Math.floor(c.hermitAntenna) & 1;
            boolean blink = c.hermitBlink > 0;
            for (int ex : new int[] {x - 2, x + 1}) {
                g.setColor(HERMIT_STALK);
                g.fillRect(ex, y, 1, 2);
                if (blink) {
                    g.setColor(HERMIT_PUPIL);
                    g.fillRect(ex, y - 1, 2, 1);
                } else {
                    g.setColor(HERMIT_EYE);
                    g.fillRect(ex, y - 2, 2, 2);
                    g.setColor(HERMIT_PUPIL);
                    g.fillRect(ex + (ex < x ? 0 : 1), y - 1, 1, 1);
                }
            }
            g.setColor(HERMIT_FEELER);
            g.fillRect(x - 4, y - 3 - sway, 1, 1);
            g.fillRect(x - 5, y - 4 - sway, 1, 1);
            g.fillRect(x + 4, y - 3 - (1 - sway), 1, 1);
            g.fillRect(x + 5, y - 4 - (1 - sway), 1, 1);
            return;
        }
        int frame = (int) Math.floor(c.hermitAnim) & 1;
        BufferedImage img = AquariumSprites.sprite("hermit", frame, c.hermitDir);
        if (img == null) {
            return;
        }
        int bob = c.hermitMode == AquariumCritters.HermitMode.EAT && frame == 1 ? 1 : 0;
        g.drawImage(img, (int) Math.round(c.hermitX - img.getWidth() / 2.0),
                sim.floor() - img.getHeight() + 1 + bob, null);
    }

    /** onGlass 為 true 時只畫爬在玻璃上的螺，false 時只畫地板上的（兩段在不同圖層）。 */
    static void drawSnail(Graphics2D g, AquariumSim sim, boolean onGlass) {
        AquariumCritters c = sim.critters();
        if (Double.isNaN(c.snailX) || sim.hasSnailCreature() || c.snailOnWall != onGlass) {
            return;
        }
        int frame = (int) Math.floor(c.snailAnim) & 1;
        if (c.snailOnWall) {
            BufferedImage img = wallSprite(frame, c.snailSide, c.snailUp);
            if (img == null) {
                return;
            }
            int x = c.snailSide < 0 ? (int) Math.round(c.snailX - 1) : (int) Math.round(c.snailX - img.getWidth() + 1);
            g.drawImage(img, x, (int) Math.round(c.snailY - img.getHeight() / 2.0), null);
            return;
        }
        BufferedImage img = AquariumSprites.sprite("snail", frame, c.snailDir);
        if (img == null) {
            return;
        }
        g.drawImage(img, (int) Math.round(c.snailX - img.getWidth() / 2.0), sim.floor() - img.getHeight() + 1, null);
    }

    /** 牆上的螺：順時針轉 90 度後腹足在左、頭朝下；往上爬就上下翻，右牆再左右翻（同網頁 snailWallGrid）。 */
    static synchronized BufferedImage wallSprite(int frame, int side, boolean up) {
        String key = frame + ":" + side + ":" + up;
        BufferedImage hit = WALL.get(key);
        if (hit != null) {
            return hit;
        }
        BufferedImage src = AquariumSprites.sprite("snail", frame, 1);
        if (src == null) {
            return null;
        }
        int sw = src.getWidth();
        int sh = src.getHeight();
        BufferedImage out = new BufferedImage(sh, sw, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                // 順時針：(x, y) → (sh-1-y, x)
                int nx = sh - 1 - y;
                int ny = x;
                if (up) {
                    ny = sw - 1 - ny;
                }
                if (side > 0) {
                    nx = sh - 1 - nx;
                }
                out.setRGB(nx, ny, src.getRGB(x, y));
            }
        }
        WALL.put(key, out);
        return out;
    }
}
