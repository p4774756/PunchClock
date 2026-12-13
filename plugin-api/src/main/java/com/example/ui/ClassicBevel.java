package com.example.ui;

import javax.swing.border.AbstractBorder;
import java.awt.Color;
import java.awt.Component;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;

/** Win95 立體斜角邊框：凸起（按鈕／面板）、凹陷（輸入框／狀態列）。BBS 深黑主題改畫平面 1px 細框（#1809）。 */
public final class ClassicBevel {

    // #1809 BBS 深黑：平面 1px 細框（亮邊／暗邊同色），不畫 Win95 立體斜角。
    private static final boolean FLAT = UiTheme.bbs();

    static final Color HI = FLAT ? UiTheme.BBS_EDGE : Color.WHITE;
    static final Color LO = FLAT ? UiTheme.BBS_EDGE : new Color(128, 128, 128);
    public static final Color DARK = FLAT ? UiTheme.BBS_GRID : new Color(64, 64, 64);
    public static final Color FACE = FLAT ? UiTheme.BBS_SURFACE : new Color(192, 192, 192);
    public static final Color TITLE_TOP = FLAT ? UiTheme.BBS_BLUE : new Color(16, 52, 166);
    static final Color TITLE_BOTTOM = FLAT ? UiTheme.BBS_BLUE : new Color(49, 106, 197);

    private ClassicBevel() {
    }

    public static void fillRaised(Graphics2D g, int x, int y, int w, int h, Color face) {
        g.setColor(face == null ? FACE : face);
        g.fillRect(x, y, w, h);
        if (FLAT) {
            g.setColor(LO);
            g.drawRect(x, y, w, h);
            return;
        }
        g.setColor(HI);
        g.drawLine(x, y, x + w - 1, y);
        g.drawLine(x, y + 1, x, y + h - 1);
        g.setColor(LO);
        g.drawLine(x + 1, y + h - 1, x + w - 1, y + h - 1);
        g.drawLine(x + w - 1, y + 1, x + w - 1, y + h - 1);
        g.setColor(DARK);
        g.drawLine(x, y + h, x + w, y + h);
        g.drawLine(x + w, y, x + w, y + h);
    }

    public static void fillSunken(Graphics2D g, int x, int y, int w, int h, Color fill) {
        g.setColor(fill == null ? (FLAT ? UiTheme.BBS_FIELD : Color.WHITE) : fill);
        if (FLAT) {
            g.fillRect(x + 1, y + 1, Math.max(1, w - 2), Math.max(1, h - 2));
        } else {
            g.fillRect(x + 2, y + 2, Math.max(1, w - 4), Math.max(1, h - 4));
        }
        paintSunkenEdges(g, x, y, w, h);
    }

    /** 只畫凹陷邊線，不覆蓋元件內容（狀態列等文字在 paintComponent 之後畫邊框）。 */
    public static void paintSunkenEdges(Graphics2D g, int x, int y, int w, int h) {
        if (FLAT) {
            g.setColor(LO);
            g.drawRect(x, y, Math.max(0, w - 1), Math.max(0, h - 1));
            return;
        }
        g.setColor(DARK);
        g.drawLine(x, y, x + w - 1, y);
        g.drawLine(x, y + 1, x, y + h - 1);
        g.setColor(LO);
        g.drawLine(x + 1, y + h - 1, x + w - 1, y + h - 1);
        g.drawLine(x + w - 1, y + 1, x + w - 1, y + h - 1);
        g.setColor(HI);
        g.drawRect(x + 1, y + 1, Math.max(0, w - 3), Math.max(0, h - 3));
    }

    static void fillTitleBar(Graphics2D g, int w, int h) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g.setPaint(new GradientPaint(0, 0, TITLE_TOP, 0, Math.max(1, h), TITLE_BOTTOM));
        g.fillRect(0, 0, w, h);
        g.setColor(TITLE_BOTTOM);
        g.drawLine(0, h - 1, w, h - 1);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    public static AbstractBorder sunkenBorder(int padding) {
        return new AbstractBorder() {
            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(padding + 2, padding + 2, padding + 2, padding + 2);
            }

            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
                paintSunkenEdges((Graphics2D) g, x, y, width, height);
            }
        };
    }
}