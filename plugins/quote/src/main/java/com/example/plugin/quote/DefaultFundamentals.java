package com.example.plugin.quote;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 實際使用的基本面來源（#1690）：Yahoo 補充基本面，台股再用證交所／櫃買公開資料蓋過
 * 本益比、殖利率、股價淨值比，並補上月營收與三大法人。指數不查。每檔 30 分鐘內用快取。
 */
final class DefaultFundamentals implements FundamentalsSource {

    static final long CACHE_SEC = 30 * 60L;

    private final FundamentalsSource yahoo;
    private final FundamentalsSource taiwan;
    private final LongSupplier nowSec;
    private final Map<String, Fundamentals> cache = new HashMap<>();
    private final Map<String, Long> cachedAt = new HashMap<>();

    DefaultFundamentals() {
        this(new YahooFundamentals(), new TwOpenData(DefaultFundamentals::open, () -> System.currentTimeMillis() / 1000L),
                () -> System.currentTimeMillis() / 1000L);
    }

    DefaultFundamentals(FundamentalsSource yahoo, FundamentalsSource taiwan, LongSupplier nowSec) {
        this.yahoo = yahoo;
        this.taiwan = taiwan;
        this.nowSec = nowSec;
    }

    @Override
    public Fundamentals fetch(String symbol) {
        if (symbol == null || symbol.startsWith("^")) {
            return Fundamentals.EMPTY.copy();
        }
        long now = nowSec.getAsLong();
        synchronized (this) {
            Long at = cachedAt.get(symbol);
            if (at != null && now - at < CACHE_SEC) {
                return cache.get(symbol).copy();
            }
        }
        Fundamentals out = new Fundamentals();
        out.merge(quiet(yahoo, symbol));
        if (Symbols.isTaiwan(symbol)) {
            out.merge(quiet(taiwan, symbol));
        }
        synchronized (this) {
            cache.put(symbol, out.copy());
            cachedAt.put(symbol, out.isEmpty() ? now - CACHE_SEC + 120 : now);
        }
        return out;
    }

    private static Fundamentals quiet(FundamentalsSource s, String symbol) {
        if (s == null) {
            return Fundamentals.EMPTY;
        }
        try {
            Fundamentals f = s.fetch(symbol);
            return f == null ? Fundamentals.EMPTY : f;
        } catch (Exception e) {
            return Fundamentals.EMPTY;
        }
    }

    private static java.io.InputStream open(String url) throws java.io.IOException {
        java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(10))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                .proxy(java.net.ProxySelector.getDefault() == null ? java.net.http.HttpClient.Builder.NO_PROXY
                        : java.net.ProxySelector.getDefault())
                .build();
        java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                .timeout(java.time.Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0").header("Accept", "application/json").GET().build();
        try {
            java.net.http.HttpResponse<java.io.InputStream> res = http.send(req,
                    java.net.http.HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                res.body().close();
                throw new java.io.IOException("HTTP " + res.statusCode());
            }
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.io.IOException("已中斷");
        }
    }
}
