package com.example.plugin.aquarium;

import java.awt.image.BufferedImage;

/**
 * 網頁版 pixel-aquarium-art.js 的背景／遠景／造景（#1338、#1359）移植。
 * 依目前視窗算出像素格佈局，預先畫成圖，之後只貼圖。
 */
final class AquariumBackdrop {

    static final int FAR_MARGIN = 8;
    static final int SEED = 7;
    static final int WATER_RAMP_STEPS = 64;
    static final int SURFACE = 6;

    private static final String[] WATER_BANDS = {
            "#2b7fb0", "#226fa1", "#1b6090", "#16537f", "#12466f",
            "#0f3b61", "#0c3153", "#0a2846", "#08203b", "#061931"
    };
    private static final String[] SAND = {
            "#e2d3a8", "#d2c094", "#c0ab7f", "#a8936a", "#8b7955", "#6e6044"
    };
    private static final String[] PEBBLE = {"#7a838e", "#5b6470", "#3f4753", "#2c333d"};
    private static final String[] ROCK = {
            "#151d27", "#1f2a37", "#2b3848", "#3a4a5e", "#4d6078", "#62789a"
    };
    private static final String[] MOSS = {"#2f5420", "#3f6a26", "#5a8a2e", "#7aab3a", "#9cc94e"};
    private static final String[] CORAL = {
            "#2a1d52", "#3b2a6e", "#5a3f9c", "#7a5cc4", "#9c82e0", "#c0aaf2"
    };
    private static final String[] POT = {
            "#141c26", "#253242", "#344558", "#47607a", "#5d7a96", "#7896b0", "#93b0c8"
    };
    private static final String[] RUST = {"#6a4c34", "#8a6646", "#a8835a"};

    private static final int[][] BAYER4 = {
            {0, 8, 2, 10},
            {12, 4, 14, 6},
            {3, 11, 1, 9},
            {15, 7, 13, 5}
    };

    private static final int[][] BAYER8 = bayer8();
    private static final int[][] WATER_RAMP = waterRamp();
    private static final int[][] FAR_SPECS = {
            {62, 45, 24, 80, 136, 26, 96, 124, 78, 6, 6, 52, 2},
            {82, 85, 12, 50, 96, 12, 62, 98, 72, 6, 9, 46, 3},
            {96, 140, 6, 26, 58, 6, 40, 66, 64, 5, 10, 40, 2}
    };

    private AquariumBackdrop() {
    }

    static final class Layout {
        final int width;
        final int height;
        final int surface;
        final int sandTop;
        final int swimTop;
        final int swimBottom;

        Layout(int width, int height) {
            this.width = Math.max(64, width);
            this.height = Math.max(64, height);
            int sandHeight = Math.max(16, Math.min(30, (int) Math.round(this.height * 0.13)));
            this.sandTop = this.height - sandHeight;
            this.surface = SURFACE;
            this.swimTop = SURFACE + 8;
            this.swimBottom = this.sandTop - 3;
        }
    }

    static final class Rock {
        final int cx, base, rx, ry, seed;
        final boolean back;

        Rock(int cx, int base, int rx, int ry, int seed, boolean back) {
            this.cx = cx;
            this.base = base;
            this.rx = rx;
            this.ry = ry;
            this.seed = seed;
            this.back = back;
        }
    }

    static final class Coral {
        final int cx, base;
        final double size;

        Coral(int cx, int base, double size) {
            this.cx = cx;
            this.base = base;
            this.size = size;
        }
    }

    static final class Pot {
        final int cx, cy, r;

        Pot(int cx, int cy, int r) {
            this.cx = cx;
            this.cy = cy;
            this.r = r;
        }
    }

    static final class Frond {
        final int x, h, thick, amp;
        final double phase;
        final boolean back;

        Frond(int x, int h, double phase, int thick, boolean back, int amp) {
            this.x = x;
            this.h = h;
            this.phase = phase;
            this.thick = thick;
            this.back = back;
            this.amp = amp;
        }
    }

    static final class Tuft {
        final int x, blades, h;
        final double phase;

        Tuft(int x, int blades, int h, double phase) {
            this.x = x;
            this.blades = blades;
            this.h = h;
            this.phase = phase;
        }
    }

    static final class Shaft {
        final int x, width;
        final double phase, slant;

