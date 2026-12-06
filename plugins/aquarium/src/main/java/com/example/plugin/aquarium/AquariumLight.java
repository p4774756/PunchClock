package com.example.plugin.aquarium;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * #1471 日夜燈光與光影（對齊網頁 pixel-aquarium-daylight.js、pixel-aquarium-light.js）：
 * 依本機時間在清晨、白天、黃昏、夜晚之間平滑換色溫並加一層不過暗的深藍罩；
 * 體積光束、浮塵、沙地焦散跟著日夜強弱走。用自己的亂數，不影響主模擬。
 * lite（窄畫布或省電）：光束少一條、浮塵減半、焦散格子變粗；reduced（省電）：光影靜止。
 */
final class AquariumLight {

    // ---------------------------------------------------------------- 日夜（DAYLIGHT_KEYS）

    /** 關鍵時刻：小時、時段、柔光色、柔光濃度、深藍罩濃度、光束倍率。 */
    static final Object[][] DAYLIGHT_KEYS = {
        {0.0, "night", new int[] {120, 150, 255}, 0.1, 0.3, 0.35},
        {4.5, "night", new int[] {120, 150, 255}, 0.1, 0.3, 0.35},
        {6.0, "dawn", new int[] {160, 215, 255}, 0.35, 0.04, 0.9},
        {8.0, "day", new int[] {255, 255, 255}, 0.0, 0.0, 1.0},
        {16.0, "day", new int[] {255, 255, 255}, 0.0, 0.0, 1.0},
        {17.5, "dusk", new int[] {255, 140, 40}, 0.5, 0.05, 1.15},
        {19.0, "night", new int[] {120, 150, 255}, 0.1, 0.3, 0.35},
        {24.0, "night", new int[] {120, 150, 255}, 0.1, 0.3, 0.35},
    };
    static final int[] NIGHT_RGB = {8, 22, 70};
    /** 夜晚深藍罩最濃不超過這個值，魚和擺飾還看得清楚。 */
    static final double DAYLIGHT_MAX_ALPHA = 0.32;
    static final long DAYLIGHT_REFRESH_MS = 30_000L;

    static final int DUST_COUNT = 46;
    static final int DUST_COUNT_LITE = 20;
    static final int RAY_COUNT = 4;
    static final int LITE_WIDTH = 170;
    static final int[] BAYER4 = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    /** 某個時刻的光線。 */
    static final class Daylight {
        final String phase;
        final int[] rgb;
        final double tint;
        final double alpha;
        final double shaft;

        Daylight(String phase, int[] rgb, double tint, double alpha, double shaft) {
            this.phase = phase;
            this.rgb = rgb;
            this.tint = tint;
            this.alpha = alpha;
            this.shaft = shaft;
        }
    }

    static Daylight daylightAt(double hour) {
        double h = Double.isFinite(hour) ? ((hour % 24) + 24) % 24 : 12;
        int i = 0;
        while (i < DAYLIGHT_KEYS.length - 2 && h >= (double) DAYLIGHT_KEYS[i + 1][0]) {
            i++;
        }
        Object[] a = DAYLIGHT_KEYS[i];
        Object[] b = DAYLIGHT_KEYS[i + 1];
        double ah = (double) a[0];
        double bh = (double) b[0];
        double t = bh > ah ? Math.min(1, Math.max(0, (h - ah) / (bh - ah))) : 0;
        int[] ar = (int[]) a[2];
        int[] br = (int[]) b[2];
        int[] rgb = new int[3];
        for (int k = 0; k < 3; k++) {
            rgb[k] = (int) Math.round(ar[k] + (br[k] - ar[k]) * t);
        }
        double tint = lerp((double) a[3], (double) b[3], t);
        double alpha = Math.min(DAYLIGHT_MAX_ALPHA, lerp((double) a[4], (double) b[4], t));
        double shaft = lerp((double) a[5], (double) b[5], t);
        String phase = t < 0.5 ? (String) a[1] : (String) b[1];
        return new Daylight(phase, rgb, tint, alpha, shaft);
    }

