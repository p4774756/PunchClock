package com.example.plugin.doom;

import g.Signals;
import mochadoom.EmbeddedDoomHost;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.EnumSet;
import java.util.Set;

/**
 * 內嵌於 SysHelper 的 Doom 畫面畫布：
 * - 以 4:3 比例與最近鄰插值（Nearest-Neighbor）清晰繪製 Mocha Doom 幀緩衝
 * - 關閉 Swing Tab 焦點切換，確保 Tab 鍵可直接開啟 Automap
 * - 失焦或暫停時自動釋放按住的鍵，避免卡鍵
 */
public final class DoomCanvasPanel extends JPanel {

    private static final Color SCREEN_BG = Color.BLACK;
    private static final Color OVERLAY_BG = new Color(0, 0, 0, 175);
    private static final Color OVERLAY_BORDER = new Color(0xF5, 0xE0, 0x50);
    private static final Color OVERLAY_TITLE = new Color(0xF5, 0xE0, 0x50);
    private static final Color OVERLAY_SUB = new Color(0xE0, 0xE0, 0xE0);

    private volatile BufferedImage currentFrame;
    private volatile boolean pausedOverlay;
    private volatile EmbeddedDoomHost host;
    private final Set<Signals.ScanCode> pressedKeys = EnumSet.noneOf(Signals.ScanCode.class);
    private Runnable onCanvasResumeRequest;

    public DoomCanvasPanel() {
        setBackground(SCREEN_BG);
        setOpaque(true);
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setPreferredSize(new Dimension(640, 480));

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                EmbeddedDoomHost h = host;
                if (h == null) {
                    return;
                }
                Signals.ScanCode sc = Signals.getScanCode(e);
                if (sc != null && sc != Signals.ScanCode.SC_NULL) {
                    synchronized (pressedKeys) {
                        pressedKeys.add(sc);
                    }
                    h.postKeyDown(sc);
                    e.consume();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                EmbeddedDoomHost h = host;
                if (h == null) {
                    return;
                }
                Signals.ScanCode sc = Signals.getScanCode(e);
                if (sc != null && sc != Signals.ScanCode.SC_NULL) {
                    synchronized (pressedKeys) {
                        pressedKeys.remove(sc);
                    }
                    h.postKeyUp(sc);
                    e.consume();
                }
            }
        });

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (pausedOverlay && onCanvasResumeRequest != null) {
                    onCanvasResumeRequest.run();
                }
            }
        });

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                releaseAllPressedKeys();
            }
        });
    }

    public void setHost(EmbeddedDoomHost host) {
        releaseAllPressedKeys();
        this.host = host;
    }

    public void setOnCanvasResumeRequest(Runnable callback) {
        this.onCanvasResumeRequest = callback;
    }

    public void updateFrame(BufferedImage frame) {
        this.currentFrame = frame;
        if (SwingUtilities.isEventDispatchThread()) {
            repaint();
        } else {
            SwingUtilities.invokeLater(this::repaint);
        }
    }

    public BufferedImage getCurrentFrame() {
        return currentFrame;
    }

    public void setPausedOverlay(boolean paused) {
        if (paused) {
            releaseAllPressedKeys();
        }
        this.pausedOverlay = paused;
        repaint();
    }

    public void clearFrame() {
        this.currentFrame = null;
        this.pausedOverlay = false;
        releaseAllPressedKeys();
        repaint();
    }

    public void releaseAllPressedKeys() {
        EmbeddedDoomHost h = host;
        synchronized (pressedKeys) {
            if (h != null) {
                for (Signals.ScanCode sc : pressedKeys) {
                    h.postKeyUp(sc);
                }
            }
            pressedKeys.clear();
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            int pw = getWidth();
            int ph = getHeight();
            g2.setColor(SCREEN_BG);
            g2.fillRect(0, 0, pw, ph);

            BufferedImage img = currentFrame;
            if (img != null && pw > 0 && ph > 0) {
                // 保持經典 4:3 畫面比例
                int drawW = pw;
                int drawH = (int) Math.round(drawW * 3.0 / 4.0);
                if (drawH > ph) {
                    drawH = ph;
                    drawW = (int) Math.round(drawH * 4.0 / 3.0);
                }
                int x = (pw - drawW) / 2;
                int y = (ph - drawH) / 2;
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.drawImage(img, x, y, drawW, drawH, null);
            } else {
                drawCenteredMessage(g2, pw, ph, "正在載入 Doom 引擎…", "請稍候");
            }

            if (pausedOverlay) {
                g2.setColor(OVERLAY_BG);
                g2.fillRect(0, 0, pw, ph);
                int boxW = Math.min(360, Math.max(220, pw - 40));
                int boxH = 88;
                int bx = (pw - boxW) / 2;
                int by = (ph - boxH) / 2;
                g2.setColor(new Color(0x10, 0x10, 0x14, 235));
                g2.fillRect(bx, by, boxW, boxH);
                g2.setColor(OVERLAY_BORDER);
                g2.drawRect(bx, by, boxW - 1, boxH - 1);
                drawCenteredMessage(g2, pw, ph, "【 已暫停 】", "點擊畫面或按「繼續」恢復遊戲");
            }
        } finally {
            g2.dispose();
        }
    }

    private static void drawCenteredMessage(Graphics2D g2, int pw, int ph, String title, String subtitle) {
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font baseFont = g2.getFont();
        Font titleFont = baseFont.deriveFont(Font.BOLD, 16f);
        Font subFont = baseFont.deriveFont(Font.PLAIN, 13f);

        g2.setFont(titleFont);
        FontMetrics tm = g2.getFontMetrics();
        int tx = (pw - tm.stringWidth(title)) / 2;
        int ty = ph / 2 - 6;
        g2.setColor(OVERLAY_TITLE);
        g2.drawString(title, tx, ty);

        g2.setFont(subFont);
        FontMetrics sm = g2.getFontMetrics();
        int sx = (pw - sm.stringWidth(subtitle)) / 2;
        int sy = ty + sm.getHeight() + 6;
        g2.setColor(OVERLAY_SUB);
        g2.drawString(subtitle, sx, sy);
    }
}
