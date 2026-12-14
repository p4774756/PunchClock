package com.example.plugin.quote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Yahoo chart API 回應解析結果（#1546）：報價資訊＋日 K。 */
public final class ChartData {

    /** 查無此代號（Yahoo 回 404 或 result 為空）。 */
    public static final class NotFoundException extends IOException {
        public NotFoundException(String msg) {
            super(msg);
        }
    }

    public final String symbol;
    public final String name;
    public final String currency;
    public final double price;
    /** 前一交易日收盤；算漲跌用。讀不到時為 NaN。 */
    public final double previousClose;
    /** 最近成交時間（Unix 秒）。 */
    public final long marketTime;
    public final int gmtOffset;
    public final long regularStart;
    public final long regularEnd;
    public final List<Candle> candles;
    /** 今日最高／最低、成交量（#1690，Yahoo meta）；讀不到時為 NaN／-1。 */
    public final double dayHigh;
    public final double dayLow;
    public final long dayVolume;
    /** 52 週最高／最低（#1690，Yahoo meta）；讀不到時為 NaN。 */
    public final double high52;
    public final double low52;

    ChartData(String symbol, String name, String currency, double price, double previousClose, long marketTime,
              int gmtOffset, long regularStart, long regularEnd, List<Candle> candles) {
        this(symbol, name, currency, price, previousClose, marketTime, gmtOffset, regularStart, regularEnd, candles,
                Double.NaN, Double.NaN, -1, Double.NaN, Double.NaN);
    }

    ChartData(String symbol, String name, String currency, double price, double previousClose, long marketTime,
              int gmtOffset, long regularStart, long regularEnd, List<Candle> candles,
              double dayHigh, double dayLow, long dayVolume, double high52, double low52) {
        this.symbol = symbol;
        this.name = name;
        this.currency = currency;
        this.price = price;
        this.previousClose = previousClose;
        this.marketTime = marketTime;
        this.gmtOffset = gmtOffset;
        this.regularStart = regularStart;
        this.regularEnd = regularEnd;
        this.candles = Collections.unmodifiableList(candles);
        this.dayHigh = dayHigh;
        this.dayLow = dayLow;
        this.dayVolume = dayVolume;
        this.high52 = high52;
        this.low52 = low52;
    }

    public double change() {
        return Double.isNaN(previousClose) ? Double.NaN : price - previousClose;
    }

    public double changePercent() {
        return Double.isNaN(previousClose) || previousClose == 0 ? Double.NaN : (price - previousClose) / previousClose * 100.0;
    }

    /** 現在（nowSec）是否在正常交易時段內。 */
    public boolean isOpen(long nowSec) {
        if (Symbols.isCrypto(symbol)) {
            return true; // 加密貨幣 24 小時交易，沒有收盤；Yahoo 給的時段結束時間會停在抓資料的當下
        }
        return regularEnd > regularStart && nowSec >= regularStart && nowSec < regularEnd;
    }

    /**
     * 資料自己的時間（{@link #marketTime}）所在那天的正常交易時段（#1565）。
     * Yahoo 的 currentTradingPeriod 是「現在這一場」，不是資料那一天，所以把它平移整數天到資料當天。
     * 回傳 {start, end}（Unix 秒）；沒有時段資訊或沒有成交時間回 null。
     */
    long[] sessionOfData() {
        if (marketTime <= 0 || regularEnd <= regularStart) {
            return null;
        }
        long days = Candles.localDate(marketTime, gmtOffset).toEpochDay()
                - Candles.localDate(regularStart, gmtOffset).toEpochDay();
        return new long[] {regularStart + days * 86400L, regularEnd + days * 86400L};
    }

    /**
     * 這筆資料是不是「還在進行中的那個交易時段」的資料（#1565）：成交時間落在它自己那天的時段內，
     * 而且現在還沒過那天的收盤。昨天的收盤價在今天開盤後仍是 false，所以不會被標成盤中。
     */
    public boolean isIntraday(long nowSec) {
        long[] s = sessionOfData();
        return s != null && marketTime >= s[0] && marketTime <= s[1] + 300 && nowSec >= s[0] && nowSec < s[1];
    }

