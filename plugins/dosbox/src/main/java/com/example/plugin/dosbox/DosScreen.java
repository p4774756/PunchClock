package com.example.plugin.dosbox;

import com.example.ui.UiFonts;

import javax.swing.JComponent;
import java.awt.AWTException;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

/**
 * DOS 畫面（#1649）：把模擬器畫面等比放大畫在面板中間（最近鄰，像素清楚），轉送鍵盤與滑鼠。
 * 只有使用者點畫面時才拿鍵盤焦點；Ctrl+F10 鎖定滑鼠時才把游標固定在畫面中央，失去焦點自動解除。
 */
final class DosScreen extends JComponent implements KeyListener {

    static final Color BACKGROUND = Color.BLACK;
    static final Color HINT = new Color(0xC0, 0xC0, 0xC0);

    private volatile DosEngine engine;
    private String placeholder = "";
    private boolean locked;
    private boolean gameCursorVisible = true;
    private Robot robot;
    private boolean eatNextMove;
    private Point lastMouse;
    private Cursor blankCursor;

    private final KeyEventDispatcher altDispatcher = e -> {
        // Alt／F10 在 Windows 會跳到視窗選單；DOS 畫面有焦點時直接交給模擬器
        if (e.getComponent() == DosScreen.this
                && (e.getKeyCode() == KeyEvent.VK_ALT || e.getKeyCode() == KeyEvent.VK_F10)
                && e.getID() != KeyEvent.KEY_TYPED) {
            forwardKey(e);
            e.consume();
            return true;
        }
        return false;
    };

