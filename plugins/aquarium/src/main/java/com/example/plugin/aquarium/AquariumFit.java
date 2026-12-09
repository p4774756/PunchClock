package com.example.plugin.aquarium;

/**
 * #1574 魚缸依可用區域完整縮放：先決定像素格大小（畫布格數），再決定畫到畫面上的倍率與位置。
 * <ul>
 *   <li>整數倍優先（像素清晰）；畫布最小 64 格，連整數 2 倍都放不下時才用非整數倍縮小。</li>
 *   <li>畫布長寬比限制在 {@link #MIN_ASPECT}..{@link #MAX_ASPECT}：很寬很矮或很窄很高時，魚缸不再變形或被切，
 *       多出來的地方補深藍底色。</li>
 *   <li>整個魚缸（含底部沙地）一定完整顯示。</li>
 * </ul>
 * 純計算，不碰 Swing，方便單元測試。
 */
final class AquariumFit {

    /** 最窄（高）的魚缸比例：寬 / 高。 */
    static final double MIN_ASPECT = 0.9;
    /** 最寬的魚缸比例。 */
    static final double MAX_ASPECT = 2.6;
    static final int MIN_GRID = 64;

    /** 畫布格數。 */
    final int gridW;
    final int gridH;
    /** 畫到畫面上的倍率（每格幾個畫面像素）與左上角位置、實際大小。 */
    final double scale;
    final int x;
    final int y;
    final int w;
    final int h;

    private AquariumFit(int gridW, int gridH, double scale, int x, int y, int w, int h) {
        this.gridW = gridW;
        this.gridH = gridH;
        this.scale = scale;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    /** 像素格大小：最小邊約每 150 邏輯像素 2 格起跳（對齊網頁 pixelScaleFor）。 */
    static int pixelScale(int vw, int vh) {
        return Math.max(2, (int) Math.round(Math.min(vw, vh) / 150.0));
    }

    static AquariumFit of(int viewW, int viewH) {
        int vw = Math.max(1, viewW);
        int vh = Math.max(1, viewH);
        int k = pixelScale(vw, vh);
        int gw = Math.max(MIN_GRID, vw / k);
        int gh = Math.max(MIN_GRID, vh / k);
        if (gw > gh * MAX_ASPECT) {
            gw = Math.max(MIN_GRID, (int) Math.floor(gh * MAX_ASPECT));
        } else if (gw < gh * MIN_ASPECT) {
            gh = Math.max(MIN_GRID, (int) Math.floor(gw / MIN_ASPECT));
        }
        double s = k;
        if (gw * s > vw || gh * s > vh) {
            // 整數倍放不下（視窗很小）：改用非整數倍，仍然完整顯示
            s = Math.min(vw / (double) gw, vh / (double) gh);
        }
        int dw = (int) Math.floor(gw * s);
        int dh = (int) Math.floor(gh * s);
        int ox = (vw - dw) / 2;
        int oy = (vh - dh) / 2;
        return new AquariumFit(gw, gh, s, ox, oy, dw, dh);
    }

    /** 畫面座標 → 畫布格座標；落在魚缸外回 null。 */
    double[] toGrid(double mx, double my) {
        double gx = (mx - x) / scale;
        double gy = (my - y) / scale;
        if (gx < 0 || gy < 0 || gx >= gridW || gy >= gridH) {
            return null;
        }
        return new double[] {gx, gy};
    }

    /** 畫面座標 → 畫布格座標（夾在魚缸內）。 */
    double[] toGridClamped(double mx, double my) {
        double gx = Math.max(0, Math.min(gridW - 0.001, (mx - x) / scale));
        double gy = Math.max(0, Math.min(gridH - 0.001, (my - y) / scale));
        return new double[] {gx, gy};
    }

    /** 畫布格座標 → 畫面座標。 */
    int screenX(double gx) {
        return x + (int) Math.round(gx * scale);
    }

    int screenY(double gy) {
        return y + (int) Math.round(gy * scale);
    }
}
