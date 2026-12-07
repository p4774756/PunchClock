package com.example.plugin.aquarium;

/**
 * #1405 水族箱裡的黃色潛水艇（純邏輯，不碰 Swing）。三種狀態：
 * <ul>
 *   <li>{@link Mode#CRUISE}：原本自己慢慢游的軌跡；從別的狀態回來時會先平順開回軌跡再接上。</li>
 *   <li>{@link Mode#DRIVE}：使用者用方向鍵／WASD 駕駛，放開後帶水阻滑行（常數對齊網頁 #1293）。</li>
 *   <li>{@link Mode#FOLLOW}：別人（網頁或另一台 App）在開，跟著伺服器位置走（#1360）。</li>
 * </ul>
 * 座標是缸的像素格，與 {@link AquariumSim} 相同。
 */
final class AquariumSubmarine {

    enum Mode { CRUISE, DRIVE, FOLLOW }

    static final double W = 22;
    static final double H = 13;
    static final double ACCEL = 70;
    static final double MAX_SPEED = 42;
    static final double DRAG = 1.6;
    /** 檢視端跟隨速率（每秒）：約 100ms 追上目標。 */
    static final double FOLLOW_RATE = 9;
    /** 開回自己游的軌跡時的最高速度。 */
    static final double RETURN_SPEED = 26;

    /** 目前按住的方向鍵。 */
    static final class Input {
        boolean up;
        boolean down;
        boolean left;
        boolean right;
        /** #1516 E 往深處潛、Q 往前浮。 */
        boolean deeper;
        boolean shallower;

        boolean active() {
            return up || down || left || right || deeper || shallower;
        }

        void clear() {
            up = false;
            down = false;
            left = false;
            right = false;
            deeper = false;
            shallower = false;
        }
    }

    double x;
    double y;
    double vx;
    double vy;
    int dir = 1;
    Mode mode = Mode.CRUISE;
    /** 距離上次吐尾巴氣泡過了多久。 */
    double tailClock;
    /** #1466 色號（0..3，對應伺服器 slot）；-1 為原本的黃色。 */
    int slot = -1;
    /** #1466 別人的艇：伺服器代號與標籤（自己那台為 null）。 */
    String remoteId;
    String label;
    /** #1466 別人的艇要跟到的位置。 */
    AquariumSubSync.Norm target;
    /** #1468／#1469 被撞時的畫面偏移（缸格）與速度，會自己彈回來；不影響同步位置。 */
    double kickX;
    double kickY;
    double kickVx;
    double kickVy;
    /** 被撞後艇身小晃的剩餘秒數。 */
    double wobble;
    /** #1513 對戰：血量（半格，-1＝沒有對戰資訊）、上限、和平模式、沉沒、無敵。 */
    int hp = -1;
    int maxHp = 6;
    boolean peace;
    boolean sunk;
    boolean invul;
    /** #1517 手上的道具（null＝沒有）、剩餘次數、雷射蓄力中、護盾。 */
    String item;
    int charges;
    boolean charging;
    boolean shield;

    /** #1469 頭燈亮度 0..1：有人開或還在滑行時亮起，停下來慢慢收（對齊網頁 sub.beam）。 */
    double beam;
    /** #1516 深度 z（0 最前、1 最深）與每秒變化量；多人同步會帶上 z。 */
    double z = 0.15;
    double vz;

    /** #1469 頭燈淡入淡出（每格呼叫）。 */
    void stepBeam(double dt) {
        if (!(dt > 0)) {
            return;
        }
        double want = mode == Mode.DRIVE || speed() > 5 ? 1 : 0;
        beam += (want - beam) * Math.min(1, dt * (want > 0 ? 4 : 1.2));
    }

    /** 被魚雷打中或撞到：往 (dx, dy) 方向震開一下並小晃；自己在開時也真的推開一點。 */
    void knock(double dx, double dy, double strength, double wobbleS) {
        double d = Math.max(0.001, Math.hypot(dx, dy));
        kickVx += dx / d * strength;
        kickVy += dy / d * strength * 0.5;
        wobble = Math.max(wobble, wobbleS);
        if (mode == Mode.DRIVE) {
            vx += dx / d * strength * 0.6;
            vy += dy / d * strength * 0.3;
        }
    }

