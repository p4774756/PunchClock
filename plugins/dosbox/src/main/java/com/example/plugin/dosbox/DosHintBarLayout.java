package com.example.plugin.dosbox;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;

/**
 * 遊玩頁底部提示列的排版：左邊是遊戲操作提示，右邊是快捷鍵提示。
 *
 * <p>寬度足夠時兩者排在同一行（快捷鍵靠右）；寬度不夠（例如 560px 視窗搭配較長的遊戲操作提示，
 * 或 Windows／Linux 較長的 Ctrl+Shift+P 標示）時，快捷鍵提示自動換到第二行靠右，
 * 避免任何一邊的文字被切掉或超出邊界。
 */
final class DosHintBarLayout implements LayoutManager {

    static final String CONTROLS = "controls";
    static final String SHORTCUTS = "shortcuts";

    private static final int GAP_X = 12;
    private static final int GAP_Y = 2;

    private Component controls;
    private Component shortcuts;

    @Override
    public void addLayoutComponent(String name, Component comp) {
        if (SHORTCUTS.equals(name)) {
            shortcuts = comp;
        } else {
            controls = comp;
        }
    }

    @Override
    public void removeLayoutComponent(Component comp) {
        if (comp == shortcuts) {
            shortcuts = null;
        }
        if (comp == controls) {
            controls = null;
        }
    }

    private static int prefW(Component c) {
        return c == null || !c.isVisible() ? 0 : c.getPreferredSize().width;
    }

    private static int prefH(Component c) {
        return c == null || !c.isVisible() ? 0 : c.getPreferredSize().height;
    }

    private boolean sameLine(Container parent) {
        Insets in = parent.getInsets();
        int avail = parent.getWidth() - in.left - in.right;
        if (avail <= 0) {
            return true;
        }
        int shortcutsW = prefW(shortcuts);
        return shortcutsW == 0 || prefW(controls) + GAP_X + shortcutsW <= avail;
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
        Insets in = parent.getInsets();
        int w = prefW(controls) + (prefW(shortcuts) > 0 ? GAP_X + prefW(shortcuts) : 0);
        int h;
        if (sameLine(parent)) {
            h = Math.max(prefH(controls), prefH(shortcuts));
        } else {
            h = prefH(controls) + (prefH(shortcuts) > 0 ? GAP_Y + prefH(shortcuts) : 0);
        }
        return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
        Insets in = parent.getInsets();
        int w = Math.max(prefW(controls), prefW(shortcuts));
        int h = prefH(controls) + (prefH(shortcuts) > 0 ? GAP_Y + prefH(shortcuts) : 0);
        return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
    }

    @Override
    public void layoutContainer(Container parent) {
        Insets in = parent.getInsets();
        int left = in.left;
        int right = parent.getWidth() - in.right;
        int top = in.top;
        int avail = Math.max(0, right - left);
        if (sameLine(parent)) {
            int rowH = Math.max(prefH(controls), prefH(shortcuts));
            if (controls != null) {
                int sw = prefW(shortcuts);
                int cw = Math.min(prefW(controls), Math.max(0, avail - (sw > 0 ? sw + GAP_X : 0)));
                controls.setBounds(left, top + (rowH - prefH(controls)) / 2, cw, prefH(controls));
            }
            if (shortcuts != null) {
                int sw = Math.min(prefW(shortcuts), avail);
                shortcuts.setBounds(right - sw, top + (rowH - prefH(shortcuts)) / 2, sw, prefH(shortcuts));
            }
        } else {
            int y = top;
            if (controls != null) {
                controls.setBounds(left, y, Math.min(prefW(controls), avail), prefH(controls));
                y += prefH(controls) + GAP_Y;
            }
            if (shortcuts != null) {
                int sw = Math.min(prefW(shortcuts), avail);
                shortcuts.setBounds(right - sw, y, sw, prefH(shortcuts));
            }
        }
    }
}
