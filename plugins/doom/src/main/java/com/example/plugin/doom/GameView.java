package com.example.plugin.doom;

import com.example.ui.UiFonts;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * 遊戲畫面（#1644）：把引擎的 320×200 畫面以 4:3 等比、最近鄰放大畫出來，顆粒清楚。
 * 沒在玩或暫停時疊一行提示字。引擎執行緒呼叫 {@link #accept}，雙緩衝交換，不在 EDT 做拷貝以外的事。
 */
final class GameView extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final Color BG = new Color(16, 16, 16);

    private final Object lock = new Object();
    private BufferedImage front;
    private BufferedImage back;
    private String overlay = "";
    private volatile long frames;

    GameView() {
        setOpaque(true);
        setFocusable(true);
        // Tab 是 Doom 的自動地圖，不要被 Swing 拿去切換焦點
        setFocusTraversalKeysEnabled(false);
        setPreferredSize(new Dimension(640, 480));
        setMinimumSize(new Dimension(320, 240));
    }

    /** 引擎執行緒：拷貝一張畫面並要求重畫。 */
    void accept(Image image) {
        int w = image.getWidth(null);
        int h = image.getHeight(null);
        if (w <= 0 || h <= 0) {
            return;
        }
        BufferedImage target;
        synchronized (lock) {
            target = back;
            back = null;
        }
        if (target == null || target.getWidth() != w || target.getHeight() != h) {
            target = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        }
        Graphics g = target.getGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        synchronized (lock) {
            back = front;
            front = target;
        }
        frames++;
        repaint();
    }

    void clearFrame() {
        synchronized (lock) {
            front = null;
            back = null;
        }
        repaint();
    }

    long frames() {
        return frames;
    }

    BufferedImage currentFrame() {
        synchronized (lock) {
            return front;
        }
    }

    void setOverlay(String text) {
        overlay = text == null ? "" : text;
        repaint();
    }

    String overlay() {
        return overlay;
    }

    /** 畫面在元件裡的位置：4:3 等比置中。 */
    static Rectangle fit(int width, int height) {
        int w = width;
        int h = (int) Math.round(w * 3.0 / 4.0);
        if (h > height) {
            h = height;
            w = (int) Math.round(h * 4.0 / 3.0);
        }
        return new Rectangle((width - w) / 2, (height - h) / 2, Math.max(0, w), Math.max(0, h));
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setColor(BG);
            g.fillRect(0, 0, getWidth(), getHeight());
            Rectangle r = fit(getWidth(), getHeight());
            BufferedImage img;
            synchronized (lock) {
                img = front;
                if (img != null) {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    g.drawImage(img, r.x, r.y, r.width, r.height, null);
                }
            }
            if (!overlay.isEmpty()) {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(UiFonts.chineseBold(15));
                FontMetrics fm = g.getFontMetrics();
                String[] lines = overlay.split("\n");
                int lineH = fm.getHeight();
                int boxW = 0;
                for (String line : lines) {
                    boxW = Math.max(boxW, fm.stringWidth(line));
                }
                boxW += 32;
                int boxH = lineH * lines.length + 20;
                int bx = (getWidth() - boxW) / 2;
                int by = (getHeight() - boxH) / 2;
                g.setColor(new Color(0, 0, 0, img == null ? 0 : 170));
                g.fillRect(bx, by, boxW, boxH);
                g.setColor(new Color(230, 230, 230));
                int y = by + 10 + fm.getAscent();
                for (String line : lines) {
                    g.drawString(line, (getWidth() - fm.stringWidth(line)) / 2, y);
                    y += lineH;
                }
            }
        } finally {
            g.dispose();
        }
    }
}
