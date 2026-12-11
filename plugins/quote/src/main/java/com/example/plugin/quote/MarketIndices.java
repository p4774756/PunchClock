package com.example.plugin.quote;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 常用大盤指數（#1688）：Yahoo 代號、中文名稱與別名，離線即可搜尋。
 * 輸入「加權」、「費半」、「日經」、「KOSPI」這類中英文別名都找得到，清單也顯示中文名稱。
 */
final class MarketIndices {

    static final String MARKET = "指數";

    static final class Index {
        final String symbol;
        final String name;
        final List<String> aliases;

        Index(String symbol, String name, String... aliases) {
            this.symbol = symbol;
            this.name = name;
            this.aliases = Collections.unmodifiableList(Arrays.asList(aliases));
        }

        StockEntry entry() {
            return new StockEntry(symbol, name, MARKET);
        }
    }

    private static final Map<String, Index> BY_SYMBOL = new LinkedHashMap<>();

    static {
        add(new Index("^TWII", "台股加權指數", "加權", "加權指數", "大盤", "台股", "台股大盤", "台灣加權", "集中市場", "TAIEX", "TWII"));
        add(new Index("^TWOII", "台股櫃買指數", "櫃買", "櫃買指數", "櫃檯", "上櫃指數", "OTC", "TPEX", "TWOII"));
        add(new Index("^GSPC", "標普 500", "標普", "標普500", "標準普爾", "美股大盤", "S&P500", "S&P 500", "SP500", "SPX", "GSPC"));
        add(new Index("^IXIC", "那斯達克", "那指", "那斯達克指數", "納斯達克", "NASDAQ", "IXIC"));
        add(new Index("^DJI", "道瓊工業", "道瓊", "道瓊指數", "道瓊工業指數", "DOW", "DOWJONES", "DJI", "DJIA"));
        add(new Index("^SOX", "費城半導體", "費半", "費城半導體指數", "半導體指數", "SOX", "PHLX"));
        add(new Index("^N225", "日經 225", "日經", "日經225", "日經指數", "日股大盤", "日股", "NIKKEI", "N225"));
        add(new Index("^KS11", "韓國 KOSPI", "韓股大盤", "韓股", "韓國", "韓國綜合", "KOSPI", "KS11"));
        add(new Index("^KQ11", "韓國 KOSDAQ", "韓國櫃買", "KOSDAQ", "KQ11"));
        add(new Index("^HSI", "恒生指數", "恒生", "恆生", "恒指", "港股", "港股大盤", "香港", "HANGSENG", "HSI"));
        add(new Index("^VIX", "VIX 恐慌指數", "恐慌指數", "恐慌", "波動率指數", "VIX"));
    }

    private MarketIndices() {
    }

    private static void add(Index i) {
        BY_SYMBOL.put(i.symbol, i);
    }

    static List<Index> all() {
        return new ArrayList<>(BY_SYMBOL.values());
    }

    /** 中文名稱（例如 ^TWII → 台股加權指數）；不是內建的指數回 null。 */
    static String nameOf(String symbol) {
        if (symbol == null) {
            return null;
        }
        Index i = BY_SYMBOL.get(symbol.trim().toUpperCase(Locale.ROOT));
        return i == null ? null : i.name;
    }

    static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace('臺', '台').replace('恆', '恒')
                .replace("　", "").replace(" ", "");
    }

    /**
     * 依代號、中文名稱或別名比對：完全相符排前，再來是開頭相符、包含。
     * 英文只比對完全相符或開頭（至少 2 個字），避免「S」就跳出一堆；中文 1 個字也可以比對開頭或包含。
     */
    static List<StockEntry> search(String query, int limit) {
        String q = norm(query);
        if (q.startsWith("^")) {
            q = q.substring(1);
        }
        List<StockEntry> out = new ArrayList<>();
        if (q.isEmpty()) {
            return out;
        }
        boolean ascii = q.chars().allMatch(c -> c < 128);
        if (ascii && q.length() < 2) {
            return out;
        }
        List<StockEntry> exact = new ArrayList<>();
        List<StockEntry> prefix = new ArrayList<>();
        List<StockEntry> contains = new ArrayList<>();
        for (Index i : BY_SYMBOL.values()) {
            List<String> keys = new ArrayList<>();
            keys.add(norm(i.symbol.substring(1)));
            keys.add(norm(i.name));
            for (String a : i.aliases) {
                keys.add(norm(a));
            }
            int best = 3;
            for (String k : keys) {
                if (k.equals(q)) {
                    best = 0;
                } else if (k.startsWith(q)) {
                    best = Math.min(best, 1);
                } else if (!ascii && k.contains(q)) {
                    best = Math.min(best, 2);
                }
            }
            if (best == 0) {
                exact.add(i.entry());
            } else if (best == 1) {
                prefix.add(i.entry());
            } else if (best == 2) {
                contains.add(i.entry());
            }
        }
        out.addAll(exact);
        out.addAll(prefix);
        out.addAll(contains);
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }
}
