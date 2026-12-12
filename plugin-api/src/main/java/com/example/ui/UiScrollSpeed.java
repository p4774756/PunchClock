package com.example.ui;

import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import java.awt.event.MouseWheelEvent;

/**
 * 統一滾輪／方向鍵一格的距離，並把觸控板的小數轉角換成像素累積。
 * <p>
 * 視圖若沒實作 {@link javax.swing.Scrollable}，{@link JScrollPane} 會走滾軸
 * {@code unitIncrement}（Swing 預設 1px，會覺得非常慢）。已實作 Scrollable 的視圖
 * （例如 {@link CompactShellPanels} 的 TrackingView）應改呼叫 {@link #unitIncrement(int)}，
 * 因為滾輪優先採用 {@code getScrollableUnitIncrement}，不會看滾軸設定。
 * <p>
 * {@link #tune(JScrollPane)} 只把過慢的滾軸往上調，已經比較快的維持原值。
 * 實際滾動請走 {@link #pixelDelta(JScrollBar, MouseWheelEvent)}，用
 * {@code getPreciseWheelRotation()} 換算像素並累積小數，避免整數格跳動。
 */
public final class UiScrollSpeed {

    public static final int VERTICAL_UNIT = 24;
    public static final int HORIZONTAL_UNIT = 16;
    static final String REMAINDER_KEY = "punchclock.preciseWheelRemainder";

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

    /**
     * 依精確滾輪轉角換算要移動的像素（含小數累積）。
     * 不使用整數 {@code getUnitsToScroll()}，避免觸控板一格一格跳。
     */
    public static int pixelDelta(JScrollBar bar, MouseWheelEvent event) {
        if (event == null) {
            return 0;
        }
        double raw = rawPixels(bar, event);
        return consumeRemainder(bar, raw);
    }

    /** 一格（precise = 1.0）對應滾軸 unitIncrement 個像素。 */
    static double rawPixels(JScrollBar bar, MouseWheelEvent event) {
        double precise = event.getPreciseWheelRotation();
        if (Math.abs(precise) < 1e-9d) {
            precise = event.getWheelRotation();
        }
        if (Math.abs(precise) < 1e-9d) {
            return 0d;
        }
        int unit;
        if (bar != null && bar.getUnitIncrement() > 0) {
            unit = bar.getUnitIncrement();
        } else {
            int orientation = bar == null ? SwingConstants.VERTICAL : bar.getOrientation();
            unit = unitIncrement(orientation);
        }
        return precise * unit;
    }

    static int consumeRemainder(JComponent host, double raw) {
        double acc = raw;
        if (host != null) {
            Object prev = host.getClientProperty(REMAINDER_KEY);
            if (prev instanceof Double) {
                acc += (Double) prev;
            }
        }
        int delta = (int) acc; // 向 0 取整，小數留到下一次
        if (host != null) {
            host.putClientProperty(REMAINDER_KEY, acc - delta);
        }
        return delta;
    }
}
