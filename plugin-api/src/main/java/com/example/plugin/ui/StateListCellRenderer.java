package com.example.plugin.ui;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import java.awt.Color;
import java.awt.Component;
import java.util.function.Function;

/**
 * 會依狀態上色的清單項目（#1557，外掛 API v4）：規則同 {@link StateTableCellRenderer}，
 * 選取時依清單的選取底色自動調到對比 ≥ 4.5。
 *
 * @param <T> 清單項目型別
 */
public class StateListCellRenderer<T> extends DefaultListCellRenderer {

    private final Function<? super T, StateColor> stateOf;
    private final Function<? super T, String> textOf;

    /** @param stateOf 項目的狀態；回 {@code null} 表示一般文字 */
    public StateListCellRenderer(Function<? super T, StateColor> stateOf) {
        this(stateOf, null);
    }

    /** @param textOf 項目顯示的文字；{@code null} 用 {@code toString()} */
    public StateListCellRenderer(Function<? super T, StateColor> stateOf, Function<? super T, String> textOf) {
        this.stateOf = stateOf;
        this.textOf = textOf;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                  boolean focus) {
        Object shown = value;
        if (textOf != null && value != null) {
            try {
                shown = textOf.apply((T) value);
            } catch (ClassCastException e) {
                shown = value;
            }
        }
        super.getListCellRendererComponent(list, shown, index, selected, false);
        Color bg = selected ? list.getSelectionBackground() : list.getBackground();
        setOpaque(true);
        setBackground(bg);
        StateColor state = null;
        if (value != null && stateOf != null) {
            try {
                state = stateOf.apply((T) value);
            } catch (ClassCastException ignored) {
                state = null;
            }
        }
        if (state != null) {
            setForeground(StateColors.resolve(state, bg));
        } else {
            Color fg = selected ? list.getSelectionForeground() : list.getForeground();
            setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
        }
        return this;
    }
}
