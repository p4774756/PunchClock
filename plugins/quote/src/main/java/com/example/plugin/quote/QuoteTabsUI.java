package com.example.plugin.quote;

import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;

/**
 * 上方「自選｜K 線｜指標與說明」分頁鈕（#1817）：自己畫平面分頁，不吃系統外觀（macOS Aqua 的選中分頁是白底，
 * 在 BBS 深黑主題下會變成白底淺字看不清）。選中分頁用醒目的深藍底＋青框＋亮黃字（經典灰底：深藍底白字）。
 */
final class QuoteTabsUI extends BasicTabbedPaneUI {

    private final QuotePalette pal;

    QuoteTabsUI(QuotePalette pal) {
        this.pal = pal;
    }

    @Override
    protected void installDefaults() {
        super.installDefaults();
        tabInsets = new Insets(4, 14, 4, 14);
        selectedTabPadInsets = new Insets(0, 0, 0, 0);
        tabAreaInsets = new Insets(2, 2, 0, 2);
        contentBorderInsets = new Insets(1, 0, 0, 0);
        tabPane.setOpaque(true);
        tabPane.setBackground(pal.pageBg);
        tabPane.setForeground(pal.tabFg);
    }

    /** 分頁鈕底色。 */
    Color tabBackground(boolean selected) {
        return selected ? pal.tabSelBg : pal.tabBg;
    }

    /** 分頁鈕文字色。 */
    Color tabForeground(boolean selected) {
        return selected ? pal.tabSelFg : pal.tabFg;
    }

    @Override
    protected void paintTabBackground(Graphics g, int placement, int index, int x, int y, int w, int h, boolean sel) {
        g.setColor(tabBackground(sel));
        g.fillRect(x, y, w, h);
    }

    @Override
    protected void paintTabBorder(Graphics g, int placement, int index, int x, int y, int w, int h, boolean sel) {
        g.setColor(sel ? pal.tabSelBorder : pal.tabBorder);
        g.drawRect(x, y, w - 1, h - 1);
        if (sel) {
            // 底部加粗一條強調線，選中哪一頁一眼就看得出來
            g.fillRect(x, y + h - 2, w, 2);
        }
    }

    @Override
    protected void paintText(Graphics g, int placement, Font font, FontMetrics metrics, int index, String title,
                             Rectangle textRect, boolean sel) {
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setFont(font);
        g2.setColor(tabPane.isEnabledAt(index) ? tabForeground(sel) : pal.muted);
        g2.drawString(title, textRect.x, textRect.y + metrics.getAscent());
    }

    @Override
    protected void paintFocusIndicator(Graphics g, int placement, Rectangle[] rects, int index, Rectangle iconRect,
                                       Rectangle textRect, boolean sel) {
        // 選中分頁本身已經很醒目，不另畫虛線焦點框
    }

    @Override
    protected void paintContentBorder(Graphics g, int placement, int selectedIndex) {
        int y = calculateTabAreaHeight(placement, runCount, maxTabHeight);
        g.setColor(pal.tabSelBorder);
        g.fillRect(0, y, tabPane.getWidth(), 1);
    }

    @Override
    public void update(Graphics g, JComponent c) {
        g.setColor(pal.pageBg);
        g.fillRect(0, 0, c.getWidth(), c.getHeight());
        paint(g, c);
    }
}
