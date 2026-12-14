package com.example.plugin.quote;

import java.awt.FontMetrics;
import java.text.DecimalFormat;
import java.util.List;

/** K 線圖可視區間的純計算（#1699）：縮放邊界、平移鉗制、依可視根數重算 Y 軸、右側價格標籤內距。 */
final class KLineView {
    /** 放大到最少顯示幾根（資料不足時以總根數為準）。 */
    static final int MIN_VISIBLE = 20;
    /** 滾輪／按鈕每一格縮放的比例。 */
    static final double ZOOM_STEP = 1.25;
    /** 右側價格標籤與圖框、與右邊框之間保留的空白。 */
    static final int LABEL_GAP = 4;
    static final int RIGHT_MARGIN = 6;

    private KLineView() {
    }

    /** 可視根數鉗制在 [min(20,總數), 總數]。 */
    static int clampVisible(int visible, int total) {
        if (total <= 0) {
            return 0;
        }
        return Math.max(Math.min(MIN_VISIBLE, total), Math.min(total, visible));
    }

    /** 右側被藏起來的根數（0＝貼著最新一根）鉗制在 [0, 總數-可視]。 */
    static int clampEnd(int end, int visible, int total) {
        return Math.max(0, Math.min(Math.max(0, total - visible), end));
    }

    /** 縮放一格；zoomIn＝true 看近（根數變少）。至少變動 1 根；回傳新的可視根數。 */
    static int zoomVisible(int visible, int total, boolean zoomIn) {
        int next = zoomIn ? (int) Math.floor(visible / ZOOM_STEP) : (int) Math.ceil(visible * ZOOM_STEP);
        if (zoomIn && next >= visible) {
            next = visible - 1;
        } else if (!zoomIn && next <= visible) {
            next = visible + 1;
        }
        return clampVisible(next, total);
    }

    /**
     * 縮放後的新 end：讓錨點（視窗內 0..1 的比例位置，1＝最右）所指的那根 K 棒盡量留在原本的比例位置。
     * 回傳鉗制後的 end。
     */
    static int zoomEnd(int oldVisible, int oldEnd, int newVisible, int total, double anchor) {
        double a = Math.max(0, Math.min(1, anchor));
        int oldFirst = total - oldEnd - oldVisible;
        double anchorIdx = oldFirst + a * oldVisible;
        int newFirst = (int) Math.round(anchorIdx - a * newVisible);
        int end = total - newFirst - newVisible;
        return clampEnd(end, newVisible, total);
    }

    /** 拖曳平移：向右拖（dxBars > 0）看更早的歷史，end 變大；回傳鉗制後的 end。 */
    static int panEnd(int startEnd, int dxBars, int visible, int total) {
        return clampEnd(startEnd + dxBars, visible, total);
    }

    /** 位置指示條（捲動條）的高度與可點擊區（從圖底往上算）。 */
    static final int BAR_HEIGHT = 4;
    static final int BAR_HIT = 14;

    /** 捲動條滑塊：回傳 {x 偏移, 寬度}（相對軌道左緣）；first 為可視區第一根的索引。 */
    static int[] thumb(int trackW, int first, int visible, int total) {
        if (total <= 0 || visible >= total) {
            return new int[] {0, Math.max(1, trackW)};
        }
        int tw = Math.max(10, (int) ((long) trackW * visible / total));
        int tx = (int) ((long) trackW * first / total);
        return new int[] {Math.max(0, Math.min(tx, trackW - tw)), tw};
    }

    /**
     * 拖曳捲動條滑塊（標準捲動條方向）：滑塊往右拖 dxPx 像素 → 看較新的資料（end 變小）；往左拖 → 較早的歷史（end 變大）。
     * 滑塊可移動的距離為 軌道寬 － 滑塊寬，對應 [0, 總數－可視] 根。
     */
    static int scrollEndByThumb(int startEnd, int dxPx, int trackW, int visible, int total) {
        int travel = Math.max(1, trackW - thumb(trackW, 0, visible, total)[1]);
        int span = Math.max(0, total - visible);
        long bars = Math.round((double) dxPx * span / travel);
        return clampEnd((int) (startEnd - bars), visible, total);
    }

