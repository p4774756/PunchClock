package com.example.plugin.quote;

import java.util.List;

/** 由 K 線算出的技術指標（#1690）：均線、52 週高低與位階、今日高低量。讀不到一律回 NaN，不丟例外。 */
final class Indicators {

    /** 均線天數：週線（5）、月線（20）、季線（60）。 */
    static final int[] MA_DAYS = {5, 20, 60};

    private Indicators() {
    }

    /** 簡單移動平均：第 i 根的值是含自己往前 n 根收盤的平均；不足 n 根為 NaN。 */
    static double[] movingAverage(List<Candle> candles, int n) {
        int size = candles == null ? 0 : candles.size();
        double[] out = new double[size];
        if (n <= 0) {
            java.util.Arrays.fill(out, Double.NaN);
            return out;
        }
        double sum = 0;
        for (int i = 0; i < size; i++) {
            sum += candles.get(i).close;
            if (i >= n) {
                sum -= candles.get(i - n).close;
            }
            out[i] = i >= n - 1 ? sum / n : Double.NaN;
        }
        return out;
    }

    /** 最後一根的 n 日均線；資料不足回 NaN。 */
    static double lastMovingAverage(List<Candle> candles, int n) {
        double[] ma = movingAverage(candles, n);
        return ma.length == 0 ? Double.NaN : ma[ma.length - 1];
    }

    /** 一年約 365 天：資料涵蓋超過 300 天才自己算 52 週高低，免得資料太短算出誤導的數字。 */
    static final long YEAR_SEC = 365L * 86400L;
    static final long MIN_SPAN_SEC = 300L * 86400L;

    /** 52 週 {最高, 最低}：先用 Yahoo 給的，沒有就用近一年的日 K 算。 */
    static double[] range52(ChartData d) {
        if (d == null) {
            return new double[] {Double.NaN, Double.NaN};
        }
        double hi = d.high52;
        double lo = d.low52;
        if ((Double.isNaN(hi) || Double.isNaN(lo)) && d.candles.size() > 1) {
            long last = d.candles.get(d.candles.size() - 1).time;
            if (last - d.candles.get(0).time >= MIN_SPAN_SEC) {
                double h = -Double.MAX_VALUE;
                double l = Double.MAX_VALUE;
                for (Candle c : d.candles) {
                    if (last - c.time <= YEAR_SEC) {
                        h = Math.max(h, c.high);
                        l = Math.min(l, c.low);
                    }
                }
                if (Double.isNaN(hi)) {
                    hi = h;
                }
                if (Double.isNaN(lo)) {
                    lo = l;
                }
            }
        }
        if (!Double.isNaN(hi) && !Double.isNaN(d.price) && d.price > hi) {
            hi = d.price;
        }
        if (!Double.isNaN(lo) && !Double.isNaN(d.price) && d.price < lo) {
            lo = d.price;
        }
        return new double[] {hi, lo};
    }

    /** 目前價位在 52 週區間的位置（0～100%）；區間不明回 NaN。 */
    static double position52(ChartData d) {
        double[] r = range52(d);
        if (d == null || Double.isNaN(r[0]) || Double.isNaN(r[1]) || Double.isNaN(d.price) || r[0] <= r[1]) {
            return Double.NaN;
        }
        return Math.max(0, Math.min(100, (d.price - r[1]) / (r[0] - r[1]) * 100.0));
    }

    /** 今日 {最高, 最低}：Yahoo meta 優先，沒有就用最後一根（若是資料當天）。 */
    static double[] dayRange(ChartData d) {
        if (d == null) {
            return new double[] {Double.NaN, Double.NaN};
        }
        Candle last = lastOfDataDay(d);
        double hi = !Double.isNaN(d.dayHigh) ? d.dayHigh : (last == null ? Double.NaN : last.high);
        double lo = !Double.isNaN(d.dayLow) ? d.dayLow : (last == null ? Double.NaN : last.low);
        return new double[] {hi, lo};
    }

    /** 今日成交量；讀不到回 -1。 */
    static long dayVolume(ChartData d) {
        if (d == null) {
            return -1;
        }
        if (d.dayVolume >= 0) {
            return d.dayVolume;
        }
        Candle last = lastOfDataDay(d);
        return last == null ? -1 : last.volume;
    }

    private static Candle lastOfDataDay(ChartData d) {
        if (d.candles.isEmpty()) {
            return null;
        }
        Candle last = d.candles.get(d.candles.size() - 1);
        if (d.marketTime > 0 && !Candles.localDate(last.time, d.gmtOffset).equals(Candles.localDate(d.marketTime, d.gmtOffset))) {
            return null;
        }
        return last;
    }
}
