package com.example.plugin.gb;

import eu.rekawek.coffeegb.gpu.Display;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * 160×144 畫面（#1668）：模擬器執行緒寫像素，畫面完成時複製到影像並 repaint；顯示時等比例放大（放得下就用整數倍），
 * 一律最近鄰插值，像素保持銳利。可取得焦點、關掉 Tab 焦點切換，方向鍵與 Enter 不會被 Swing 拿去換焦點。
 */
final class GbScreen extends JComponent implements Display {

    /** 經典 DMG 綠色調。 */
    static final int[] DMG_COLORS = {0xe0f8d0, 0x88c070, 0x346856, 0x081820};

    private final int[] back = new int[DISPLAY_WIDTH * DISPLAY_HEIGHT];
    private final BufferedImage image = new BufferedImage(DISPLAY_WIDTH, DISPLAY_HEIGHT, BufferedImage.TYPE_INT_RGB);
    private final int[] front = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    private int pos;
    private volatile boolean lcdOn = true;
    private volatile boolean hasFrame;
    private volatile long frames;
    private String placeholder = "";
    private String overlay;

    GbScreen() {
        setOpaque(true);
        setBackground(Color.BLACK);
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setPreferredSize(new Dimension(DISPLAY_WIDTH * 3, DISPLAY_HEIGHT * 3));
        setMinimumSize(new Dimension(DISPLAY_WIDTH, DISPLAY_HEIGHT));
    }

    // ---- Display（模擬器執行緒）----

    @Override
    public void putDmgPixel(int color) {
        back[pos] = DMG_COLORS[color & 3];
        pos = (pos + 1) % back.length;
    }

    @Override
    public void putColorPixel(int gbcRgb) {
        back[pos] = Display.translateGbcRgb(gbcRgb);
        pos = (pos + 1) % back.length;
    }

    @Override
    public void frameIsReady() {
        pos = 0;
        synchronized (front) {
            System.arraycopy(back, 0, front, 0, back.length);
        }
        hasFrame = true;
        frames++;
        repaint();
    }

    @Override
    public void enableLcd() {
        lcdOn = true;
    }

    @Override
    public void disableLcd() {
        lcdOn = false;
    }

    // ---- 事件緒 ----

    void setPlaceholder(String text) {
        placeholder = text == null ? "" : text;
        hasFrame = false;
        repaint();
    }

    /** 畫面中央的小字（例如「已暫停，點畫面繼續」）；null 清掉。 */
    void setOverlay(String text) {
        overlay = text;
        repaint();
    }

    long frames() {
        return frames;
    }

    /** 等比例、能整數倍就整數倍的顯示區域。 */
    static Rectangle fit(int w, int h) {
        int scale = Math.min(w / DISPLAY_WIDTH, h / DISPLAY_HEIGHT);
        int dw;
        int dh;
        if (scale >= 1) {
            dw = DISPLAY_WIDTH * scale;
            dh = DISPLAY_HEIGHT * scale;
        } else {
            double s = Math.min(w / (double) DISPLAY_WIDTH, h / (double) DISPLAY_HEIGHT);
            dw = Math.max(1, (int) Math.round(DISPLAY_WIDTH * s));
            dh = Math.max(1, (int) Math.round(DISPLAY_HEIGHT * s));
        }
        return new Rectangle((w - dw) / 2, (h - dh) / 2, dw, dh);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setColor(getBackground());
            g2.fillRect(0, 0, getWidth(), getHeight());
            if (hasFrame) {
                Rectangle r = fit(getWidth(), getHeight());
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
                if (lcdOn) {
                    synchronized (front) {
                        g2.drawImage(image, r.x, r.y, r.width, r.height, null);
                    }
                } else {
                    g2.setColor(new Color(DMG_COLORS[0]));
                    g2.fillRect(r.x, r.y, r.width, r.height);
                }
            } else if (!placeholder.isEmpty()) {
                g2.setColor(new Color(0xB0B0B0));
                g2.setFont(getFont() != null ? getFont() : g2.getFont());
                String[] lines = placeholder.split("\n");
                FontMetrics fm = g2.getFontMetrics();
                int y = (getHeight() - lines.length * fm.getHeight()) / 2 + fm.getAscent();
                for (String line : lines) {
                    g2.drawString(line, (getWidth() - fm.stringWidth(line)) / 2, y);
                    y += fm.getHeight();
                }
            }
            // 剛載入還沒畫出第一格時也要看得到「點畫面開始」
            if (overlay != null) {
                g2.setFont(getFont() != null ? getFont() : g2.getFont());
                drawCentered(g2, overlay, new Color(0, 0, 0, 150), Color.WHITE);
            }
        } finally {
            g2.dispose();
        }
    }

    private void drawCentered(Graphics2D g2, String text, Color bg, Color fg) {
        FontMetrics fm = g2.getFontMetrics();
        int w = fm.stringWidth(text) + 24;
        int h = fm.getHeight() + 12;
        int x = (getWidth() - w) / 2;
        int y = (getHeight() - h) / 2;
        g2.setColor(bg);
        g2.fillRoundRect(x, y, w, h, 10, 10);
        g2.setColor(fg);
        g2.drawString(text, x + 12, y + 6 + fm.getAscent());
    }

    /** 測試用：目前畫面的像素。 */
    int[] snapshot() {
        synchronized (front) {
            return front.clone();
        }
    }
}
