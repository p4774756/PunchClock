package com.example.plugin.gittools;

import javax.swing.JLabel;
import java.awt.FontMetrics;

/**
 * 唯讀文字標籤（#1915）：文字太寬時從中間省略成「開頭…結尾」，完整文字放在 {@link #fullText()}。
 * 偏好寬度只算固定的一小段，長路徑不會把同一列的按鈕或整個面板撐寬。
 */
final class MiddleEllipsisLabel extends JLabel {

    private String full = "";

    MiddleEllipsisLabel() {
        super(" ");
    }

    void setFullText(String text) {
        full = text == null ? "" : text;
        super.setText(full.isEmpty() ? " " : full);
        revalidate();
        repaint();
    }

    String fullText() {
        return full;
    }

    /** 可用寬度內放得下的文字；放不下就中間省略。 */
    static String fit(String text, FontMetrics fm, int width) {
        if (text == null || text.isEmpty() || fm.stringWidth(text) <= width) {
            return text == null ? "" : text;
        }
        String dots = "…";
        if (fm.stringWidth(dots) > width) {
            return dots;
        }
        int n = text.length();
        // 盡量多留字：頭尾輪流加
        int head = 0;
        int tail = 0;
        boolean growHead = true;
        while (head + tail < n) {
            int h = head;
            int t = tail;
            if (growHead) {
                h++;
            } else {
                t++;
            }
            String candidate = text.substring(0, h) + dots + text.substring(n - t);
            if (fm.stringWidth(candidate) > width) {
                break;
            }
            head = h;
            tail = t;
            growHead = !growHead;
        }
        return text.substring(0, head) + dots + text.substring(n - tail);
    }

    /** 目前實際畫出來的文字（測試用）。 */
    String displayedText() {
        java.awt.Insets in = getInsets();
        int w = getWidth() - in.left - in.right;
        if (w <= 0) {
            return full;
        }
        return fit(full, getFontMetrics(getFont()), w);
    }

    @Override
    protected void paintComponent(java.awt.Graphics g) {
        String saved = getText();
        String shown = displayedText();
        super.setText(shown.isEmpty() ? " " : shown);
        try {
            super.paintComponent(g);
        } finally {
            super.setText(saved);
        }
    }

    @Override
    public java.awt.Dimension getPreferredSize() {
        java.awt.Dimension d = super.getPreferredSize();
        FontMetrics fm = getFontMetrics(getFont());
        java.awt.Insets in = getInsets();
        int w = fm.stringWidth("目錄：/Users/…/project") + in.left + in.right;
        return new java.awt.Dimension(Math.min(d.width, w), d.height);
    }

    @Override
    public java.awt.Dimension getMinimumSize() {
        java.awt.Dimension d = super.getMinimumSize();
        return new java.awt.Dimension(24, d.height);
    }
}