        Shaft(int x, int width, double phase, double slant) {
            this.x = x;
            this.width = width;
            this.phase = phase;
            this.slant = slant;
        }
    }

    static final class Scene {
        final Rock[] rocks;
        final Coral coral;
        final Pot pot;
        final Frond[] fronds;
        final Tuft[] tufts;
        final Shaft[] shafts;
        final int chestX;
        final int chestY;
        final int coralX;
        final int coralY;
        final int lampX;
        final int lampY;

        Scene(Layout layout) {
            int w = layout.width;
            int s = layout.sandTop;
            int potR = (int) Math.round(clamp(w * 0.075, 10, 20));
            int potCx = (int) Math.round(w * 0.76);
            int potCy = s + 4 - potR;
            this.pot = new Pot(potCx, potCy, potR);
            this.rocks = new Rock[] {
                    rock(w, s, 0.17, 5, 0.07, 8, 20, 11, true),
                    rock(w, s, 0.86, 4, 0.06, 7, 17, 23, true),
                    rock(w, s, 0.06, 6, 0.09, 10, 26, 37, false),
                    rock(w, s, 0.27, 6, 0.04, 5, 11, 41, false),
                    rock(w, s, 0.95, 6, 0.08, 9, 24, 53, false),
                    rock(w, s, 0.58, 6, 0.025, 4, 7, 61, false)
            };
            this.coral = new Coral((int) Math.round(w * 0.13), s + 7, clamp(w * 0.035, 5, 10));
            int kelpMax = (int) Math.round(Math.min((s - layout.swimTop) * 0.82, 120));
            double[] leftXs = {0.02, 0.06, 0.1, 0.15, 0.2};
            double[] rightXs = {0.8, 0.84, 0.89, 0.93, 0.975};
            double[] heightsL = {0.78, 0.95, 0.62, 0.85, 0.5};
            double[] heightsR = {0.55, 0.88, 0.7, 0.98, 0.66};
            this.fronds = new Frond[10];
            for (int i = 0; i < 5; i++) {
                fronds[i] = new Frond((int) Math.round(w * leftXs[i]),
                        Math.max(14, (int) Math.round(kelpMax * heightsL[i])),
                        i * 1.7, i % 2 == 0 ? 3 : 2, i % 2 == 1, 3 + (i % 3));
                fronds[5 + i] = new Frond((int) Math.round(w * rightXs[i]),
                        Math.max(14, (int) Math.round(kelpMax * heightsR[i])),
                        0.9 + i * 1.3, i % 2 == 0 ? 2 : 3, i % 2 == 0, 3 + ((i + 1) % 3));
            }
            double[] tx = {0.3, 0.44, 0.53, 0.66, 0.71, 0.9};
            this.tufts = new Tuft[tx.length];
            for (int i = 0; i < tx.length; i++) {
                tufts[i] = new Tuft((int) Math.round(w * tx[i]), 3 + (i % 3), 4 + (i * 2) % 6, i * 0.8);
            }
            double[] fx = {0.16, 0.31, 0.47, 0.6, 0.77};
            this.shafts = new Shaft[fx.length];
            for (int i = 0; i < fx.length; i++) {
                shafts[i] = new Shaft((int) Math.round(w * fx[i]), 6 + (i * 5) % 10,
                        i * 1.9, (fx[i] - 0.5) * 0.55 + 0.18);
            }
            this.chestX = (int) Math.round(w * 0.46);
            this.chestY = s - 1;
            this.coralX = (int) Math.round(w * 0.68);
            this.coralY = s - 1;
            this.lampX = (int) Math.round(w * 0.33);
            this.lampY = s - 1;
        }

        private static Rock rock(int w, int s, double fx, int baseOff, double rxMul, int rxLo, int rxHi,
                                 int seed, boolean back) {
            int rx = (int) Math.round(clamp(w * rxMul, rxLo, rxHi));
            return new Rock((int) Math.round(w * fx), s + baseOff, rx, (int) Math.round(rx * 0.82), seed, back);
        }
    }

    static final class Frames {
        final Layout layout;
        final Scene scene;
        final BufferedImage background;
        final BufferedImage scenery;
        final BufferedImage[] far;
        final double[] farPar;

