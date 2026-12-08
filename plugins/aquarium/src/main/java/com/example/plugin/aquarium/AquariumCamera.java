package com.example.plugin.aquarium;

import java.awt.geom.AffineTransform;

/**
 * #1534 潛水艇鏡頭：開潛水艇時，鏡頭深度跟著自己那台的 z，整個場景以「自己潛水艇的畫面位置」為錨點放大，
 * 讓潛水艇維持原本大小；各層依視差權重放大得不一樣（遠景少、近景多）。
 * 只影響本機繪製與點擊換算，模擬、魚雷命中與伺服器同步都維持世界座標。純計算，不碰 Swing。
 */
final class AquariumCamera {

    /** 各層視差權重：1 = 跟潛水艇同一層（剛好抵銷潛水艇的深度縮放）。 */
    static final double BACKDROP = 0.15;
    static final double FAR = 0.35;
    static final double MID = 1.0;
    static final double NEAR = 1.5;
    /** 鏡頭深度上下限（AquariumZ 的 0..1）。 */
    static final double MIN_DEPTH = 0;
    static final double MAX_DEPTH = 1;
    /** 進入或離開駕駛時，鏡頭往目標靠近的速度（每秒比例）。 */
    static final double EASE = 3.2;
    /** 差這麼少就直接貼齊潛水艇深度（駕駛中鏡頭不落後，潛水艇才不會忽大忽小）。 */
    static final double SNAP = 0.02;

    private double depth;
    private double anchorX = Double.NaN;
    private double anchorY = Double.NaN;
    private boolean locked;

    static double clampDepth(double z) {
        if (!Double.isFinite(z)) {
            return MIN_DEPTH;
        }
        return Math.max(MIN_DEPTH, Math.min(MAX_DEPTH, z));
    }

    /** 鏡頭深度 c 時，跟潛水艇同層的放大倍率（抵銷 AquariumZ.scale）。 */
    static double zoomAt(double c) {
        return 1 / AquariumZ.scale(clampDepth(c));
    }

    /** 某個視差權重的圖層在鏡頭深度 c 時的放大倍率（一律 ≥ 1，放大後蓋滿畫面不露白）。 */
    static double layerScale(double c, double weight) {
        return 1 + (zoomAt(c) - 1) * Math.max(0, weight);
    }

    /**
     * 每幀更新。driving 時目標為 subZ，錨點跟著潛水艇；沒在開時目標為 0，錨點停在最後位置讓縮回平順。
     */
    void step(double dt, boolean driving, double subZ, double subX, double subY, int width, int height) {
        double target = driving ? clampDepth(subZ) : MIN_DEPTH;
        if (driving || Double.isNaN(anchorX)) {
            anchorX = Math.max(0, Math.min(Math.max(0, width - 1), subX));
            anchorY = Math.max(0, Math.min(Math.max(0, height - 1), subY));
        }
        if (!driving) {
            locked = false;
        }
        if (driving && (locked || Math.abs(target - depth) <= SNAP)) {
            locked = true;
            depth = target;
            return;
        }
        double k = Math.min(1, Math.max(0, dt) * EASE);
        depth = clampDepth(depth + (target - depth) * k);
        if (!driving && depth < 1e-4) {
            depth = MIN_DEPTH;
        }
    }

    double depth() {
        return depth;
    }

    boolean idle() {
        return depth <= 1e-4;
    }

    double anchorX() {
        return Double.isNaN(anchorX) ? 0 : anchorX;
    }

    double anchorY() {
        return Double.isNaN(anchorY) ? 0 : anchorY;
    }

    /** 某層的繪製轉換：以錨點為中心放大，並夾住位移讓放大後的層蓋滿 width×height。 */
    AffineTransform layer(double weight, int width, int height) {
        double s = layerScale(depth, weight);
        if (s <= 1 + 1e-9) {
            return new AffineTransform();
        }
        double tx = clampOffset(anchorX() - anchorX() * s, width, s);
        double ty = clampOffset(anchorY() - anchorY() * s, height, s);
        return new AffineTransform(s, 0, 0, s, tx, ty);
    }

    private static double clampOffset(double offset, int size, double s) {
        return Math.max(size - size * s, Math.min(0, offset));
    }

    /** 畫面（畫布）座標換回世界座標（點擊、餵食、放魚用；中景層）。 */
    double[] toWorld(double sx, double sy, int width, int height) {
        AffineTransform t = layer(MID, width, height);
        double s = t.getScaleX();
        return new double[] {(sx - t.getTranslateX()) / s, (sy - t.getTranslateY()) / s};
    }
}
