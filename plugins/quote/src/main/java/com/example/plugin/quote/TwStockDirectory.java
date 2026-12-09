package com.example.plugin.quote;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 台股名單（#1556）：證交所（上市）與櫃買中心（上櫃）的公開資料，代號、中文簡稱、市場。
 * 快取在本機檔案，每天最多更新一次；離線或更新失敗就用上次的快取，連快取都沒有時用 jar 內附的名單。
 * 查詢只用記憶體，不連網。
 */
public final class TwStockDirectory {

    static final String TWSE_URL = "https://openapi.twse.com.tw/v1/exchangeReport/STOCK_DAY_ALL";
    static final String TPEX_COMPANY_URL = "https://www.tpex.org.tw/openapi/v1/mopsfin_t187ap03_O";
    static final String TPEX_QUOTES_URL = "https://www.tpex.org.tw/openapi/v1/tpex_mainboard_daily_close_quotes";
    static final String LISTED = "上市";
    static final String OTC = "上櫃";
    static final long MAX_AGE_SEC = 24L * 3600L;
    static final long RETRY_SEC = 3600L;
    private static final Pattern CODE = Pattern.compile("^[0-9]{4,6}[A-Z]?$");
    /** 櫃買的行情表連權證都有，只取 00 開頭的 ETF；一般公司另由公司名單提供。 */
    private static final Pattern OTC_ETF = Pattern.compile("^00[0-9]{2,4}[A-Z]?$");

    /** 取得網址內容；測試換成假的。 */
    public interface Fetcher {
        InputStream open(String url) throws IOException;
    }

    private final Path cacheFile;
    private final Fetcher fetcher;
    private final LongSupplier nowSec;
    private final Supplier<InputStream> bundled;

    private volatile Map<String, StockEntry> bySymbol = new LinkedHashMap<>();
    private volatile boolean loaded;
    private long fetchedSec;
    private long lastAttemptSec = Long.MIN_VALUE / 2;

    public TwStockDirectory(Path cacheFile, Fetcher fetcher, LongSupplier nowSec, Supplier<InputStream> bundled) {
        this.cacheFile = cacheFile;
        this.fetcher = fetcher;
        this.nowSec = nowSec;
        this.bundled = bundled;
    }

    // ---- 載入與更新 ----

    /** 讀本機快取，沒有就讀 jar 內附名單。只做一次。 */
    public void load() {
        if (loaded) {
            return; // 更新名單可能正在連網（持有鎖），已載入就別等
        }
        loadLocked();
    }

    private synchronized void loadLocked() {
        if (loaded) {
            return;
        }
        Map<String, StockEntry> m = new LinkedHashMap<>();
        long ts = 0;
        if (cacheFile != null && Files.isRegularFile(cacheFile)) {
            try (InputStream in = Files.newInputStream(cacheFile)) {
                ts = readTsv(in, m);
            } catch (IOException | RuntimeException ignored) {
                m.clear();
                ts = 0;
            }
        }
        if (m.isEmpty() && bundled != null) {
            try (InputStream in = bundled.get()) {
                if (in != null) {
                    ts = 0;
                    readTsv(in, m);
                }
            } catch (IOException | RuntimeException ignored) {
                // 沒有內附名單就維持空的
            }
        }
        fetchedSec = ts;
        bySymbol = m;
        loaded = true;
    }