        Frames(Layout layout) {
            this.layout = layout;
            this.scene = new Scene(layout);
            this.background = rgbaToImage(layout.width, layout.height, buildBackground(layout), false);
            this.scenery = rgbaToImage(layout.width, layout.height, buildScenery(layout, scene), true);
            byte[][] layers = buildFarLayers(layout, SEED);
            this.far = new BufferedImage[layers.length];
            this.farPar = new double[] {0.45, 0.85, 1.4};
            int fw = layout.width + FAR_MARGIN * 2;
            for (int i = 0; i < layers.length; i++) {
                far[i] = rgbaToImage(fw, layout.height, layers[i], true);
            }
        }
    }

    static Frames build(int width, int height) {
        return new Frames(new Layout(width, height));
    }

    /** 與網頁 hash2 相同：決定性雜湊 → [0,1)。 */
    static double hash2(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + (seed + 1) * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return Integer.toUnsignedLong(h) / 4294967296.0;
    }

    static int sandTopAt(int x, Layout layout) {
        return layout.sandTop + (int) Math.round(Math.sin(x * 0.07) * 1.5 + Math.sin(x * 0.19 + 1) * 1);
    }

    static int waterRampIndex(int x, int y, Layout layout) {
        int span = Math.max(1, layout.sandTop + 4 - layout.surface);
        double u = Math.pow(Math.min(1, Math.max(0, (y - layout.surface) / (double) span)), 1.4);
        double edge = Math.abs(x / (double) Math.max(1, layout.width - 1) - 0.5) * 2;
        double f = Math.min(WATER_RAMP_STEPS - 1.001, (u + edge * edge * 0.09) * (WATER_RAMP_STEPS - 1));
        int i0 = (int) Math.floor(f);
        double threshold = (BAYER8[y & 7][x & 7] + 0.5) / 64.0;
        int idx = f - i0 > threshold ? i0 + 1 : i0;
        return Math.max(0, Math.min(WATER_RAMP.length - 1, idx));
    }

    static byte[] buildBackground(Layout layout) {
        int w = layout.width;
        int h = layout.height;
        byte[] buf = new byte[w * h * 4];
        int[][] sand = hexList(SAND);
        int[][] pebble = hexList(PEBBLE);
        int sandH = Math.max(1, h - layout.sandTop);
        for (int x = 0; x < w; x++) {
            int top = sandTopAt(x, layout);
            for (int y = 0; y < h; y++) {
                if (y < top) {
                    put(buf, w, h, x, y, WATER_RAMP[waterRampIndex(x, y, layout)], 255);
                    continue;
                }
                int d = y - top;
                int lvl = Math.min(SAND.length - 1, 1 + (int) Math.floor((d / (double) sandH) * 4.2));
                double n = hash2(x, y, 7);
                if (d == 0) {
                    lvl = 0;
                }
                if (n < 0.14) {
                    lvl = Math.min(SAND.length - 1, lvl + 1);
                } else if (n > 0.93) {
                    lvl = Math.max(0, lvl - 1);
                }
                if (d < 5 && hash2(x >> 2, y >> 1, 9) > 0.82) {
                    lvl = Math.max(0, lvl - 1);
                }
                put(buf, w, h, x, y, sand[lvl], 255);
            }
        }
        int count = (int) Math.round(w * 0.22);
        for (int i = 0; i < count; i++) {
            int px = (int) Math.floor(hash2(i, 1, 31) * w);
            int py = layout.sandTop + 2 + (int) Math.floor(hash2(i, 2, 31) * Math.max(1, sandH - 3));
            int c = (int) Math.floor(hash2(i, 3, 31) * 3);
            boolean big = hash2(i, 4, 31) > 0.6;
            put(buf, w, h, px, py, pebble[c], 255);
            put(buf, w, h, px + 1, py, pebble[Math.min(3, c + 1)], 255);
            if (big) {
                put(buf, w, h, px, py - 1, pebble[Math.max(0, c - 1)], 255);
                put(buf, w, h, px + 1, py - 1, pebble[c], 255);
            }
        }
        return buf;
    }

