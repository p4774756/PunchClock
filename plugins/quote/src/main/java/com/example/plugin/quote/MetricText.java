package com.example.plugin.quote;

import java.text.DecimalFormat;

/** 指標數值的顯示格式與白話說明（#1690）。讀不到一律顯示「—」，不會出現 null／NaN。 */
final class MetricText {

    static final String DASH = "—";

    private MetricText() {
    }

    /** 一個指標：名稱、一行白話說明（卡片上），與完整說明＋看盤注意點（滑鼠移上去）。 */
    static final class Metric {
        final String name;
        final String brief;
        final String detail;

        Metric(String name, String brief, String detail) {
            this.name = name;
            this.brief = brief;
            this.detail = detail;
        }
    }

    static final Metric DAY_RANGE = new Metric("今日最高／最低",
            "今天成交過的最高價與最低價，差距越大代表今天波動越大。",
            "盤中會隨成交更新；收盤後就是今天的最終高低點。跌破今日低點或突破今日高點，常被當成短線轉強或轉弱的訊號。");
    static final Metric VOLUME = new Metric("成交量",
            "今天成交了多少股，量越大代表越多人在買賣、越受關注。",
            "台股 1 張＝1,000 股。價漲量增通常比較健康；價漲量縮可能是追價力道不足，價跌量增則要留意賣壓。");
    static final Metric RANGE_52 = new Metric("52 週最高／最低",
            "近一年的最高價與最低價，用來看現在的價位在一年裡算高還是低。",
            "接近一年高點代表近期強勢，但追高風險也較大；接近一年低點可能便宜，也可能是基本面轉差，最好搭配營收與獲利一起看。");
    static final Metric POSITION_52 = new Metric("52 週位階",
            "0% 是一年最低、100% 是一年最高，數字越大代表越接近一年高點。",
            "位階＝（現價－52 週最低）÷（52 週最高－52 週最低）。80% 以上屬於相對高檔，20% 以下屬於相對低檔，只是位置參考，不代表會漲或會跌。");
    static final Metric MA5 = new Metric("MA5 週線",
            "最近 5 個交易日的平均收盤價，現價在它之上代表短線偏強。",
            "MA 是移動平均線。5 日約等於一週，反應最快，常用來看短線方向；在 K 線分頁可以勾選疊加在圖上。");
    static final Metric MA20 = new Metric("MA20 月線",
            "最近 20 個交易日的平均收盤價，約一個月，常被當成短中期多空分界。",
            "股價站上月線且月線往上，通常代表趨勢偏多；跌破月線要留意轉弱。均線是落後指標，盤整時容易來回穿越。");
    static final Metric MA60 = new Metric("MA60 季線",
            "最近 60 個交易日的平均收盤價，約一季，常被視為中期趨勢與法人成本。",
            "季線往上且股價在上方，中期趨勢偏多；跌破季線常被視為中期轉弱。MA5＞MA20＞MA60 稱為多頭排列。");
    static final Metric MARKET_CAP = new Metric("市值",
            "股價 × 發行股數，代表整家公司在市場上值多少錢。",
            "市值大的公司通常比較穩、波動較小；市值小的公司成長空間可能較大，但波動和風險也比較高。");
    static final Metric PE = new Metric("本益比（P/E）",
            "股價 ÷ EPS，越低通常越便宜，宜同產業比較。",
            "可以想成「用現在的價格買，要幾年的獲利才能回本」。成長股本益比通常較高，景氣循環股在獲利高峰時反而看起來很低；公司虧損時沒有本益比（顯示 —）。");
    static final Metric EPS = new Metric("每股盈餘（EPS）",
            "公司近四季每一股賺了多少錢，越高代表越會賺。",
            "EPS＝稅後淨利 ÷ 股數。要看趨勢：連續成長比單一年很高更有參考價值；負數代表虧損。");
    static final Metric PB = new Metric("股價淨值比（P/B）",
            "股價 ÷ 每股淨值，低於 1 代表股價比公司帳面價值還便宜。",
            "金融股、景氣循環股常用 P/B 判斷便宜或昂貴；科技股、品牌股因為無形資產多，P/B 通常比較高。");
    static final Metric ROE = new Metric("股東權益報酬率（ROE）",
            "公司用股東的錢一年賺多少，常見好公司在 15% 以上。",
            "ROE＝稅後淨利 ÷ 股東權益。長期穩定偏高代表公司賺錢效率好；若靠大量借錢撐高 ROE，風險也會變大。");
    static final Metric YIELD = new Metric("殖利率",
            "每年股利 ÷ 股價，存股族常看，越高代表每 100 元領回越多股利。",
            "殖利率高也可能是股價跌深造成，要看公司能不能穩定發股利；台股資料來自證交所／櫃買，其他市場來自 Yahoo。");
    static final Metric DIVIDEND = new Metric("每股現金股利",
            "近一年（或預估）每一股發多少現金股利。",
            "股利會在除息日從股價扣除，填息（股價漲回除息前）才算真正賺到。台股通常一年配一次到四次。");
    static final Metric EX_DIVIDEND = new Metric("除息日",
            "這天（含）以後才買進，就領不到這次的股利。",
            "想領股利要在除息日前一個交易日以前買進並持有。除息當天股價會扣掉股利金額，看起來像下跌是正常的。");
    static final Metric REVENUE = new Metric("月營收年增率（YoY）",
            "最新一個月營收和去年同月相比，正數代表成長。",
            "營收是最早公布的營運數字（每月 10 日前）。連續幾個月正成長通常是好訊號；單月大增大減可能是季節性或一次性因素。");
    static final Metric INSTITUTIONAL = new Metric("三大法人買賣超",
            "外資、投信、自營商當天合計買進減賣出，正數代表法人加碼。",
            "單日數字常受避險、權值調整影響，連續好幾天同一方向比較有參考價值。單位是張（1 張＝1,000 股）。");

