package com.example.plugin.quote;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** 日 K 轉週 K／月 K（#1546）：依交易所當地日期分組，開＝第一根開、收＝最後一根收、高低取極值、量加總。 */
public final class Candles {

    /** K 線週期。 */
    public enum Period {
        DAY("日線", "1y"), WEEK("週線", "5y"), MONTH("月線", "10y");

        public final String label;
        /** 抓日 K 的範圍（Yahoo range），週／月由日 K 合併而來。 */
        public final String range;

        Period(String label, String range) {
            this.label = label;
            this.range = range;
        }
    }

    private Candles() {
    }

    /** 依週期合併；gmtOffsetSec 為交易所時差（台股 28800、美東 -18000/-14400）。 */
    public static List<Candle> aggregate(List<Candle> daily, Period period, int gmtOffsetSec) {
        if (period == Period.DAY || daily.isEmpty()) {
            return new ArrayList<>(daily);
        }
        List<Candle> out = new ArrayList<>();
        long key = Long.MIN_VALUE;
        long t = 0;
        double o = 0;
        double h = 0;
        double l = 0;
        double c = 0;
        long v = 0;
        for (Candle d : daily) {
            long k = bucket(d.time, period, gmtOffsetSec);
            if (k != key) {
                if (key != Long.MIN_VALUE) {
                    out.add(new Candle(t, o, h, l, c, v));
                }
                key = k;
                t = d.time;
                o = d.open;
                h = d.high;
                l = d.low;
                v = 0;
            }
            h = Math.max(h, d.high);
            l = Math.min(l, d.low);
            c = d.close;
            v += d.volume;
        }
        out.add(new Candle(t, o, h, l, c, v));
        return out;
    }

    static LocalDate localDate(long timeSec, int gmtOffsetSec) {
        return Instant.ofEpochSecond(timeSec).atOffset(ZoneOffset.ofTotalSeconds(gmtOffsetSec)).toLocalDate();
    }

    /** 週：該週星期一的 epochDay；月：年×12＋月。 */
    static long bucket(long timeSec, Period period, int gmtOffsetSec) {
        LocalDate d = localDate(timeSec, gmtOffsetSec);
        if (period == Period.WEEK) {
            return d.toEpochDay() - (d.getDayOfWeek().getValue() - 1);
        }
        return d.getYear() * 12L + d.getMonthValue();
    }
}
