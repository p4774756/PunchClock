package com.example.plugin.quote;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 實際使用的名稱查詢（#1556）：台股用本機名單（證交所＋櫃買），常用大盤指數用內建中文對照（#1688），美股用 Yahoo search。 */
public final class DefaultNameSearch implements NameSearch {

    static final String BUNDLED = "/quote/tw-names.tsv";
    private static final int LIMIT = 8;

    private final TwStockDirectory directory;
    private final YahooSearch yahoo;

    public DefaultNameSearch() {
        this(legacyCacheFile());
    }

    /** 台股名單快取放在 {@code cacheFile}（外掛 API v5 起是外掛自己的資料夾，#1581）。 */
    public DefaultNameSearch(Path cacheFile) {
        this(new TwStockDirectory(cacheFile, DefaultNameSearch::httpFetch,
                () -> System.currentTimeMillis() / 1000L,
                () -> DefaultNameSearch.class.getResourceAsStream(BUNDLED)), new YahooSearch());
    }

    DefaultNameSearch(TwStockDirectory directory, YahooSearch yahoo) {
        this.directory = directory;
        this.yahoo = yahoo;
    }

    /** 新位置的快取檔名（在外掛資料夾裡）。 */
    static final String CACHE_FILE = "tw-names.tsv";

    /** 舊版（1.1.x）放快取的位置；新版第一次啟動複製過去，這個檔保留不刪。 */
    static Path legacyCacheFile() {
        return Paths.get(System.getProperty("user.home", "."), ".punchclock", "quote-tw-names.tsv");
    }

    /** 外掛資料夾裡的快取；舊位置有檔而新位置沒有時先複製一份（失敗就重新下載，不影響使用）。 */
    static Path adoptCache(Path dataDir, Path legacy) {
        Path target = dataDir.resolve(CACHE_FILE);
        try {
            com.example.plugin.PluginFiles.adoptLegacy(legacy, target);
        } catch (IOException ignored) {
            // 快取而已：搬不過去就等下次重新下載
        }
        return target;
    }

    private static InputStream httpFetch(String url) throws IOException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .proxy(java.net.ProxySelector.getDefault() == null ? HttpClient.Builder.NO_PROXY : java.net.ProxySelector.getDefault())
                .build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("Accept", "application/json").GET().build();
        try {
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                res.body().close();
                throw new IOException("HTTP " + res.statusCode());
            }
            return res.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("已中斷");
        }
    }

    @Override
    public List<StockEntry> local(String query) {
        directory.load();
        return merge(MarketIndices.search(query, LIMIT), directory.search(query, LIMIT), LIMIT);
    }

    /** 大盤指數（#1688）排在台股個股前面，同代號不重複，最多 limit 筆。 */
    static List<StockEntry> merge(List<StockEntry> indices, List<StockEntry> stocks, int limit) {
        List<StockEntry> out = new ArrayList<>();
        for (List<StockEntry> l : java.util.Arrays.asList(indices, stocks)) {
            for (StockEntry e : l) {
                if (out.size() < limit && !out.contains(e)) {
                    out.add(e);
                }
            }
        }
        return out;
    }

    @Override
    public boolean needsRemote(String query) {
        if (query == null) {
            return false;
        }
        String q = query.trim();
        boolean letter = false;
        for (int i = 0; i < q.length(); i++) {
            char c = q.charAt(i);
            if (c > 127) {
                return false;
            }
            letter |= Character.isLetter(c);
        }
        return letter && q.length() >= 2;
    }

    @Override
    public List<StockEntry> remote(String query) throws IOException {
        return filterRemote(yahoo.search(query.trim()), directory);
    }

    /**
     * 台股改用本機名單的中文簡稱（名單裡沒有的不列）；日股（.T）、韓股（.KS／.KQ）照列（#1677）；其他國家的掛牌（AAPL.TO、TSMC.BA…）不列。
     */
    static List<StockEntry> filterRemote(List<StockEntry> found, TwStockDirectory directory) {
        List<StockEntry> out = new ArrayList<>();
        for (StockEntry e : found) {
            String sym = e.symbol.toUpperCase(Locale.ROOT);
            if (sym.endsWith(".TW") || sym.endsWith(".TWO")) {
                String zh = directory.nameOf(e.symbol);
                if (zh != null) {
                    out.add(new StockEntry(e.symbol, zh, sym.endsWith(".TWO") ? TwStockDirectory.OTC : TwStockDirectory.LISTED));
                }
            } else if (Symbols.isCrypto(sym)) {
                out.add(e); // 加密貨幣 BTC-USD 等（帶減號，但不是其他國家的掛牌）
            } else if (Symbols.isJapanOrKorea(sym) || (sym.indexOf('.') < 0 && sym.indexOf('=') < 0)) {
                out.add(e);
            }
        }
        return out;
    }

    @Override
    public String nameOf(String symbol) {
        String index = MarketIndices.nameOf(symbol);
        return index != null ? index : directory.nameOf(symbol);
    }

    @Override
    public boolean warmUp() {
        directory.load();
        return directory.refreshIfStale();
    }
}
