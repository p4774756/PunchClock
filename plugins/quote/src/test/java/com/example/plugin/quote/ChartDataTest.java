package com.example.plugin.quote;

import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Yahoo chart 回應解析（固定 JSON，不連網）。 */
public class ChartDataTest {

    @Test
    public void parsesTaiwanQuote() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("tw-5d.json"));
        assertEquals("2330.TW", d.symbol);
        assertEquals("TAIWAN SEMICONDUCTOR MANUFACTUR", d.name);
        assertEquals("TWD", d.currency);
        assertEquals(2130.0, d.price, 1e-9);
        // 前一交易日收盤 2140（不是 5 天前的 chartPreviousClose 2310）
        assertEquals(2140.0, d.previousClose, 1e-9);
        assertEquals(-10.0, d.change(), 1e-9);
        assertEquals(-0.467, d.changePercent(), 0.001);
        assertEquals(28800, d.gmtOffset);
        assertEquals(5, d.candles.size());
        Candle last = d.candles.get(4);
        assertEquals(2125.0, last.open, 1e-9);
        assertEquals(2150.0, last.high, 1e-9);
        assertEquals(2105.0, last.low, 1e-9);
        assertEquals(2130.0, last.close, 1e-9);
        assertEquals(38474708L, last.volume);
        assertTrue(d.isOpen(d.regularStart + 60));
        assertFalse(d.isOpen(d.regularEnd + 1));
    }

    @Test
    public void parsesUsAndOtc() throws Exception {
        ChartData us = ChartData.parse(Fixtures.read("aapl-5d.json"));
        assertEquals("AAPL", us.symbol);
        assertEquals("USD", us.currency);
        assertEquals(-18000, us.gmtOffset);
        assertFalse(Double.isNaN(us.change()));
        ChartData otc = ChartData.parse(Fixtures.read("6488two.json"));
        assertEquals("6488.TWO", otc.symbol);
        assertEquals(541.0, otc.price, 1e-9);
    }

    @Test
    public void notFoundAndGarbage() {
        try {
            ChartData.parse(Fixtures.read("bad.json"));
            fail();
        } catch (ChartData.NotFoundException expected) {
            // ok
        } catch (IOException e) {
            fail(e.toString());
        }
        for (String bad : new String[] {"", "{}", "not json", "{\"chart\":{\"result\":[],\"error\":null}}"}) {
            try {
                ChartData.parse(bad);
                fail(bad);
            } catch (IOException expected) {
                // ok
            }
        }
        try {
            ChartData.parse("{\"chart\":{\"result\":null,\"error\":{\"code\":\"Too Many Requests\"}}}");
            fail();
        } catch (ChartData.NotFoundException nf) {
            fail("限流不該當成查無代號");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Too Many Requests"));
        }
    }

    @Test
    public void skipsNullBars() throws Exception {
        String json = "{\"chart\":{\"result\":[{\"meta\":{\"symbol\":\"X\",\"regularMarketPrice\":11,\"gmtoffset\":0,"
                + "\"regularMarketTime\":172800},\"timestamp\":[0,86400,172800],\"indicators\":{\"quote\":[{"
                + "\"open\":[10,null,11],\"high\":[12,null,12],\"low\":[9,null,10],\"close\":[10,null,11],"
                + "\"volume\":[100,null,200]}]}}],\"error\":null}}";
        ChartData d = ChartData.parse(json);
        assertEquals(2, d.candles.size());
        assertEquals(10.0, d.previousClose, 1e-9);
        assertEquals(10.0, d.changePercent(), 1e-9);
    }

    @Test
    public void weeklyAndMonthlyAggregation() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("tw-1d-3mo.json"));
        List<Candle> daily = d.candles;
        List<Candle> weekly = Candles.aggregate(daily, Candles.Period.WEEK, d.gmtOffset);
        List<Candle> monthly = Candles.aggregate(daily, Candles.Period.MONTH, d.gmtOffset);
        assertTrue(weekly.size() >= 12 && weekly.size() <= 15);
        assertTrue(monthly.size() >= 3 && monthly.size() <= 4);
        long vol = 0;
        for (Candle c : daily) {
            vol += c.volume;
        }
        long wv = 0;
        for (Candle c : weekly) {
            wv += c.volume;
        }
        assertEquals(vol, wv);
        // 每根週 K：開＝當週第一天開、收＝最後一天收、高低為極值
        Candle w0 = weekly.get(0);
        long bucket = Candles.bucket(w0.time, Candles.Period.WEEK, d.gmtOffset);
        double hi = -1;
        double lo = Double.MAX_VALUE;
        Candle lastOfWeek = null;
        for (Candle c : daily) {
            if (Candles.bucket(c.time, Candles.Period.WEEK, d.gmtOffset) == bucket) {
                hi = Math.max(hi, c.high);
                lo = Math.min(lo, c.low);
                lastOfWeek = c;
            }
        }
        assertEquals(daily.get(0).open, w0.open, 1e-9);
        assertEquals(hi, w0.high, 1e-9);
        assertEquals(lo, w0.low, 1e-9);
        assertEquals(lastOfWeek.close, w0.close, 1e-9);
        assertEquals(daily.get(daily.size() - 1).close, monthly.get(monthly.size() - 1).close, 1e-9);
        assertEquals(daily.size(), Candles.aggregate(daily, Candles.Period.DAY, d.gmtOffset).size());
    }

    @Test
    public void weekBucketsUseExchangeLocalDate() {
        // 2026-12-07（一）00:30 台北 = 2026-12-06 16:30 UTC：用台北時間要算進 12/7 那週
        long t = java.time.OffsetDateTime.parse("2026-12-07T00:30:00+08:00").toEpochSecond();
        long sunday = java.time.OffsetDateTime.parse("2026-12-06T12:00:00+08:00").toEpochSecond();
        assertTrue(Candles.bucket(t, Candles.Period.WEEK, 28800) != Candles.bucket(sunday, Candles.Period.WEEK, 28800));
        assertEquals(Candles.bucket(t, Candles.Period.WEEK, 0), Candles.bucket(sunday, Candles.Period.WEEK, 0));
    }

    @Test
    public void yahooUrl() {
        assertEquals("https://query1.finance.yahoo.com/v8/finance/chart/%5EGSPC?interval=1d&range=5d&includePrePost=false",
                YahooQuoteSource.url("^GSPC", "5d"));
        assertEquals("https://query1.finance.yahoo.com/v8/finance/chart/2330.TW?interval=1d&range=1y&includePrePost=false",
                YahooQuoteSource.url("2330.TW", "1y"));
    }
}
