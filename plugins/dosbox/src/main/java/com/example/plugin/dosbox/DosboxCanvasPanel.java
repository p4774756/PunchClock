package com.example.plugin.dosbox;

import jdos.gui.EmbeddedDosboxHost;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Point;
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
    private boolean controlClickAsRight;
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
                forwardKeyEvent(e);
            }

            @Override
            public void keyReleased(KeyEvent e) {
                forwardKeyEvent(e);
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

    /**
     * 把按鍵（按下／放開）送進模擬器。畫布自己的 KeyListener 會呼叫；
     * 鍵盤焦點不在畫布上時，由 {@link DosboxPanel} 的轉送器呼叫，確保方向鍵、Ctrl 等不會遺失。
     */
    void forwardKeyEvent(KeyEvent e) {
        EmbeddedDosboxHost h = host;
        if (h != null && h.isRunning() && !pausedOverlay
                && (e.getID() == KeyEvent.KEY_PRESSED || e.getID() == KeyEvent.KEY_RELEASED)) {
            h.sendKeyEvent(normalizeModifierLocation(e));
            e.consume();
        }
    }

    boolean isPausedOverlay() {
        return pausedOverlay;
    }

    /**
     * jDOSBox 的左右 Ctrl／Shift／Alt 是靠 {@link KeyEvent#getKeyLocation()} 區分的：
     * 綁定寫成 left／right，若事件的位置是 STANDARD 或 UNKNOWN 就兩邊都不會命中，按鍵等於沒送進 DOS。
     * 這裡把無法分辨左右的修飾鍵一律當成左鍵，確保 Ctrl 開火等操作有效。
     */
    static KeyEvent normalizeModifierLocation(KeyEvent e) {
        int code = e.getKeyCode();
        if (code != KeyEvent.VK_CONTROL && code != KeyEvent.VK_SHIFT && code != KeyEvent.VK_ALT
                && code != KeyEvent.VK_ALT_GRAPH) {
            return e;
        }
        int loc = e.getKeyLocation();
        if (loc == KeyEvent.KEY_LOCATION_LEFT || loc == KeyEvent.KEY_LOCATION_RIGHT) {
            return e;
        }
        return new KeyEvent(e.getComponent(), e.getID(), e.getWhen(), e.getModifiersEx(),
                code, e.getKeyChar(), KeyEvent.KEY_LOCATION_LEFT);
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

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }

    /**
     * 把畫布座標換算成 DOS 畫面座標（左右／上下黑邊會先扣掉），並夾在畫面範圍內。
     */
    static Point mapToScreen(int x, int y, Rectangle viewport, int screenW, int screenH) {
        if (viewport == null || viewport.width <= 0 || viewport.height <= 0 || screenW <= 0 || screenH <= 0) {
            return new Point(0, 0);
        }
        int mx = (int) Math.round((x - viewport.x) * (double) screenW / viewport.width);
        int my = (int) Math.round((y - viewport.y) * (double) screenH / viewport.height);
        mx = Math.max(0, Math.min(screenW - 1, mx));
        my = Math.max(0, Math.min(screenH - 1, my));
        return new Point(mx, my);
    }

    /**
     * macOS 上 Control＋左鍵點擊就是右鍵（觸控板／單鍵滑鼠常用），但 Swing 仍回報 BUTTON1 並帶 Ctrl。
     * 轉成右鍵，讓 DOS 遊戲（例如魔獸爭霸 II 的右鍵移動／攻擊）收得到。
     */
    static int effectiveButton(int button, boolean controlDown, boolean mac) {
        if (mac && button == MouseEvent.BUTTON1 && controlDown) {
            return MouseEvent.BUTTON3;
        }
        return button;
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
        Point mapped = mapToScreen(e.getX(), e.getY(), r, sw, sh);
        int button = e.getButton();
        if (e.getID() == MouseEvent.MOUSE_PRESSED) {
            int mappedButton = effectiveButton(button, e.isControlDown(), isMac());
            controlClickAsRight = mappedButton != button;
            button = mappedButton;
        } else if (e.getID() == MouseEvent.MOUSE_RELEASED && controlClickAsRight && button == MouseEvent.BUTTON1) {
            // 放開時 Ctrl 可能已先放開，仍要對應按下時轉成的右鍵
            button = MouseEvent.BUTTON3;
            controlClickAsRight = false;
        }
        MouseEvent remapped = new MouseEvent(
                e.getComponent(),
                e.getID(),
                e.getWhen(),
                e.getModifiersEx(),
                mapped.x,
                mapped.y,
                e.getClickCount(),
                e.isPopupTrigger() || button == MouseEvent.BUTTON3,
                button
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
