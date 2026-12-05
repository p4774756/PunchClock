package com.example.plugin.aquarium;

import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;

/**
 * 把魚缸畫在模擬座標上：背景與造景用網頁同一套產生器，生物貼預先匯出的精靈。
 */
final class AquariumArt {

    private static final Color SHAFT = new Color(0xA8E1FF);
    private static final Color SURFACE_HI = new Color(0xD9F4FF);
    private static final Color SURFACE_MID = new Color(0x8FD0F2);
    private static final Color SURFACE_LO = new Color(0x3A8FC0);
    private static final Color BUBBLE_RIM = new Color(0xA8E4FF);
    private static final Color BUBBLE_HI = Color.WHITE;
    private static final Color PELLET = new Color(0xC98A3C);
    private static final Color PELLET_HI = new Color(0xF0C070);
    private static final Color SHRIMP_FOOD = new Color(0xFF8A6A);
    private static final Color SHRIMP_FOOD_HI = new Color(0xFFD0B8);
    private static final Color ALGAE_FOOD = new Color(0x4F8A2E);
    private static final Color ALGAE_FOOD_HI = new Color(0xA6E07A);
    private static final Color JELLY_OUTLINE = new Color(0x8A5FD6);
    private static final Color JELLY_FILL = new Color(0xC4A3FF);
    private static final Color JELLY_LIGHT = new Color(0xF2E6FF);
    private static final Color JELLY_ARM = new Color(0xE7A8FF);
    private static final Color KELP_DARK = new Color(0x24431F);
    private static final Color KELP = new Color(0x3F6E2A);
    private static final Color KELP_LIGHT = new Color(0x79B046);
    private static final Color KELP_BACK_DARK = new Color(0x1C3527);
    private static final Color KELP_BACK = new Color(0x2A4D33);
    private static final Color KELP_BACK_LIGHT = new Color(0x3D6A3C);
    private static final Color GRASS = new Color(0x5F9A34);
    private static final Color GRASS_LIGHT = new Color(0x8FCA4E);
    private static final Color GRASS_DARK = new Color(0x3A6A24);

    private static AquariumBackdrop.Frames frames;
    private static int framesW;
    private static int framesH;

    private AquariumArt() {
    }

    static synchronized AquariumBackdrop.Frames framesFor(int w, int h) {
        if (frames == null || framesW != w || framesH != h) {
            frames = AquariumBackdrop.build(w, h);
            framesW = w;
            framesH = h;
        }
        return frames;
    }

