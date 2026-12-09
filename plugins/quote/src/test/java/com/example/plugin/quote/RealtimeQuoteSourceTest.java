package com.example.plugin.quote;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** #1565 盤中補即時價：Yahoo 沒有當天資料時用證交所即時價，失敗或不在時段內就沿用 Yahoo。 */
public class RealtimeQuoteSourceTest {

    static ChartData yahooStale() {
        List<Candle> c = new ArrayList<>();
        c.add(new Candle(SessionLabelTest.tpe(12, 7, 9, 0), 370, 372, 358, 360.5, 30_000_000));
        c.add(new Candle(SessionLabelTest.tpe(12, 8, 9, 0), 355, 373, 350.5, 358, 38_570_000));
        return new ChartData("2327.TW", "YAGEO", "TWD", 358, 360.5, SessionLabelTest.tpe(12, 8, 13, 30), 28800,
                SessionLabelTest.tpe(12, 9, 9, 0), SessionLabelTest.tpe(12, 9, 13, 30), c);
    }

    static class Fake implements TwseRealtime.Fetcher {
        final AtomicInteger calls = new AtomicInteger();
        volatile String body = TwseRealtimeTest.LIVE;
        volatile boolean fail;

        @Override
        public String get(String url) throws IOException {
            calls.incrementAndGet();
            if (fail) {
                throw new IOException("offline");
            }
            assertTrue(url, url.contains("ex_ch=tse_2327.tw"));
            return body;
        }
    }

    private static RealtimeQuoteSource source(Fake f, AtomicLong now, ChartData base) {
        return new RealtimeQuoteSource((s, r) -> base, new TwseRealtime(f), now::get);
    }

