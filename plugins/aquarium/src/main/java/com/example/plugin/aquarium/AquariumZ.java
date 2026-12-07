package com.example.plugin.aquarium;

import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

/**
 * #1516 2D 動態景深：每隻魚與潛水艇有連續深度 z（0 = 最前、1 = 最深），依 z 套縮放、霧化、減速、
 * 游動範圍上移與遮擋排序。純計算＋小快取，不碰 Swing；同一套數字給模擬、繪製與點擊判定共用。
 */
final class AquariumZ {

    /** 最深處的縮放。 */
    static final double MIN_SCALE = 0.6;
    /** 最深處往水色混的比例。 */
    static final double FOG_MAX = 0.55;
    /** 霧化漸變的階數（快取用）；省電時只留 3 階（不做漸變）。 */
    static final int FOG_STEPS = 8;
    static final int FOG_STEPS_REDUCED = 2;
    /** 最深處游動範圍底部往上收的比例（佔水深），像沙地往後延伸。 */
    static final double LIFT = 0.2;
    /** 魚平常換深度的最快速率（每秒）；追飼料時往前游比較快。 */
    static final double FISH_RATE = 0.16;
    static final double FOOD_RATE = 0.5;
    /** 魚要游到這麼前面才吃得到飼料（飼料在最前面那層）。 */
    static final double EAT_Z = 0.35;
    /** 下次決定換深度的間隔（秒）。 */
    static final double RETHINK_MIN_S = 6;
    static final double RETHINK_SPAN_S = 10;
    /** 潛水艇前後潛的速度（每秒）與加速度。 */
    static final double SUB_RATE = 0.7;
    static final double SUB_ACCEL = 3.5;
    /** 遮擋分層：z ≥ DEEP 畫在擺飾與後排水草後面；MID..DEEP 畫在前排水草後面；其餘最前面。 */
    static final double MID = 0.3;
    static final double DEEP = 0.6;
    /** 魚雷只打得到深度差在這之內的目標。 */
    static final double HIT_GATE = 0.3;
    /** 換深度時的轉身：水平方向最多壓扁這麼多（像斜著游進去）。 */
    static final double TURN_SQUASH = 0.35;

    private AquariumZ() {
    }

    static double clamp01(double z) {
        if (!Double.isFinite(z)) {
            return 0;
        }
        return Math.max(0, Math.min(1, z));
    }

    static double scale(double z) {
        return 1 - (1 - MIN_SCALE) * clamp01(z);
    }

    /** 這個深度的霧化階（0 = 不霧）；省電時只分近／中／遠。 */
    static int fogStep(double z, boolean reduced) {
        int n = reduced ? FOG_STEPS_REDUCED : FOG_STEPS;
        return (int) Math.round(clamp01(z) * n) * (FOG_STEPS / n);
    }

    static double fogAmount(int step) {
        return FOG_MAX * Math.max(0, Math.min(FOG_STEPS, step)) / FOG_STEPS;
    }

    /** 深度 z 時游動範圍底部要往上收幾格。 */
    static double lift(double z, int surface, int floor) {
        return clamp01(z) * LIFT * Math.max(0, floor - surface);
    }

    /** 換深度中（vz 為每秒變化）時的水平壓扁倍率；省電時不轉身。 */
    static double turnSquash(double vz, double rate, boolean reduced) {
        if (reduced || rate <= 0) {
            return 1;
        }
        double k = Math.min(1, Math.abs(vz) / rate);
        return 1 - TURN_SQUASH * k;
    }

    /** 0 前、1 中、2 深三層（遮擋用）。 */
    static int band(double z) {
        double c = clamp01(z);
        return c >= DEEP ? 2 : c >= MID ? 1 : 0;
    }

    /** 兩個深度是否近到打得到（任一方未知時當作打得到）。 */
    static boolean sameLane(double a, double b) {
        if (!Double.isFinite(a) || !Double.isFinite(b)) {
            return true;
        }
        return Math.abs(a - b) <= HIT_GATE;
    }

    /** #1472 舊的固定景深等級（0 近、1 中、2 遠）換成初始 z，再依種子錯開一點。 */
    static double initialZ(int seed) {
        int level = AquariumShade.depthLevelOf(seed);
        double base = level == 0 ? 0.08 : level == 1 ? 0.42 : 0.78;
        double jitter = (Math.floorMod(seed * 31 + 7, 100) / 100.0 - 0.5) * 0.14;
        return clamp01(base + jitter);
    }

    /** 往 target 平滑靠近（越接近越慢），每秒最多變化 rate；回傳新 z。 */
    static double approach(double z, double target, double rate, double dt) {
        double d = target - z;
        double step = d * Math.min(1, dt * 0.9);
        double cap = rate * dt;
        step = Math.max(-cap, Math.min(cap, step));
        return clamp01(z + step);
    }

    private static final Map<Long, BufferedImage> SUB_FOG = new HashMap<>();

    /** 霧化後的潛水艇精靈（依色號、格、方向、霧階快取）。 */
    static synchronized BufferedImage subSprite(int frame, int dir, int slot, int step) {
        BufferedImage base = AquariumSubTint.sprite(frame, dir, slot);
        if (base == null || step <= 0) {
            return base;
        }
        long key = ((long) (slot + 8) << 24) | ((long) Math.floorMod(frame, 64) << 16) | ((dir < 0 ? 1L : 0L) << 8) | step;
        BufferedImage hit = SUB_FOG.get(key);
        if (hit == null) {
            hit = AquariumShade.fog(base, fogAmount(step));
            SUB_FOG.put(key, hit);
        }
        return hit;
    }
}