    /** 解析 {@code /v8/finance/chart/<symbol>} 的 JSON。 */
    public static ChartData parse(String json) throws IOException {
        JsonObject chart;
        try {
            JsonElement root = JsonParser.parseString(json == null ? "" : json);
            chart = root.getAsJsonObject().getAsJsonObject("chart");
        } catch (RuntimeException e) {
            throw new IOException("行情資料格式不對");
        }
        if (chart == null) {
            throw new IOException("行情資料格式不對");
        }
        JsonElement resultEl = chart.get("result");
        if (resultEl == null || resultEl.isJsonNull() || !resultEl.isJsonArray() || resultEl.getAsJsonArray().size() == 0) {
            String desc = "查無此代號";
            JsonElement err = chart.get("error");
            if (err != null && err.isJsonObject() && err.getAsJsonObject().has("code")) {
                String code = str(err.getAsJsonObject(), "code");
                if (!"Not Found".equalsIgnoreCase(code)) {
                    throw new IOException("行情來源回應錯誤：" + code);
                }
            }
            throw new NotFoundException(desc);
        }
        JsonObject result = resultEl.getAsJsonArray().get(0).getAsJsonObject();
        JsonObject meta = result.getAsJsonObject("meta");
        if (meta == null) {
            throw new IOException("行情資料缺少 meta");
        }
        String symbol = str(meta, "symbol");
        String name = str(meta, "shortName");
        if (name.isEmpty()) {
            name = str(meta, "longName");
        }
        int gmt = (int) num(meta, "gmtoffset", 0);
        long marketTime = (long) num(meta, "regularMarketTime", 0);
        long start = 0;
        long end = 0;
        JsonObject period = meta.has("currentTradingPeriod") && meta.get("currentTradingPeriod").isJsonObject()
                ? meta.getAsJsonObject("currentTradingPeriod") : null;
        if (period != null && period.has("regular") && period.get("regular").isJsonObject()) {
            JsonObject reg = period.getAsJsonObject("regular");
            start = (long) num(reg, "start", 0);
            end = (long) num(reg, "end", 0);
        }
        List<Candle> candles = candles(result);
        double price = num(meta, "regularMarketPrice", Double.NaN);
        if (Double.isNaN(price) && !candles.isEmpty()) {
            price = candles.get(candles.size() - 1).close;
        }
        if (marketTime == 0 && !candles.isEmpty()) {
            marketTime = candles.get(candles.size() - 1).time;
        }
        double prev = previousClose(candles, marketTime, gmt);
        if (Double.isNaN(prev)) {
            prev = num(meta, "previousClose", Double.NaN);
        }
        if (Double.isNaN(prev)) {
            prev = num(meta, "chartPreviousClose", Double.NaN);
        }
        double vol = num(meta, "regularMarketVolume", Double.NaN);
        return new ChartData(symbol, name, str(meta, "currency"), price, prev, marketTime, gmt, start, end, candles,
                positive(num(meta, "regularMarketDayHigh", Double.NaN)), positive(num(meta, "regularMarketDayLow", Double.NaN)),
                Double.isNaN(vol) || vol < 0 ? -1 : (long) vol,
                positive(num(meta, "fiftyTwoWeekHigh", Double.NaN)), positive(num(meta, "fiftyTwoWeekLow", Double.NaN)));
    }

    private static double positive(double v) {
        return Double.isNaN(v) || v <= 0 || Double.isInfinite(v) ? Double.NaN : v;
    }

    /** 前一交易日收盤：日期早於最近成交日的最後一根日 K。 */
    static double previousClose(List<Candle> candles, long marketTime, int gmt) {
        if (candles.isEmpty() || marketTime == 0) {
            return Double.NaN;
        }
        LocalDate today = Candles.localDate(marketTime, gmt);
        for (int i = candles.size() - 1; i >= 0; i--) {
            if (Candles.localDate(candles.get(i).time, gmt).isBefore(today)) {
                return candles.get(i).close;
            }
        }
        return Double.NaN;
    }

    private static List<Candle> candles(JsonObject result) {
        List<Candle> out = new ArrayList<>();
        JsonArray ts = result.has("timestamp") && result.get("timestamp").isJsonArray()
                ? result.getAsJsonArray("timestamp") : null;
        JsonObject ind = result.has("indicators") ? result.getAsJsonObject("indicators") : null;
        if (ts == null || ind == null || !ind.has("quote") || ind.getAsJsonArray("quote").size() == 0) {
            return out;
        }
        JsonObject q = ind.getAsJsonArray("quote").get(0).getAsJsonObject();
        JsonArray open = arr(q, "open");
        JsonArray high = arr(q, "high");
        JsonArray low = arr(q, "low");
        JsonArray close = arr(q, "close");
        JsonArray vol = arr(q, "volume");
        for (int i = 0; i < ts.size(); i++) {
            double o = at(open, i);
            double h = at(high, i);
            double l = at(low, i);
            double c = at(close, i);
            if (Double.isNaN(o) || Double.isNaN(h) || Double.isNaN(l) || Double.isNaN(c)) {
                continue; // 停牌、假日的空值
            }
            double v = at(vol, i);
            out.add(new Candle(ts.get(i).getAsLong(), o, h, l, c, Double.isNaN(v) ? 0 : (long) v));
        }
        return out;
    }

    private static JsonArray arr(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : null;
    }

    private static double at(JsonArray a, int i) {
        if (a == null || i >= a.size() || a.get(i) == null || a.get(i).isJsonNull()) {
            return Double.NaN;
        }
        try {
            return a.get(i).getAsDouble();
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }

    private static String str(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString().trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static double num(JsonObject o, String k, double def) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsDouble() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }
}
