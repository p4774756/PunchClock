package com.example.plugin.ui;

import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.Color;
import java.awt.Component;

/**
 * 會依狀態上色的表格儲存格（#1557，外掛 API v4）：未選取用語意色，選取時依表格的選取底色
 * 自動調到對比 ≥ 4.5，不必自己處理選取狀態。沒有狀態的格子也會確認文字在底色上讀得到。
 *
 * <pre>{@code
 * table.setDefaultRenderer(Object.class, new StateTableCellRenderer(
 *         (t, row, col, value) -> col == 3 ? StateColor.UP : null));
 * }</pre>
 */
public class StateTableCellRenderer extends DefaultTableCellRenderer {

    /** 回答某一格的狀態；回 {@code null} 表示一般文字。 */
    @FunctionalInterface
    public interface StateProvider {
        StateColor stateAt(JTable table, int row, int column, Object value);
    }

    private final StateProvider provider;
    private Color stripe;

    public StateTableCellRenderer(StateProvider provider) {
        this.provider = provider;
    }

    /** 偶數列以外（第 2、4… 列）改用的交錯底色；{@code null} 表示不交錯。 */
    public StateTableCellRenderer stripe(Color alternate) {
        this.stripe = alternate;
        return this;
    }

    @Override
    public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus,
                                                   int row, int column) {
        super.getTableCellRendererComponent(table, value, selected, false, row, column);
        Color bg = selected ? table.getSelectionBackground()
                : (stripe != null && row % 2 == 1 ? stripe : table.getBackground());
        setOpaque(true);
        setBackground(bg);
        StateColor state = provider == null ? null : provider.stateAt(table, row, column, value);
        if (state != null) {
            setForeground(StateColors.resolve(state, bg));
        } else {
            Color fg = selected ? table.getSelectionForeground() : table.getForeground();
            setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
        }
        return this;
    }
}
