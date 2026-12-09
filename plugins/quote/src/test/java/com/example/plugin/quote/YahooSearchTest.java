package com.example.plugin.quote;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Yahoo search 回應解析（#1556）：只留股票與 ETF。 */
public class YahooSearchTest {

    @Test
    public void keepsEquityAndEtfOnly() throws Exception {
        String json = "{\"quotes\":["
                + "{\"exchange\":\"NMS\",\"shortname\":\"Apple Inc.\",\"quoteType\":\"EQUITY\",\"symbol\":\"AAPL\",\"longname\":\"Apple Inc.\",\"exchDisp\":\"NASDAQ\"},"
                + "{\"exchange\":\"CME\",\"shortname\":\"Apple Futures\",\"quoteType\":\"FUTURE\",\"symbol\":\"SAAPL=F\",\"exchDisp\":\"CME\"},"
                + "{\"exchange\":\"PCX\",\"shortname\":\"Some ETF\",\"quoteType\":\"ETF\",\"symbol\":\"XLK\",\"exchDisp\":\"NYSE Arca\"},"
                + "{\"exchange\":\"NYQ\",\"shortname\":\"Apple Hospitality\",\"quoteType\":\"EQUITY\",\"symbol\":\"APLE\",\"exchDisp\":\"NYSE\"},"
                + "{\"quoteType\":\"EQUITY\"}]}";
        List<StockEntry> r = YahooSearch.parse(json);
        assertEquals(3, r.size());
        assertEquals("AAPL", r.get(0).symbol);
        assertEquals("Apple Inc.", r.get(0).name);
        assertEquals("NASDAQ", r.get(0).market);
        assertEquals("XLK", r.get(1).symbol);
        assertEquals("APLE", r.get(2).symbol);
        assertEquals("Apple Inc.  AAPL  NASDAQ", r.get(0).label());
    }

    @Test
    public void emptyAndBrokenBodies() throws Exception {
        assertTrue(YahooSearch.parse("{\"quotes\":[]}").isEmpty());
        assertTrue(YahooSearch.parse("{\"finance\":{}}").isEmpty());
        try {
            YahooSearch.parse("not json");
            org.junit.Assert.fail();
        } catch (java.io.IOException expected) {
            // ok
        }
        assertTrue(YahooSearch.url("apple inc").contains("q=apple+inc"));
    }

    @Test
    public void remoteKeepsUsAndMapsTaiwanToChineseName() throws Exception {
        java.util.Map<String, StockEntry> m = new java.util.LinkedHashMap<>();
        m.put("2330.TW", new StockEntry("2330.TW", "台積電", "上市"));
        TwStockDirectory d = new TwStockDirectory(null, u -> {
            throw new java.io.IOException();
        }, () -> 0L, () -> new java.io.ByteArrayInputStream(TwStockDirectory.toTsv(m, 0).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        d.load();
        List<StockEntry> in = java.util.Arrays.asList(
                new StockEntry("AAPL", "Apple Inc.", "NASDAQ"),
                new StockEntry("AAPL.TO", "Apple Inc.", "Toronto"),
                new StockEntry("TSMC34.SA", "TSMC", "São Paulo"),
                new StockEntry("2330.TW", "TAIWAN SEMICONDUCTOR MANUFACTUR", "Taiwan"),
                new StockEntry("9999.TW", "UNKNOWN CO", "Taiwan"),
                new StockEntry("BRK-B", "Berkshire Hathaway", "NYSE"));
        List<StockEntry> out = DefaultNameSearch.filterRemote(in, d);
        assertEquals(3, out.size());
        assertEquals("AAPL", out.get(0).symbol);
        assertEquals("台積電", out.get(1).name);
        assertEquals("上市", out.get(1).market);
        assertEquals("BRK-B", out.get(2).symbol);
    }
}
