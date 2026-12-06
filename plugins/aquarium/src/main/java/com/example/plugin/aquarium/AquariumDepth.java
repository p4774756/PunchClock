package com.example.plugin.aquarium;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * #1472 三層視差（對齊網頁 pixel-aquarium-depth.js）：遠景跟指標同方向小幅位移、近景反方向位移較多，
 * 中景（魚、擺飾、點擊座標）不動。遠景有小魚、近景有半透明水草與大氣泡。
 * 省電時視差固定為 0、不畫遠景小魚與近景大氣泡。用自己的亂數，不影響主模擬。
 */
final class AquariumDepth {

    static final double PARALLAX_FAR = 2;
    static final double PARALLAX_NEAR = 5;
    static final double PARALLAX_Y_RATIO = 0.5;
    static final double PARALLAX_FOLLOW = 3;
    static final double PARALLAX_RETURN = 1.1;
    static final int FAR_FISH_COUNT = 5;
    static final double NEAR_BUBBLE_EVERY = 7;
    static final Color[] FAR_FISH_COLORS = {new Color(0x5F8FB4), new Color(0x6E9CBC), new Color(0x7AA7C2)};
    static final Color NEAR_FROND = new Color(0x0C2A1E);
    static final Color NEAR_FROND_LIGHT = new Color(0x2F5E3A);
    static final Color BUBBLE_RIM = new Color(0xA8E4FF);

    static final class FarFish {
        double x;
        double y;
        int dir;
        double speed;
        int w;
        double phase;
        int hue;
    }

    static final class NearBubble {
        double x;
        double y;
        int r;
        double phase;
    }

    private final Random rnd = new Random(1301);
    private AquariumBackdrop.Layout layout;
    private final List<FarFish> farFish = new ArrayList<>();
    private final List<NearBubble> bubbles = new ArrayList<>();
    private int[][] fronds;
    private double bubbleTimer;
    private boolean reduced;
    private double[] pointer;
    double farX;
    double farY;
    double nearX;
    double nearY;
    private double t;

    AquariumDepth(int width, int height) {
        resize(width, height);
    }

    void resize(int width, int height) {
        AquariumBackdrop.Layout next = new AquariumBackdrop.Layout(width, height);
        if (layout != null && layout.width == next.width && layout.height == next.height) {
            return;
        }
        layout = next;
        rnd.setSeed(next.width * 13L + 1301);
        farFish.clear();
        double top = next.swimTop + (next.sandTop - next.swimTop) * 0.15;
        double span = (next.sandTop - next.swimTop) * 0.5;
        for (int i = 0; i < FAR_FISH_COUNT; i++) {
            FarFish f = new FarFish();
            f.x = rnd.nextDouble() * next.width;
            f.y = top + rnd.nextDouble() * span;
            f.dir = rnd.nextDouble() < 0.5 ? -1 : 1;
            f.speed = 2.5 + rnd.nextDouble() * 2.5;
            f.w = 4 + rnd.nextInt(3);
            f.phase = rnd.nextDouble() * 6;
            f.hue = rnd.nextInt(3);
            farFish.add(f);
        }
        int h = next.sandTop - next.swimTop;
        fronds = new int[][] {
            {(int) Math.round(next.width * 0.045), (int) Math.round(h * 0.46), 4, 3, 3},
            {(int) Math.round(next.width * 0.125), (int) Math.round(h * 0.3), 3, 2, 14},
            {(int) Math.round(next.width * 0.935), (int) Math.round(h * 0.4), 4, 3, 22},
        };
        bubbles.clear();
        bubbleTimer = rnd.nextDouble() * NEAR_BUBBLE_EVERY;
    }

    boolean reduced() {
        return reduced;
    }

    void setReduced(boolean on) {
        reduced = on;
        if (on) {
            farX = farY = nearX = nearY = 0;
            bubbles.clear();
        }
    }

    /** 指標位置 -1..1；null 代表離開畫面（慢慢回中）。 */
    void setPointer(Double nx, Double ny) {
        pointer = nx == null || ny == null ? null : new double[] {clampUnit(nx), clampUnit(ny)};
    }

    static double clampUnit(double v) {
        if (!Double.isFinite(v)) {
            return 0;
        }
        return Math.max(-1, Math.min(1, v));
    }

