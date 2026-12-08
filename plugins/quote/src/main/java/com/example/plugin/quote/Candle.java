package com.example.plugin.quote;

/** 一根 K 棒（#1546）：time 為該根起始的 Unix 秒，價格為開高低收，volume 為成交量（股）。 */
public final class Candle {
    public final long time;
    public final double open;
    public final double high;
    public final double low;
    public final double close;
    public final long volume;

    public Candle(long time, double open, double high, double low, double close, long volume) {
        this.time = time;
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.volume = volume;
    }

    public boolean up() {
        return close > open;
    }

    public boolean down() {
        return close < open;
    }

    @Override
    public String toString() {
        return time + "[" + open + "," + high + "," + low + "," + close + "," + volume + "]";
    }
}