    /** 名單超過一天沒更新就重抓；失敗保留舊的，一小時內不重試。回傳名單是否有變。 */
    public synchronized boolean refreshIfStale() {
        load();
        long now = nowSec.getAsLong();
        if (now - fetchedSec < MAX_AGE_SEC || now - lastAttemptSec < RETRY_SEC) {
            return false;
        }
        lastAttemptSec = now;
        Map<String, StockEntry> old = bySymbol;
        Map<String, StockEntry> twse = new LinkedHashMap<>();
        Map<String, StockEntry> otc = new LinkedHashMap<>();
        boolean twseOk = fetch(TWSE_URL, twse, true);
        boolean tpexOk = fetch(TPEX_COMPANY_URL, otc, false);
        boolean etfOk = tpexOk && fetch(TPEX_QUOTES_URL, otc, false);
        if (!twseOk && !tpexOk) {
            return false;
        }
        Map<String, StockEntry> merged = new LinkedHashMap<>();
        // 某一邊抓失敗：沿用舊的那一邊
        copyMarket(twseOk ? twse : old, LISTED, merged);
        copyMarket(tpexOk && etfOk ? otc : mergeOld(old, otc), OTC, merged);
        if (merged.isEmpty()) {
            return false;
        }
        boolean complete = twseOk && tpexOk && etfOk;
        boolean changed = !merged.keySet().equals(old.keySet()) || differentNames(old, merged);
        bySymbol = merged;
        if (complete) {
            fetchedSec = now;
        }
        save(merged, complete ? now : fetchedSec);
        return changed;
    }

    private static Map<String, StockEntry> mergeOld(Map<String, StockEntry> old, Map<String, StockEntry> fresh) {
        Map<String, StockEntry> m = new LinkedHashMap<>(old);
        m.putAll(fresh);
        return m;
    }

    private static boolean differentNames(Map<String, StockEntry> a, Map<String, StockEntry> b) {
        for (Map.Entry<String, StockEntry> e : b.entrySet()) {
            StockEntry o = a.get(e.getKey());
            if (o != null && !o.name.equals(e.getValue().name)) {
                return true;
            }
        }
        return false;
    }

    private static void copyMarket(Map<String, StockEntry> from, String market, Map<String, StockEntry> to) {
        for (StockEntry e : from.values()) {
            if (e.market.equals(market)) {
                to.put(e.symbol, e);
            }
        }
    }