    @Test
    public void staleYahooGetsTodaysRealtimePriceAndIntradayLabel() throws Exception {
        Fake f = new Fake();
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 25));
        ChartData d = source(f, now, yahooStale()).daily("2327.TW", "5d");
        assertEquals(360.0, d.price, 0.0001);
        assertEquals(358.0, d.previousClose, 0.0001);
        assertEquals(2.0, d.change(), 0.0001);
        assertTrue(d.isIntraday(now.get()));
        assertEquals("盤中 09:23", QuotePanel.timeText(d, now.get()));
        // 補上今天那根：開 353 高 368 低 351 收 360，量 8,578 張
        assertEquals(3, d.candles.size());
        Candle today = d.candles.get(2);
        assertEquals(353.0, today.open, 0.0001);
        assertEquals(368.0, today.high, 0.0001);
        assertEquals(351.0, today.low, 0.0001);
        assertEquals(360.0, today.close, 0.0001);
        assertEquals(8_578_000L, today.volume);
        // 前面的 K 棒沒動
        assertEquals(358.0, d.candles.get(1).close, 0.0001);
    }

    @Test
    public void existingTodayCandleIsReplacedNotDuplicated() throws Exception {
        ChartData base = yahooStale();
        List<Candle> c = new ArrayList<>(base.candles);
        c.add(new Candle(SessionLabelTest.tpe(12, 9, 9, 0), 353, 365, 353, 365, 100));
        ChartData withToday = new ChartData(base.symbol, base.name, base.currency, 365, 358,
                SessionLabelTest.tpe(12, 9, 9, 3), 28800, base.regularStart, base.regularEnd, c);
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 25));
        ChartData d = source(new Fake(), now, withToday).daily("2327.TW", "1y");
        assertEquals(3, d.candles.size());
        assertEquals(360.0, d.candles.get(2).close, 0.0001);
        assertEquals(SessionLabelTest.tpe(12, 9, 9, 0), d.candles.get(2).time);
    }

    @Test
    public void fallsBackQuietlyWhenRealtimeFailsOrHasNoTrade() throws Exception {
        Fake f = new Fake();
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 25));
        ChartData base = yahooStale();
        f.fail = true;
        assertSame(base, source(f, now, base).daily("2327.TW", "5d"));
        Fake g = new Fake();
        g.body = TwseRealtimeTest.NO_TRADE;
        assertSame(base, source(g, now, base).daily("2327.TW", "5d"));
        Fake h = new Fake();
        h.body = "garbage";
        assertSame(base, source(h, now, base).daily("2327.TW", "5d"));
    }

    @Test
    public void onlyDuringTradingWindowAndOnlyTaiwanSymbols() throws Exception {
        ChartData base = yahooStale();
        for (long t : new long[] {SessionLabelTest.tpe(12, 9, 8, 30), SessionLabelTest.tpe(12, 9, 14, 5),
                SessionLabelTest.tpe(12, 9, 23, 0), SessionLabelTest.tpe(12, 12, 10, 0)}) {
            Fake f = new Fake();
            assertSame("t=" + t, base, source(f, new AtomicLong(t), base).daily("2327.TW", "5d"));
            assertEquals(0, f.calls.get());
        }
        // 收盤後半小時內 Yahoo 還沒補上收盤資料，仍會查
        Fake after = new Fake();
        source(after, new AtomicLong(SessionLabelTest.tpe(12, 9, 13, 40)), base).daily("2327.TW", "5d");
        assertEquals(1, after.calls.get());
        // 非台股不查
        Fake us = new Fake();
        RealtimeQuoteSource s = new RealtimeQuoteSource((sym, r) -> base, new TwseRealtime(us),
                () -> SessionLabelTest.tpe(12, 9, 9, 25));
        s.daily("AAPL", "5d");
        assertEquals(0, us.calls.get());
    }

    @Test
    public void repeatedCallsWithinTwentySecondsShareOneRequest() throws Exception {
        Fake f = new Fake();
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 25));
        RealtimeQuoteSource s = source(f, now, yahooStale());
        s.daily("2327.TW", "5d");
        now.addAndGet(5);
        s.daily("2327.TW", "1y");
        assertEquals(1, f.calls.get());
        now.addAndGet(30);
        s.daily("2327.TW", "5d");
        assertEquals(2, f.calls.get());
    }

    @Test
    public void yahooNewerThanRealtimeIsKept() throws Exception {
        ChartData base = yahooStale();
        List<Candle> c = new ArrayList<>(base.candles);
        c.add(new Candle(SessionLabelTest.tpe(12, 9, 9, 0), 353, 370, 353, 369, 500));
        ChartData newer = new ChartData(base.symbol, base.name, base.currency, 369, 358,
                SessionLabelTest.tpe(12, 9, 9, 40), 28800, base.regularStart, base.regularEnd, c);
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 45));
        assertSame(newer, source(new Fake(), now, newer).daily("2327.TW", "5d"));
        assertFalse(newer.candles.isEmpty());
    }

    /** 證交所偶爾 502：重試一次成功就用；一直失敗則三分鐘內沿用上一筆，之後回到 Yahoo。 */
    @Test
    public void retriesOnceAndReusesLastGoodQuoteBriefly() throws Exception {
        Fake f = new Fake() {
            int n;

            @Override
            public String get(String url) throws IOException {
                if (n++ == 0) {
                    calls.incrementAndGet();
                    throw new IOException("HTTP 502");
                }
                return super.get(url);
            }
        };
        AtomicLong now = new AtomicLong(SessionLabelTest.tpe(12, 9, 9, 25));
        RealtimeQuoteSource s = source(f, now, yahooStale());
        assertEquals(360.0, s.daily("2327.TW", "5d").price, 0.0001);
        assertEquals(2, f.calls.get());
        f.fail = true;
        now.addAndGet(60);
        // 失敗（含重試）但一分鐘內成功過 → 沿用
        assertEquals(360.0, s.daily("2327.TW", "5d").price, 0.0001);
        now.addAndGet(200);
        ChartData base = yahooStale();
        assertEquals(base.price, s.daily("2327.TW", "5d").price, 0.0001);
    }
}