    DosScreen() {
        setOpaque(true);
        setBackground(BACKGROUND);
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setPreferredSize(new Dimension(640, 400));
        setMinimumSize(new Dimension(320, 200));
        addKeyListener(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!hasFocus()) {
                    requestFocusInWindow();
                }
                forwardMouse(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                forwardMouse(e);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                forwardMouse(e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                forwardMouse(e);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(altDispatcher);
                DosEngine en = engine;
                if (en != null) {
                    en.focus(true);
                }
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(altDispatcher);
                DosEngine en = engine;
                if (en != null) {
                    en.focus(false);
                }
                setLocked(false);
                repaint();
            }
        });
    }

    void setEngine(DosEngine engine) {
        this.engine = engine;
        locked = false;
        gameCursorVisible = true;
        lastMouse = null;
        updateCursor();
        repaint();
    }

    DosEngine engine() {
        return engine;
    }

    void setPlaceholder(String text) {
        placeholder = text == null ? "" : text;
        repaint();
    }

    String placeholder() {
        return placeholder;
    }

    boolean isMouseLocked() {
        return locked;
    }

    /** 模擬器通知的鎖定狀態（可能在模擬器執行緒）。 */
    void setLocked(boolean on) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            applyLocked(on);
        } else {
            javax.swing.SwingUtilities.invokeLater(() -> applyLocked(on));
        }
    }

    private void applyLocked(boolean on) {
        if (locked == on) {
            return;
        }
        locked = on;
        lastMouse = null;
        if (on && robot == null && !GraphicsEnvironment.isHeadless()) {
            try {
                robot = new Robot();
            } catch (AWTException | SecurityException e) {
                robot = null;
            }
        }
        if (on) {
            recenter();
        }
        updateCursor();
    }

    void setGameCursorVisible(boolean visible) {
        javax.swing.SwingUtilities.invokeLater(() -> {
            gameCursorVisible = visible;
            updateCursor();
        });
    }

    private void updateCursor() {
        boolean hide = engine != null && (locked || !gameCursorVisible);
        if (hide) {
            if (blankCursor == null && !GraphicsEnvironment.isHeadless()) {
                try {
                    blankCursor = Toolkit.getDefaultToolkit().createCustomCursor(
                            new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "dos-blank");
                } catch (RuntimeException e) {
                    blankCursor = null;
                }
            }
            setCursor(blankCursor != null ? blankCursor : Cursor.getDefaultCursor());
        } else {
            setCursor(Cursor.getDefaultCursor());
        }
    }

    private void recenter() {
        if (robot == null || !isShowing()) {
            return;
        }
        Point p = getLocationOnScreen();
        eatNextMove = true;
        robot.mouseMove(p.x + getWidth() / 2, p.y + getHeight() / 2);
    }

    /** 畫面在元件裡的位置：保持 DOS 畫面比例，能整數倍放大就整數倍。 */
    Rectangle viewport() {
        DosEngine en = engine;
        Dimension s = en == null ? null : en.screenSize();
        return fit(s == null ? new Dimension(640, 400) : s, getWidth(), getHeight());
    }

    static Rectangle fit(Dimension src, int w, int h) {
        if (src.width <= 0 || src.height <= 0 || w <= 0 || h <= 0) {
            return new Rectangle(0, 0, Math.max(0, w), Math.max(0, h));
        }
        int scale = Math.min(w / src.width, h / src.height);
        int dw;
        int dh;
        if (scale >= 1) {
            dw = src.width * scale;
            dh = src.height * scale;
        } else {
            double f = Math.min((double) w / src.width, (double) h / src.height);
            dw = Math.max(1, (int) Math.floor(src.width * f));
            dh = Math.max(1, (int) Math.floor(src.height * f));
        }
        return new Rectangle((w - dw) / 2, (h - dh) / 2, dw, dh);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setColor(BACKGROUND);
            g.fillRect(0, 0, getWidth(), getHeight());
            DosEngine en = engine;
            Rectangle r = viewport();
            boolean drew = en != null && en.paint(g, r.x, r.y, r.width, r.height);
            if (!drew) {
                drawCentered(g, placeholder);
            }
        } finally {
            g.dispose();
        }
    }

    private void drawCentered(Graphics2D g, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(UiFonts.chinesePlain(13));
        g.setColor(HINT);
        FontMetrics fm = g.getFontMetrics();
        String[] lines = text.split("\n");
        int total = lines.length * fm.getHeight();
        int y = (getHeight() - total) / 2 + fm.getAscent();
        for (String line : lines) {
            g.drawString(line, (getWidth() - fm.stringWidth(line)) / 2, y);
            y += fm.getHeight();
        }
    }

    private void forwardMouse(MouseEvent e) {
        DosEngine en = engine;
        if (en == null || !en.isRunning()) {
            return;
        }
        if (locked) {
            int id = e.getID();
            if (id == MouseEvent.MOUSE_MOVED || id == MouseEvent.MOUSE_DRAGGED) {
                if (eatNextMove) {
                    eatNextMove = false;
                    lastMouse = e.getPoint();
                    return;
                }
                Point from = robot != null ? new Point(getWidth() / 2, getHeight() / 2)
                        : (lastMouse != null ? lastMouse : e.getPoint());
                int dx = e.getX() - from.x;
                int dy = e.getY() - from.y;
                lastMouse = e.getPoint();
                if (dx != 0 || dy != 0) {
                    en.mouseRelative(e, dx, dy);
                }
                recenter();
            } else {
                en.mouse(e); // 按鍵照常送
            }
            return;
        }
        Dimension s = en.screenSize();
        if (s == null) {
            return;
        }
        Rectangle r = viewport();
        int x = (int) Math.round((e.getX() - r.x) * (double) s.width / Math.max(1, r.width));
        int y = (int) Math.round((e.getY() - r.y) * (double) s.height / Math.max(1, r.height));
        x = Math.max(0, Math.min(s.width - 1, x));
        y = Math.max(0, Math.min(s.height - 1, y));
        @SuppressWarnings("deprecation")
        MouseEvent mapped = new MouseEvent(this, e.getID(), e.getWhen(), e.getModifiers(), x, y,
                e.getClickCount(), e.isPopupTrigger(), e.getButton());
        en.mouse(mapped);
    }

    private void forwardKey(KeyEvent e) {
        DosEngine en = engine;
        if (en != null && en.isRunning()) {
            en.key(e);
        }
    }

    @Override
    public void keyTyped(KeyEvent e) {
    }

    @Override
    public void keyPressed(KeyEvent e) {
        forwardKey(e);
        e.consume();
    }

    @Override
    public void keyReleased(KeyEvent e) {
        forwardKey(e);
        e.consume();
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(altDispatcher);
        applyLocked(false);
        super.removeNotify();
    }
}
