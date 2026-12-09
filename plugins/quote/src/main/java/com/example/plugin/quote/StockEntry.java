package com.example.plugin.quote;

import java.util.Objects;

/** 名稱查詢的一筆候選（#1556）：Yahoo 代號、顯示用代號、名稱、市場。 */
public final class StockEntry {

    /** Yahoo 代號，例如 2327.TW、6488.TWO、AAPL。 */
    public final String symbol;
    /** 名稱：台股為中文簡稱（國巨），美股為英文名稱。 */
    public final String name;
    /** 市場：上市、上櫃，或美股交易所（NASDAQ）。 */
    public final String market;

    public StockEntry(String symbol, String name, String market) {
        this.symbol = Objects.requireNonNull(symbol);
        this.name = name == null ? "" : name;
        this.market = market == null ? "" : market;
    }

    /** 下拉清單用的代號（台股去掉後綴）。 */
    public String code() {
        return Symbols.display(symbol);
    }

    /** 單行文字，例如「國巨 2327 上市」。 */
    public String label() {
        return (name.isEmpty() ? "" : name + "  ") + code() + (market.isEmpty() ? "" : "  " + market);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof StockEntry && ((StockEntry) o).symbol.equals(symbol);
    }

    @Override
    public int hashCode() {
        return symbol.hashCode();
    }

    @Override
    public String toString() {
        return label();
    }
}