    void step(double dt) {
        t += dt;
        if (reduced) {
            farX = farY = nearX = nearY = 0;
            return;
        }
        double px = pointer == null ? 0 : pointer[0];
        double py = pointer == null ? 0 : pointer[1];
        double k = Math.min(1, dt * (pointer != null ? PARALLAX_FOLLOW : PARALLAX_RETURN));
        farX = clamp(farX + (px * PARALLAX_FAR - farX) * k, PARALLAX_FAR);
        farY = clamp(farY + (py * PARALLAX_FAR * PARALLAX_Y_RATIO - farY) * k, PARALLAX_FAR * PARALLAX_Y_RATIO);
        nearX = clamp(nearX + (-px * PARALLAX_NEAR - nearX) * k, PARALLAX_NEAR);
        nearY = clamp(nearY + (-py * PARALLAX_NEAR * PARALLAX_Y_RATIO - nearY) * k, PARALLAX_NEAR * PARALLAX_Y_RATIO);
        for (FarFish f : farFish) {
            f.x += f.dir * f.speed * dt;
            f.phase += dt;
            if (f.x < -10) {
                f.x = layout.width + 8;
            }
            if (f.x > layout.width + 10) {
                f.x = -8;
            }
        }
        bubbleTimer -= dt;
        if (bubbleTimer <= 0) {
            bubbleTimer = NEAR_BUBBLE_EVERY * (0.7 + rnd.nextDouble() * 0.8);
            boolean left = rnd.nextDouble() < 0.5;
            NearBubble b = new NearBubble();
            b.x = left ? 6 + rnd.nextDouble() * layout.width * 0.1 : layout.width * (0.9 + rnd.nextDouble() * 0.08);
            b.y = layout.sandTop - 2;
            b.r = 3 + rnd.nextInt(2);
            b.phase = rnd.nextDouble() * 6;
            bubbles.add(b);
        }
        for (Iterator<NearBubble> it = bubbles.iterator(); it.hasNext(); ) {
            NearBubble b = it.next();
            b.y -= (9 + b.r) * dt;
            b.phase += dt * 1.6;
            if (b.y < layout.surface - 4) {
                it.remove();
            }
        }
    }

    private static double clamp(double v, double m) {
        return Math.max(-m, Math.min(m, v));
    }

    List<NearBubble> nearBubbles() {
        return bubbles;
    }

    /** 遠景小魚（帶水色的小剪影）；省電時不畫。 */
    void drawFarFish(Graphics2D g) {
        if (reduced) {
            return;
        }
        int ox = (int) Math.round(farX);
        int oy = (int) Math.round(farY);
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.55f));
        for (FarFish f : farFish) {
            g.setColor(FAR_FISH_COLORS[f.hue % FAR_FISH_COLORS.length]);
            int x = (int) Math.round(f.x) + ox;
            int y = (int) Math.round(f.y + Math.sin(f.phase * 0.9) * 1.2) + oy;
            g.fillRect(x - f.w / 2, y, f.w, 2);
            int tail = f.dir > 0 ? x - f.w / 2 - 1 : x + (f.w + 1) / 2;
            g.fillRect(tail, y - ((int) Math.floor(f.phase * 3) % 2), 1, 2);
        }
        g.setComposite(old);
    }

    /** 近景：半透明深色前景水草與貼玻璃的大氣泡，跟指標反方向位移。 */
    void drawNear(Graphics2D g) {
        int ox = (int) Math.round(nearX);
        int oy = (int) Math.round(nearY);
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
        for (int[] f : fronds) {
            int fx = f[0];
            int fh = f[1];
            int thick = f[2];
            int amp = f[3];
            double phase = f[4] / 10.0;
            int base = layout.sandTop + 6 + oy;
            for (int k = 0; k < fh; k++) {
                double u = k / (double) fh;
                double sway = reduced ? 0 : Math.sin(t * 0.6 + phase + k * 0.08) * Math.pow(u, 1.2) * amp;
                int x = (int) Math.round(fx + sway) + ox;
                int th = k > fh - 5 ? 1 : thick;
                g.setColor(NEAR_FROND);
                g.fillRect(x, base - k, th, 1);
                g.setColor(NEAR_FROND_LIGHT);
                g.fillRect(x, base - k, 1, 1);
                if (k % 5 == 0 && k > 3 && k < fh - 3) {
                    boolean side = (k / 5) % 2 == 0;
                    g.setColor(NEAR_FROND);
                    g.fillRect(side ? x + th : x - 3, base - k - 1, 3, 2);
                }
            }
        }
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
        g.setColor(BUBBLE_RIM);
        for (NearBubble b : bubbles) {
            int x = (int) Math.round(b.x + Math.sin(b.phase) * 1.5) + ox;
            int y = (int) Math.round(b.y) + oy;
            int r = b.r;
            g.fillRect(x - r + 1, y - r, r * 2 - 2, 1);
            g.fillRect(x - r + 1, y + r - 1, r * 2 - 2, 1);
            g.fillRect(x - r, y - r + 1, 1, r * 2 - 2);
            g.fillRect(x + r - 1, y - r + 1, 1, r * 2 - 2);
            g.setColor(Color.WHITE);
            g.fillRect(x - r + 2, y - r + 2, 1, 1);
            g.setColor(BUBBLE_RIM);
        }
        g.setComposite(old);
    }
}
