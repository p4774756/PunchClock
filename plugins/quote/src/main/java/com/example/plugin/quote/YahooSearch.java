package com.example.plugin.quote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Yahoo Finance search（#1556）：用公司名稱或英文代號找美股與 ETF；10 秒逾時。 */
public final class YahooSearch {

    static final String BASE = "https://query1.finance.yahoo.com/v1/finance/search";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Safari/537.36";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(java.net.ProxySelector.getDefault() == null ? HttpClient.Builder.NO_PROXY : java.net.ProxySelector.getDefault())
            .build();

    static String url(String query) {
        return BASE + "?q=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&quotesCount=10&newsCount=0&listsCount=0&enableFuzzyQuery=false&lang=en-US&region=US";
    }

    public List<StockEntry> search(String query) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url(query)))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", UA)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中斷");
        }
        if (res.statusCode() == 400 || res.statusCode() == 404) {
            return new ArrayList<>();
        }
        if (res.statusCode() != 200) {
            throw new IOException("行情來源暫時無法連線（HTTP " + res.statusCode() + "）");
        }
        return parse(res.body());
    }

    /** 只留股票（EQUITY）、ETF 與加密貨幣（CRYPTOCURRENCY）；其他（期貨、選擇權、基金、指數）不要。 */
    static List<StockEntry> parse(String json) throws IOException {
        List<StockEntry> out = new ArrayList<>();
        JsonArray quotes;
        try {
            JsonElement q = JsonParser.parseString(json == null ? "" : json).getAsJsonObject().get("quotes");
            if (q == null || !q.isJsonArray()) {
                return out;
            }
            quotes = q.getAsJsonArray();
        } catch (RuntimeException e) {
            throw new IOException("行情資料格式不對");
        }
        for (JsonElement el : quotes) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject o = el.getAsJsonObject();
            String type = str(o, "quoteType");
            String symbol = str(o, "symbol");
            boolean crypto = type.equals("CRYPTOCURRENCY");
            if (symbol.isEmpty() || !(type.equals("EQUITY") || type.equals("ETF") || crypto)) {
                continue;
            }
            String name = str(o, "longname");
            if (name.isEmpty()) {
                name = str(o, "shortname");
            }
            String market = str(o, "exchDisp");
            if (market.isEmpty()) {
                market = str(o, "exchange");
            }
            if (crypto) {
                market = "加密貨幣"; // Yahoo 給的是 CCC，改成看得懂的名稱
            }
            StockEntry e = new StockEntry(symbol, name, market);
            if (!out.contains(e)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }
}
