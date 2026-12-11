package com.example.plugin.quote;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1690：均線、52 週、公開資料與 Yahoo 基本面解析、格式化與失敗降級；離線。 */
public class Issue1690IndicatorsTest {

    private static List<Candle> closes(double... c) {
        List<Candle> out = new ArrayList<>();
        for (int i = 0; i < c.length; i++) {
            out.add(new Candle(1_700_000_000L + i * 86400L, c[i], c[i] + 1, c[i] - 1, c[i], 1000 + i));
        }
        return out;
    }

    @Test
    public void movingAverageMath() {
        double[] ma = Indicators.movingAverage(closes(1, 2, 3, 4, 5, 6), 5);
        assertTrue(Double.isNaN(ma[0]) && Double.isNaN(ma[3]));
        assertEquals(3.0, ma[4], 1e-9);
        assertEquals(4.0, ma[5], 1e-9);
        assertEquals(4.0, Indicators.lastMovingAverage(closes(1, 2, 3, 4, 5, 6), 5), 1e-9);
        assertTrue(Double.isNaN(Indicators.lastMovingAverage(closes(1, 2, 3), 5)));
        assertTrue(Double.isNaN(Indicators.lastMovingAverage(new ArrayList<>(), 5)));
        assertEquals(0, Indicators.movingAverage(null, 5).length);
        assertTrue(Double.isNaN(Indicators.movingAverage(closes(1, 2), 0)[1]));
    }