    static byte[] buildScenery(Layout layout, Scene scene) {
        int w = layout.width;
        int h = layout.height;
        byte[] buf = new byte[w * h * 4];
        for (Rock r : scene.rocks) {
            if (r.back) {
                paintRock(buf, w, h, r);
            }
        }
        paintPot(buf, w, h, scene.pot);
        for (Rock r : scene.rocks) {
            if (!r.back) {
                paintRock(buf, w, h, r);
            }
        }
        paintCoral(buf, w, h, scene.coral);
        for (int i = 0; i < buf.length; i += 4) {
            if (buf[i + 3] == 0) {
                continue;
            }
            buf[i] = (byte) clampU8((buf[i] & 0xff) * 0.86 + 6);
            buf[i + 1] = (byte) clampU8((buf[i + 1] & 0xff) * 0.88 + 10);
            buf[i + 2] = (byte) clampU8((buf[i + 2] & 0xff) * 0.92 + 20);
        }
        return buf;
    }

    static byte[][] buildFarLayers(Layout layout, int seed) {
        int w = layout.width + FAR_MARGIN * 2;
        int h = layout.height;
        int top = layout.swimTop;
        int base = layout.sandTop;
        int span = Math.max(8, base - top);
        int sd = seed + 5;
        byte[][] out = new byte[FAR_SPECS.length][];
        for (int li = 0; li < FAR_SPECS.length; li++) {
            int[] L = FAR_SPECS[li];
            double k = L[0] / 100.0;
            int[] rock = {L[2], L[3], L[4]};
            int[] kelpCol = {L[5], L[6], L[7]};
            double hMul = L[8] / 100.0;
            int hills = L[9];
            int kelp = L[10];
            double kelpH = L[11] / 100.0;
            int spires = L[12];
            byte[] buf = new byte[w * h * 4];
            for (int a = 0; a < hills; a++) {
                double u = (a + 0.25 + hash2(a, li, sd) * 0.5) / hills;
                int cx = (int) Math.round(u * w);
                double edge = Math.abs(u - 0.5) * 2;
                int rx = (int) Math.round(w * (0.07 + hash2(a, li + 9, sd) * 0.07) * (1 + edge * 0.35));
                int ry = (int) Math.round(span * hMul * (0.45 + hash2(a, li + 17, sd) * 0.4) * (0.5 + edge * 0.95));
                boolean arch = a % 3 == 1 && ry > 16;
                double innerR = arch ? rx * 0.4 : 0;
                for (int x = cx - rx; x <= cx + rx; x++) {
                    double dx = (x - cx) / (double) rx;
                    if (Math.abs(dx) > 1) {
                        continue;
                    }
                    int colTop = (int) Math.round(base - ry * Math.pow(1 - dx * dx, 0.62)
                            * (0.84 + 0.16 * Math.sin(x * 0.7 + a * 2)));
                    for (int y = colTop; y <= base + 1; y++) {
                        if (arch) {
                            double ax = x - cx;
                            double ay = (y - base) * (rx / (double) ry) * 0.9;
                            if (ax * ax + ay * ay < innerR * innerR && y < base - 1) {
                                continue;
                            }
                        }
                        farPut(buf, w, h, x, y, rock, 1, k, top, span, layout);
                    }
                    farPut(buf, w, h, x, colTop, rock, 0.72, k, top, span, layout);
                }
            }
            for (int a = 0; a < spires; a++) {
                int cx = (int) Math.round(hash2(a, li + 70, sd) * w);
                int ww = 3 + (int) Math.round(hash2(a, li + 71, sd) * 4);
                int hh = (int) Math.round(span * hMul * (0.55 + hash2(a, li + 72, sd) * 0.4));
                for (int x = cx - ww; x <= cx + ww; x++) {
                    double t = Math.abs(x - cx) / (double) ww;
                    int colTop = (int) Math.round(base - hh * (1 - t * t * 0.55) + (x < cx ? 2 : 0));
                    for (int y = colTop; y <= base + 1; y++) {
                        farPut(buf, w, h, x, y, rock, 1, k, top, span, layout);
                    }
                }
            }
            for (int a = 0; a < kelp; a++) {
                int x0 = (int) Math.round(hash2(a, li + 40, sd) * w);
                int hh = (int) Math.round(span * kelpH * (0.55 + hash2(a, li + 50, sd) * 0.45));
                double ph = hash2(a, li + 60, sd) * 6;
                int thick = 1 + (a % 3 == 0 ? 1 : 0);
                for (int kk = 0; kk < hh; kk++) {
                    int bend = (int) Math.round(Math.sin(kk * 0.12 + ph) * (kk / (double) hh) * 3);
                    for (int tx = 0; tx < thick; tx++) {
                        farPut(buf, w, h, x0 + bend + tx, base - kk, kelpCol, 0.9, k, top, span, layout);
                    }
                    if (kk % 9 == 4 && kk < hh - 4) {
                        farPut(buf, w, h, x0 + bend + thick + (a % 2), base - kk, kelpCol, 0.8, k, top, span, layout);
                    }
                }
            }
            out[li] = buf;
        }
        return out;
    }

