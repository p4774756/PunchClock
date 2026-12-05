package com.example.plugin.aquarium;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;

/** 把魚缸畫在 {@link AquariumSim#W}×{@link AquariumSim#H} 的小畫布上（之後放大成像素風）。 */
final class AquariumArt {

    private static final Color SAND = new Color(0xC9B27C);
    private static final Color SAND_DARK = new Color(0xA8945F);

    private AquariumArt() {
    }

    static void paint(Graphics2D g, AquariumSim sim, AquariumState state, double time) {
        background(g, state != null && !state.clear, time);
        for (AquariumSim.Bubble b : sim.bubbles()) {
            g.setColor(new Color(220, 240, 255, 200));
            g.drawRect((int) b.x, (int) b.y, b.size - 1, b.size - 1);
        }
        for (AquariumSim.Food f : sim.food()) {
            g.setColor(new Color(0xE8B04A));
            g.fillRect((int) f.x, (int) f.y, 2, 2);
        }
        for (AquariumSim.Swimmer s : sim.swimmers()) {
            creature(g, s, time);
        }
    }

    static void background(Graphics2D g, boolean murky, double time) {
        int w = AquariumSim.W;
        int h = AquariumSim.H;
        g.setPaint(new GradientPaint(0, 0, new Color(0x3E8FC9), 0, h, new Color(0x123B63)));
        g.fillRect(0, 0, w, h);
        // 階梯狀水光：幾道淡淡的斜帶，隨時間慢慢飄
        g.setColor(new Color(255, 255, 255, 18));
        for (int i = 0; i < 5; i++) {
            int x = (int) ((i * 37 + time * 3) % (w + 30)) - 15;
            for (int y = 0; y < AquariumSim.FLOOR; y += 2) {
                g.fillRect(x + y / 3, y, 4, 2);
            }
        }
        g.setColor(SAND);
        g.fillRect(0, AquariumSim.FLOOR + 3, w, h - AquariumSim.FLOOR - 3);
        g.setColor(SAND_DARK);
        for (int x = 0; x < w; x += 7) {
            g.fillRect(x + (x * 13) % 5, AquariumSim.FLOOR + 5 + (x * 7) % 6, 2, 1);
        }
        seaweed(g, 14, time, new Color(0x2F8F4E));
        seaweed(g, 57, time + 1, new Color(0x3AA55C));
        seaweed(g, 131, time + 2, new Color(0x2F8F4E));
        seaweed(g, 148, time + 3, new Color(0x3AA55C));
        if (murky) {
            g.setColor(new Color(90, 120, 40, 60));
            g.fillRect(0, 0, w, h);
        }
    }

    private static void seaweed(Graphics2D g, int x, double time, Color c) {
        g.setColor(c);
        int top = AquariumSim.FLOOR - 14;
        for (int y = AquariumSim.FLOOR + 3; y > top; y--) {
            int sway = (int) Math.round(Math.sin(time * 1.4 + y * 0.35 + x) * 1.5);
            g.fillRect(x + sway, y, 2, 1);
        }
    }

    // ------------------------------------------------------------------ 生物

    private static void creature(Graphics2D g, AquariumSim.Swimmer s, double time) {
        AquariumState.Creature c = s.creature;
        int x = (int) Math.round(s.x);
        int y = (int) Math.round(s.y);
        boolean fry = "fry".equals(c.stage);
        double wag = Math.sin(time * 9 + s.phase);
        switch (c.species) {
            case "tetra":
                fish(g, x, y, s.dir, fry ? 7 : 11, fry ? 3 : 5, new Color(0x6FB7E8), new Color(0xE0463C), wag, 0);
                break;
            case "clown":
                fish(g, x, y, s.dir, fry ? 8 : 13, fry ? 4 : 7, new Color(0xF28C28), Color.WHITE, wag, 1);
                break;
            case "angelfish":
                fish(g, x, y, s.dir, fry ? 8 : 12, fry ? 5 : 10, new Color(0xD9DEE6), new Color(0x4A4F5A), wag, 2);
                break;
            case "tang":
                fish(g, x, y, s.dir, fry ? 8 : 13, fry ? 4 : 8, new Color(0xF5D327), new Color(0x2B59C3), wag, 3);
                break;
            case "puffer":
                fish(g, x, y, s.dir, fry ? 7 : 11, fry ? 5 : 9, new Color(0xE7D3A0), new Color(0x8A6D3B), wag, 4);
                break;
            case "seahorse":
                seahorse(g, x, y, s.dir, fry, wag);
                break;
            case "jelly":
                jelly(g, x, y, fry, time + s.phase);
                break;
            case "shrimp":
                shrimp(g, x, y, s.dir, wag);
                break;
            case "crab":
                crab(g, x, y, wag);
                break;
            case "turtle":
                turtle(g, x, y, s.dir, wag);
                break;
            default:
                fish(g, x, y, s.dir, 10, 5, new Color(0xAAAAAA), Color.DARK_GRAY, wag, 0);
                break;
        }
        if (c.shiny && ((int) (time * 4) + c.variantSeed) % 3 == 0) {
            g.setColor(new Color(255, 255, 200));
            g.fillRect(x - 5, y - 6, 1, 3);
            g.fillRect(x - 6, y - 5, 3, 1);
        }
    }

