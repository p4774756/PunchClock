package com.example.plugin.quote;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 行情 1.7.0：加密貨幣（BTC-USD 等）。 */
public class CryptoTest {

    @Test
    public void cryptoPairsAreAccepted() {
        assertEquals(Arrays.asList("BTC-USD"), Symbols.candidates("btc-usd"));
        assertEquals(Arrays.asList("ETH-USD"), Symbols.candidates(" ETH-USD "));
        assertEquals(Arrays.asList("USDT-USD"), Symbols.candidates("usdt-usd"));
        assertEquals(Arrays.asList("1INCH-USD"), Symbols.candidates("1inch-usd"));
        assertTrue(Symbols.candidates("BTC-USDT").isEmpty());
        assertTrue(Symbols.candidates("BTC-TWD").isEmpty());
        assertTrue(Symbols.isCrypto("BTC-USD"));
        assertFalse(Symbols.isCrypto("BRK-B"));
        assertFalse(Symbols.isCrypto("AAPL"));
        assertFalse(Symbols.isCrypto(null));
    }

    @Test
    public void bareCoinCodeFallsBackToUsdPairAfterTheStockTicker() {
        // 先照舊查美股代號，查不到才查 -USD
        assertEquals(Arrays.asList("DOGE", "DOGE-USD"), Symbols.candidates("doge"));
        assertEquals(Arrays.asList("BTC", "BTC-USD"), Symbols.candidates("BTC"));
        assertEquals(Arrays.asList("BTCS", "BTCS-USD"), Symbols.candidates("BTCS"));
        // 類股（BRK.B、BRK-B）不加
        assertEquals(Arrays.asList("BRK-B"), Symbols.candidates("BRK.B"));
        assertEquals(Arrays.asList("BRK-B"), Symbols.candidates("brk-b"));
        // 單一字母不加
        assertEquals(Arrays.asList("F"), Symbols.candidates("F"));
        // 原本的市場不受影響
        assertEquals(Arrays.asList("2330.TW", "2330.TWO"), Symbols.candidates("2330"));
        assertEquals(Arrays.asList("^GSPC"), Symbols.candidates("^GSPC"));
    }

    @Test
    public void marketLabelIsCrypto() {
        assertEquals("加密貨幣", Symbols.market("BTC-USD"));
        assertEquals("加密貨幣", Symbols.market("ETH-USD"));
        assertEquals("BTC-USD", Symbols.display("BTC-USD"));
        assertEquals("美股", Symbols.market("BTCS"));
        assertEquals("美股", Symbols.market("BRK-B"));
    }

    @Test
    public void searchKeepsCryptocurrencyAndLabelsIt() throws Exception {
        String json = "{\"quotes\":["
                + "{\"exchange\":\"CCC\",\"shortname\":\"Bitcoin USD\",\"quoteType\":\"CRYPTOCURRENCY\",\"symbol\":\"BTC-USD\",\"exchDisp\":\"CCC\"},"
                + "{\"exchange\":\"PCX\",\"shortname\":\"Grayscale Bitcoin Mini Trust ETF\",\"quoteType\":\"ETF\",\"symbol\":\"BTC\",\"exchDisp\":\"NYSEArca\"},"
                + "{\"exchange\":\"CME\",\"shortname\":\"Bitcoin Futures\",\"quoteType\":\"FUTURE\",\"symbol\":\"BTC=F\",\"exchDisp\":\"CME\"}]}";
        List<StockEntry> r = YahooSearch.parse(json);
        assertEquals(2, r.size());
        assertEquals("BTC-USD", r.get(0).symbol);
        assertEquals("加密貨幣", r.get(0).market);
        assertEquals("BTC", r.get(1).symbol);
    }

    @Test
    public void remoteFilterKeepsCryptoPairs() {
        List<StockEntry> found = Arrays.asList(new StockEntry("BTC-USD", "Bitcoin USD", "加密貨幣"),
                new StockEntry("ETH-USD", "Ethereum USD", "加密貨幣"),
                new StockEntry("BTCC-B.TO", "Bitcoin ETF", "Toronto"),
                new StockEntry("AAPL", "Apple Inc.", "NASDAQ"));
        TwStockDirectory dir = new TwStockDirectory(null, u -> {
            throw new java.io.IOException("offline");
        }, () -> 0L, () -> DefaultNameSearch.class.getResourceAsStream(DefaultNameSearch.BUNDLED));
        List<StockEntry> out = DefaultNameSearch.filterRemote(found, dir);
        StringBuilder syms = new StringBuilder();
        for (StockEntry e : out) {
            syms.append(e.symbol).append(' ');
        }
        assertEquals("BTC-USD ETH-USD AAPL ", syms.toString());
    }

    @Test
    public void btcUsdDailyDataParsesWithChangeAndIsAlwaysOpen() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("btc-usd-5d.json"));
        assertEquals("BTC-USD", d.symbol);
        assertEquals("USD", d.currency);
        assertEquals(47290.01, d.price, 0.01);
        // 前一日收盤：5 日資料裡 12/13 那根是空值被略過，前一根是 12/12 的收盤
        assertFalse(Double.isNaN(d.previousClose));
        assertFalse(Double.isNaN(d.change()));
        assertFalse(Double.isNaN(d.changePercent()));
        assertTrue(d.candles.size() >= 4);
        // 24 小時交易：任何時間都算開盤，報價持續自動更新
        assertTrue(d.isOpen(d.marketTime));
        assertTrue(d.isOpen(d.marketTime + 3 * 86400));
        assertTrue(d.isOpen(0));
        ChartData stock = ChartData.parse(Fixtures.read("aapl-5d.json"));
        assertFalse("股票照舊看交易時段", stock.isOpen(stock.regularEnd + 1));
    }

    @Test
    public void btcUsdYearHasWeekendCandlesAndRangeChangeWorks() throws Exception {
        ChartData d = ChartData.parse(Fixtures.read("btc-usd-1y.json"));
        assertTrue(d.candles.size() > 300);
        boolean weekend = false;
        for (Candle c : d.candles) {
            java.time.DayOfWeek w = Candles.localDate(c.time, d.gmtOffset).getDayOfWeek();
            weekend |= w == java.time.DayOfWeek.SATURDAY || w == java.time.DayOfWeek.SUNDAY;
        }
        assertTrue("加密貨幣週末也有日 K", weekend);
        int n = d.candles.size();
        KLineView.RangeChange r = KLineView.rangeChange(d.candles, n - 31, n - 1);
        assertEquals(30, r.bars);
        assertEquals(d.candles.get(n - 1).close - d.candles.get(n - 31).close, r.change, 1e-6);
        List<Candle> weekly = Candles.aggregate(d.candles, Candles.Period.WEEK, d.gmtOffset);
        assertTrue(weekly.size() > 40 && weekly.size() < d.candles.size());
    }
}
