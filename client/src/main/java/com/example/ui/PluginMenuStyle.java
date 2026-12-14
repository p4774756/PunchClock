package com.example.ui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.plaf.basic.BasicMenuItemUI;
import javax.swing.plaf.basic.BasicPopupMenuUI;
import java.awt.Color;

/**
 * 「設定 → 外掛」列上小選單的外觀。換成 Basic UI 並明確指定一般／滑鼠移上去的底色與字色，
 * 不依賴各平台 L&amp;F 的預設（Windows 的選單項目移上去會是淺底，加上主題的白字就幾乎看不見）。
 * 兩個主題（BBS 深黑、經典灰底）的字色與底色對比都 ≥ 4.5。
 */
final class PluginMenuStyle {

    private PluginMenuStyle() {
    }

    static Color background(boolean bbs) {
        return bbs ? UiTheme.BBS_FIELD : Color.WHITE;
    }

    static Color foreground(boolean bbs) {
        return bbs ? UiTheme.BBS_TEXT : Color.BLACK;
    }

    static Color hoverBackground(boolean bbs) {
        return bbs ? UiTheme.BBS_BLUE : new Color(0, 0, 128);
    }

    static Color hoverForeground(boolean bbs) {
        return Color.WHITE;
    }

    static Color edge(boolean bbs) {
        return bbs ? UiTheme.BBS_EDGE : ClassicBevel.LO;
    }

    /** 新的小選單：明確的底色與邊框。 */
    static JPopupMenu popup() {
        boolean bbs = UiTheme.bbs();
        JPopupMenu menu = new JPopupMenu();
        menu.setUI(new BasicPopupMenuUI());
        menu.setOpaque(true);
        menu.setBackground(background(bbs));
        menu.setForeground(foreground(bbs));
        menu.setBorder(BorderFactory.createLineBorder(edge(bbs)));
        return menu;
    }

    /** 一個選單項目：一般、移上去（armed）、停用三種狀態的字色底色都明確指定。 */
    static JMenuItem item(String text) {
        boolean bbs = UiTheme.bbs();
        JMenuItem item = new JMenuItem(text);
        item.setUI(new ItemUi(bbs));
        item.setOpaque(true);
        item.setBackground(background(bbs));
        item.setForeground(foreground(bbs));
        item.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        return item;
    }

    private static final class ItemUi extends BasicMenuItemUI {
        private final boolean bbs;

        ItemUi(boolean bbs) {
            this.bbs = bbs;
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = hoverBackground(bbs);
            selectionForeground = hoverForeground(bbs);
            disabledForeground = UiTheme.pick(UiTheme.BBS_MUTED, new Color(0x59, 0x59, 0x59));
            JComponent c = menuItem;
            c.setOpaque(true);
            c.setBackground(background(bbs));
            c.setForeground(foreground(bbs));
            c.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        }
    }
}