    private static void farPut(byte[] buf, int w, int h, int x, int y, int[] col, double boost,
                               double k, int top, int span, Layout layout) {
        if (x < 0 || x >= w || y < 0 || y >= h) {
            return;
        }
        double hf = Math.max(0, Math.min(1, (y - top) / (double) span));
        double kk = Math.min(1, k * (0.62 + 0.38 * hf) * boost);
        double q = Math.floor(kk * 12 + (BAYER8[y & 7][x & 7] + 0.5) / 64.0) / 12.0;
        int wx = Math.min(layout.width - 1, Math.max(0, x - FAR_MARGIN));
        int[] water = WATER_RAMP[waterRampIndex(wx, y, layout)];
        int i = (y * w + x) * 4;
        buf[i] = (byte) clampU8(water[0] + (col[0] - water[0]) * q);
        buf[i + 1] = (byte) clampU8(water[1] + (col[1] - water[1]) * q);
        buf[i + 2] = (byte) clampU8(water[2] + (col[2] - water[2]) * q);
        buf[i + 3] = (byte) 255;
    }

    private static boolean rockInside(int x, int y, Rock r) {
        double dx = (x + 0.5 - r.cx) / r.rx;
        double dy = (y + 0.5 - r.base) / r.ry;
        double wob = (hash2((int) Math.floor(x / 2.0), (int) Math.floor(y / 2.0), r.seed) - 0.5) * 0.22;
        return y <= r.base + 1 && dx * dx + dy * dy <= 1 + wob;
    }

    private static void paintRock(byte[] buf, int w, int h, Rock r) {
        int[][] rock = hexList(ROCK);
        int[][] moss = hexList(MOSS);
        int[] sand = hex(SAND[4]);
        for (int x = r.cx - r.rx - 2; x <= r.cx + r.rx + 2; x++) {
            for (int y = r.base - 1; y <= r.base + 2; y++) {
                if (!rockInside(x, y, r) && hash2(x, y, r.seed + 5) > 0.35) {
                    put(buf, w, h, x, y, sand, 255);
                }
            }
        }
        for (int x = r.cx - r.rx - 1; x <= r.cx + r.rx + 1; x++) {
            for (int y = r.base - r.ry - 1; y <= r.base + 1; y++) {
                if (!rockInside(x, y, r)) {
                    continue;
                }
                boolean edge = !rockInside(x - 1, y, r) || !rockInside(x + 1, y, r)
                        || !rockInside(x, y - 1, r) || !rockInside(x, y + 1, r);
                boolean above = !rockInside(x, y - 1, r) || !rockInside(x, y - 2, r) || !rockInside(x, y - 3, r);
                double dx = (x + 0.5 - r.cx) / r.rx;
                double dy = (y + 0.5 - r.base) / r.ry;
                double n = hash2(x, y, r.seed);
                double shade = 0.55 - dx * 0.35 + (dy + 0.5) * -0.6 + (n - 0.5) * 0.5;
                if (r.back) {
                    shade -= 0.35;
                }
                int idx = Math.max(1, Math.min(ROCK.length - 1, (int) Math.round(1 + shade * 3)));
                int[] col = rock[idx];
                if (edge && !above) {
                    col = rock[0];
                }
                if (above && n > 0.18 && !(r.back && n < 0.5)) {
                    int mi = Math.max(0, Math.min(MOSS.length - 1, (int) Math.round(
                            1 + (0.5 - dx * 0.4) * 2 + (n - 0.5) * 2 - (r.back ? 1 : 0))));
                    col = moss[mi];
                } else if (n > 0.93 && !edge) {
                    col = moss[1];
                }
                put(buf, w, h, x, y, col, 255);
            }
        }
    }