    /** 畫面偏移彈回、晃動遞減（每格呼叫）。 */
    void stepKick(double dt) {
        if (!(dt > 0)) {
            return;
        }
        kickX += kickVx * dt;
        kickY += kickVy * dt;
        double damp = Math.exp(-7 * dt);
        kickVx *= damp;
        kickVy *= damp;
        double back = Math.exp(-3.5 * dt);
        kickX *= back;
        kickY *= back;
        wobble = Math.max(0, wobble - dt);
    }

    /** 畫的位置（含震開偏移與晃動）。 */
    double drawX() {
        return x + kickX;
    }

    double drawY(double time) {
        return y + kickY + (wobble > 0 ? Math.sin(time * 38) * Math.min(1.5, wobble * 3) : 0);
    }
    private boolean placed;
    private boolean onCruise;

    static double cruiseX(double time, int w) {
        return w * 0.22 + Math.sin(time * 0.22) * (w * 0.16);
    }

    static double cruiseY(double time, int floor) {
        return floor * 0.62 + Math.sin(time * 0.17) * 8;
    }

    static int cruiseDir(double time) {
        return Math.cos(time * 0.22) >= 0 ? 1 : -1;
    }

    double speed() {
        return Math.hypot(vx, vy);
    }

    /** 是否正自己在軌跡上游（沒被駕駛、也不是在開回軌跡的路上）。 */
    boolean cruising() {
        return mode == Mode.CRUISE && onCruise;
    }

    /** 依縮放後的實際大小判定（#1516 深處的艇比較小）。 */
    boolean hit(double px, double py, double pad) {
        double k = AquariumZ.scale(z);
        return Math.abs(px - x) <= W / 2 * k + pad && Math.abs(py - y) <= H / 2 * k + pad;
    }

    /** #1516 自己游時的深度軌跡：在前面與中間慢慢來回。 */
    static double cruiseZ(double time) {
        return 0.12 + 0.3 * (0.5 + 0.5 * Math.sin(time * 0.09));
    }

    /** #1516 依模式更新深度：駕駛用 Q／E、跟隨用同步的 z、自己游走軌跡。 */
    private void stepDepth(double dt, double time, Input in, AquariumSubSync.Norm other) {
        double before = z;
        if (mode == Mode.DRIVE) {
            double iz = in == null ? 0 : (in.deeper ? 1 : 0) - (in.shallower ? 1 : 0);
            vz += iz * AquariumZ.SUB_ACCEL * dt;
            vz *= Math.exp(-3 * dt);
            vz = Math.max(-AquariumZ.SUB_RATE, Math.min(AquariumZ.SUB_RATE, vz));
            z += vz * dt;
            if (z < 0 || z > 1) {
                z = AquariumZ.clamp01(z);
                vz = 0;
            }
            return;
        }
        if (mode == Mode.FOLLOW) {
            if (other != null) {
                z = AquariumZ.clamp01(z + (other.z - z) * Math.min(1, dt * FOLLOW_RATE));
            }
        } else {
            z = AquariumZ.approach(z, cruiseZ(time), 0.12, dt);
        }
        vz = (z - before) / dt;
    }

    /** #1466 直接擺到某處（別人的艇第一次出現）。 */
    void placeAt(double px, double py, int d) {
        placed = true;
        onCruise = false;
        x = px;
        y = py;
        dir = d < 0 ? -1 : 1;
    }

    void scale(double sx, double sy) {
        x *= sx;
        y *= sy;
    }

