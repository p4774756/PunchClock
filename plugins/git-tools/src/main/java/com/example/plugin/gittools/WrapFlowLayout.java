package com.example.plugin.gittools;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import javax.swing.BoxLayout;

/**
 * 會自動換行、而且偏好高度照換行後計算的 FlowLayout（#1630）。
 * 一般 FlowLayout 的偏好高度永遠只算一列，窄的時候後面的按鈕會被切掉。
 * 外掛自帶一份，不依賴新版主程式。
 */
final class WrapFlowLayout extends FlowLayout {

    WrapFlowLayout(int align, int hgap, int vgap) {
        super(align, hgap, vgap);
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

    /** 父層是 Border／Box 時用父層內寬（子元件寬度還是上一輪的），換行高度才會即時。 */
    static int targetWidth(Container target) {
        Container parent = target.getParent();
        if (parent != null && parent.getWidth() > 0) {
            LayoutManager l = parent.getLayout();
            if (l instanceof BorderLayout || l instanceof BoxLayout) {
                Insets in = parent.getInsets();
                int inner = parent.getWidth() - in.left - in.right;
                if (inner > 0) {
                    return inner;
                }
            }
        }
        return target.getWidth() > 0 ? target.getWidth() : Integer.MAX_VALUE;
    }

    private Dimension layoutSize(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            int hgap = getHgap();
            int vgap = getVgap();
            Insets in = target.getInsets();
            int tw = targetWidth(target);
            int max = tw == Integer.MAX_VALUE ? Integer.MAX_VALUE : tw - in.left - in.right - hgap * 2;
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
