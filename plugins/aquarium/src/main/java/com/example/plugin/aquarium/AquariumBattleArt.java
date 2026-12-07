package com.example.plugin.aquarium;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/** #1513 對戰的像素演出：艇身上方的小愛心、無敵時閃爍、和平模式的淡泡泡罩、沉沒時翻覆。 */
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

    /** 沉沒時把艇的圖上下翻轉（快取）。 */
    static BufferedImage flipped(BufferedImage src) {
        return FLIPPED.computeIfAbsent(src, s -> {
            BufferedImage out = new BufferedImage(s.getWidth(), s.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(s, 0, s.getHeight(), s.getWidth(), -s.getHeight(), null);
            g.dispose();
            return out;
        });
    }
}
