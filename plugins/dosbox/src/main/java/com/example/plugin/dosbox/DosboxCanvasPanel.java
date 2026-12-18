package com.example.plugin.dosbox;

import jdos.gui.EmbeddedDosboxHost;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;

/**
 * 內嵌於 SysHelper 分頁的 jDOSBox 畫面畫布：
 * - 以固定 4:3 長寬比與最近鄰插值清晰縮放 320×200／VGA 幀緩衝
 * - 點擊畫面才取得鍵盤焦點，不主動搶焦點；關閉 Swing Tab 切換，確保 Tab 鍵傳入 DOS 遊戲
 * - 滑鼠座標依 4:3 顯示區換算回 DOS 模擬器畫面座標，支援策略／模擬經營類滑鼠遊戲
 */
public final class DosboxCanvasPanel extends JPanel {

    private static final Color SCREEN_BG = Color.BLACK;
    private static final Color OVERLAY_BG = new Color(0, 0, 0, 178);
    private static final Color OVERLAY_BORDER = new Color(0xF5, 0xE0, 0x50);
    private static final Color OVERLAY_TITLE = new Color(0xF5, 0xE0, 0x50);
    private static final Color OVERLAY_SUB = new Color(0xE0, 0xE0, 0xE0);

    private volatile EmbeddedDosboxHost host;
    private volatile boolean pausedOverlay;
    private Runnable onCanvasResumeRequest;
    private Rectangle lastDrawRect = new Rectangle(0, 0, 640, 480);

    public DosboxCanvasPanel() {
        setBackground(SCREEN_BG);
        setOpaque(true);
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setPreferredSize(new Dimension(640, 480));

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                EmbeddedDosboxHost h = host;
                if (h != null && h.isRunning() && !pausedOverlay) {
                    h.sendKeyEvent(e);
                    e.consume();
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                EmbeddedDosboxHost h = host;
                if (h != null && h.isRunning() && !pausedOverlay) {
                    h.sendKeyEvent(e);
                    e.consume();
                }
            }
        });

        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (pausedOverlay) {
                    Runnable cb = onCanvasResumeRequest;
                    if (cb != null) {
                        cb.run();
                    }
                    return;
                }
                forwardMouseEvent(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!pausedOverlay) {
                    forwardMouseEvent(e);
                }
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                if (!pausedOverlay) {
                    forwardMouseEvent(e);
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!pausedOverlay) {
                    forwardMouseEvent(e);
                }
            }
        });

        addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }
        });
    }

    public void setHost(EmbeddedDosboxHost host) {
        this.host = host;
        repaint();
    }

    public void setPausedOverlay(boolean paused) {
        this.pausedOverlay = paused;
        repaint();
    }

    public void setOnCanvasResumeRequest(Runnable callback) {
        this.onCanvasResumeRequest = callback;
    }

    /**
     * 計算維持 4:3 長寬比的置中繪製矩形。
     */
    static Rectangle compute4x3Rect(int panelW, int panelH) {
        if (panelW <= 0 || panelH <= 0) {
            return new Rectangle(0, 0, 0, 0);
        }
        int drawW = panelW;
        int drawH = (panelW * 3) / 4;
        if (drawH > panelH) {
            drawH = panelH;
            drawW = (panelH * 4) / 3;
        }
        int x = (panelW - drawW) / 2;
        int y = (panelH - drawH) / 2;
        return new Rectangle(x, y, drawW, drawH);
    }

    private void forwardMouseEvent(MouseEvent e) {
        EmbeddedDosboxHost h = host;
        if (h == null || !h.isRunning()) {
            return;
        }
        Rectangle r = lastDrawRect;
        if (r.width <= 0 || r.height <= 0) {
            return;
        }
        int sw = h.getScreenWidth();
        int sh = h.getScreenHeight();
        int mappedX = Math.max(0, Math.min(sw - 1, (e.getX() - r.x) * sw / r.width));
        int mappedY = Math.max(0, Math.min(sh - 1, (e.getY() - r.y) * sh / r.height));
        MouseEvent remapped = new MouseEvent(
                e.getComponent(),
                e.getID(),
                e.getWhen(),
                e.getModifiersEx(),
                mappedX,
                mappedY,
                e.getClickCount(),
                e.isPopupTrigger(),
                e.getButton()
        );
        h.sendMouseEvent(remapped);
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

            Rectangle rect = compute4x3Rect(pw, ph);
            this.lastDrawRect = rect;

            EmbeddedDosboxHost h = host;
            EmbeddedDosboxHost.FrameSnapshot snap = h != null ? h.getCurrentFrame() : null;
            if (snap != null && snap.image != null && rect.width > 0 && rect.height > 0) {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g2.drawImage(
                        snap.image,
                        rect.x, rect.y, rect.x + rect.width, rect.y + rect.height,
                        0, 0, snap.bufferWidth, snap.bufferHeight,
                        null
                );
            } else {
                g2.setColor(OVERLAY_SUB);
                g2.setFont(getFont().deriveFont(Font.PLAIN, 14f));
                String msg = "正在啟動 DOS 環境…";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg, (pw - fm.stringWidth(msg)) / 2, ph / 2);
            }

            if (pausedOverlay) {
                drawPauseOverlay(g2, pw, ph);
            }
        } finally {
            g2.dispose();
        }
    }

    private void drawPauseOverlay(Graphics2D g2, int pw, int ph) {
        g2.setColor(OVERLAY_BG);
        g2.fillRect(0, 0, pw, ph);

        int boxW = Math.min(380, Math.max(240, pw - 40));
        int boxH = 88;
        int bx = (pw - boxW) / 2;
        int by = (ph - boxH) / 2;

        g2.setColor(new Color(0x14, 0x18, 0x20, 235));
        g2.fillRoundRect(bx, by, boxW, boxH, 8, 8);
        g2.setColor(OVERLAY_BORDER);
        g2.drawRoundRect(bx, by, boxW, boxH, 8, 8);

        Font titleFont = getFont().deriveFont(Font.BOLD, 16f);
        g2.setFont(titleFont);
        g2.setColor(OVERLAY_TITLE);
        String title = "已暫停";
        FontMetrics tfm = g2.getFontMetrics();
        g2.drawString(title, bx + (boxW - tfm.stringWidth(title)) / 2, by + 34);

        Font subFont = getFont().deriveFont(Font.PLAIN, 12f);
        g2.setFont(subFont);
        g2.setColor(OVERLAY_SUB);
        String sub = "點擊遊戲畫面或按上方「繼續」恢復遊玩";
        FontMetrics sfm = g2.getFontMetrics();
        g2.drawString(sub, bx + (boxW - sfm.stringWidth(sub)) / 2, by + 62);
    }
}
