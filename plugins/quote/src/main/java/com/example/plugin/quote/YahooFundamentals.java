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
import java.util.Map;
import java.util.function.LongSupplier;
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
    static final String DIVIDEND_CHART_URL = "https://query1.finance.yahoo.com/v8/finance/chart/";
    static final long YEAR_SEC = 365L * 86400L;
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

    private final LongSupplier nowSec;

    YahooFundamentals() {
        this(() -> System.currentTimeMillis() / 1000L);
    }

    YahooFundamentals(LongSupplier nowSec) {
        this.nowSec = nowSec;
    }

    @Override
    public Fundamentals fetch(String symbol) {
        if (symbol == null || symbol.startsWith("^")) {
            return Fundamentals.EMPTY.copy();
        }
        Fundamentals f;
        double etfYield = Double.NaN;
        try {
            String body = summary(symbol, false);
            if (body == null) {
                body = summary(symbol, true);
            }
            f = body == null ? Fundamentals.EMPTY.copy() : parse(body);
            etfYield = body == null ? Double.NaN : etfYield(body);
        } catch (IOException | RuntimeException e) {
            f = Fundamentals.EMPTY.copy();
        }
        // ETF 的 dividendYield／trailingAnnualDividendYield 常是 0 或缺值（#1765）：
        // 改用近一年實際配息（chart events=div）補殖利率、每股現金股利與除息日
        if (needsDividends(f)) {
            applyDividends(f, dividendChart(symbol), etfYield, nowSec.getAsLong());
        }
        return f;
    }

    /** 殖利率、每股現金股利、除息日任一缺（或殖利率 ≤ 0）就補查近一年配息。 */
    static boolean needsDividends(Fundamentals f) {
        return Double.isNaN(f.dividendYield) || f.dividendYield <= 0 || Double.isNaN(f.dividendPerShare)
                || f.exDividendDate.isEmpty();
    }

    /** 近一年日 K 加上配息事件；chart API 不需要 crumb。失敗回 null。 */
    private String dividendChart(String symbol) {
        String url = DIVIDEND_CHART_URL + URLEncoder.encode(symbol, StandardCharsets.UTF_8)
                + "?range=1y&interval=1d&events=div";
        try {
            HttpResponse<String> res = get(url);
            return res.statusCode() == 200 ? res.body() : null;
        } catch (IOException | RuntimeException e) {
            return null;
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
        // 0 視為沒有資料（ETF 的 trailingAnnualDividendYield 常回 0），之後由近一年配息或 yield 補
        double y = raw(sd, "dividendYield");
        if (!(y > 0)) {
            y = raw(sd, "trailingAnnualDividendYield");
        }
        f.dividendYield = y > 0 ? y * 100.0 : Double.NaN;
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

    /** summaryDetail.yield（ETF 用的殖利率，小數）；沒有或 ≤ 0 回 NaN。 */
    static double etfYield(String json) {
        try {
            JsonObject qs = JsonParser.parseString(json == null ? "" : json).getAsJsonObject().getAsJsonObject("quoteSummary");
            JsonElement result = qs == null ? null : qs.get("result");
            if (result == null || !result.isJsonArray() || ((JsonArray) result).size() == 0) {
                return Double.NaN;
            }
            double y = raw(obj(((JsonArray) result).get(0).getAsJsonObject(), "summaryDetail"), "yield");
            return y > 0 ? y : Double.NaN;
        } catch (RuntimeException e) {
            return Double.NaN;
        }
    }

    /**
     * 用 chart（range=1y&events=div）的配息事件補缺的股息欄位：
     * 近一年每股現金股利＝（now-365 天, now] 內的配息合計；殖利率＝合計 ÷ 現價；除息日＝最近一次已除息的日期（交易所時區）。
     * 都補不到時，殖利率才退回 summaryDetail.yield（etfYield，小數）。已有的值不覆蓋。
     */
    static void applyDividends(Fundamentals f, String chartJson, double etfYield, long nowSec) {
        double sum = 0;
        long latest = Long.MIN_VALUE;
        double price = Double.NaN;
        int gmt = 0;
        try {
            JsonObject chart = JsonParser.parseString(chartJson == null ? "" : chartJson).getAsJsonObject()
                    .getAsJsonObject("chart");
            JsonElement result = chart == null ? null : chart.get("result");
            if (result != null && result.isJsonArray() && ((JsonArray) result).size() > 0) {
                JsonObject r = ((JsonArray) result).get(0).getAsJsonObject();
                JsonObject meta = obj(r, "meta");
                price = raw(meta, "regularMarketPrice");
                double off = raw(meta, "gmtoffset");
                gmt = Double.isNaN(off) ? 0 : (int) off;
                JsonObject divs = obj(obj(r, "events"), "dividends");
                if (divs != null) {
                    for (Map.Entry<String, JsonElement> e : divs.entrySet()) {
                        if (!e.getValue().isJsonObject()) {
                            continue;
                        }
                        JsonObject d = e.getValue().getAsJsonObject();
                        double when = raw(d, "date");
                        if (Double.isNaN(when)) {
                            try {
                                when = Long.parseLong(e.getKey());
                            } catch (NumberFormatException ignored) {
                                continue;
                            }
                        }
                        double amount = raw(d, "amount");
                        long t = (long) when;
                        if (!(amount > 0) || t > nowSec) {
                            continue; // 還沒到的除息日不算進近一年，也不當最近除息日
                        }
                        if (t > latest) {
                            latest = t;
                        }
                        if (t >= nowSec - YEAR_SEC) {
                            sum += amount;
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            // 格式不對：當作沒有配息資料
        }
        if (sum > 0) {
            if (Double.isNaN(f.dividendPerShare)) {
                f.dividendPerShare = Math.round(sum * 1e6) / 1e6;
            }
            if ((Double.isNaN(f.dividendYield) || f.dividendYield <= 0) && price > 0) {
                f.dividendYield = sum / price * 100.0;
            }
        }
        if ((Double.isNaN(f.dividendYield) || f.dividendYield <= 0) && etfYield > 0) {
            f.dividendYield = etfYield * 100.0;
        }
        if (f.exDividendDate.isEmpty() && latest != Long.MIN_VALUE) {
            ZoneOffset zone;
            try {
                zone = ZoneOffset.ofTotalSeconds(gmt);
            } catch (RuntimeException e) {
                zone = ZoneOffset.UTC;
            }
            f.exDividendDate = DateTimeFormatter.ofPattern("yyyy/MM/dd")
                    .format(Instant.ofEpochSecond(latest).atOffset(zone));
        }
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
