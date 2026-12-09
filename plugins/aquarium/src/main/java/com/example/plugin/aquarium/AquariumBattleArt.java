package com.example.plugin.aquarium;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** #1513 對戰的像素演出：潛水員上方的小愛心、無敵時閃爍、和平模式的淡泡泡罩；#1573 被擊中時頭朝上往上飄。 */
final class AquariumBattleArt {

    static final Color HEART = new Color(0xFF5A6E);
    static final Color HEART_DARK = new Color(0x9C2B3E);
    static final Color HEART_EMPTY = new Color(0x2A3F5C);
    static final Color HEART_SHINE = new Color(0xFFD0D6);
    static final Color PEACE_RING = new Color(0xBFEFFF);

    private AquariumBattleArt() {
    }

    /** 5×4 的像素愛心形狀（1＝填色）。 */
    private static final int[][] HEART_MASK = {
        {0, 1, 0, 1, 0},
        {1, 1, 1, 1, 1},
        {0, 1, 1, 1, 0},
        {0, 0, 1, 0, 0},
    };

    /** 畫一台艇上方的血量（每顆心 2 個半格）；沒有對戰資訊或沉沒時不畫。 */
    static void drawHearts(Graphics2D g, AquariumSubmarine m, double time) {
        if (m.hp < 0 || m.sunk) {
            return;
        }
        if (m.peace) {
            drawPeaceRing(g, m, time);
            return;
        }
        if (m.invul && ((int) Math.floor(time * 10) & 1) == 0) {
            return;
        }
        int hearts = (m.maxHp + 1) / 2;
        int totalW = hearts * 6 - 1;
        int x0 = (int) Math.round(m.drawX()) - totalW / 2;
        int y0 = (int) Math.round(m.drawY(time) - AquariumSubmarine.H / 2 * AquariumZ.scale(m.z)) - 6;
        for (int i = 0; i < hearts; i++) {
            int left = m.hp - i * 2;
            int fill = left >= 2 ? 5 : (left == 1 ? 3 : 0);
            drawHeart(g, x0 + i * 6, y0, fill);
        }
        // #1517 手上的道具：愛心右邊一個小圖示＋剩餘次數點點
        if (m.item != null) {
            int ix = x0 + totalW + 2;
            drawIcon(g, m.item, ix, y0 - 1);
            g.setColor(new Color(0xF4FBFF));
            for (int i = 0; i < m.charges && i < 3; i++) {
                g.fillRect(ix + 6, y0 + i * 2 - 1, 1, 1);
            }
        }
    }

