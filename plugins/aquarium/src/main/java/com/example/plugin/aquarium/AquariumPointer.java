package com.example.plugin.aquarium;

/**
 * #1467 滑鼠手勢（純邏輯，不碰 Swing）：短點維持原本的點擊（灑飼料等），
 * 按住超過 {@link #HOLD_MS} 或拖曳超過 {@link #DRAG_PX} 就改成連續吐泡（對齊網頁 POINTER_HOLD_MS／POINTER_DRAG）。
 * 座標是缸的像素格；時間是毫秒。
 */
final class AquariumPointer {

    static final long HOLD_MS = 220;
    /** 視窗像素（不是缸格）：拖這麼遠就算拖曳。 */
    static final double DRAG_PX = 5;
    /** 連續吐泡的間隔。 */
    static final long BLOW_EVERY_MS = 90;

    enum Mode { IDLE, PENDING, BUBBLES }

    /** 結束手勢時回報該做什麼。 */
    enum End { NONE, TAP, BUBBLES }

    interface Blower {
        void blow(double x, double y);
    }

    private final Blower blower;
    private Mode mode = Mode.IDLE;
    private double x;
    private double y;
    private int startSx;
    private int startSy;
    private int sx;
    private int sy;
    private long startAt;
    private long lastBlow;

    AquariumPointer(Blower blower) {
        this.blower = blower == null ? (a, b) -> { } : blower;
    }

    Mode mode() {
        return mode;
    }

    double x() {
        return x;
    }

    double y() {
        return y;
    }

    /** 按下：記住位置（缸格 wx／wy、視窗像素 screenX／screenY）。 */
    void begin(double wx, double wy, int screenX, int screenY, long now) {
        mode = Mode.PENDING;
        x = wx;
        y = wy;
        startSx = sx = screenX;
        startSy = sy = screenY;
        startAt = now;
    }

    void move(double wx, double wy, int screenX, int screenY, long now) {
        if (mode == Mode.IDLE) {
            return;
        }
        x = wx;
        y = wy;
        sx = screenX;
        sy = screenY;
        tick(now);
    }

    /** 每個畫面呼叫：按住夠久就開始吐泡；吐泡中每隔一段時間再吐。 */
    void tick(long now) {
        if (mode == Mode.PENDING) {
            boolean held = now - startAt >= HOLD_MS;
            boolean dragged = Math.hypot(sx - startSx, sy - startSy) >= DRAG_PX;
            if (!held && !dragged) {
                return;
            }
            mode = Mode.BUBBLES;
            lastBlow = now;
            blower.blow(x, y);
            return;
        }
        if (mode == Mode.BUBBLES && now - lastBlow >= BLOW_EVERY_MS) {
            lastBlow = now;
            blower.blow(x, y);
        }
    }

    End end(long now) {
        if (mode == Mode.PENDING) {
            tick(now);
        }
        Mode m = mode;
        mode = Mode.IDLE;
        if (m == Mode.PENDING) {
            return End.TAP;
        }
        return m == Mode.BUBBLES ? End.BUBBLES : End.NONE;
    }

    void cancel() {
        mode = Mode.IDLE;
    }
}