    @Test
    public void chartMetaAndFallbacks() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("tsmc-1d-1y.json"));
        assertEquals(2590.0, d.high52, 1e-9);
        assertEquals(1415.0, d.low52, 1e-9);
        assertFalse(Double.isNaN(d.dayHigh));
        assertTrue(d.dayVolume > 0);
        double pos = Indicators.position52(d);
        assertTrue(pos > 0 && pos < 100);
        double ma60 = Indicators.lastMovingAverage(d.candles, 60);
        assertFalse(Double.isNaN(ma60));
        // 舊資料沒有 meta：52 週用一年日 K 算（aapl-1d-1y），太短的資料不硬算
        ChartData old = ChartData.parse(Fixtures.read("aapl-1d-1y.json"));
        ChartData noMeta = new ChartData(old.symbol, old.name, old.currency, old.price, old.previousClose, old.marketTime,
                old.gmtOffset, old.regularStart, old.regularEnd, old.candles);
        double[] r = Indicators.range52(noMeta);
        assertFalse(Double.isNaN(r[0]));
        assertTrue(r[0] >= r[1]);
        ChartData shortData = ChartData.parse(Fixtures.read("tw-5d.json"));
        ChartData shortNoMeta = new ChartData(shortData.symbol, "", "TWD", shortData.price, Double.NaN, shortData.marketTime,
                shortData.gmtOffset, 0, 0, shortData.candles);
        assertTrue(Double.isNaN(Indicators.range52(shortNoMeta)[0]));
        assertTrue(Double.isNaN(Indicators.position52(shortNoMeta)));
        assertTrue(Double.isNaN(Indicators.position52(null)));
        assertEquals(-1, Indicators.dayVolume(null));
        // 今日高低：沒有 meta 時用資料當天那根
        double[] day = Indicators.dayRange(shortNoMeta);
        Candle last = shortData.candles.get(shortData.candles.size() - 1);
        assertEquals(last.high, day[0], 1e-9);
    }

    @Test
    public void realtimeOverlayKeepsExtras() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("tsmc-1d-1y.json"));
        TwseRealtime.Quote q = new TwseRealtime.Quote(2620, d.marketTime + 60, d.previousClose, 2010, 3300, 2000, 12345L,
                Candles.localDate(d.marketTime, d.gmtOffset));
        ChartData o = RealtimeQuoteSource.overlay(d, q);
        assertEquals(3300, o.dayHigh, 1e-9);
        assertEquals(3300, o.high52, 1e-9);
        assertEquals(d.low52, o.low52, 1e-9);
    }

    @Test
    public void twseAndTpexOpenDataParse() throws Exception {
        Map<String, Fundamentals> v = TwOpenData.parseTwseValuation(Fixtures.read("twse-bwibbu.json"));
        Fundamentals tsmc = v.get("2330");
        assertEquals(21.48, tsmc.pe, 1e-9);
        assertEquals(1.04, tsmc.dividendYield, 1e-9);
        assertEquals(7.82, tsmc.pb, 1e-9);
        assertEquals("2026/12/10", tsmc.valuationDate);
        Map<String, Fundamentals> otc = TwOpenData.parseTpexValuation(Fixtures.read("tpex-peratio.json"));
        assertTrue(otc.containsKey("6488"));
        Map<String, Fundamentals> rev = TwOpenData.parseRevenue(Fixtures.read("twse-revenue.json"));
        assertEquals("2026/10", rev.get("2330").revenueMonth);
        assertFalse(Double.isNaN(rev.get("2330").revenueYoY));
        assertTrue(TwOpenData.parseRevenue(Fixtures.read("tpex-revenue.json")).containsKey("6488"));
        Map<String, Fundamentals> t86 = TwOpenData.parseTwseInstitutional(Fixtures.read("twse-t86.json"));
        assertEquals(-5_577_645, t86.get("2317").institutionalNet, 1e-6);
        assertEquals("2026/12/10", t86.get("2330").institutionalDate);
        Map<String, Fundamentals> tp = TwOpenData.parseTpexInstitutional(Fixtures.read("tpex-3insti.json"));
        assertFalse(Double.isNaN(tp.get("6488").institutionalNet));
        // 壞資料、空資料、停止交易的「-」都不丟例外
        assertTrue(TwOpenData.parseTwseValuation("not json").isEmpty());
        assertTrue(TwOpenData.parseTwseInstitutional("{\"stat\":\"很抱歉，沒有符合條件的資料!\"}").isEmpty());
        assertTrue(TwOpenData.parseTwseInstitutional(null).isEmpty());
        Fundamentals neg = TwOpenData.parseTwseValuation(
                "[{\"Code\":\"9999\",\"PEratio\":\"-\",\"DividendYield\":\"\",\"PBratio\":\"N/A\",\"Date\":\"x\"}]").get("9999");
        assertTrue(Double.isNaN(neg.pe) && Double.isNaN(neg.dividendYield) && Double.isNaN(neg.pb));
        assertEquals("", neg.valuationDate);
        assertEquals("2026/12/10", TwOpenData.rocDate("1151210"));
        assertEquals("2011/01/05", TwOpenData.rocDate("1000105"));
        assertEquals("", TwOpenData.rocDate(null));
        assertEquals("2026/10", TwOpenData.rocMonth("11510"));
        assertEquals("2026/12/10", TwOpenData.westernDate("20261210"));
        assertTrue(Double.isNaN(Fundamentals.parseNumber("--")));
        assertEquals(1234.5, Fundamentals.parseNumber("1,234.5"), 1e-9);
    }

    static TwStockDirectory.Fetcher fixtureFetcher(AtomicInteger calls, boolean fail) {
        Map<String, String> files = new HashMap<>();
        files.put(TwOpenData.TWSE_VALUATION, "twse-bwibbu.json");
        files.put(TwOpenData.TPEX_VALUATION, "tpex-peratio.json");
        files.put(TwOpenData.TWSE_REVENUE, "twse-revenue.json");
        files.put(TwOpenData.TPEX_REVENUE, "tpex-revenue.json");
        files.put(TwOpenData.TWSE_INSTITUTIONAL, "twse-t86.json");
        files.put(TwOpenData.TPEX_INSTITUTIONAL, "tpex-3insti.json");
        return url -> {
            calls.incrementAndGet();
            if (fail) {
                throw new java.net.ConnectException("offline");
            }
            return new ByteArrayInputStream(Fixtures.read(files.get(url)).getBytes(StandardCharsets.UTF_8));
        };
    }

    @Test
    public void openDataFetchCachesAndDegrades() {
        AtomicInteger calls = new AtomicInteger();
        AtomicLong now = new AtomicLong(1_000_000);
        TwOpenData data = new TwOpenData(fixtureFetcher(calls, false), now::get);
        Fundamentals f = data.fetch("2330.TW");
        assertEquals(21.48, f.pe, 1e-9);
        assertFalse(Double.isNaN(f.revenueYoY));
        assertFalse(Double.isNaN(f.institutionalNet));
        assertEquals(3, calls.get());
        data.fetch("2317.TW");
        assertEquals("快取內不重抓", 3, calls.get());
        Fundamentals o = data.fetch("6488.TWO");
        assertFalse(Double.isNaN(o.pe));
        assertEquals(6, calls.get());
        assertTrue(data.fetch("AAPL").isEmpty());
        assertTrue(data.fetch("^TWII").isEmpty());

        AtomicInteger failCalls = new AtomicInteger();
        TwOpenData down = new TwOpenData(fixtureFetcher(failCalls, true), now::get);
        assertTrue(down.fetch("2330.TW").isEmpty());
        down.fetch("2330.TW");
        assertEquals("失敗後 10 分鐘內不重試", 3, failCalls.get());
        now.addAndGet(TwOpenData.RETRY_SEC + 1);
        down.fetch("2330.TW");
        assertEquals(6, failCalls.get());
    }

    @Test
    public void yahooSummaryParse() throws Exception {
        Fundamentals a = YahooFundamentals.parse(Fixtures.read("yahoo-summary-aapl.json"));
        assertEquals("USD", a.currency);
        assertTrue(a.marketCap > 1e12);
        assertEquals(38.23, a.pe, 0.01);
        assertEquals(8.93, a.eps, 1e-9);
        assertEquals(44.27, a.pb, 0.01);
        assertEquals(142.26, a.roe, 0.01);
        assertEquals(0.31, a.dividendYield, 1e-6);
        assertEquals(1.08, a.dividendPerShare, 1e-9);
        assertEquals("2026/11/12", a.exDividendDate);
        // 失敗、空結果、空物件：全部 NaN／空字串，不丟例外
        assertTrue(YahooFundamentals.parse("garbage").isEmpty());
        assertTrue(YahooFundamentals.parse(null).isEmpty());
        assertTrue(YahooFundamentals.parse("{\"quoteSummary\":{\"result\":[],\"error\":null}}").isEmpty());
        Fundamentals partial = YahooFundamentals.parse(
                "{\"quoteSummary\":{\"result\":[{\"summaryDetail\":{\"marketCap\":{},\"trailingPE\":{\"raw\":12.5}}}]}}");
        assertEquals(12.5, partial.pe, 1e-9);
        assertTrue(Double.isNaN(partial.marketCap));
        assertEquals("", partial.exDividendDate);
        // 指數不連網直接回空
        assertTrue(new YahooFundamentals().fetch("^TWII").isEmpty());
    }

    @Test
    public void defaultFundamentalsMergesTaiwanOverYahooAndSurvivesFailures() throws Exception {
        Fundamentals yahoo = YahooFundamentals.parse(Fixtures.read("yahoo-summary-2330.json"));
        AtomicInteger yCalls = new AtomicInteger();
        FundamentalsSource y = s -> {
            yCalls.incrementAndGet();
            return yahoo.copy();
        };
        AtomicLong now = new AtomicLong(1_000_000);
        TwOpenData tw = new TwOpenData(fixtureFetcher(new AtomicInteger(), false), now::get);
        DefaultFundamentals df = new DefaultFundamentals(y, tw, now::get);
        Fundamentals f = df.fetch("2330.TW");
        assertEquals("證交所本益比蓋過 Yahoo", 21.48, f.pe, 1e-9);
        assertEquals(1.04, f.dividendYield, 1e-9);
        assertEquals(97.01, f.eps, 1e-9);
        assertTrue(f.marketCap > 1e13);
        df.fetch("2330.TW");
        assertEquals("30 分鐘內用快取", 1, yCalls.get());
        assertTrue(df.fetch("^TWII").isEmpty());

        FundamentalsSource boom = s -> {
            throw new IOException("boom");
        };
        DefaultFundamentals broken = new DefaultFundamentals(boom, tw, now::get);
        Fundamentals g = broken.fetch("2317.TW");
        assertEquals(12.89, g.pe, 1e-9);
        assertTrue(Double.isNaN(g.eps));
        DefaultFundamentals allDown = new DefaultFundamentals(boom, s -> null, now::get);
        assertTrue(allDown.fetch("AAPL").isEmpty());
    }

    @Test
    public void formattingNeverShowsNullOrNaN() {
        assertEquals("—", MetricText.ratio(Double.NaN));
        assertEquals("20.72 倍", MetricText.ratio(20.719));
        assertEquals("1.13%", MetricText.percent(1.13));
        assertEquals("+17.83%", MetricText.signedPercent(17.828));
        assertEquals("-2.99%", MetricText.signedPercent(-2.99));
        assertEquals("52.12 兆 台幣", MetricText.money(52_124_054_454_272.0, "TWD"));
        assertEquals("3,950 億 日圓", MetricText.money(395_000_000_000.0, "JPY"));
        assertEquals("—", MetricText.money(Double.NaN, "USD"));
        assertEquals("97.01 台幣", MetricText.perShare(97.01, "TWD"));
        assertEquals("25,627 張", MetricText.volume(25_626_528L, "2330.TW"));
        assertEquals("3,843 萬股", MetricText.volume(38_426_045L, "AAPL"));
        assertEquals("—", MetricText.volume(0, "^TWII"));
        assertEquals("買超 21,686 張", MetricText.institutional(21_686_258));
        assertEquals("賣超 5,578 張", MetricText.institutional(-5_577_645));
        assertEquals("持平（0 張）", MetricText.institutional(120));
        assertEquals("—", MetricText.institutional(Double.NaN));
        assertEquals("—", MetricText.text(null));
        assertEquals("2,030.00／2,000.00", MetricText.priceRange(2030, 2000, "TWD"));
        assertEquals("—", MetricText.priceRange(Double.NaN, Double.NaN, "TWD"));
        assertEquals("目前接近一年高點。", MetricText.positionHint(85));
        assertEquals("目前接近一年低點。", MetricText.positionHint(10));
        assertEquals("", MetricText.positionHint(Double.NaN));
        assertEquals("現價在均線之上 10.00%。", MetricText.maHint(110, 100));
        assertEquals("", MetricText.maHint(Double.NaN, 100));
        assertTrue(MetricText.alignmentHint(3, 2, 1).contains("多頭排列"));
        assertTrue(MetricText.alignmentHint(1, 2, 3).contains("空頭排列"));
        assertEquals("", MetricText.alignmentHint(1, Double.NaN, 3));
    }
}
