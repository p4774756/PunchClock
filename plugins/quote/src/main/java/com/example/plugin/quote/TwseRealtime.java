package com.example.plugin.quote;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * 台股即時報價（#1565）：證交所基本市況報導網站（mis.twse.com.tw）的公開查詢，上市與上櫃都有。
 * Yahoo 對台股約延遲 20 分鐘，開盤後一陣子甚至完全沒有當天資料，所以盤中用這個補上最新成交價；
 * 查不到或失敗就安靜地沿用 Yahoo 的資料。
 */
public final class TwseRealtime {

    static final String BASE = "https://mis.twse.com.tw/stock/api/getStockInfo.jsp";

    /** 一筆即時報價。 */
    public static final class Quote {
        public final double price;
        /** 成交時間（Unix 秒）。 */
        public final long time;
        public final double previousClose;
        public final double open;
        public final double high;
        public final double low;
        /** 累計成交量（股）。 */
        public final long volume;
        public final LocalDate date;

        Quote(double price, long time, double previousClose, double open, double high, double low, long volume,
              LocalDate date) {
            this.price = price;
            this.time = time;
            this.previousClose = previousClose;
            this.open = open;
            this.high = high;
            this.low = low;
            this.volume = volume;
            this.date = date;
        }
    }

    /** 取得網址內容；測試換成假的。 */
    public interface Fetcher {
        String get(String url) throws IOException;
    }

    private final Fetcher fetcher;

    public TwseRealtime() {
        this(TwseRealtime::httpGet);
    }

    TwseRealtime(Fetcher fetcher) {
        this.fetcher = fetcher;
    }

    /** Yahoo 台股代號 → 查詢用代號：2330.TW → tse_2330.tw、6488.TWO → otc_6488.tw；其他回 null。 */
    static String exCh(String yahooSymbol) {
        if (yahooSymbol == null) {
            return null;
        }
        String s = yahooSymbol.toUpperCase(java.util.Locale.ROOT);
        if (s.endsWith(".TWO")) {
            return "otc_" + s.substring(0, s.length() - 4).toLowerCase(java.util.Locale.ROOT) + ".tw";
        }
        if (s.endsWith(".TW")) {
            return "tse_" + s.substring(0, s.length() - 3).toLowerCase(java.util.Locale.ROOT) + ".tw";
        }
        return null;
    }

    /** 查即時報價；非台股、尚無成交、格式不對回 null，連線失敗丟 IOException。 */
    public Quote fetch(String yahooSymbol) throws IOException {
        String ex = exCh(yahooSymbol);
        if (ex == null) {
            return null;
        }
        return parse(fetcher.get(BASE + "?ex_ch=" + ex + "&json=1&delay=0"));
    }

    static Quote parse(String json) {
        try {
            JsonObject root = JsonParser.parseString(json == null ? "" : json).getAsJsonObject();
            if (!root.has("msgArray") || root.getAsJsonArray("msgArray").size() == 0) {
                return null;
            }
            JsonObject m = root.getAsJsonArray("msgArray").get(0).getAsJsonObject();
            JsonObject trade = m.has("trade") && m.get("trade").isJsonObject() ? m.getAsJsonObject("trade") : null;
            double price = price(trade == null ? null : str(trade, "z"));
            if (Double.isNaN(price)) {
                price = price(str(m, "z"));
            }
            if (Double.isNaN(price)) {
                return null; // 還沒有成交（開盤集合競價前）
            }
            String d = str(m, "d");
            if (d == null || d.length() != 8) {
                return null;
            }
            LocalDate date = LocalDate.parse(d, DateTimeFormatter.BASIC_ISO_DATE);
            String t = trade == null ? null : str(trade, "t");
            if (t == null || t.isEmpty()) {
                t = str(m, "t");
            }
            if (t == null || t.isEmpty()) {
                return null;
            }
            long time = date.atTime(LocalTime.parse(t)).toEpochSecond(ZoneOffset.ofHours(8));
            double lots = price(str(m, "v"));
            long volume = Double.isNaN(lots) ? 0 : Math.round(lots * 1000.0);
            return new Quote(price, time, price(str(m, "y")), price(str(m, "o")), price(str(m, "h")),
                    price(str(m, "l")), volume, date);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString().trim();
    }

    private static double price(String s) {
        if (s == null || s.isEmpty() || s.equals("-")) {
            return Double.NaN;
        }
        try {
            double v = Double.parseDouble(s);
            return v > 0 ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static String httpGet(String url) throws IOException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .proxy(java.net.ProxySelector.getDefault() == null ? HttpClient.Builder.NO_PROXY : java.net.ProxySelector.getDefault())
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(6))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")
                .header("Accept", "application/json").GET().build();
        try {
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() != 200) {
                throw new IOException("HTTP " + res.statusCode());
            }
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中斷");
        }
    }
}