    private boolean fetch(String url, Map<String, StockEntry> into, boolean twse) {
        try (InputStream in = fetcher.open(url)) {
            int before = into.size();
            if (twse) {
                parseTwse(in, into);
            } else if (url.equals(TPEX_COMPANY_URL)) {
                parseTpexCompanies(in, into);
            } else {
                parseTpexEtfs(in, into);
            }
            return into.size() > before;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    // ---- 解析 ----

    static String cleanName(String raw) {
        String s = raw == null ? "" : raw.trim();
        while (s.endsWith("*")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        return s;
    }

    /** 證交所 STOCK_DAY_ALL：[{"Code":"2330","Name":"台積電",…}]（含 ETF）。 */
    static void parseTwse(InputStream in, Map<String, StockEntry> out) throws IOException {
        readObjects(in, "Code", "Name", (code, name) -> {
            if (CODE.matcher(code).matches() && !cleanName(name).isEmpty()) {
                out.put(code + ".TW", new StockEntry(code + ".TW", cleanName(name), LISTED));
            }
        });
    }

    /** 櫃買中心公司基本資料：[{"SecuritiesCompanyCode":"6488","CompanyAbbreviation":"環球晶",…}]。 */
    static void parseTpexCompanies(InputStream in, Map<String, StockEntry> out) throws IOException {
        readObjects(in, "SecuritiesCompanyCode", "CompanyAbbreviation", (code, name) -> {
            if (CODE.matcher(code).matches() && !cleanName(name).isEmpty()) {
                out.put(code + ".TWO", new StockEntry(code + ".TWO", cleanName(name), OTC));
            }
        });
    }

    /** 櫃買中心每日收盤行情：只取 ETF（00 開頭）。 */
    static void parseTpexEtfs(InputStream in, Map<String, StockEntry> out) throws IOException {
        readObjects(in, "SecuritiesCompanyCode", "CompanyName", (code, name) -> {
            if (OTC_ETF.matcher(code).matches() && !cleanName(name).isEmpty()) {
                out.put(code + ".TWO", new StockEntry(code + ".TWO", cleanName(name), OTC));
            }
        });
    }

    private interface Pair {
        void accept(String a, String b);
    }

    private static void readObjects(InputStream in, String codeKey, String nameKey, Pair sink) throws IOException {
        try (JsonReader r = new JsonReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            r.beginArray();
            while (r.hasNext()) {
                if (r.peek() != JsonToken.BEGIN_OBJECT) {
                    r.skipValue();
                    continue;
                }
                String code = null;
                String name = null;
                r.beginObject();
                while (r.hasNext()) {
                    String key = r.nextName();
                    if ((key.equals(codeKey) || key.equals(nameKey)) && r.peek() == JsonToken.STRING) {
                        String v = r.nextString();
                        if (key.equals(codeKey)) {
                            code = v.trim().toUpperCase(Locale.ROOT);
                        } else {
                            name = v;
                        }
                    } else {
                        r.skipValue();
                    }
                }
                r.endObject();
                if (code != null && name != null) {
                    sink.accept(code, name);
                }
            }
            r.endArray();
        }
    }

    // ---- 快取檔 ----

    /** 第一行 {@code #v1<TAB>抓取時間（秒）}，之後每行 {@code 代號<TAB>名稱<TAB>市場}。回傳抓取時間。 */
    static long readTsv(InputStream in, Map<String, StockEntry> out) throws IOException {
        long ts = 0;
        BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            if (line.startsWith("#")) {
                String[] h = line.split("\t");
                if (h.length >= 2) {
                    try {
                        ts = Long.parseLong(h[1].trim());
                    } catch (NumberFormatException ignored) {
                        ts = 0;
                    }
                }
                continue;
            }
            String[] p = line.split("\t");
            if (p.length >= 3 && !p[0].isEmpty() && !p[1].isEmpty()) {
                out.put(p[0], new StockEntry(p[0], p[1], p[2]));
            }
        }
        return ts;
    }

    private void save(Map<String, StockEntry> m, long ts) {
        if (cacheFile == null) {
            return;
        }
        try {
            Path dir = cacheFile.toAbsolutePath().getParent();
            if (dir != null) {
                Files.createDirectories(dir);
            }
            Path tmp = cacheFile.resolveSibling(cacheFile.getFileName() + ".tmp");
            Files.write(tmp, toTsv(m, ts).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // 寫不進去就只在記憶體裡用，下次再抓
        }
    }

    static String toTsv(Map<String, StockEntry> m, long ts) {
        StringBuilder sb = new StringBuilder("#v1\t").append(ts).append('\n');
        for (StockEntry e : m.values()) {
            sb.append(e.symbol).append('\t').append(e.name).append('\t').append(e.market).append('\n');
        }
        return sb.toString();
    }

    // ---- 查詢（只用記憶體） ----

    /** 中文簡稱（台積電）；名單沒載入或查無回 null。 */
    public String nameOf(String symbol) {
        StockEntry e = bySymbol.get(symbol);
        return e == null ? null : e.name;
    }

    public int size() {
        return bySymbol.size();
    }

    static String norm(String s) {
        return s.trim().toLowerCase(Locale.ROOT).replace('臺', '台').replace(" ", "");
    }

    /** 依代號開頭或名稱包含比對；代號完全相符、名稱完全相符、開頭相符排前面。 */
    public List<StockEntry> search(String query, int limit) {
        String q = norm(query == null ? "" : query);
        if (q.isEmpty()) {
            return new ArrayList<>();
        }
        List<StockEntry> exact = new ArrayList<>();
        List<StockEntry> prefix = new ArrayList<>();
        List<StockEntry> contains = new ArrayList<>();
        for (StockEntry e : bySymbol.values()) {
            String code = e.code().toLowerCase(Locale.ROOT);
            String name = norm(e.name);
            if (code.equals(q) || name.equals(q)) {
                exact.add(e);
            } else if (code.startsWith(q) || name.startsWith(q)) {
                prefix.add(e);
            } else if (q.length() >= 1 && name.contains(q) && !isAscii(q)) {
                contains.add(e);
            } else if (isAscii(q) && q.length() >= 2 && name.contains(q)) {
                contains.add(e);
            }
        }
        List<StockEntry> out = new ArrayList<>(exact);
        out.addAll(prefix);
        out.addAll(contains);
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }
}
