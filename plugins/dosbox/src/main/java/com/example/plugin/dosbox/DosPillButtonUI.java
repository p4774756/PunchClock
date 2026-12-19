package com.example.plugin.dosbox;

import com.example.ui.ClassicBevel;
import com.example.ui.UiTheme;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 經典 DOS 外掛自己畫的方角按鈕（與 SysHelper 的 ClassicBevel／BBS 風格一致）。
 *
 * <p>主程式的 {@code NightTheme} 會把一般 {@code JButton} 換成自繪的膠囊按鈕，並補上左右 12px 的
 * {@code EmptyBorder}。但外掛分頁每次重新包裝（{@code CompactShellPanels.wrap}）時，
 * {@code tighten} 會把所有 {@code EmptyBorder} 的左右內距縮到最多 4px；已套過樣式的按鈕不會再補回內距。
 * 膠囊按鈕的寬度是「文字寬＋邊框內距」，內距被縮掉後按鈕變窄，而文字最少從左邊 8px 開始畫，
 * 於是 macOS 上最後一個字的右邊被切掉。
 *
 * <p>這裡標記 {@code candy.button}，讓主程式不再改這些按鈕；寬度改由文字寬度加上固定左右留白計算，
 * 不受邊框內距影響，所以重新包裝幾次都不會被切字。畫法與主程式膠囊按鈕一致（同樣的顏色、圓角與 hover）。
 */
final class DosPillButtonUI extends BasicButtonUI {

    /** 與主程式 {@code CandyButton.MARK} 相同：主程式看到這個標記就不套膠囊按鈕樣式。 */
    static final String CANDY_BUTTON_MARK = "candy.button";
    static final String HOVER = "dosbox.button.hover";

    /** 文字左右留白（每側）。 */
    static final int PAD_X = 12;
    /** 文字上下留白（每側）。 */
    static final int PAD_Y = 4;
    static final int MIN_HEIGHT = 23;

    private static final DosPillButtonUI INSTANCE = new DosPillButtonUI();

    private DosPillButtonUI() {
    }

    /** 讓 button 改用自繪膠囊按鈕，並避免主程式重新包裝時縮掉左右留白。 */
    static void install(AbstractButton button) {
        button.putClientProperty(CANDY_BUTTON_MARK, Boolean.TRUE);
        button.setUI(INSTANCE);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setForeground(Color.WHITE);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                button.putClientProperty(HOVER, Boolean.TRUE);
                button.repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                button.putClientProperty(HOVER, Boolean.FALSE);
                button.repaint();
            }
        });
    }

    private static Dimension textSize(JComponent c) {
        AbstractButton b = (AbstractButton) c;
        String text = b.getText() == null ? "" : b.getText();
        FontMetrics fm = b.getFontMetrics(b.getFont());
        int w = fm.stringWidth(text) + PAD_X * 2;
        int h = Math.max(MIN_HEIGHT, fm.getHeight() + PAD_Y * 2);
        return new Dimension(w, h);
    }

    @Override
    public Dimension getPreferredSize(JComponent c) {
        return textSize(c);
    }

    @Override
    public Dimension getMinimumSize(JComponent c) {
        return textSize(c);
    }

    @Override
    public Dimension getMaximumSize(JComponent c) {
        return textSize(c);
    }

    @Override
    public void update(Graphics g, JComponent c) {
        paint(g, c);
    }

    @Override
    public void paint(Graphics g, JComponent c) {
        AbstractButton button = (AbstractButton) c;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            // 與 SysHelper 其他按鈕（CandyButton）一致：方角、ClassicBevel 邊框，不用圓角膠囊
            boolean pressed = button.isEnabled() && button.getModel().isPressed() && button.getModel().isArmed();
            int w = Math.max(1, c.getWidth());
            int h = Math.max(1, c.getHeight());
            if (!button.isEnabled()) {
                ClassicBevel.fillRaised(g2, 0, 0, w - 1, h - 2, ClassicBevel.FACE);
            } else if (pressed) {
                ClassicBevel.fillSunken(g2, 0, 0, w - 1, h - 1, ClassicBevel.FACE);
            } else {
                ClassicBevel.fillRaised(g2, 0, 0, w - 1, h - 2, ClassicBevel.FACE);
            }
            String text = button.getText() == null ? "" : button.getText();
            g2.setFont(button.getFont());
            FontMetrics metrics = g2.getFontMetrics();
            int x = Math.max(PAD_X / 2, (c.getWidth() - metrics.stringWidth(text)) / 2);
            int y = (c.getHeight() - metrics.getHeight()) / 2 + metrics.getAscent();
            if (pressed) {
                x += 1;
                y += 1;
            }
            g2.setColor(button.isEnabled() ? UiTheme.pick(UiTheme.BBS_TEXT, Color.BLACK) : UiTheme.pick(UiTheme.BBS_MUTED, Color.DARK_GRAY));
            g2.drawString(text, x, y);
            if (button.isEnabled() && button.isFocusOwner()) {
                g2.setColor(UiTheme.pick(UiTheme.BBS_CYAN, Color.BLACK));
                g2.drawRect(2, 2, Math.max(0, c.getWidth() - 5), Math.max(0, c.getHeight() - 5));
            }
        } finally {
            g2.dispose();
        }
    }
}
