package com.example.plugin.quote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 台股免費公開資料（#1690）：證交所／櫃買 OpenAPI 的本益比、殖利率、股價淨值比、月營收年增率，
 * 與三大法人買賣超。整份表一次抓下來放記憶體，成功 6 小時內不重抓、失敗 10 分鐘後才再試；
 * 任何一份表抓不到，那幾格就顯示「—」，不影響其他格。
 */
final class TwOpenData implements FundamentalsSource {

    static final String TWSE_VALUATION = "https://openapi.twse.com.tw/v1/exchangeReport/BWIBBU_ALL";
    static final String TPEX_VALUATION = "https://www.tpex.org.tw/openapi/v1/tpex_mainboard_peratio_analysis";
    static final String TWSE_REVENUE = "https://openapi.twse.com.tw/v1/opendata/t187ap05_L";
    static final String TPEX_REVENUE = "https://www.tpex.org.tw/openapi/v1/mopsfin_t187ap05_O";
    static final String TWSE_INSTITUTIONAL = "https://www.twse.com.tw/rwd/zh/fund/T86?selectType=ALLBUT0999&response=json";
    static final String TPEX_INSTITUTIONAL = "https://www.tpex.org.tw/openapi/v1/tpex_3insti_daily_trading";

    static final long FRESH_SEC = 6 * 3600L;
    static final long RETRY_SEC = 10 * 60L;

    private final TwStockDirectory.Fetcher fetcher;
    private final LongSupplier nowSec;
    private final Map<String, Table> tables = new HashMap<>();

    private static final class Table {
        Map<String, Fundamentals> rows = new HashMap<>();
        long okAt = Long.MIN_VALUE / 2;
        long triedAt = Long.MIN_VALUE / 2;
    }

    TwOpenData(TwStockDirectory.Fetcher fetcher, LongSupplier nowSec) {
        this.fetcher = fetcher;
        this.nowSec = nowSec;
    }

    /** 2330.TW → {2330, true}；6488.TWO → {6488, false}；不是台股回 null。 */
    static String[] code(String symbol) {
        if (symbol == null) {
            return null;
        }
        String s = symbol.toUpperCase(Locale.ROOT);
        if (s.endsWith(".TWO")) {
            return new String[] {s.substring(0, s.length() - 4), "otc"};
        }
        if (s.endsWith(".TW")) {
            return new String[] {s.substring(0, s.length() - 3), "listed"};
        }
        return null;
    }

    @Override
    public Fundamentals fetch(String symbol) {
        String[] c = code(symbol);
        if (c == null) {
            return Fundamentals.EMPTY.copy();
        }
        boolean listed = c[1].equals("listed");
        Fundamentals out = new Fundamentals();
        out.currency = "TWD";
        out.merge(row(listed ? TWSE_VALUATION : TPEX_VALUATION, c[0]));
        out.merge(row(listed ? TWSE_REVENUE : TPEX_REVENUE, c[0]));
        out.merge(row(listed ? TWSE_INSTITUTIONAL : TPEX_INSTITUTIONAL, c[0]));
        return out;
    }

    private Fundamentals row(String url, String code) {
        Map<String, Fundamentals> rows = table(url);
        Fundamentals f = rows.get(code);
        return f == null ? Fundamentals.EMPTY : f;
    }

    private synchronized Map<String, Fundamentals> table(String url) {
        Table t = tables.computeIfAbsent(url, k -> new Table());
        long now = nowSec.getAsLong();
        if (now - t.okAt < FRESH_SEC || now - t.triedAt < RETRY_SEC) {
            return t.rows;
        }
        t.triedAt = now;
        try (InputStream in = fetcher.open(url)) {
            String body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, Fundamentals> parsed = parse(url, body);
            if (!parsed.isEmpty()) {
                t.rows = parsed;
                t.okAt = now;
            }
        } catch (IOException | RuntimeException e) {
            // 安靜失敗：沿用上一份（沒有就空的），那幾格顯示「—」
        }
        return t.rows;
    }

