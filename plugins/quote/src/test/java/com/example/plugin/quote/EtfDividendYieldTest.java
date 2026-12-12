package com.example.plugin.quote;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** ETF 殖利率 0.00% 修正：近一年配息（chart events=div）補殖利率、每股現金股利、除息日。 */
public class EtfDividendYieldTest {

    /** 00929 資料的時間點：2026/12/11 13:30（台北）。 */
    private static final long NOW = 1796967007L;

    private static Fundamentals etf(String summary, String chart, long now) throws Exception {
        Fundamentals f = YahooFundamentals.parse(Fixtures.read(summary));
        YahooFundamentals.applyDividends(f, chart == null ? null : Fixtures.read(chart),
                YahooFundamentals.etfYield(Fixtures.read(summary)), now);
        return f;
    }

    @Test
    public void etf00929SummaryZeroDoesNotMaskTrailingDividends() throws Exception {
        Fundamentals raw = YahooFundamentals.parse(Fixtures.read("yahoo-summary-00929.json"));
        assertTrue("trailingAnnualDividendYield 0 不當成有效殖利率", Double.isNaN(raw.dividendYield));
        assertTrue(Double.isNaN(raw.dividendPerShare));
        assertEquals("", raw.exDividendDate);
        assertTrue(YahooFundamentals.needsDividends(raw));
        assertEquals(0.1201, YahooFundamentals.etfYield(Fixtures.read("yahoo-summary-00929.json")), 1e-9);

        Fundamentals f = etf("yahoo-summary-00929.json", "00929-1y-div.json", NOW);
        assertEquals("近一年 12 次配息合計", 2.82, f.dividendPerShare, 1e-9);
        assertEquals("2.82 / 22.13", 12.74, f.dividendYield, 0.005);
        assertEquals("2026/11/18", f.exDividendDate);
    }

    @Test
    public void etf0050GetsTrailingDividendsAndExDate() throws Exception {
        Fundamentals f = etf("yahoo-summary-0050.json", "0050-1y-div.json", NOW);
        assertEquals(1.6, f.dividendPerShare, 1e-9);
        assertEquals(1.6 / 86.15 * 100.0, f.dividendYield, 1e-9);
        assertEquals("2026/07/21", f.exDividendDate);
    }

    @Test
    public void windowExcludesPayoutOlderThan365Days() throws Exception {
        // 在 1 年區間最前面多塞一次月配（比 now-365 天早），不可重複算進去
        JsonObject j = JsonParser.parseString(Fixtures.read("00929-1y-div.json")).getAsJsonObject();
        JsonObject divs = j.getAsJsonObject("chart").getAsJsonArray("result").get(0).getAsJsonObject()
                .getAsJsonObject("events").getAsJsonObject("dividends");
        long old = NOW - YahooFundamentals.YEAR_SEC - 3 * 86400L;
        JsonObject d = new JsonObject();
        d.addProperty("amount", 0.5);
        d.addProperty("date", old);
        divs.add(Long.toString(old), d);
        Fundamentals f = YahooFundamentals.parse(Fixtures.read("yahoo-summary-00929.json"));
        YahooFundamentals.applyDividends(f, j.toString(), Double.NaN, NOW);
        assertEquals(2.82, f.dividendPerShare, 1e-9);
        assertEquals(12.74, f.dividendYield, 0.005);
        assertEquals("2026/11/18", f.exDividendDate);

        // 邊界：剛好 now-365 天的那一次要算
        long edge = NOW - YahooFundamentals.YEAR_SEC;
        JsonObject e = new JsonObject();
        e.addProperty("amount", 0.18);
        e.addProperty("date", edge);
        divs.add(Long.toString(edge), e);
        Fundamentals g = new Fundamentals();
        YahooFundamentals.applyDividends(g, j.toString(), Double.NaN, NOW);
        assertEquals(3.0, g.dividendPerShare, 1e-9);
    }

    @Test
    public void futureDividendIsNotCountedAndNotExDate() throws Exception {
        JsonObject j = JsonParser.parseString(Fixtures.read("0050-1y-div.json")).getAsJsonObject();
        JsonObject divs = j.getAsJsonObject("chart").getAsJsonArray("result").get(0).getAsJsonObject()
                .getAsJsonObject("events").getAsJsonObject("dividends");
        JsonObject d = new JsonObject();
        d.addProperty("amount", 0.7);
        d.addProperty("date", NOW + 5 * 86400L);
        divs.add(Long.toString(NOW + 5 * 86400L), d);
        Fundamentals f = new Fundamentals();
        YahooFundamentals.applyDividends(f, j.toString(), Double.NaN, NOW);
        assertEquals(1.6, f.dividendPerShare, 1e-9);
        assertEquals("2026/07/21", f.exDividendDate);
    }

    @Test
    public void fallsBackToSummaryYieldWhenChartHasNoDividends() throws Exception {
        Fundamentals f = etf("yahoo-summary-00929.json", null, NOW);
        assertEquals(12.01, f.dividendYield, 1e-9);
        assertTrue(Double.isNaN(f.dividendPerShare));
        assertEquals("", f.exDividendDate);
        Fundamentals g = YahooFundamentals.parse(Fixtures.read("yahoo-summary-00929.json"));
        YahooFundamentals.applyDividends(g, "garbage", YahooFundamentals.etfYield(Fixtures.read("yahoo-summary-00929.json")), NOW);
        assertEquals(12.01, g.dividendYield, 1e-9);
    }

    @Test
    public void existingValuesAreNotOverwritten() throws Exception {
        // SPY：Yahoo 已給 trailingAnnualDividendYield 與 trailingAnnualDividendRate，只補缺的除息日
        Fundamentals before = YahooFundamentals.parse(Fixtures.read("yahoo-summary-spy.json"));
        assertEquals(0.804833, before.dividendYield, 1e-6);
        assertEquals(5.662, before.dividendPerShare, 1e-9);
        assertEquals("", before.exDividendDate);
        assertTrue(YahooFundamentals.needsDividends(before));
        Fundamentals f = etf("yahoo-summary-spy.json", "spy-1y-div.json", NOW);
        assertEquals(0.804833, f.dividendYield, 1e-6);
        assertEquals(5.662, f.dividendPerShare, 1e-9);
        assertTrue("SPY 除息日以美東日期顯示", f.exDividendDate.matches("2026/\\d\\d/\\d\\d"));

        // 2330：三個欄位都有，不必補查
        Fundamentals tsmc = YahooFundamentals.parse(Fixtures.read("yahoo-summary-2330.json"));
        assertEquals(1.13, tsmc.dividendYield, 1e-9);
        org.junit.Assert.assertFalse(YahooFundamentals.needsDividends(tsmc));
    }

    @Test
    public void commonStockWithoutDividendsStaysMissing() {
        Fundamentals f = new Fundamentals();
        YahooFundamentals.applyDividends(f, "{\"chart\":{\"result\":[{\"meta\":{\"regularMarketPrice\":10}}]}}",
                Double.NaN, NOW);
        assertTrue(Double.isNaN(f.dividendYield));
        assertTrue(Double.isNaN(f.dividendPerShare));
        assertEquals("", f.exDividendDate);
        assertTrue(new YahooFundamentals().fetch("^GSPC").isEmpty());
    }
}