    /** 點軌道滑塊左側＝往較早的歷史翻一頁（end 變大）；點右側＝往較新的翻一頁（end 變小）。 */
    static int pageEnd(int end, int visible, int total, boolean older) {
        int step = Math.max(1, visible - Math.max(1, visible / 10));
        return clampEnd(older ? end + step : end - step, visible, total);
    }

    /** 預設可視根數（沿用 #1546 的規則：每根 3～14 px，最多約 120 根的寬度）。 */
    static int defaultVisible(int plotWidth, int total) {
        if (total <= 0) {
            return 0;
        }
        int barW = Math.max(3, Math.min(14, plotWidth / Math.max(1, Math.min(total, 120))));
        return Math.max(1, Math.min(total, plotWidth / barW));
    }

    /** 可視區間 [first, last]（含）的價格上下界（含勾選中的均線）與 5% 留白；回傳 {lo, hi}。 */
    static double[] priceRange(List<Candle> candles, double[][] ma, boolean[] maOn, int first, int last) {
        double hi = -Double.MAX_VALUE;
        double lo = Double.MAX_VALUE;
        for (int i = Math.max(0, first); i <= last && i < candles.size(); i++) {
            Candle c = candles.get(i);
            hi = Math.max(hi, c.high);
            lo = Math.min(lo, c.low);
            for (int k = 0; k < ma.length; k++) {
                if (maOn[k] && i < ma[k].length && !Double.isNaN(ma[k][i])) {
                    hi = Math.max(hi, ma[k][i]);
                    lo = Math.min(lo, ma[k][i]);
                }
            }
        }
        if (hi < lo) {
            return new double[] {0, 1};
        }
        if (hi <= lo) {
            hi = lo + 1;
        }
        double pad = (hi - lo) * 0.05;
        return new double[] {lo - pad, hi + pad};
    }

    /** Y 軸刻度間距的候選倍數（1、2、2.5、5 × 10^k）。 */
    private static final double[] NICE = {1, 2, 2.5, 5, 10};
    /** Y 軸大約分幾格（實際格數依整齊刻度而定，3～6 格）。 */
    static final int Y_TICKS = 4;

