package com.example.plugin.quote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Yahoo quoteSummary 補充基本面（#1690）：市值、本益比、EPS、股價淨值比、ROE、殖利率、每股現金股利、除息日。
 * 需要 cookie＋crumb：先連 fc.yahoo.com 拿 cookie，再拿 crumb；crumb 失效（401）重拿一次。
 * 任何失敗都回空資料（畫面顯示「—」），不丟例外。指數沒有基本面，直接回空。
 */
final class YahooFundamentals implements FundamentalsSource {

    static final String COOKIE_URL = "https://fc.yahoo.com/";
    static final String CRUMB_URL = "https://query1.finance.yahoo.com/v1/test/getcrumb";
    static final String SUMMARY_URL = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/";
    static final String MODULES = "summaryDetail,defaultKeyStatistics,financialData,calendarEvents";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Safari/537.36";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .proxy(java.net.ProxySelector.getDefault() == null ? HttpClient.Builder.NO_PROXY : java.net.ProxySelector.getDefault())
            .build();
    private String crumb;

    @Override
    public Fundamentals fetch(String symbol) {
        if (symbol == null || symbol.startsWith("^")) {
            return Fundamentals.EMPTY.copy();
        }
        try {
            String body = summary(symbol, false);
            if (body == null) {
                body = summary(symbol, true);
            }
            return body == null ? Fundamentals.EMPTY.copy() : parse(body);
        } catch (IOException | RuntimeException e) {
            return Fundamentals.EMPTY.copy();
        }
    }

    /** 回 JSON；crumb 失效回 null（呼叫端可強制重拿再試）。 */
    private String summary(String symbol, boolean renew) throws IOException {
        String c = crumb(renew);
        String url = SUMMARY_URL + URLEncoder.encode(symbol, StandardCharsets.UTF_8) + "?modules=" + MODULES
                + (c.isEmpty() ? "" : "&crumb=" + URLEncoder.encode(c, StandardCharsets.UTF_8));
        HttpResponse<String> res = get(url);
        if (res.statusCode() == 401 || res.statusCode() == 403) {
            synchronized (this) {
                crumb = null;
            }
            return null;
        }
        if (res.statusCode() != 200) {
            throw new IOException("HTTP " + res.statusCode());
        }
        return res.body();
    }

    private synchronized String crumb(boolean renew) throws IOException {
        if (crumb != null && !renew) {
            return crumb;
        }
        try {
            get(COOKIE_URL); // 回 404 也沒關係，只要 cookie
        } catch (IOException ignored) {
            // 拿不到 cookie 就直接試 crumb
        }
        HttpResponse<String> res = get(CRUMB_URL);
        String body = res.body() == null ? "" : res.body().trim();
        crumb = res.statusCode() == 200 && !body.isEmpty() && body.length() < 64 && !body.startsWith("{") ? body : "";
        return crumb;
    }

    private HttpResponse<String> get(String url) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("User-Agent", UA).header("Accept", "application/json,text/plain,*/*").GET().build();
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中斷");
        }
    }

    /** 解析 quoteSummary；殖利率、ROE 是小數（0.0113）→ 轉百分比。 */
    static Fundamentals parse(String json) {
        Fundamentals f = new Fundamentals();
        JsonObject r;
        try {
            JsonObject qs = JsonParser.parseString(json == null ? "" : json).getAsJsonObject().getAsJsonObject("quoteSummary");
            JsonElement result = qs == null ? null : qs.get("result");
            if (result == null || !result.isJsonArray() || ((JsonArray) result).size() == 0) {
                return f;
            }
            r = ((JsonArray) result).get(0).getAsJsonObject();
        } catch (RuntimeException e) {
            return f;
        }
        JsonObject sd = obj(r, "summaryDetail");
        JsonObject ks = obj(r, "defaultKeyStatistics");
        JsonObject fd = obj(r, "financialData");
        JsonObject ce = obj(r, "calendarEvents");
        f.marketCap = positive(raw(sd, "marketCap"));
        f.currency = str(sd, "currency");
        if (f.currency.isEmpty()) {
            f.currency = str(fd, "financialCurrency");
        }
        f.pe = positive(raw(sd, "trailingPE"));
        f.eps = raw(ks, "trailingEps");
        f.pb = positive(raw(ks, "priceToBook"));
        double roe = raw(fd, "returnOnEquity");
        f.roe = Double.isNaN(roe) ? Double.NaN : roe * 100.0;
        double y = raw(sd, "dividendYield");
        if (Double.isNaN(y)) {
            y = raw(sd, "trailingAnnualDividendYield");
        }
        f.dividendYield = Double.isNaN(y) || y < 0 ? Double.NaN : y * 100.0;
        double rate = raw(sd, "dividendRate");
        if (Double.isNaN(rate)) {
            rate = raw(sd, "trailingAnnualDividendRate");
        }
        f.dividendPerShare = positive(rate);
        double ex = raw(ce, "exDividendDate");
        if (Double.isNaN(ex)) {
            ex = raw(sd, "exDividendDate");
        }
        f.exDividendDate = Double.isNaN(ex) || ex <= 0 ? ""
                : DateTimeFormatter.ofPattern("yyyy/MM/dd").format(Instant.ofEpochSecond((long) ex).atOffset(ZoneOffset.UTC));
        return f;
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null;
    }

    /** {"raw":1.23,"fmt":"1.23"} 或直接是數字；空物件 {} 回 NaN。 */
    static double raw(JsonObject o, String k) {
        if (o == null || !o.has(k) || o.get(k).isJsonNull()) {
            return Double.NaN;
        }
        try {
            JsonElement e = o.get(k);
            if (e.isJsonObject()) {
                JsonElement v = e.getAsJsonObject().get("raw");
                return v == null || v.isJsonNull() ? Double.NaN : finite(v.getAsDouble());
            }
            return e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? finite(e.getAsDouble()) : Double.NaN;
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }

    private static double finite(double v) {
        return Double.isInfinite(v) ? Double.NaN : v;
    }

    private static double positive(double v) {
        return v > 0 ? v : Double.NaN;
    }

    private static String str(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }
}
