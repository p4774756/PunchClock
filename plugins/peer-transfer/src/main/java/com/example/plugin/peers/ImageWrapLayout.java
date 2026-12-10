package com.example.plugin.peers;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;

/**
 * 聊天室一則訊息裡多張圖片用的自動換行排版（#1632）。
 * 標準 FlowLayout 的偏好高度永遠只算一列，視窗拉窄時第二張圖換到下一列卻沒撐開高度，
 * 就被下一則訊息蓋掉而「消失」。這裡依照目前可用寬度計算換行後的高度。
 * 可用寬度優先用 {@link #setWrapWidth(int)}（聊天紀錄重排時給的內容寬度），沒設才用容器自己的寬度。
 */
final class ImageWrapLayout extends FlowLayout {

    private int wrapWidth;

    ImageWrapLayout(int hgap, int vgap) {
        super(FlowLayout.LEFT, hgap, vgap);
    }

    /** 可用寬度（像素，含容器 insets）；0 或負數＝用容器目前寬度。 */
    void setWrapWidth(int width) {
        this.wrapWidth = width;
    }

    int wrapWidth() {
        return wrapWidth;
    }

    @Override
    public Dimension preferredLayoutSize(Container target) {
        return layoutSize(target, true);
    }

    @Override
    public Dimension minimumLayoutSize(Container target) {
        Dimension d = layoutSize(target, false);
        d.width -= getHgap() + 1;
        return d;
    }

    private int availableWidth(Container target) {
        if (wrapWidth > 0) {
            return wrapWidth;
        }
        return target.getWidth() > 0 ? target.getWidth() : Integer.MAX_VALUE;
    }

    private Dimension layoutSize(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            int hgap = getHgap();
            int vgap = getVgap();
            Insets in = target.getInsets();
            int avail = availableWidth(target);
            int max = avail == Integer.MAX_VALUE ? Integer.MAX_VALUE : avail - in.left - in.right - hgap * 2;
            int width = 0;
            int height = 0;
            int rowW = 0;
            int rowH = 0;
            for (Component c : target.getComponents()) {
                if (!c.isVisible()) {
                    continue;
                }
                Dimension d = preferred ? c.getPreferredSize() : c.getMinimumSize();
                if (rowW > 0 && rowW + hgap + d.width > max) {
                    width = Math.max(width, rowW);
                    height += (height > 0 ? vgap : 0) + rowH;
                    rowW = 0;
                    rowH = 0;
                }
                rowW += (rowW > 0 ? hgap : 0) + d.width;
                rowH = Math.max(rowH, d.height);
            }
            width = Math.max(width, rowW);
            height += (height > 0 ? vgap : 0) + rowH;
            return new Dimension(width + in.left + in.right + hgap * 2, height + in.top + in.bottom + vgap * 2);
        }
    }
}