    /** 把原始間距取成整齊的刻度間距（1、2、2.5、5 × 10^k，取不小於原值的最小者）。 */
    static double niceStep(double raw) {
        if (!(raw > 0) || Double.isInfinite(raw)) {
            return 1;
        }
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double m : NICE) {
            if (m * mag >= raw * (1 - 1e-9)) {
                return m * mag;
            }
        }
        return 10 * mag;
    }

    /** 把 {lo, hi} 往外取到整齊刻度：回傳 {lo', hi', step}，lo'、hi' 都是 step 的整數倍且涵蓋原區間。 */
    static double[] niceRange(double lo, double hi) {
        if (hi <= lo) {
            hi = lo + Math.max(1e-6, Math.abs(lo) * 0.01);
        }
        double step = niceStep((hi - lo) / Y_TICKS);
        double nlo = Math.floor(lo / step + 1e-9) * step;
        double nhi = Math.ceil(hi / step - 1e-9) * step;
        if (nhi <= nlo) {
            nhi = nlo + step;
        }
        return new double[] {nlo, nhi, step};
    }

    /**
     * 左右平移時固定 Y 軸（#1817）：已鎖定的區間能涵蓋目前可視區就原封不動；
     * 只有平移到超出區間的價位時，才把「已鎖定 ∪ 目前需要」重新取整齊刻度（只會變大、不縮回）。
     * locked 為 null（剛載入、換週期、縮放、切換均線）時依目前可視區重算。
     *
     * @param locked 目前鎖定的 {lo, hi, step}，可為 null
     * @param need 目前可視區需要的 {lo, hi}
     * @return 新的 {lo, hi, step}
     */
    static double[] lockRange(double[] locked, double[] need) {
        if (locked != null && need[0] >= locked[0] && need[1] <= locked[1]) {
            return locked;
        }
        double lo = locked == null ? need[0] : Math.min(locked[0], need[0]);
        double hi = locked == null ? need[1] : Math.max(locked[1], need[1]);
        return niceRange(lo, hi);
    }

    /** 整齊刻度上的每個價位（由高到低）。 */
    static double[] ticks(double[] range) {
        int n = (int) Math.round((range[1] - range[0]) / range[2]);
        n = Math.max(1, Math.min(20, n));
        double[] out = new double[n + 1];
        for (int k = 0; k <= n; k++) {
            out[k] = range[1] - range[2] * k;
        }
        return out;
    }

    /** 右側刻度需要的寬度（整齊刻度版）：最寬的刻度標籤＋空隙＋右邊空白＋邊框。 */
    static int rightAxisWidth(FontMetrics fm, double[] range, int border) {
        DecimalFormat pf = KLineChart.axisFormat(range);
        int widest = 0;
        for (double v : ticks(range)) {
            widest = Math.max(widest, fm.stringWidth(pf.format(v)));
        }
        return widest + LABEL_GAP + RIGHT_MARGIN + Math.max(0, border);
    }

    /** 可視區間的最大成交量（至少 1）。 */
    static long volumeMax(List<Candle> candles, int first, int last) {
        long vmax = 1;
        for (int i = Math.max(0, first); i <= last && i < candles.size(); i++) {
            vmax = Math.max(vmax, candles.get(i).volume);
        }
        return vmax;
    }

    /** 右側刻度需要的寬度：最寬的價格標籤＋與圖框的空隙＋與右邊框的空白＋邊框本身。 */
    static int rightAxisWidth(FontMetrics fm, double lo, double hi, int border) {
        DecimalFormat pf = KLineChart.priceFormat(hi);
        int widest = 0;
        for (int k = 0; k <= 4; k++) {
            widest = Math.max(widest, fm.stringWidth(pf.format(hi - (hi - lo) * k / 4)));
        }
        return widest + LABEL_GAP + RIGHT_MARGIN + Math.max(0, border);
    }

    /** 區間漲跌（#1855）：from／to 為較早／較晚那根的索引（與拖曳方向無關）。 */
    static final class RangeChange {
        final int from;
        final int to;
        final int bars;
        final double fromClose;
        final double toClose;
        final double change;
        /** 漲跌幅（%）；起點收盤價為 0 時為 NaN。 */
        final double percent;

        RangeChange(int from, int to, double fromClose, double toClose) {
            this.from = from;
            this.to = to;
            this.bars = to - from;
            this.fromClose = fromClose;
            this.toClose = toClose;
            this.change = toClose - fromClose;
            this.percent = fromClose == 0 ? Double.NaN : change / fromClose * 100;
        }
    }

    /** 兩根 K 棒收盤價之間的漲跌；索引不分先後、超出範圍會鉗制，沒有資料回傳 null。 */
    static RangeChange rangeChange(List<Candle> candles, int a, int b) {
        if (candles == null || candles.isEmpty()) {
            return null;
        }
        int max = candles.size() - 1;
        int x = Math.max(0, Math.min(max, a));
        int y = Math.max(0, Math.min(max, b));
        int from = Math.min(x, y);
        int to = Math.max(x, y);
        return new RangeChange(from, to, candles.get(from).close, candles.get(to).close);
    }

    /** 相隔根數的說明：日 K「N 個交易日」、週 K「N 週」、月 K「N 個月」。 */
    static String barsText(Candles.Period period, int bars) {
        switch (period) {
            case WEEK:
                return bars + " 週";
            case MONTH:
                return bars + " 個月";
            default:
                return bars + " 個交易日";
        }
    }

    /** 帶正負號的價格差（0 不帶號），小數位數跟著價格大小。 */
    static String signedChange(double change, double magnitude) {
        if (Double.isNaN(change)) {
            return "—";
        }
        String s = KLineChart.priceFormat(magnitude).format(Math.abs(change));
        if (QuotePanel.direction(change) == 0) {
            return KLineChart.priceFormat(magnitude).format(0);
        }
        return (change > 0 ? "+" : "-") + s;
    }
}