    private static double clampTo(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    /**
     * 往前推 dt 秒。
     *
     * @param time    水族箱時鐘（秒），軌跡用
     * @param surface 水面像素列
     * @param floor   沙地頂像素列
     * @param in      目前按鍵（DRIVE 用）
     * @param other   別人在開時的相對位置（FOLLOW 用）；其餘狀態傳 null
     */
    void step(double dt, double time, int w, int surface, int floor, Input in, AquariumSubSync.Norm other) {
        if (!(dt > 0)) {
            return;
        }
        double minX = W / 2 + 1;
        double maxX = Math.max(minX, w - W / 2 - 1);
        double minY = surface + H / 2 + 3;
        stepDepth(dt, time, in, other);
        double maxY = Math.max(minY, floor - H / 2 * AquariumZ.scale(z) - 1 - AquariumZ.lift(z, surface, floor));
        if (!placed) {
            placed = true;
            x = cruiseX(time, w);
            y = cruiseY(time, floor);
            dir = cruiseDir(time);
            onCruise = true;
        }
        switch (mode) {
            case DRIVE:
                onCruise = false;
                drive(dt, in, minX, maxX, minY, maxY);
                break;
            case FOLLOW:
                onCruise = false;
                follow(dt, other, w, surface, floor, minX, maxX, minY, maxY);
                break;
            default:
                cruise(dt, time, w, floor);
                break;
        }
        x = clampTo(x, minX, maxX);
        y = clampTo(y, minY, maxY);
    }

    private void cruise(double dt, double time, int w, int floor) {
        double tx = cruiseX(time, w);
        double ty = cruiseY(time, floor);
        double dx = tx - x;
        double dy = ty - y;
        double d = Math.hypot(dx, dy);
        if (d <= 1.5) {
            x = tx;
            y = ty;
            vx = 0;
            vy = 0;
            dir = cruiseDir(time);
            onCruise = true;
            return;
        }
        onCruise = false;
        double speed = Math.min(RETURN_SPEED, 6 + d);
        double step = Math.min(d, speed * dt);
        x += dx / d * step;
        y += dy / d * step;
        vx = dx / d * speed;
        vy = dy / d * speed;
        if (Math.abs(vx) > 1.2) {
            dir = vx > 0 ? 1 : -1;
        }
    }

    private void drive(double dt, Input in, double minX, double maxX, double minY, double maxY) {
        double ix = 0;
        double iy = 0;
        if (in != null) {
            ix = (in.right ? 1 : 0) - (in.left ? 1 : 0);
            iy = (in.down ? 1 : 0) - (in.up ? 1 : 0);
        }
        boolean steering = ix != 0 || iy != 0;
        double ax = 0;
        if (steering) {
            double n = Math.hypot(ix, iy);
            ax = ix / n * ACCEL;
            vx += ax * dt;
            vy += iy / n * ACCEL * dt;
        }
        double drag = Math.exp(-DRAG * dt);
        vx *= drag;
        vy *= drag;
        double sp = Math.hypot(vx, vy);
        if (sp > MAX_SPEED) {
            vx = vx / sp * MAX_SPEED;
            vy = vy / sp * MAX_SPEED;
        }
        x += vx * dt;
        y += vy * dt;
        if (x < minX || x > maxX) {
            x = clampTo(x, minX, maxX);
            vx *= -0.2;
        }
        if (y < minY || y > maxY) {
            y = clampTo(y, minY, maxY);
            vy *= -0.2;
        }
        if (Math.abs(vx) > 1.2) {
            dir = vx > 0 ? 1 : -1;
        } else if (steering && ax != 0) {
            dir = ax > 0 ? 1 : -1;
        }
    }

    private void follow(double dt, AquariumSubSync.Norm other, int w, int surface, int floor,
                        double minX, double maxX, double minY, double maxY) {
        if (other == null) {
            // 還沒有位置：停在原處
            vx *= Math.exp(-DRAG * dt);
            vy *= Math.exp(-DRAG * dt);
            return;
        }
        double range = Math.max(1, floor - surface);
        double tx = clampTo(other.nx * w, minX, maxX);
        double ty = clampTo(surface + other.u * range, minY, maxY);
        boolean far = Math.hypot(tx - x, ty - y) > w * 0.4;
        double k = far ? 1 : Math.min(1, dt * FOLLOW_RATE);
        double nxp = x + (tx - x) * k;
        double nyp = y + (ty - y) * k;
        double mvx = (nxp - x) / dt;
        double mvy = (nyp - y) / dt;
        x = nxp;
        y = nyp;
        double sk = Math.min(1, dt * 8);
        vx = far ? 0 : vx + (mvx - vx) * sk;
        vy = far ? 0 : vy + (mvy - vy) * sk;
        dir = other.dir < 0 ? -1 : 1;
    }
}
