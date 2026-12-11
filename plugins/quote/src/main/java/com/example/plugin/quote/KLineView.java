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
}
