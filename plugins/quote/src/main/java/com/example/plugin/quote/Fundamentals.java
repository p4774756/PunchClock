package com.example.plugin.quote;

/**
 * 基本面、股息與籌碼（#1690）。數字讀不到一律是 NaN、文字是空字串；畫面顯示「—」。
 * 不同來源各填自己知道的欄位，再用 {@link #merge} 合併（後者有值才覆蓋）。
 */
final class Fundamentals {

    static final Fundamentals EMPTY = new Fundamentals();

    double marketCap = Double.NaN;
    String currency = "";
    double pe = Double.NaN;
    double eps = Double.NaN;
    double pb = Double.NaN;
    /** ROE，百分比（41.86 代表 41.86%）。 */
    double roe = Double.NaN;
    /** 殖利率，百分比。 */
    double dividendYield = Double.NaN;
    double dividendPerShare = Double.NaN;
    /** 除息日（yyyy/MM/dd）。 */
    String exDividendDate = "";
    /** 月營收年增率，百分比。 */
    double revenueYoY = Double.NaN;
    /** 營收月份（yyyy/MM）。 */
    String revenueMonth = "";
    /** 三大法人合計買賣超（股）；NaN 為無資料。 */
    double institutionalNet = Double.NaN;
    /** 法人資料日期（yyyy/MM/dd）。 */
    String institutionalDate = "";
    /** 估值資料日期（yyyy/MM/dd，證交所／櫃買）。 */
    String valuationDate = "";

    Fundamentals() {
    }

    Fundamentals copy() {
        return new Fundamentals().merge(this);
    }

    /** 把 o 有值的欄位蓋過來；回傳自己。 */
    Fundamentals merge(Fundamentals o) {
        if (o == null) {
            return this;
        }
        marketCap = pick(marketCap, o.marketCap);
        currency = pick(currency, o.currency);
        pe = pick(pe, o.pe);
        eps = pick(eps, o.eps);
        pb = pick(pb, o.pb);
        roe = pick(roe, o.roe);
        dividendYield = pick(dividendYield, o.dividendYield);
        dividendPerShare = pick(dividendPerShare, o.dividendPerShare);
        exDividendDate = pick(exDividendDate, o.exDividendDate);
        revenueYoY = pick(revenueYoY, o.revenueYoY);
        revenueMonth = pick(revenueMonth, o.revenueMonth);
        institutionalNet = pick(institutionalNet, o.institutionalNet);
        institutionalDate = pick(institutionalDate, o.institutionalDate);
        valuationDate = pick(valuationDate, o.valuationDate);
        return this;
    }

    boolean isEmpty() {
        return Double.isNaN(marketCap) && Double.isNaN(pe) && Double.isNaN(eps) && Double.isNaN(pb) && Double.isNaN(roe)
                && Double.isNaN(dividendYield) && Double.isNaN(dividendPerShare) && exDividendDate.isEmpty()
                && Double.isNaN(revenueYoY) && Double.isNaN(institutionalNet);
    }

    private static double pick(double mine, double theirs) {
        return Double.isNaN(theirs) || Double.isInfinite(theirs) ? mine : theirs;
    }

    private static String pick(String mine, String theirs) {
        return theirs == null || theirs.isEmpty() ? mine : theirs;
    }

    /** 文字轉數字：去掉千分位與 %，「-」「--」「N/A」空白等都回 NaN。 */
    static double parseNumber(String s) {
        if (s == null) {
            return Double.NaN;
        }
        String t = s.trim().replace(",", "").replace("%", "").replace("+", "");
        if (t.isEmpty() || t.equals("-") || t.equals("--") || t.equalsIgnoreCase("N/A") || t.equalsIgnoreCase("NaN")) {
            return Double.NaN;
        }
        try {
            double v = Double.parseDouble(t);
            return Double.isInfinite(v) ? Double.NaN : v;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
