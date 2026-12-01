package com.example.ui;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;

/**
 * 統一小寶貝滾輪／方向鍵一格的距離。
 * <p>
 * 視圖若沒實作 {@link javax.swing.Scrollable}，{@link JScrollPane} 會走滾軸
 * {@code unitIncrement}（Swing 預設 1px，會覺得非常慢）。已實作 Scrollable 的視圖
 * （例如 {@link CompactShellPanels} 的 TrackingView）應改呼叫 {@link #unitIncrement(int)}，
 * 因為滾輪優先採用 {@code getScrollableUnitIncrement}，不會看滾軸設定。
 * <p>
 * {@link #tune(JScrollPane)} 只把過慢的滾軸往上調，已經比較快的維持原值。
 */
public final class UiScrollSpeed {

    public static final int VERTICAL_UNIT = 24;
    public static final int HORIZONTAL_UNIT = 16;

    private UiScrollSpeed() {
    }

    public static int unitIncrement(int orientation) {
        return orientation == SwingConstants.HORIZONTAL ? HORIZONTAL_UNIT : VERTICAL_UNIT;
    }

    /** 只把過慢的滾軸往上調；已經比較快的維持原值。回傳同一個 pane 方便串接。 */
    public static JScrollPane tune(JScrollPane scroll) {
        if (scroll == null) {
            return null;
        }
        raise(scroll.getVerticalScrollBar(), VERTICAL_UNIT);
        raise(scroll.getHorizontalScrollBar(), HORIZONTAL_UNIT);
        return scroll;
    }

    public static void raise(JScrollBar bar, int minimum) {
        if (bar == null) {
            return;
        }
        if (bar.getUnitIncrement() < minimum) {
            bar.setUnitIncrement(minimum);
        }
    }
}