    private static void paintCoral(byte[] buf, int w, int h, Coral coral) {
        int[][] pal = hexList(CORAL);
        double s = coral.size;
        double[][] knobs = new double[14][3];
        for (int k = 0; k < 14; k++) {
            knobs[k][0] = coral.cx + (hash2(k, 1, 77) - 0.5) * s * 2.2;
            knobs[k][1] = coral.base - 2 - hash2(k, 2, 77) * s * 1.5;
            knobs[k][2] = 1.4 + hash2(k, 3, 77) * (s * 0.28);
        }
        java.util.Arrays.sort(knobs, (a, b) -> Double.compare(a[1], b[1]));
        for (double[] kn : knobs) {
            int r = (int) Math.ceil(kn[2]) + 1;
            for (int x = (int) Math.floor(kn[0] - r); x <= kn[0] + r; x++) {
                for (int y = (int) Math.floor(kn[1] - r); y <= kn[1] + r; y++) {
                    double dx = x + 0.5 - kn[0];
                    double dy = y + 0.5 - kn[1];
                    double d = Math.sqrt(dx * dx + dy * dy);
                    if (d > kn[2]) {
                        continue;
                    }
                    int idx = d > kn[2] - 0.9 ? 1 : (int) Math.round(3 - (dx + dy) / Math.max(1, kn[2]) * 1.2);
                    if (hash2(x, y, 79) > 0.85) {
                        idx += 1;
                    }
                    put(buf, w, h, x, y, pal[Math.max(0, Math.min(pal.length - 1, idx))], 255);
                }
            }
            for (int y = (int) Math.round(kn[1]); y <= coral.base; y++) {
                if (hash2((int) Math.round(kn[0]), y, 81) > 0.5) {
                    put(buf, w, h, (int) Math.round(kn[0]), y, pal[1], 255);
                }
            }
        }
    }

    private static boolean potBody(int x, int y, Pot pot) {
        double dx = (x + 0.5 - pot.cx) / (pot.r * 1.06);
        double dy = (y + 0.5 - pot.cy) / pot.r;
        return dx * dx + dy * dy <= 1;
    }

    private static boolean potNeck(int x, int y, Pot pot) {
        int top = pot.cy - pot.r - 3;
        double halfW = pot.r * 0.55;
        return y >= top && y <= pot.cy - pot.r + 3 && Math.abs(x + 0.5 - pot.cx) <= halfW;
    }

    private static double potHole(int x, int y, Pot pot) {
        double dx = (x + 0.5 - (pot.cx - pot.r * 0.2)) / (pot.r * 0.46);
        double dy = (y + 0.5 - (pot.cy + pot.r * 0.18)) / (pot.r * 0.5);
        return dx * dx + dy * dy;
    }

    private static void paintPot(byte[] buf, int w, int h, Pot pot) {
        int[][] pal = hexList(POT);
        int[][] rust = hexList(RUST);
        int[][] moss = hexList(MOSS);
        int r = pot.r + 4;
        int rimY = pot.cy - pot.r - 3;
        for (int x = pot.cx - r - 2; x <= pot.cx + r + 2; x++) {
            for (int y = rimY - 2; y <= pot.cy + pot.r + 1; y++) {
                boolean inBody = potBody(x, y, pot);
                boolean inNeck = potNeck(x, y, pot);
                double rdx = (x + 0.5 - pot.cx) / (pot.r * 0.78);
                double rdy = (y + 0.5 - rimY) / 2.2;
                boolean inRim = rdx * rdx + rdy * rdy <= 1;
                if (!inBody && !inNeck && !inRim) {
                    continue;
                }
                double n = hash2(x, y, 101);
                double dx = (x + 0.5 - pot.cx) / pot.r;
                double dy = (y + 0.5 - pot.cy) / pot.r;
                double shade = 0.6 - dx * 0.45 - dy * 0.45 + (n - 0.5) * 0.3;
                int[] col = pal[Math.max(1, Math.min(pal.length - 1, (int) Math.round(1 + shade * 3.2)))];
                if (inRim) {
                    double odx = (x + 0.5 - pot.cx) / (pot.r * 0.52);
                    double ody = (y + 0.5 - rimY) / 1.2;
                    if (odx * odx + ody * ody <= 1) {
                        col = pal[0];
                    } else {
                        col = pal[Math.max(3, Math.min(6, (int) Math.round(5 - dx * 1.5)))];
                    }
                } else {
                    double hd = potHole(x, y, pot);
                    if (hd <= 1) {
                        col = hd > 0.7 ? pal[1] : pal[0];
                        if (hd > 0.86 && dy < 0.18) {
                            col = pal[2];
                        }
                    } else {
                        boolean edge = !(potBody(x - 1, y, pot) || potNeck(x - 1, y, pot))
                                || !(potBody(x + 1, y, pot) || potNeck(x + 1, y, pot))
                                || !(potBody(x, y + 1, pot) || potNeck(x, y + 1, pot));
                        if (edge) {
                            col = pal[1];
                        }
                        double rn = hash2((int) Math.floor(x / 2.0), (int) Math.floor(y / 2.0), 103);
                        if (!edge && rn > 0.86) {
                            col = rust[(int) Math.floor(n * 3)];
                        }
                        if (!edge && hash2(x, y, 107) > 0.965) {
                            col = pal[1];
                        }
                        boolean shoulder = dy < -0.55 && dy > -0.95 && n > 0.35;
                        boolean foot = dy > 0.8 && n > 0.4;
                        if (shoulder || foot) {
                            col = moss[Math.min(MOSS.length - 1, 1 + (int) Math.floor(n * 3))];
                        }
                    }
                }
                put(buf, w, h, x, y, col, 255);
            }
        }
    }