    static Map<String, Fundamentals> parse(String url, String body) {
        switch (url) {
            case TWSE_VALUATION: return parseTwseValuation(body);
            case TPEX_VALUATION: return parseTpexValuation(body);
            case TWSE_REVENUE:
            case TPEX_REVENUE: return parseRevenue(body);
            case TWSE_INSTITUTIONAL: return parseTwseInstitutional(body);
            case TPEX_INSTITUTIONAL: return parseTpexInstitutional(body);
            default: return new HashMap<>();
        }
    }

    /** 證交所 BWIBBU_ALL：Code、PEratio、DividendYield、PBratio、Date（民國 yyyMMdd）。 */
    static Map<String, Fundamentals> parseTwseValuation(String body) {
        Map<String, Fundamentals> out = new HashMap<>();
        for (JsonObject o : objects(body)) {
            String code = str(o, "Code");
            if (code.isEmpty()) {
                continue;
            }
            Fundamentals f = new Fundamentals();
            f.pe = positive(Fundamentals.parseNumber(str(o, "PEratio")));
            f.dividendYield = nonNegative(Fundamentals.parseNumber(str(o, "DividendYield")));
            f.pb = positive(Fundamentals.parseNumber(str(o, "PBratio")));
            f.valuationDate = rocDate(str(o, "Date"));
            out.put(code, f);
        }
        return out;
    }

    /** 櫃買本益比表：SecuritiesCompanyCode、PriceEarningRatio、DividendPerShare、YieldRatio、PriceBookRatio。 */
    static Map<String, Fundamentals> parseTpexValuation(String body) {
        Map<String, Fundamentals> out = new HashMap<>();
        for (JsonObject o : objects(body)) {
            String code = str(o, "SecuritiesCompanyCode");
            if (code.isEmpty()) {
                continue;
            }
            Fundamentals f = new Fundamentals();
            f.pe = positive(Fundamentals.parseNumber(str(o, "PriceEarningRatio")));
            f.dividendYield = nonNegative(Fundamentals.parseNumber(str(o, "YieldRatio")));
            f.dividendPerShare = positive(Fundamentals.parseNumber(str(o, "DividendPerShare")));
            f.pb = positive(Fundamentals.parseNumber(str(o, "PriceBookRatio")));
            f.valuationDate = rocDate(str(o, "Date"));
            out.put(code, f);
        }
        return out;
    }

    /** 月營收（上市 t187ap05_L、上櫃 t187ap05_O 欄位相同）：公司代號、資料年月（民國 yyyMM）、去年同月增減(%)。 */
    static Map<String, Fundamentals> parseRevenue(String body) {
        Map<String, Fundamentals> out = new HashMap<>();
        for (JsonObject o : objects(body)) {
            String code = str(o, "公司代號");
            if (code.isEmpty()) {
                continue;
            }
            Fundamentals f = new Fundamentals();
            f.revenueYoY = Fundamentals.parseNumber(str(o, "營業收入-去年同月增減(%)"));
            f.revenueMonth = rocMonth(str(o, "資料年月"));
            out.put(code, f);
        }
        return out;
    }

