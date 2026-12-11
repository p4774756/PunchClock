package com.example.plugin.quote;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 盤中補即時價（#1565）：先照常用 Yahoo 的日 K，台股在交易時段內再用證交所的即時報價
 * 更新現價、成交時間、前收與今天那根 K 棒。即時報價失敗就安靜地用 Yahoo 的資料。
 * 同一檔 20 秒內不重查，連續查詢之間隔 0.4 秒，避免對證交所太頻繁；
 * 證交所偶爾回 502，失敗會重試一次，仍失敗則三分鐘內沿用上一筆成功的即時價。
 */
public final class RealtimeQuoteSource implements QuoteSource {

    static final long CACHE_SEC = 20;
    static final long POST_CLOSE_SEC = 30 * 60;
    static final long SPACING_MS = 400;
    static final long RETRY_MS = 500;
    static final long FAIL_RETRY_SEC = 15;
    static final long STALE_OK_SEC = 180;

    private final QuoteSource delegate;
    private final TwseRealtime realtime;
    private final LongSupplier clock;
    private final Map<String, TwseRealtime.Quote> cache = new HashMap<>();
    private final Map<String, Long> cachedAt = new HashMap<>();
    private final Map<String, Long> goodAt = new HashMap<>();
    private long lastCallMs;

    public RealtimeQuoteSource(QuoteSource delegate) {
        this(delegate, new TwseRealtime(), () -> System.currentTimeMillis() / 1000L);
    }

    RealtimeQuoteSource(QuoteSource delegate, TwseRealtime realtime, LongSupplier clock) {
        this.delegate = delegate;
        this.realtime = realtime;
        this.clock = clock;
    }

    @Override
    public ChartData daily(String symbol, String range) throws IOException {
        ChartData base = delegate.daily(symbol, range);
        if (TwseRealtime.exCh(symbol) == null) {
            return base;
        }
        long now = clock.getAsLong();
        if (!inWindow(base, now)) {
            return base;
        }
        TwseRealtime.Quote q;
        try {
            q = quote(symbol, now);
        } catch (IOException | RuntimeException e) {
            return base;
        }
        return q == null ? base : overlay(base, q);
    }

    /** 交易日的開盤到收盤後半小時（Yahoo 還沒補上收盤資料的空檔）。 */
    static boolean inWindow(ChartData base, long now) {
        if (base.regularEnd <= base.regularStart) {
            return false;
        }
        LocalDate today = Candles.localDate(now, base.gmtOffset);
        java.time.DayOfWeek dow = today.getDayOfWeek();
        if (dow == java.time.DayOfWeek.SATURDAY || dow == java.time.DayOfWeek.SUNDAY) {
            return false;
        }
        long days = today.toEpochDay() - Candles.localDate(base.regularStart, base.gmtOffset).toEpochDay();
        long start = base.regularStart + days * 86400L;
        long end = base.regularEnd + days * 86400L;
        return now >= start && now <= end + POST_CLOSE_SEC;
    }

    private synchronized TwseRealtime.Quote quote(String symbol, long now) throws IOException {
        Long at = cachedAt.get(symbol);
        if (at != null && now - at < CACHE_SEC) {
            return cache.get(symbol);
        }
        long wait = SPACING_MS - (System.currentTimeMillis() - lastCallMs);
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("已中斷");
            }
        }
        lastCallMs = System.currentTimeMillis();
        TwseRealtime.Quote q;
        try {
            q = fetchWithRetry(symbol);
        } catch (IOException e) {
            // 證交所偶爾 502：三分鐘內沿用上一筆成功的即時價，之後才放棄；失敗也 15 秒內不重打
            TwseRealtime.Quote old = cache.get(symbol);
            Long okAt = goodAt.get(symbol);
            cachedAt.put(symbol, now - CACHE_SEC + FAIL_RETRY_SEC);
            if (old != null && okAt != null && now - okAt <= STALE_OK_SEC) {
                return old;
            }
            throw e;
        }
        cache.put(symbol, q);
        cachedAt.put(symbol, now);
        if (q != null) {
            goodAt.put(symbol, now);
        }
        return q;
    }

    private TwseRealtime.Quote fetchWithRetry(String symbol) throws IOException {
        try {
            return realtime.fetch(symbol);
        } catch (IOException first) {
            try {
                Thread.sleep(RETRY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw first;
            }
            return realtime.fetch(symbol);
        }
    }

    /** 即時報價比 Yahoo 的資料新才採用；今天那根 K 棒用即時的開高低收量更新（沒有就補一根）。 */
    static ChartData overlay(ChartData base, TwseRealtime.Quote q) {
        if (q.time <= base.marketTime && base.candles.size() > 0
                && Candles.localDate(base.marketTime, base.gmtOffset).equals(q.date)) {
            return base;
        }
        if (Candles.localDate(q.time, base.gmtOffset).isBefore(Candles.localDate(base.marketTime, base.gmtOffset))) {
            return base;
        }
        List<Candle> candles = new ArrayList<>(base.candles);
        Candle last = candles.isEmpty() ? null : candles.get(candles.size() - 1);
        boolean sameDay = last != null && Candles.localDate(last.time, base.gmtOffset).equals(q.date);
        double open = !Double.isNaN(q.open) ? q.open : (sameDay ? last.open : q.price);
        double high = Math.max(!Double.isNaN(q.high) ? q.high : q.price, q.price);
        double low = Math.min(!Double.isNaN(q.low) ? q.low : q.price, q.price);
        long volume = q.volume > 0 ? q.volume : (sameDay ? last.volume : 0);
        Candle today = new Candle(sameDay ? last.time : q.time, open, high, low, q.price, volume);
        if (sameDay) {
            candles.set(candles.size() - 1, today);
        } else {
            candles.add(today);
        }
        double prev = Double.isNaN(q.previousClose) ? base.previousClose : q.previousClose;
        return new ChartData(base.symbol, base.name, base.currency, q.price, prev, q.time, base.gmtOffset,
                base.regularStart, base.regularEnd, candles, today.high, today.low, today.volume,
                Double.isNaN(base.high52) ? Double.NaN : Math.max(base.high52, today.high),
                Double.isNaN(base.low52) ? Double.NaN : Math.min(base.low52, today.low));
    }
}
