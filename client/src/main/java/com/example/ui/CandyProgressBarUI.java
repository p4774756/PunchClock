package com.example.ui;

import javax.swing.JComponent;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicProgressBarUI;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Shape;

/**
 * 傳檔／更新用自繪進度條：Win95 凹陷白軌道、標題列寶藍填色，
 * 不定進度為來回滑塊。不使用系統 Aqua 進度條（在 Mac 上幾乎看不見）。
 */
public final class CandyProgressBarUI extends BasicProgressBarUI {

    /** 凹陷井底，與輸入框同為白底。 */
    /** 凹陷井底，與輸入框同為白底；BBS 深黑主題改用深色輸入框底，避免整條變亮白。 */
    public static final Color TRACK = UiTheme.pick(UiTheme.BBS_FIELD, Color.WHITE);
    /** 與視窗標題列同一抹寶藍，取代舊夜色主題的霓虹粉。 */
    public static final Color FILL= ClassicBevel.TITLE_TOP;
    private static final Color TEXT_ON_FILL = Color.WHITE;

    static Color trackForTest() {
        return TRACK;
    }

    static Color textOnTrackForTest() {
        return TEXT_ON_TRACK;
    }
    /** 軌道上的百分比：BBS 深色軌道用亮字，經典白軌道用黑字。 */
    private static final Color TEXT_ON_TRACK = UiTheme.pick(UiTheme.BBS_TEXT, Color.BLACK);
    private static final int INDET_MS = 40;
    private static final int INDET_HALF_CYCLE = 40;

    private Timer indetTimer;
    private int indetFrame;

    @Override
    public void uninstallUI(JComponent c) {
        stopAnimationTimer();
        super.uninstallUI(c);
    }

    @Override
    protected Dimension getPreferredInnerHorizontal() {
        return new Dimension(146, 20);
    }

    @Override
    protected void startAnimationTimer() {
        if (indetTimer != null && indetTimer.isRunning()) {
            return;
        }
        indetTimer = new Timer(INDET_MS, e -> {
            indetFrame++;
            if (progressBar != null) {
                progressBar.repaint();
            }
        });
        indetTimer.start();
    }

    @Override
    protected void stopAnimationTimer() {
        if (indetTimer != null) {
            indetTimer.stop();
            indetTimer = null;
        }
    }

    @Override
    protected void paintDeterminate(Graphics g, JComponent c) {
        paintBar(g, false);
    }

    @Override
    protected void paintIndeterminate(Graphics g, JComponent c) {
        paintBar(g, true);
    }

    private void paintBar(Graphics g, boolean indeterminate) {
        Insets b = progressBar.getInsets();
        int width = progressBar.getWidth() - (b.left + b.right);
        int height = progressBar.getHeight() - (b.top + b.bottom);
        if (width <= 0 || height <= 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int x = b.left;
            int y = b.top;
            Color face = progressBar.getBackground();
            g2.setColor(face != null ? face : ClassicBevel.FACE);
            g2.fillRect(0, 0, progressBar.getWidth(), progressBar.getHeight());
            g2.setColor(TRACK);
            g2.fillRect(x, y, width, height);

            int fillX = x;
            int fillW = 0;
            if (indeterminate) {
                int[] box = indeterminateBox(x, width);
                fillX = box[0];
                fillW = box[1];
            } else if (progressBar.getOrientation() == SwingConstants.HORIZONTAL) {
                int amount = getAmountFull(b, width, height);
                if (progressBar.getComponentOrientation().isLeftToRight()) {
                    fillX = x;
                    fillW = amount;
                } else {
                    fillX = x + width - amount;
                    fillW = amount;
                }
            } else {
                fillX = x;
                fillW = width;
            }
            if (fillW > 0) {
                g2.setColor(FILL);
                g2.fillRect(fillX, y, fillW, height);
            }
            if (!indeterminate && progressBar.isStringPainted()) {
                String text = progressBar.getString();
                if (text != null && !text.isBlank()) {
                    paintPercent(g2, x, y, width, height, fillX + fillW, text);
                }
            }
        } finally {
            g2.dispose();
        }
    }

    private int[] indeterminateBox(int x, int width) {
        int boxW = Math.max(24, width / 3);
        int maxOffset = Math.max(0, width - boxW);
        int pos = Math.floorMod(indetFrame, INDET_HALF_CYCLE * 2);
        int t = pos >= INDET_HALF_CYCLE ? (INDET_HALF_CYCLE * 2 - pos) : pos;
        int fillX = x + (maxOffset * t / INDET_HALF_CYCLE);
        return new int[] {fillX, boxW};
    }

    private void paintPercent(Graphics2D g2, int x, int y, int width, int height, int fillEdge, String text) {
        g2.setFont(progressBar.getFont());
        FontMetrics fm = g2.getFontMetrics();
        int textX = x + Math.max(0, (width - fm.stringWidth(text)) / 2);
        int textY = y + (height - fm.getHeight()) / 2 + fm.getAscent();
        Shape old = g2.getClip();
        g2.setColor(TEXT_ON_FILL);
        g2.clipRect(x, y, Math.max(0, fillEdge - x), height);
        g2.drawString(text, textX, textY);
        g2.setClip(old);
        g2.setColor(TEXT_ON_TRACK);
        int restX = Math.max(x, fillEdge);
        g2.clipRect(restX, y, Math.max(0, x + width - restX), height);
        g2.drawString(text, textX, textY);
        g2.setClip(old);
    }

    /** Headless 測試：停在不定進度的指定幀，並停止計時器。 */
    public void freezeIndeterminateFrame(int frame) {
        stopAnimationTimer();
        if (!progressBar.isIndeterminate()) {
            progressBar.setIndeterminate(true);
        }
        indetFrame = Math.max(0, frame);
        progressBar.repaint();
    }

    public static final int INDET_HALF_CYCLE_FOR_TEST= INDET_HALF_CYCLE;
}