    /** #1517 護盾泡泡罩與雷射蓄力時艇頭發亮（沒有對戰資訊或沉沒時不畫）。 */
    static void drawAura(Graphics2D g, AquariumSubmarine m, double time) {
        if (m.hp < 0 || m.sunk) {
            return;
        }
        int x = (int) Math.round(m.drawX());
        int y = (int) Math.round(m.drawY(time));
        Composite old = g.getComposite();
        if (m.shield) {
            // #1573 泡泡罩：半透明的大泡泡把潛水員包起來，左上有亮光、邊上冒小泡
            int r = (int) Math.round(AquariumSubmarine.W / 2) + 3;
            float a = 0.5f + 0.12f * (float) Math.sin(time * 5);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.16f));
            g.setColor(SHIELD);
            g.fillOval(x - r, y - r + 2, r * 2, r * 2 - 4);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            g.drawOval(x - r, y - r + 2, r * 2, r * 2 - 4);
            g.setColor(Color.WHITE);
            g.fillRect(x - r / 2 - 2, y - r / 2 + 1, 3, 1);
            g.fillRect(x - r / 2 - 3, y - r / 2 + 2, 1, 2);
            int t = (int) Math.floor(time * 3) % 3;
            g.setColor(SHIELD);
            g.fillRect(x + r - 1, y - r / 2 - t, 1, 1);
            g.fillRect(x + r - 3, y - r / 2 - 3 - t, 1, 1);
        }
        if (m.charging) {
            int nose = x + (m.dir < 0 ? -1 : 1) * (int) Math.round(AquariumSubmarine.W / 2 + 1);
            float a = 0.65f + 0.35f * (float) Math.abs(Math.sin(time * 14));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a * 0.5f));
            g.setColor(LASER_GLOW);
            g.fillOval(nose - 5, y - 5, 11, 11);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
            g.fillRect(nose - 2, y - 2, 5, 5);
            g.setColor(LASER_CORE);
            g.fillRect(nose - 1, y - 1, 3, 3);
        }
        g.setComposite(old);
    }

    static final Color SHIELD = new Color(0x8FE3FF);
    /** #1573 雷射改成水下手電筒：暖白光。 */
    static final Color LASER_GLOW = new Color(0xFFE38A);
    static final Color LASER_CORE = new Color(0xFFFDF0);
    static final Color TORCH_BODY = new Color(0x5B6576);
    static final Color HOMING = new Color(0xFF8FD0);
    static final Color MINE_BODY = new Color(0x2B2F3A);
    static final Color MINE_SPIKE = new Color(0x6E7686);
    static final Color MINE_LIGHT = new Color(0xFF4A4A);
    static final Color SONAR = new Color(0x9CF2E8);
    static final Color ITEM_GLOW = new Color(0xFFF3A6);

    /** 5×5 像素的道具小圖示（左上角在 x, y）。 */
    static void drawIcon(Graphics2D g, String kind, int x, int y) {
        switch (kind == null ? "" : kind) {
            case "laser":
                // 水下手電筒：灰色筒身、亮黃燈頭、往右一小撮光
                g.setColor(TORCH_BODY);
                g.fillRect(x, y + 2, 3, 1);
                g.setColor(LASER_GLOW);
                g.fillRect(x + 3, y + 1, 1, 3);
                g.setColor(LASER_CORE);
                g.fillRect(x + 4, y + 2, 1, 1);
                g.setColor(LASER_GLOW);
                g.fillRect(x + 4, y, 1, 1);
                g.fillRect(x + 4, y + 4, 1, 1);
                break;
            case "homing":
                g.setColor(HOMING);
                g.fillRect(x + 1, y + 1, 3, 3);
                g.setColor(Color.WHITE);
                g.fillRect(x + 1, y + 1, 1, 1);
                g.setColor(HOMING);
                g.fillRect(x, y + 4, 1, 1);
                break;
            case "mine":
                g.setColor(MINE_SPIKE);
                g.fillRect(x + 2, y, 1, 5);
                g.fillRect(x, y + 2, 5, 1);
                g.setColor(MINE_BODY);
                g.fillRect(x + 1, y + 1, 3, 3);
                g.setColor(MINE_LIGHT);
                g.fillRect(x + 2, y + 2, 1, 1);
                break;
            case "sonar":
                g.setColor(SONAR);
                g.fillRect(x, y + 2, 1, 1);
                g.fillRect(x + 2, y + 1, 1, 3);
                g.fillRect(x + 4, y, 1, 5);
                break;
            case "shield":
                // 泡泡罩：一顆圓泡泡
                g.setColor(SHIELD);
                g.fillRect(x + 1, y, 3, 1);
                g.fillRect(x + 1, y + 4, 3, 1);
                g.fillRect(x, y + 1, 1, 3);
                g.fillRect(x + 4, y + 1, 1, 3);
                g.setColor(Color.WHITE);
                g.fillRect(x + 1, y + 1, 1, 1);
                break;
            default:
                break;
        }
    }

    /** #1517 場上物件與短暫特效：道具泡泡、水雷、追蹤泡泡、雷射光束、聲納波紋。 */
    static void drawObjects(Graphics2D g, AquariumSim sim, AquariumBattleView view, double time, boolean reduced) {
        Composite old = g.getComposite();
        for (AquariumBattleView.Thing t : view.items.values()) {
            int x = (int) Math.round(t.x);
            int y = (int) Math.round(t.y + Math.sin(time * 2.2 + t.x) * 1.2);
            float glow = reduced ? 0.35f : 0.25f + 0.2f * (float) Math.abs(Math.sin(time * 3 + t.x));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, glow));
            g.setColor(ITEM_GLOW);
            g.fillOval(x - 7, y - 7, 15, 15);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.85f));
            g.setColor(new Color(0xE8FBFF));
            g.drawOval(x - 5, y - 5, 10, 10);
            g.setComposite(old);
            drawIcon(g, t.kind, x - 2, y - 2);
            if (!reduced && ((int) Math.floor(time * 4 + t.x) & 3) == 0) {
                g.setColor(Color.WHITE);
                g.fillRect(x + 4, y - 5, 1, 1);
            }
        }
        for (AquariumBattleView.Thing t : view.mines.values()) {
            int x = (int) Math.round(t.x);
            int y = (int) Math.round(t.y + Math.sin(time * 1.1 + t.x) * 1.0);
            g.setColor(MINE_SPIKE);
            g.fillRect(x - 4, y, 9, 1);
            g.fillRect(x, y - 4, 1, 9);
            g.fillRect(x - 3, y - 3, 1, 1);
            g.fillRect(x + 3, y - 3, 1, 1);
            g.fillRect(x - 3, y + 3, 1, 1);
            g.fillRect(x + 3, y + 3, 1, 1);
            g.setColor(MINE_BODY);
            g.fillOval(x - 3, y - 3, 7, 7);
            g.setColor(((int) Math.floor(time * 3) & 1) == 0 ? MINE_LIGHT : MINE_BODY);
            g.fillRect(x, y - 1, 1, 1);
        }
        for (AquariumBattleView.Thing t : view.homing.values()) {
            int x = (int) Math.round(t.x);
            int y = (int) Math.round(t.y);
            g.setColor(HOMING);
            g.fillOval(x - 2, y - 2, 5, 5);
            g.setColor(Color.WHITE);
            g.fillRect(x - 1, y - 1, 1, 1);
            if (!reduced) {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
                g.setColor(HOMING);
                g.fillRect((int) Math.round(x - t.dx * 4), (int) Math.round(y - t.du * 3), 2, 2);
                g.setComposite(old);
            }
        }
        for (AquariumBattleView.Fx f : view.fx) {
            double k = 1 - f.t / f.life;
            if ("laser".equals(f.type)) {
                int x0 = (int) Math.round(f.x);
                int y = (int) Math.round(f.y);
                int x1 = f.dir > 0 ? sim.width() : 0;
                int lo = Math.min(x0, x1);
                int len = Math.abs(x1 - x0);
                // #1573 水下手電筒的光束：越遠越寬越淡（外圈棋盤抖色），中間一條亮白芯
                float a = (float) Math.max(0, k);
                for (int i = 0; i < len; i += 2) {
                    int px = f.dir > 0 ? x0 + i : x0 - i - 2;
                    double far = len <= 0 ? 0 : i / (double) len;
                    int half = 1 + (int) Math.round(Math.min(1, far * 1.6) * 8);
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a * (float) (0.6 * (1 - far * 0.55))));
                    g.setColor(LASER_GLOW);
                    for (int dy = -half; dy <= half; dy++) {
                        if (Math.abs(dy) > 1 && ((i / 2 + dy) & 1) != 0) {
                            continue;
                        }
                        g.fillRect(px, y + dy, 2, 1);
                    }
                }
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                g.setColor(LASER_CORE);
                g.fillRect(lo, y, len, 1);
                g.setComposite(old);
            } else if ("sonar".equals(f.type)) {
                int rings = reduced ? 1 : 2;
                for (int i = 0; i < rings; i++) {
                    double r = 6 + (f.t / f.life) * 46 - i * 10;
                    if (r <= 2) {
                        continue;
                    }
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, k * 0.8)));
                    g.setColor(SONAR);
                    int ri = (int) Math.round(r);
                    g.drawOval((int) Math.round(f.x) - ri, (int) Math.round(f.y) - ri / 2, ri * 2, ri);
                    g.setComposite(old);
                }
            }
        }
        g.setComposite(old);
    }

    /** fill：填色的欄數（5＝滿、3＝半顆、0＝空）。 */
    private static void drawHeart(Graphics2D g, int x, int y, int fill) {
        for (int r = 0; r < HEART_MASK.length; r++) {
            for (int c = 0; c < HEART_MASK[r].length; c++) {
                if (HEART_MASK[r][c] == 0) {
                    continue;
                }
                g.setColor(c < fill ? (r == 3 ? HEART_DARK : HEART) : HEART_EMPTY);
                g.fillRect(x + c, y + r, 1, 1);
            }
        }
        if (fill > 1) {
            g.setColor(HEART_SHINE);
            g.fillRect(x + 1, y + 1, 1, 1);
        }
    }

    private static void drawPeaceRing(Graphics2D g, AquariumSubmarine m, double time) {
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
        g.setColor(PEACE_RING);
        int r = (int) Math.round(AquariumSubmarine.W / 2) + 2;
        int x = (int) Math.round(m.drawX());
        int y = (int) Math.round(m.drawY(time));
        g.drawOval(x - r, y - r + 2, r * 2, r * 2 - 4);
        g.setComposite(old);
    }

    private static final java.util.Map<BufferedImage, BufferedImage> FLIPPED =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** #1573 被擊中時把潛水員轉成頭朝上（往右的圖逆時針、往左的圖順時針轉 90 度；快取）。 */
    static BufferedImage floatingUp(BufferedImage src, int dir) {
        if (src == null) {
            return null;
        }
        java.util.Map<BufferedImage, BufferedImage> cache = dir < 0 ? UP_FROM_LEFT : FLIPPED;
        return cache.computeIfAbsent(src, s -> {
            int w = s.getWidth();
            int h = s.getHeight();
            BufferedImage out = new BufferedImage(h, w, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = s.getRGB(x, y);
                    if (dir < 0) {
                        out.setRGB(h - 1 - y, x, argb);
                    } else {
                        out.setRGB(y, w - 1 - x, argb);
                    }
                }
            }
            return out;
        });
    }

    private static final java.util.Map<BufferedImage, BufferedImage> UP_FROM_LEFT =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
}