    /** 往 dir 方向翻轉的小方塊：dx 為「朝右時」相對中心的位移。 */
    private static void r(Graphics2D g, int cx, int cy, int dir, int dx, int dy, int w, int h, Color c) {
        g.setColor(c);
        int x = dir > 0 ? cx + dx : cx - dx - w + 1;
        g.fillRect(x, cy + dy, w, h);
    }

    private static void fish(Graphics2D g, int cx, int cy, int dir, int len, int h,
                             Color body, Color accent, double wag, int kind) {
        int half = len / 2;
        // 身體：逐欄畫橢圓
        for (int i = 0; i < len; i++) {
            double t = (i - (len - 1) / 2.0) / (len / 2.0);
            int colH = Math.max(1, (int) Math.round(h * Math.sqrt(Math.max(0, 1 - t * t))));
            int top = -colH / 2;
            Color c = body;
            if (kind == 0 && Math.abs(colH / 2 + top) <= 1 && i > 1 && i < len - 2) {
                c = accent; // 燈魚的紅色縱紋
            }
            r(g, cx, cy, dir, i - half, top, 1, colH, c);
            if (kind == 1 && (i == len / 3 || i == (len * 2) / 3)) {
                r(g, cx, cy, dir, i - half, top, 1, colH, accent); // 小丑魚白帶
            }
            if (kind == 3 && i > len / 2) {
                r(g, cx, cy, dir, i - half, top, 1, colH, accent);
            }
            if (kind == 4 && (i + colH) % 3 == 0 && i > 2) {
                r(g, cx, cy, dir, i - half, top + colH / 2, 1, 1, accent);
            }
        }
        // 尾巴
        int tail = Math.max(2, len / 4);
        int wagPx = wag > 0.3 ? 1 : (wag < -0.3 ? -1 : 0);
        for (int i = 0; i < tail; i++) {
            int th = 1 + i * 2;
            r(g, cx, cy, dir, -half - 1 - i, -th / 2 + wagPx, 1, th, kind == 3 ? accent : body);
        }
        if (kind == 2) { // 神仙魚的背鰭與腹鰭
            for (int i = 0; i < h / 2 + 2; i++) {
                r(g, cx, cy, dir, -1 + i / 2, -h / 2 - 1 - i, 1, 1, accent);
                r(g, cx, cy, dir, -1 + i / 2, h / 2 + i, 1, 1, accent);
            }
        }
        // 眼睛
        r(g, cx, cy, dir, half - 2, -Math.max(1, h / 4), 1, 1, Color.BLACK);
        if (h >= 6) {
            r(g, cx, cy, dir, half - 3, -Math.max(1, h / 4), 1, 1, Color.WHITE);
        }
    }

    private static void seahorse(Graphics2D g, int x, int y, int dir, boolean fry, double wag) {
        Color body = new Color(0xE9A23B);
        int hgt = fry ? 8 : 13;
        for (int i = 0; i < hgt; i++) {
            int curve = i > hgt - 4 ? (hgt - i) / 2 : 0;
            r(g, x, y, dir, curve, -hgt / 2 + i, 3, 1, body);
        }
        r(g, x, y, dir, 3, -hgt / 2, 3, 2, body); // 嘴
        r(g, x, y, dir, 1, -hgt / 2 + 1, 1, 1, Color.BLACK);
        r(g, x, y, dir, -1, -hgt / 2 + 3 + (wag > 0 ? 1 : 0), 1, 3, new Color(0xF7D08A));
    }

