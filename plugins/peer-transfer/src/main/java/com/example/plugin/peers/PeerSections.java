package com.example.plugin.peers;

import com.example.ui.CandyTheme;

import javax.swing.JTable;
import java.awt.Color;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * 好友列表分組標題列的判斷、鍵盤略過與配色。
 *
 * <p>只要有一位好友加了星號，列表就拆成「★ 常用聯絡人」與「其他好友」兩段；
 * 沒有任何星號時維持原本的平面列表。全部都有星號時只顯示「★ 常用聯絡人」。
 */
final class PeerSections {

    private PeerSections() {
    }

    static boolean isHeaderValue(Object value) {
        return value instanceof PeerSectionHeader;
    }

    static boolean isHeaderRow(JTable table, int row) {
        if (table == null || row < 0 || row >= table.getRowCount() || table.getColumnCount() < 1) {
            return false;
        }
        return isHeaderValue(table.getModel().getValueAt(table.convertRowIndexToModel(row), 0));
    }

    static PeerSectionHeader headerAt(JTable table, int row) {
        if (!isHeaderRow(table, row)) {
            return null;
        }
        return (PeerSectionHeader) table.getModel().getValueAt(table.convertRowIndexToModel(row), 0);
    }

    /** 第 {@code row} 列的好友 ID；標題列或超出範圍回 null。 */
    static String friendIdAt(JTable table, int row) {
        if (table == null || row < 0 || row >= table.getRowCount() || isHeaderRow(table, row)) {
            return null;
        }
        Object value = table.getValueAt(row, 0);
        return value == null ? null : String.valueOf(value);
    }

    static int firstFriendRow(JTable table) {
        for (int i = 0; i < table.getRowCount(); i++) {
            if (!isHeaderRow(table, i)) {
                return i;
            }
        }
        return -1;
    }

    static int lastFriendRow(JTable table) {
        for (int i = table.getRowCount() - 1; i >= 0; i--) {
            if (!isHeaderRow(table, i)) {
                return i;
            }
        }
        return -1;
    }

    private static int nextFriendRow(JTable table, int from, int step) {
        for (int i = from + step; i >= 0 && i < table.getRowCount(); i += step) {
            if (!isHeaderRow(table, i)) {
                return i;
            }
        }
        return -1;
    }

    private static int friendRowAtOrAfter(JTable table, int from, int step) {
        for (int i = from; i >= 0 && i < table.getRowCount(); i += step) {
            if (!isHeaderRow(table, i)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 鍵盤移動後應該落在哪一列好友。{@code current} 是移動前的選取列，{@code target} 是 JTable 原本要去的列。
     * 回傳 -1 表示不要改變選取。
     */
    static int keyboardTarget(JTable table, int current, int target, int keyCode) {
        int rows = table.getRowCount();
        if (rows == 0) {
            return -1;
        }
        target = Math.max(0, Math.min(rows - 1, target));
        switch (keyCode) {
            case KeyEvent.VK_HOME:
                return firstFriendRow(table);
            case KeyEvent.VK_END:
                return lastFriendRow(table);
            case KeyEvent.VK_UP:
            case KeyEvent.VK_KP_UP: {
                if (current < 0) {
                    return lastFriendRow(table);
                }
                int next = nextFriendRow(table, current, -1);
                return next >= 0 ? next : current;
            }
            case KeyEvent.VK_DOWN:
            case KeyEvent.VK_KP_DOWN: {
                if (current < 0) {
                    return firstFriendRow(table);
                }
                int next = nextFriendRow(table, current, 1);
                return next >= 0 ? next : current;
            }
            case KeyEvent.VK_PAGE_UP: {
                if (!isHeaderRow(table, target)) {
                    return target;
                }
                int up = friendRowAtOrAfter(table, target, -1);
                return up >= 0 ? up : friendRowAtOrAfter(table, target, 1);
            }
            case KeyEvent.VK_PAGE_DOWN: {
                if (!isHeaderRow(table, target)) {
                    return target;
                }
                int down = friendRowAtOrAfter(table, target, 1);
                return down >= 0 ? down : friendRowAtOrAfter(table, target, -1);
            }
            default:
                if (!isHeaderRow(table, target)) {
                    return target;
                }
                int dir = target < current ? -1 : 1;
                int found = friendRowAtOrAfter(table, target, dir);
                return found >= 0 ? found : friendRowAtOrAfter(table, target, -dir);
        }
    }

    // ---- 配色：不直接參照 UiTheme（舊主程式沒有），改看 API v3 就有的 CandyTheme.NIGHT ----

    static boolean bbsTheme() {
        Color night = CandyTheme.NIGHT;
        return night.getRed() + night.getGreen() + night.getBlue() < 3 * 0x40;
    }

    /** 標題列底色：比一般列稍微亮（BBS）或稍微深（經典）的色帶。 */
    static Color headerBackground() {
        return bbsTheme() ? new Color(0x1B, 0x24, 0x33) : new Color(0xDC, 0xE3, 0xEE);
    }

    /** 「★ 常用聯絡人」文字：BBS 亮金、經典深金。 */
    static Color starredHeaderInk() {
        return bbsTheme() ? new Color(0xFF, 0xD0, 0x60) : new Color(0x6B, 0x45, 0x00);
    }

    /** 「其他好友」文字：BBS 亮青、經典深藍。 */
    static Color otherHeaderInk() {
        return bbsTheme() ? new Color(0x5E, 0xE6, 0xE6) : new Color(0x00, 0x00, 0x80);
    }

    /** 「其他好友」上方的分隔線。 */
    static Color dividerColor() {
        return bbsTheme() ? new Color(0x5E, 0xE6, 0xE6) : new Color(0x00, 0x00, 0x80);
    }

    static List<Integer> headerRows(JTable table) {
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; table != null && i < table.getRowCount(); i++) {
            if (isHeaderRow(table, i)) {
                rows.add(i);
            }
        }
        return rows;
    }
}