    /** 證交所 T86：fields 找「證券代號」與「三大法人買賣超股數」，date 為西元 yyyyMMdd；stat 不是 OK 回空。 */
    static Map<String, Fundamentals> parseTwseInstitutional(String body) {
        Map<String, Fundamentals> out = new HashMap<>();
        JsonObject root;
        try {
            root = JsonParser.parseString(body == null ? "" : body).getAsJsonObject();
        } catch (RuntimeException e) {
            return out;
        }
        if (!"OK".equalsIgnoreCase(str(root, "stat")) || !root.has("fields") || !root.has("data")
                || !root.get("fields").isJsonArray() || !root.get("data").isJsonArray()) {
            return out;
        }
        JsonArray fields = root.getAsJsonArray("fields");
        int codeAt = -1;
        int totalAt = -1;
        for (int i = 0; i < fields.size(); i++) {
            String f = fields.get(i).isJsonNull() ? "" : fields.get(i).getAsString();
            if (f.equals("證券代號")) {
                codeAt = i;
            } else if (f.startsWith("三大法人買賣超")) {
                totalAt = i;
            }
        }
        if (codeAt < 0 || totalAt < 0) {
            return out;
        }
        String date = westernDate(str(root, "date"));
        for (JsonElement row : root.getAsJsonArray("data")) {
            if (!row.isJsonArray() || row.getAsJsonArray().size() <= Math.max(codeAt, totalAt)) {
                continue;
            }
            JsonArray r = row.getAsJsonArray();
            String code = r.get(codeAt).isJsonNull() ? "" : r.get(codeAt).getAsString().trim();
            double net = Fundamentals.parseNumber(r.get(totalAt).isJsonNull() ? "" : r.get(totalAt).getAsString());
            if (code.isEmpty() || Double.isNaN(net)) {
                continue;
            }
            Fundamentals f = new Fundamentals();
            f.institutionalNet = net;
            f.institutionalDate = date;
            out.put(code, f);
        }
        return out;
    }

    /** 櫃買三大法人：SecuritiesCompanyCode、TotalDifference（股）、Date（民國）。 */
    static Map<String, Fundamentals> parseTpexInstitutional(String body) {
        Map<String, Fundamentals> out = new HashMap<>();
        for (JsonObject o : objects(body)) {
            String code = str(o, "SecuritiesCompanyCode");
            double net = Fundamentals.parseNumber(str(o, "TotalDifference"));
            if (code.isEmpty() || Double.isNaN(net)) {
                continue;
            }
            Fundamentals f = new Fundamentals();
            f.institutionalNet = net;
            f.institutionalDate = rocDate(str(o, "Date"));
            out.put(code, f);
        }
        return out;
    }

    /** 民國 1151210 → 2026/12/10；看不懂回空字串。 */
    static String rocDate(String s) {
        if (s == null || !s.trim().matches("^[0-9]{6,7}$")) {
            return "";
        }
        String t = s.trim();
        int y = Integer.parseInt(t.substring(0, t.length() - 4)) + 1911;
        return y + "/" + t.substring(t.length() - 4, t.length() - 2) + "/" + t.substring(t.length() - 2);
    }

    /** 民國 11510 → 2026/10。 */
    static String rocMonth(String s) {
        if (s == null || !s.trim().matches("^[0-9]{4,5}$")) {
            return "";
        }
        String t = s.trim();
        int y = Integer.parseInt(t.substring(0, t.length() - 2)) + 1911;
        return y + "/" + t.substring(t.length() - 2);
    }

    /** 20261210 → 2026/12/10。 */
    static String westernDate(String s) {
        if (s == null || !s.trim().matches("^[0-9]{8}$")) {
            return "";
        }
        String t = s.trim();
        return t.substring(0, 4) + "/" + t.substring(4, 6) + "/" + t.substring(6);
    }

    private static double positive(double v) {
        return v > 0 ? v : Double.NaN;
    }

    private static double nonNegative(double v) {
        return v >= 0 ? v : Double.NaN;
    }

    private static java.util.List<JsonObject> objects(String body) {
        java.util.List<JsonObject> out = new java.util.ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(body == null ? "" : body);
            if (!root.isJsonArray()) {
                return out;
            }
            for (JsonElement e : root.getAsJsonArray()) {
                if (e.isJsonObject()) {
                    out.add(e.getAsJsonObject());
                }
            }
        } catch (RuntimeException e) {
            // 格式不對：當作沒有資料
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        try {
            JsonElement e = o.get(k);
            return e == null || e.isJsonNull() ? "" : e.getAsString().trim();
        } catch (RuntimeException e) {
            return "";
        }
    }
}
