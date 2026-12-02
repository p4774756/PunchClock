package com.example.ui.hud;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Rectangle;

/**
 * 收合指針桌鐘的等比例縮放：八向邊緣／角落拖拉，對邊錨定，並把尺寸夾在
 * {@link ShellDimensions#MINI_MIN_WIDTH}–{@link ShellDimensions#MINI_MAX_WIDTH}。
 * 純幾何計算，不含 Swing 事件。
 */
public final class CollapsedClockResize {

    public static final int N = 1;
    public static final int S = 2;
    public static final int W = 4;
    public static final int E = 8;

    /** 邊緣感應寬度；比圖釘內縮量略小，避免整顆釘選鈕被當成右上角縮放。 */
    public static final int GRIP = 8;

    private CollapsedClockResize() {
    }

    public static int directionAt(int x, int y, int width, int height) {
        return directionAt(x, y, width, height, GRIP);
    }

    public static int directionAt(int x, int y, int width, int height, int grip) {
        int band = Math.max(1, grip);
        int dir = 0;
        if (y < band) {
            dir |= N;
        } else if (y >= height - band) {
            dir |= S;
        }
        if (x < band) {
            dir |= W;
        } else if (x >= width - band) {
            dir |= E;
        }
        return dir;
    }

    public static Cursor cursorFor(int dir) {
        switch (dir) {
            case N:
                return Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR);
            case S:
                return Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR);
            case W:
                return Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR);
            case E:
                return Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR);
            case N | W:
                return Cursor.getPredefinedCursor(Cursor.NW_RESIZE_CURSOR);
            case N | E:
                return Cursor.getPredefinedCursor(Cursor.NE_RESIZE_CURSOR);
            case S | W:
                return Cursor.getPredefinedCursor(Cursor.SW_RESIZE_CURSOR);
            case S | E:
                return Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR);
            default:
                return Cursor.getDefaultCursor();
        }
    }

    /**
     * 依起點視窗與拖曳位移算出下一個等比例 bounds。
     * 一律相對 {@code start} 計算（不要逐幀累加），左邊／上邊拖拉時對邊保持不動。
     * 四角以「能蓋住游標」的較大候選為準。
     */
    public static Rectangle apply(Rectangle start, int dx, int dy, int dir) {
        if (start == null || dir == 0) {
            return start == null ? new Rectangle() : new Rectangle(start);
        }
        boolean fromW = (dir & W) != 0;
        boolean fromE = (dir & E) != 0;
        boolean fromN = (dir & N) != 0;
        boolean fromS = (dir & S) != 0;

        int proposedW = start.width;
        int proposedH = start.height;
        if (fromE) {
            proposedW = start.width + dx;
        } else if (fromW) {
            proposedW = start.width - dx;
        }
        if (fromS) {
            proposedH = start.height + dy;
        } else if (fromN) {
            proposedH = start.height - dy;
        }

        Dimension next;
        if ((fromW || fromE) && (fromN || fromS)) {
            Dimension fromWidth = ShellDimensions.miniSizeFromWidth(proposedW);
            Dimension fromHeight = ShellDimensions.miniSizeFromHeight(proposedH);
            long areaW = (long) fromWidth.width * fromWidth.height;
            long areaH = (long) fromHeight.width * fromHeight.height;
            next = areaW >= areaH ? fromWidth : fromHeight;
        } else if (fromW || fromE) {
            next = ShellDimensions.miniSizeFromWidth(proposedW);
        } else {
            next = ShellDimensions.miniSizeFromHeight(proposedH);
        }

        Rectangle bounds = new Rectangle(start.x, start.y, next.width, next.height);
        if (fromW) {
            bounds.x = start.x + start.width - bounds.width;
        }
        if (fromN) {
            bounds.y = start.y + start.height - bounds.height;
        }
        return bounds;
    }
}