    static void paint(Graphics2D g, AquariumSim sim, AquariumState state, double time) {
        int w = sim.width();
        int h = sim.height();
        AquariumBackdrop.Frames art = framesFor(w, h);
        AquariumBackdrop.Layout L = art.layout;
        AquariumBackdrop.Scene scene = art.scene;
        AquariumSprites.ensureLoaded();

        g.drawImage(art.background, 0, 0, null);
        double ox = Math.sin(time * 0.08) * 3;
        double oy = Math.sin(time * 0.05) * 1;
        for (int i = 0; i < art.far.length; i++) {
            int dx = -AquariumBackdrop.FAR_MARGIN + (int) Math.round(ox * art.farPar[i]);
            int dy = (int) Math.round(oy * art.farPar[i]);
            g.drawImage(art.far[i], dx, dy, null);
        }
        drawShafts(g, L, scene, time, true);
        for (AquariumBackdrop.Frond f : scene.fronds) {
            if (f.back) {
                drawFrond(g, L, f, time);
            }
        }
        g.drawImage(art.scenery, 0, 0, null);
        blitDecor(g, "shell_lamp", scene.lampX, scene.lampY, time);
        blitDecor(g, "treasure_chest", scene.chestX, scene.chestY, time);
        blitDecor(g, "glowing_coral", scene.coralX, scene.coralY, time);

        for (AquariumSim.Food f : sim.food()) {
            boolean shrimp = AquariumSim.SHRIMP.equals(f.type);
            boolean algae = AquariumSim.ALGAE.equals(f.type);
            g.setColor(shrimp ? SHRIMP_FOOD : algae ? ALGAE_FOOD : PELLET);
            g.fillRect((int) f.x, (int) f.y, 2, 2);
            g.setColor(shrimp ? SHRIMP_FOOD_HI : algae ? ALGAE_FOOD_HI : PELLET_HI);
            g.fillRect((int) f.x, (int) f.y, 1, 1);
        }
        for (AquariumSim.Bubble b : sim.bubbles()) {
            int x = (int) b.x;
            int y = (int) b.y;
            int r = Math.max(1, b.size);
            Composite old = g.getComposite();
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
            g.setColor(BUBBLE_RIM);
            g.drawRect(x - r, y - r, r * 2, r * 2);
            g.setColor(BUBBLE_HI);
            g.fillRect(x - r + 1, y - r + 1, 1, 1);
            g.setComposite(old);
        }

        for (AquariumSim.Swimmer s : sim.swimmers()) {
            if (s.creature.bottomDweller() || "snail".equals(s.creature.species)) {
                creature(g, s, time, sim.floor());
            }
        }
        for (AquariumBackdrop.Frond f : scene.fronds) {
            if (!f.back) {
                drawFrond(g, L, f, time);
            }
        }
        drawTufts(g, L, scene, time);
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            if (!s.creature.bottomDweller() && !"snail".equals(s.creature.species)) {
                creature(g, s, time, sim.floor());
            }
        }
        drawSub(g, sim, time);
        drawShafts(g, L, scene, time, false);
        drawSurface(g, L, time);
        if (state != null && !state.clear) {
            g.setColor(new Color(90, 120, 40, 60));
            g.fillRect(0, 0, w, h);
        }
    }

    private static void blitDecor(Graphics2D g, String kind, int cx, int feetY, double time) {
        int frame = "treasure_chest".equals(kind) ? 0 : ((int) (time * 2) & 1);
        AquariumSprites.blitFeet(g, AquariumSprites.sprite(kind, frame, 1), cx, feetY);
    }

    private static void creature(Graphics2D g, AquariumSim.Swimmer s, double time, int floor) {
        String kind = s.creature.species;
        int x = (int) Math.round(s.x);
        int y = (int) Math.round(s.y);
        int frame = (int) Math.floor(time * 4 + s.phase) & 1;
        if ("jelly".equals(kind)) {
            jelly(g, x, y, "fry".equals(s.creature.stage) ? 0.7 : 1, time + s.phase);
            return;
        }
        if ("snail".equals(kind) && AquariumSprites.sprite(kind, frame, s.dir) == null) {
            return;
        }
        BufferedImage img = AquariumSprites.sprite(kind, frame, s.dir);
        if (img == null) {
            img = AquariumSprites.sprite("tetra", frame, s.dir);
        }
        if (s.creature.bottomDweller() || "snail".equals(kind)) {
            AquariumSprites.blitFeet(g, img, x, floor + 1);
        } else if ("seahorse".equals(kind)) {
            int bob = (int) Math.round(Math.sin(time * 2.6 + s.phase) * 2);
            AquariumSprites.blitCentered(g, img, x, y + bob);
        } else {
            AquariumSprites.blitCentered(g, img, x, y);
        }
        if (s.creature.shiny && ((int) (time * 4) + s.creature.variantSeed) % 3 == 0 && img != null) {
            g.setColor(new Color(255, 246, 200));
            g.fillRect(x - img.getWidth() / 2 + 1, y - img.getHeight() / 2, 1, 2);
        }
    }

    private static void drawSub(Graphics2D g, AquariumSim sim, double time) {
        AquariumSubmarine sub = sim.sub();
        int x = (int) Math.round(sub.x);
        int y = (int) Math.round(sub.y);
        int dir = sub.dir < 0 ? -1 : 1;
        int frame = (int) Math.floor(time * (sub.speed() > 14 ? 14 : 8)) & 3;
        BufferedImage img = AquariumSprites.sub(frame, dir);
        AquariumSprites.blitCentered(g, img, x, y);
        // 頭燈：往前一小道光
        if (img != null) {
            Composite old = g.getComposite();
            int nose = dir > 0 ? x + img.getWidth() / 2 : x - img.getWidth() / 2;
            for (int i = 0; i < 28; i++) {
                float a = 0.18f * (1 - i / 28f);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                g.setColor(new Color(0xFFE08A));
                int px = nose + dir * i;
                int half = 1 + i / 8;
                g.fillRect(px, y - half, 1, half * 2);
            }
            g.setComposite(old);
        }
    }

    private static void jelly(Graphics2D g, int cx, int top, double scale, double t) {
        double pulse = 0.5 + 0.5 * Math.sin(t * 2.2);
        int bw = Math.max(5, (int) Math.round((15 - Math.round(pulse * 4)) * scale));
        int bh = Math.max(3, (int) Math.round((7 + Math.round(pulse * 3)) * scale));
        int[] rows = new int[bh];
        for (int r = 0; r < bh; r++) {
            double u = (bh - r - 0.5) / bh;
            rows[r] = Math.max(1, (int) Math.round((bw / 2.0) * Math.sqrt(Math.max(0, 1 - u * u * 0.92))));
        }
        Composite old = g.getComposite();
        int rimY = top + bh;
        int[] strands = scale < 0.8 ? new int[] {-3, -1, 1, 3} : new int[] {-5, -3, -1, 1, 3, 5};
        for (int i = 0; i < strands.length; i++) {
            int sx = strands[i];
            int len = (int) Math.round((13 + ((i * 5) % 8)) * scale) - (int) Math.round(pulse * 3 * scale);
            for (int k = 0; k < len; k++) {
                int wave = (int) Math.round(Math.sin(t * 2.2 + i * 1.3 + k * 0.35) * (k / (double) Math.max(1, len)) * 3.6);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                        (float) Math.max(0.15, 0.85 - (k / (double) Math.max(1, len)) * 0.65)));
                g.setColor(k % 4 == 0 ? JELLY_LIGHT : JELLY_FILL);
                g.fillRect(cx + sx + wave, rimY + k, 1, 1);
            }
        }
        for (int i = 0; i < 2; i++) {
            int sx = i == 0 ? -1 : 1;
            int len = (int) Math.round(9 * scale) - (int) Math.round(pulse * 2);
            for (int k = 0; k < len; k++) {
                int wave = (int) Math.round(Math.sin(t * 1.2 + i * 2 + k * 0.4) * (k / (double) Math.max(1, len)) * 1.5);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.7f));
                g.setColor(JELLY_ARM);
                g.fillRect(cx + sx + wave - (sx < 0 ? 1 : 0), rimY + k, 2, 1);
            }
        }
        for (int r = 0; r < bh; r++) {
            int hw = rows[r];
            int y = top + r;
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.78f));
            g.setColor(JELLY_FILL);
            g.fillRect(cx - hw, y, hw * 2, 1);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.95f));
            g.setColor(JELLY_OUTLINE);
            g.fillRect(cx - hw, y, 1, 1);
            g.fillRect(cx + hw - 1, y, 1, 1);
            if (r == 0) {
                g.fillRect(cx - hw, y, hw * 2, 1);
            }
            if (r == 1 || r == 2) {
                g.setColor(JELLY_LIGHT);
                g.fillRect(cx - hw + 2, y, Math.max(1, (int) Math.round(hw * 0.6)), 1);
            }
        }
        g.setComposite(old);
    }

    private static void drawFrond(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Frond f, double t) {
        int base = L.sandTop + 2;
        Color dark = f.back ? KELP_BACK_DARK : KELP_DARK;
        Color main = f.back ? KELP_BACK : KELP;
        Color light = f.back ? KELP_BACK_LIGHT : KELP_LIGHT;
        for (int k = 0; k < f.h; k++) {
            double u = k / (double) f.h;
            double sway = Math.sin(t * 0.8 + f.phase + k * 0.09) * Math.pow(u, 1.3) * f.amp
                    + Math.sin(t * 1.7 + k * 0.2 + f.phase) * 0.6 * u;
            int x = (int) Math.round(f.x + sway);
            int y = base - k;
            int thick = k > f.h - 6 ? 1 : f.thick;
            g.setColor(main);
            g.fillRect(x, y, thick, 1);
            g.setColor(dark);
            g.fillRect(x + thick, y, 1, 1);
            if (thick > 1) {
                g.setColor(light);
                g.fillRect(x, y, 1, 1);
            }
            if (k > 3 && k < f.h - 3 && k % 5 == 0) {
                boolean side = ((k / 5) % 2) == 0;
                g.setColor(main);
                if (side) {
                    g.fillRect(x + thick + 1, y - 1, 2, 1);
                    g.setColor(light);
                    g.fillRect(x + thick + 1, y - 2, 1, 1);
                } else {
                    g.fillRect(x - 2, y - 1, 2, 1);
                    g.setColor(light);
                    g.fillRect(x - 2, y - 2, 1, 1);
                }
            }
        }
    }

    private static void drawTufts(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Scene scene, double t) {
        int base = L.sandTop + 3;
        for (AquariumBackdrop.Tuft tuft : scene.tufts) {
            for (int b = 0; b < tuft.blades; b++) {
                int bx = tuft.x + b * 2 - tuft.blades;
                int bh = tuft.h + ((b * 3) % 4);
                for (int k = 0; k < bh; k++) {
                    double u = k / (double) bh;
                    int sway = (int) Math.round(Math.sin(t * 1.1 + tuft.phase + b) * u * 1.6
                            + (b - tuft.blades / 2.0) * u * 0.8);
                    g.setColor(k > bh - 2 ? GRASS_LIGHT : k < 2 ? GRASS_DARK : GRASS);
                    g.fillRect(bx + sway, base - k, 1, 1);
                }
            }
        }
    }

    private static void drawShafts(Graphics2D g, AquariumBackdrop.Layout L, AquariumBackdrop.Scene scene,
                                   double t, boolean back) {
        Composite old = g.getComposite();
        for (AquariumBackdrop.Shaft s : scene.shafts) {
            if (back) {
                double sway = Math.sin(t * 0.12 + s.phase * 1.3) * 6;
                double flicker = 0.8 + 0.2 * Math.sin(t * 0.3 + s.phase);
                for (int y = L.surface; y < L.sandTop; y += 3) {
                    double fade = 1 - (y - L.surface) / (double) (L.sandTop - L.surface);
                    float a = (float) (fade * 0.11 * flicker);
                    if (a <= 0.01f) {
                        continue;
                    }
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                    g.setColor(SHAFT);
                    int x = (int) Math.round(s.x + 7 + sway + (y - L.surface) * s.slant * 0.7);
                    g.fillRect(x, y, Math.max(2, (int) Math.round(s.width * 1.8)), 3);
                }
            } else {
                double flicker = 0.75 + 0.25 * Math.sin(t * 0.5 + s.phase);
                double sway = Math.sin(t * 0.21 + s.phase) * 4;
                for (int y = L.surface; y < L.sandTop; y += 2) {
                    double fade = 1 - (y - L.surface) / (double) (L.sandTop - L.surface);
                    float a = (float) (fade * fade * 0.2 * flicker);
                    if (a <= 0.01f) {
                        continue;
                    }
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                    g.setColor(SHAFT);
                    int x = (int) Math.round(s.x + sway + (y - L.surface) * s.slant);
                    g.fillRect(x, y, s.width, 2);
                }
            }
        }
        g.setComposite(old);
    }

    private static void drawSurface(Graphics2D g, AquariumBackdrop.Layout L, double t) {
        Composite old = g.getComposite();
        for (int y = 0; y <= L.surface; y++) {
            for (int x = 0; x < L.width; x++) {
                double v = Math.sin(x * 0.42 + t * 2.1 + y * 0.9) + Math.sin(x * 0.17 - t * 1.3 + y * 1.7);
                if (y == L.surface) {
                    if (v > 1.25) {
                        g.setColor(SURFACE_MID);
                        g.fillRect(x, y, 1, 1);
                    }
                    continue;
                }
                Color col = SURFACE_LO;
                if (v > 1.3) {
                    col = SURFACE_HI;
                } else if (v > 0.45) {
                    col = SURFACE_MID;
                }
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,
                        y == 0 ? 0.95f : (float) (0.85 - y * 0.08)));
                g.setColor(col);
                g.fillRect(x, y, 1, 1);
            }
        }
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
        g.setColor(SURFACE_HI);
        for (int i = 0; i < 14; i++) {
            int x = Math.floorMod(i * 37 + (int) Math.floor(t * 6 + i * 3), Math.max(1, L.width));
            int y = L.surface + 2 + ((i * 13) % 9);
            if (Math.sin(t * 3 + i * 1.7) > 0.55) {
                g.fillRect(x, y, 2, 1);
            }
        }
        g.setComposite(old);
    }
}