    private static void jelly(Graphics2D g, int x, int y, boolean fry, double t) {
        int w = fry ? 6 : 10;
        int pulse = (int) Math.round(Math.sin(t * 3));
        Color bell = new Color(0xF2A8D8);
        for (int i = 0; i < w; i++) {
            double u = (i - (w - 1) / 2.0) / (w / 2.0);
            int colH = Math.max(1, (int) Math.round((w / 2.0 + pulse) * Math.sqrt(Math.max(0, 1 - u * u))));
            g.setColor(bell);
            g.fillRect(x - w / 2 + i, y - colH, 1, colH);
        }
        g.setColor(new Color(255, 255, 255, 150));
        g.fillRect(x - 1, y - 3, 2, 1);
        g.setColor(new Color(0xF7C8E8));
        for (int i = 0; i < w; i += 2) {
            int len = 3 + (i % 3) + (fry ? 0 : 2);
            for (int k = 0; k < len; k++) {
                g.fillRect(x - w / 2 + i + (int) Math.round(Math.sin(t * 2 + k * 0.8 + i)), y + k, 1, 1);
            }
        }
    }

    private static void shrimp(Graphics2D g, int x, int y, int dir, double wag) {
        Color c = new Color(0xF08A7A);
        for (int i = 0; i < 6; i++) {
            r(g, x, y, dir, -3 + i, -2 + (i > 3 ? 1 : 0) - (i == 2 ? 1 : 0), 1, 3, c);
        }
        r(g, x, y, dir, -4, 0, 1, 2, c);
        r(g, x, y, dir, 3, -2, 1, 1, Color.BLACK);
        r(g, x, y, dir, 4, -2, 3, 1, new Color(0xF4B3A8));
        r(g, x, y, dir, -2 + (wag > 0 ? 1 : 0), 1, 1, 2, new Color(0xB8584A));
    }

    private static void crab(Graphics2D g, int x, int y, double wag) {
        Color c = new Color(0xD8503A);
        for (int i = -4; i <= 4; i++) {
            g.setColor(c);
            g.fillRect(x + i, y - 3 + (Math.abs(i) > 3 ? 1 : 0), 1, 4 - (Math.abs(i) > 3 ? 1 : 0));
        }
        g.fillRect(x - 6, y - 5, 2, 2);
        g.fillRect(x + 5, y - 5, 2, 2);
        g.setColor(Color.BLACK);
        g.fillRect(x - 2, y - 4, 1, 1);
        g.fillRect(x + 2, y - 4, 1, 1);
        g.setColor(new Color(0xA03828));
        int leg = wag > 0 ? 1 : 0;
        for (int i = 0; i < 3; i++) {
            g.fillRect(x - 5 - leg, y + 1 + i % 2, 1, 1);
            g.fillRect(x + 5 + leg, y + 1 + i % 2, 1, 1);
        }
    }

    private static void turtle(Graphics2D g, int x, int y, int dir, double wag) {
        Color shell = new Color(0x4C8A3C);
        for (int i = 0; i < 12; i++) {
            double u = (i - 5.5) / 6.0;
            int colH = Math.max(1, (int) Math.round(6 * Math.sqrt(Math.max(0, 1 - u * u))));
            r(g, x, y, dir, i - 6, -colH, 1, colH, i % 4 == 0 ? new Color(0x376B2C) : shell);
        }
        r(g, x, y, dir, 6, -4, 3, 3, new Color(0x9CBF6B));
        r(g, x, y, dir, 8, -4, 1, 1, Color.BLACK);
        int flip = wag > 0 ? 1 : 0;
        r(g, x, y, dir, 3, 0 + flip, 3, 2, new Color(0x9CBF6B));
        r(g, x, y, dir, -5, 0 + (1 - flip), 3, 2, new Color(0x9CBF6B));
        r(g, x, y, dir, -7, -2, 2, 1, new Color(0x9CBF6B));
    }
}