    static final DecimalFormat RATIO = new DecimalFormat("#,##0.00");
    static final DecimalFormat PCT = new DecimalFormat("0.00");
    static final DecimalFormat SIGNED_PCT = new DecimalFormat("+0.00;-0.00");
    static final DecimalFormat WHOLE = new DecimalFormat("#,##0");

    static boolean missing(double v) {
        return Double.isNaN(v) || Double.isInfinite(v);
    }

    static String price(double v, String currency) {
        return missing(v) ? DASH : QuotePanel.priceText(v, currency);
    }

    static String priceRange(double hi, double lo, String currency) {
        if (missing(hi) && missing(lo)) {
            return DASH;
        }
        return price(hi, currency) + "／" + price(lo, currency);
    }

    static String ratio(double v) {
        return missing(v) ? DASH : RATIO.format(v) + " 倍";
    }

    static String percent(double v) {
        return missing(v) ? DASH : PCT.format(v) + "%";
    }

    static String signedPercent(double v) {
        if (missing(v)) {
            return DASH;
        }
        return Math.abs(v) < 0.005 ? "0.00%" : SIGNED_PCT.format(v) + "%";
    }

    static String currencyName(String c) {
        if (c == null) {
            return "";
        }
        switch (c) {
            case "TWD": return "台幣";
            case "USD": return "美元";
            case "JPY": return "日圓";
            case "KRW": return "韓元";
            case "HKD": return "港幣";
            case "CNY": return "人民幣";
            case "EUR": return "歐元";
            default: return c;
        }
    }

    /** 金額加單位：52.12 兆、3,950 億、1,234 萬，後面接幣別。 */
    static String money(double v, String currency) {
        if (missing(v) || v <= 0) {
            return DASH;
        }
        String unit;
        String num;
        if (v >= 1e12) {
            num = RATIO.format(v / 1e12);
            unit = " 兆";
        } else if (v >= 1e8) {
            num = WHOLE.format(v / 1e8);
            unit = " 億";
        } else if (v >= 1e4) {
            num = WHOLE.format(v / 1e4);
            unit = " 萬";
        } else {
            num = WHOLE.format(v);
            unit = "";
        }
        String cn = currencyName(currency);
        return num + unit + (cn.isEmpty() ? "" : " " + cn);
    }

    /** 每股金額：97.01 台幣。 */
    static String perShare(double v, String currency) {
        if (missing(v)) {
            return DASH;
        }
        String cn = currencyName(currency);
        return RATIO.format(v) + (cn.isEmpty() ? "" : " " + cn);
    }

    /** 成交量：台股換成張，其他市場用股（萬／億縮寫）；0 或讀不到顯示「—」。 */
    static String volume(long shares, String symbol) {
        if (shares <= 0) {
            return DASH;
        }
        if (Symbols.isTaiwan(symbol)) {
            return WHOLE.format(Math.round(shares / 1000.0)) + " 張";
        }
        return KLineChart.volumeText(shares) + "股";
    }

    /** 三大法人：股數換張，買超／賣超。 */
    static String institutional(double netShares) {
        if (missing(netShares)) {
            return DASH;
        }
        long lots = Math.round(netShares / 1000.0);
        if (lots == 0) {
            return "持平（0 張）";
        }
        return (lots > 0 ? "買超 " : "賣超 ") + WHOLE.format(Math.abs(lots)) + " 張";
    }

    static String text(String s) {
        return s == null || s.trim().isEmpty() ? DASH : s.trim();
    }

    /** 52 週位階的白話判讀。 */
    static String positionHint(double pct) {
        if (missing(pct)) {
            return "";
        }
        String zone = pct >= 80 ? "接近一年高點" : (pct <= 20 ? "接近一年低點" : "在一年區間的中段");
        return "目前" + zone + "。";
    }

    /** 現價和均線的關係。 */
    static String maHint(double price, double ma) {
        if (missing(price) || missing(ma) || ma <= 0) {
            return "";
        }
        double diff = (price - ma) / ma * 100.0;
        if (Math.abs(diff) < 0.05) {
            return "現價幾乎貼著均線。";
        }
        return "現價在均線" + (diff > 0 ? "之上 " : "之下 ") + PCT.format(Math.abs(diff)) + "%。";
    }

    /** 多頭／空頭排列的白話判讀；資料不足回空字串。 */
    static String alignmentHint(double ma5, double ma20, double ma60) {
        if (missing(ma5) || missing(ma20) || missing(ma60)) {
            return "";
        }
        if (ma5 > ma20 && ma20 > ma60) {
            return "目前 MA5＞MA20＞MA60，多頭排列。";
        }
        if (ma5 < ma20 && ma20 < ma60) {
            return "目前 MA5＜MA20＜MA60，空頭排列。";
        }
        return "均線糾結，方向還不明確。";
    }
}