    static double localHour(java.time.LocalTime time) {
        return time.getHour() + time.getMinute() / 60.0 + time.getSecond() / 3600.0;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    // ---------------------------------------------------------------- 光束與浮塵

    static final class Ray {
        final double fx;
        final double w;
        final double slant;
        final double phase;
        final double drift;

        Ray(double fx, double w, double slant, double phase, double drift) {
            this.fx = fx;
            this.w = w;
            this.slant = slant;
            this.phase = phase;
            this.drift = drift;
        }
    }

    static final class Dust {
        double x;
        double y;
        double vx;
        double vy;
        double phase;
        double tw;
        boolean big;
    }

    private final Random rnd = new Random(1338);
    private final List<Ray> rays = new ArrayList<>();
    private final List<Dust> dust = new ArrayList<>();
    private AquariumBackdrop.Layout layout;
    private boolean lite;
    private boolean liteForced;
    private boolean reduced;
    private double t;
    private Daylight daylight = daylightAt(12);
    private long daylightAt = Long.MIN_VALUE;
    /** 柔光色溫的每通道查表（色溫 30 秒才變一次）。 */
    private int[][] softLut;
    private Daylight lutFor;

    AquariumLight(int width, int height) {
        resize(width, height);
    }

    boolean lite() {
        return lite;
    }

    boolean reduced() {
        return reduced;
    }

    int rayCount() {
        return rays.size();
    }

    int dustCount() {
        return dust.size();
    }

    Daylight daylight() {
        return daylight;
    }

    /** 目前日夜時段是夜晚嗎（約 18:15–05:15；給 #1469 頭燈夜間加強用，與畫面色溫同一套）。 */
    boolean isNightPhase() {
        return "night".equals(daylight.phase);
    }

    /** 省電：lite 減料＋reduced 靜止。 */
    void setLowPower(boolean on) {
        if (liteForced == on && reduced == on) {
            return;
        }
        liteForced = on;
        reduced = on;
        rebuild();
    }

    void resize(int width, int height) {
        AquariumBackdrop.Layout next = new AquariumBackdrop.Layout(width, height);
        if (layout != null && layout.width == next.width && layout.height == next.height) {
            return;
        }
        AquariumBackdrop.Layout old = layout;
        layout = next;
        boolean nextLite = liteForced || next.width < LITE_WIDTH;
        if (old == null || nextLite != lite) {
            rebuild();
            return;
        }
        for (Dust p : dust) {
            p.x = p.x / Math.max(1, old.width) * next.width;
            double u = (p.y - old.surface) / Math.max(1, old.sandTop - old.surface);
            p.y = next.surface + Math.min(1, Math.max(0, u)) * (next.sandTop - next.surface);
        }
    }

    private void rebuild() {
        lite = liteForced || layout.width < LITE_WIDTH;
        rnd.setSeed(1338);
        rays.clear();
        int n = lite ? Math.max(2, RAY_COUNT - 1) : RAY_COUNT;
        for (int i = 0; i < n; i++) {
            rays.add(new Ray(0.12 + 0.76 * (i + 0.3 + rnd.nextDouble() * 0.4) / n, 9 + rnd.nextDouble() * 10,
                    0.16 + rnd.nextDouble() * 0.22, rnd.nextDouble() * 6.28, 0.05 + rnd.nextDouble() * 0.05));
        }
        dust.clear();
        int count = lite ? DUST_COUNT_LITE : DUST_COUNT;
        for (int i = 0; i < count; i++) {
            dust.add(newDust(true));
        }
    }

    private Dust newDust(boolean anywhere) {
        int top = layout.surface + 4;
        int bottom = layout.sandTop - 4;
        Dust d = new Dust();
        d.x = rnd.nextDouble() * layout.width;
        d.y = anywhere ? top + rnd.nextDouble() * (bottom - top) : top + rnd.nextDouble() * 10;
        d.vx = (rnd.nextDouble() - 0.5) * 2.2;
        d.vy = 1.2 + rnd.nextDouble() * 2.4;
        d.phase = rnd.nextDouble() * 6.28;
        d.tw = 0.6 + rnd.nextDouble() * 1.2;
        d.big = rnd.nextDouble() < 0.18;
        return d;
    }

    /** 每 30 秒依本機時間重算一次色溫（不用伺服器時間）。 */
    void refreshDaylight(long nowMs, double hour) {
        if (daylightAt != Long.MIN_VALUE && nowMs - daylightAt < DAYLIGHT_REFRESH_MS && nowMs >= daylightAt) {
            return;
        }
        daylight = daylightAt(hour);
        daylightAt = nowMs;
    }

    /** 測試用：直接指定時刻。 */
    void setDaylight(Daylight d) {
        daylight = d;
        daylightAt = Long.MAX_VALUE / 2;
    }

    void step(double dt) {
        if (reduced || !(dt > 0)) {
            return;
        }
        t += dt;
        for (int i = 0; i < dust.size(); i++) {
            Dust p = dust.get(i);
            p.x += (p.vx + Math.sin(t * 0.5 + p.phase) * 1.2) * dt;
            p.y += p.vy * dt;
            if (p.y > layout.sandTop - 3 || p.x < -2 || p.x > layout.width + 2) {
                dust.set(i, newDust(false));
            }
        }
    }

    // ---------------------------------------------------------------- 心情（顏色與強弱）

    static final class Mood {
        final String phase;
        final Color rayColor;
        final double ray;
        final double dust;
        final double caustic;

        Mood(String phase, Color rayColor, double ray, double dust, double caustic) {
            this.phase = phase;
            this.rayColor = rayColor;
            this.ray = ray;
            this.dust = dust;
            this.caustic = caustic;
        }
    }

    Mood mood(boolean nightLamp) {
        String phase = daylight.phase;
        double boost = daylight.shaft;
        double ray = 0.22;
        Color color = new Color(0xC8ECFF);
        double d = 1;
        double caustic = 1;
        if ("dusk".equals(phase)) {
            color = new Color(0xFFCF8A);
            ray = 0.26;
            caustic = 0.95;
        } else if ("dawn".equals(phase)) {
            color = new Color(0xBFE6FF);
            ray = 0.2;
            caustic = 0.8;
        } else if ("night".equals(phase)) {
            color = new Color(0x8FB2FF);
            ray = 0.1;
            d = 0.7;
            caustic = 0.35;
        }
        double calm = nightLamp ? 0.6 : 1;
        return new Mood(phase, color, ray * Math.min(1.3, 0.5 + boost * 0.5) * calm, d * calm, caustic * calm);
    }

    /** 既有斜光（背景光帶）跟著日夜強弱走的倍率。 */
    double shaftBoost() {
        return daylight.shaft;
    }

    static boolean ditherOn(int x, int y, double level) {
        if (level <= 0) {
            return false;
        }
        if (level >= 1) {
            return true;
        }
        return (BAYER4[((y & 3) << 2) | (x & 3)] + 0.5) / 16 < level;
    }

    private double[] rayAt(Ray ray, double y) {
        double depth = (y - layout.surface) / Math.max(1.0, layout.sandTop - layout.surface);
        double sway = reduced ? 0 : Math.sin(t * ray.drift * 3 + ray.phase) * 5;
        double cx = layout.width * ray.fx + sway + (y - layout.surface) * ray.slant;
        double w = ray.w * (1 - depth * 0.35);
        return new double[] {cx, w, depth};
    }

    /** 體積光束：中央半透明，兩側各 3 格用 Bayer 抖色淡出。畫在魚後面。 */
    void drawRays(Graphics2D g, boolean nightLamp) {
        Mood m = mood(nightLamp);
        Composite old = g.getComposite();
        g.setColor(m.rayColor);
        for (Ray ray : rays) {
            double pulse = reduced ? 1 : 0.82 + 0.18 * Math.sin(t * 0.35 + ray.phase);
            for (int y = layout.surface + 1; y < layout.sandTop; y++) {
                double[] r = rayAt(ray, y);
                double fade = Math.pow(1 - r[2], 1.5);
                double level = m.ray * fade * pulse;
                if (level < 0.012) {
                    continue;
                }
                double half = r[1] / 2;
                int x0 = (int) Math.round(r[0] - half);
                int x1 = (int) Math.round(r[0] + half);
                float coreA = (float) (Math.round(level * 24) / 24.0);
                if (coreA <= 0) {
                    continue;
                }
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, coreA)));
                g.fillRect(x0 + 3, y, Math.max(1, x1 - x0 - 6), 1);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(0.5f, coreA * 1.6f)));
                for (int k = 0; k < 3; k++) {
                    double edge = (k + 1) / 4.0;
                    if (ditherOn(x0 + k, y, edge)) {
                        g.fillRect(x0 + k, y, 1, 1);
                    }
                    if (ditherOn(x1 - k - 1, y, edge)) {
                        g.fillRect(x1 - k - 1, y, 1, 1);
                    }
                }
            }
        }
        g.setComposite(old);
    }

    /** 浮塵：在光束裡亮、外面幾乎看不見；大的偶爾閃一下。 */
    void drawDust(Graphics2D g, boolean nightLamp) {
        Mood m = mood(nightLamp);
        Composite old = g.getComposite();
        Color dot = "night".equals(m.phase) ? new Color(0xCFE0FF) : new Color(0xFFF7D6);
        for (Dust p : dust) {
            double inside = 0;
            for (Ray ray : rays) {
                double[] r = rayAt(ray, p.y);
                double d = Math.abs(p.x - r[0]) / (r[1] / 2);
                if (d < 1) {
                    inside = Math.max(inside, (1 - d) * (1 - r[2] * 0.6));
                }
            }
            double tw = reduced ? 1 : 0.65 + 0.35 * Math.sin(t * p.tw * 2 + p.phase);
            double a = (0.12 + inside * 0.7) * tw * m.dust;
            if (a < 0.05) {
                continue;
            }
            int x = (int) Math.round(p.x);
            int y = (int) Math.round(p.y);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(0.95, a)));
            g.setColor(dot);
            g.fillRect(x, y, 1, 1);
            if (p.big && inside > 0.45) {
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.min(0.5, a * 0.5)));
                g.setColor(Color.WHITE);
                g.fillRect(x - 1, y, 3, 1);
                g.fillRect(x, y - 1, 1, 3);
            }
        }
        g.setComposite(old);
    }

    /** 沙地焦散光紋：兩組正弦干涉出亮線；lite 時格子變粗。 */
    void drawCaustics(Graphics2D g, boolean nightLamp) {
        Mood m = mood(nightLamp);
        if (m.caustic <= 0.02) {
            return;
        }
        double tt = reduced ? 0 : t;
        int stride = lite ? 3 : 2;
        int band = lite ? 9 : 16;
        int top = layout.sandTop - 3;
        Composite old = g.getComposite();
        g.setColor(new Color(0xFFF2C4));
        for (int y = top; y < layout.height; y += stride) {
            double rowFade = Math.max(0, 1 - (y - top) / (double) (band + 8));
            if (rowFade <= 0) {
                break;
            }
            for (int x = 0; x < layout.width; x += stride) {
                double v = Math.sin(x * 0.21 + tt * 0.9 + Math.sin(y * 0.4 + tt * 0.6) * 1.4)
                        + Math.sin(x * 0.13 - tt * 0.7 + y * 0.35);
                double line = 1 - Math.min(1, Math.abs(v) * 1.6);
                if (line < 0.45) {
                    continue;
                }
                float a = (float) Math.min(0.58, (line - 0.4) * 0.95 * rowFade * m.caustic);
                if (a <= 0.01f) {
                    continue;
                }
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a));
                g.fillRect(x, y, Math.max(1, stride - 1), 1);
            }
        }
        g.setComposite(old);
    }

    // ---------------------------------------------------------------- 色溫後製（直接改畫布像素）

    /** 整缸色溫：柔光疊色（黃昏暖金、清晨微藍）＋夜晚深藍罩。夜燈開著時讓給夜燈。 */
    void applyDaylight(BufferedImage canvas, int w, int h, boolean nightLamp) {
        Daylight d = daylight;
        if (nightLamp || !(d.alpha > 0 || d.tint > 0)) {
            return;
        }
        if (lutFor != d) {
            softLut = buildLut(d);
            lutFor = d;
        }
        int[] row = new int[w];
        int[] lr = softLut[0];
        int[] lg = softLut[1];
        int[] lb = softLut[2];
        for (int y = 0; y < h; y++) {
            canvas.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                int c = row[x];
                row[x] = 0xFF000000 | (lr[(c >> 16) & 0xFF] << 16) | (lg[(c >> 8) & 0xFF] << 8) | lb[c & 0xFF];
            }
            canvas.setRGB(0, y, w, 1, row, 0, w);
        }
    }

    /** 每通道 256 格：先柔光（濃度 tint），再疊深藍罩（濃度 alpha）。 */
    static int[][] buildLut(Daylight d) {
        int[][] lut = new int[3][256];
        for (int ch = 0; ch < 3; ch++) {
            double cs = d.rgb[ch] / 255.0;
            double shade = NIGHT_RGB[ch] / 255.0;
            for (int v = 0; v < 256; v++) {
                double cb = v / 255.0;
                double soft = softLight(cb, cs);
                double out = cb + (soft - cb) * d.tint;
                out = out + (shade - out) * d.alpha;
                lut[ch][v] = (int) Math.round(Math.max(0, Math.min(1, out)) * 255);
            }
        }
        return lut;
    }

    /** W3C soft-light 混色。 */
    static double softLight(double cb, double cs) {
        if (cs <= 0.5) {
            return cb - (1 - 2 * cs) * cb * (1 - cb);
        }
        double dd = cb <= 0.25 ? ((16 * cb - 12) * cb + 4) * cb : Math.sqrt(cb);
        return cb + (2 * cs - 1) * (dd - cb);
    }
}
