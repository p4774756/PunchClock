package com.example.ui;

import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicTableHeaderUI;
import javax.swing.table.JTableHeader;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Rectangle;

/**
 * 表頭（#1693）：每一欄畫成 Win95 凸起的按鈕，欄與欄之間有清楚的直向分隔線（白色高光＋灰、深灰陰影），
 * 一眼看得出欄界與可拖拉欄寬的位置。畫在表頭 renderer 之上，所以外掛自己裝的表頭 renderer 也一樣有。
 * 分隔線的位置（欄右緣）與表格內容的欄線對齊。
 */
final class ClassicTableHeaderUI extends BasicTableHeaderUI {

    @Override
    public void paint(Graphics g, JComponent c) {
        super.paint(g, c);
        if (!(c instanceof JTableHeader)) {
            return;
        }
        JTableHeader header = (JTableHeader) c;
        Rectangle clip = g.getClipBounds();
        int columns = header.getColumnModel().getColumnCount();
        for (int i = 0; i < columns; i++) {
            Rectangle r = header.getHeaderRect(i);
            if (clip != null && !clip.intersects(r)) {
                continue;
            }
            paintButtonEdges(g, r.x, r.y, r.width, r.height);
        }
    }

    static void paintButtonEdges(Graphics g, int x, int y, int w, int h) {
        if (w < 3 || h < 3) {
            return;
        }
        Color oldColor = g.getColor();
        // 外框：左上白、右下深灰；內框：右下灰
        g.setColor(ClassicBevel.HI);
        g.drawLine(x, y, x + w - 2, y);
        g.drawLine(x, y, x, y + h - 2);
        g.setColor(ClassicBevel.DARK);
        g.drawLine(x, y + h - 1, x + w - 1, y + h - 1);
        g.drawLine(x + w - 1, y, x + w - 1, y + h - 1);
        g.setColor(ClassicBevel.LO);
        g.drawLine(x + 1, y + h - 2, x + w - 2, y + h - 2);
        g.drawLine(x + w - 2, y + 1, x + w - 2, y + h - 2);
        g.setColor(oldColor);
    }
}