    static BufferedImage rgbaToImage(int w, int h, byte[] buf, boolean alpha) {
        BufferedImage img = new BufferedImage(w, h,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int o = i * 4;
            int a = buf[o + 3] & 0xff;
            int r = buf[o] & 0xff;
            int g = buf[o + 1] & 0xff;
            int b = buf[o + 2] & 0xff;
            px[i] = (a << 24) | (r << 16) | (g << 8) | b;
        }
        img.setRGB(0, 0, w, h, px, 0, w);
        return img;
    }

    private static void put(byte[] buf, int w, int h, int x, int y, int[] rgb, int a) {
        if (x < 0 || y < 0 || x >= w || y >= h) {
            return;
        }
        int i = (y * w + x) * 4;
        buf[i] = (byte) rgb[0];
        buf[i + 1] = (byte) rgb[1];
        buf[i + 2] = (byte) rgb[2];
        buf[i + 3] = (byte) a;
    }

    private static int[][] waterRamp() {
        int[][] bands = hexList(WATER_BANDS);
        int[][] out = new int[WATER_RAMP_STEPS][3];
        int[] lt = {70, 160, 210};
        for (int i = 0; i < WATER_RAMP_STEPS; i++) {
            double f = (i / (double) (WATER_RAMP_STEPS - 1)) * (bands.length - 1);
            int a = Math.min(bands.length - 2, (int) Math.floor(f));
            double t = f - a;
            double lift = Math.sin(Math.PI * (i / (double) (WATER_RAMP_STEPS - 1))) * 0.14;
            for (int k = 0; k < 3; k++) {
                double c = bands[a][k] + (bands[a + 1][k] - bands[a][k]) * t;
                out[i][k] = (int) Math.round(c + (lt[k] - c) * lift);
            }
        }
        return out;
    }

    private static int[][] bayer8() {
        int[][] m = new int[8][8];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int v = 0;
                for (int b = 0; b < 3; b++) {
                    int bx = (x >> b) & 1;
                    int by = ((y >> b) & 1) ^ bx;
                    v = (v << 2) | (by << 1) | bx;
                }
                m[y][x] = v;
            }
        }
        return m;
    }

    private static int[][] hexList(String[] hexes) {
        int[][] out = new int[hexes.length][];
        for (int i = 0; i < hexes.length; i++) {
            out[i] = hex(hexes[i]);
        }
        return out;
    }

    private static int[] hex(String hex) {
        String h = hex.charAt(0) == '#' ? hex.substring(1) : hex;
        return new int[] {
                Integer.parseInt(h.substring(0, 2), 16),
                Integer.parseInt(h.substring(2, 4), 16),
                Integer.parseInt(h.substring(4, 6), 16)
        };
    }

    static int clampU8(double n) {
        if (Double.isNaN(n) || n <= 0) {
            return 0;
        }
        if (n >= 255) {
            return 255;
        }
        int f = (int) Math.floor(n + 0.5);
        if (Math.abs((f - n) - 0.5) < 1e-12 && (f & 1) != 0) {
            f--;
        }
        return Math.max(0, Math.min(255, f));
    }

    static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
