package com.example.plugin.quote;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 台股名單（#1556）：解析、搜尋排序、每天最多更新一次、離線退回快取與內附名單。不連網。 */
public class TwStockDirectoryTest {

    static final String TWSE = "[{\"Date\":\"1151208\",\"Code\":\"2330\",\"Name\":\"台積電\"},"
            + "{\"Code\":\"2327\",\"Name\":\"國巨*\"},{\"Code\":\"0050\",\"Name\":\"元大台灣50\"},"
            + "{\"Code\":\"2887Z1\",\"Name\":\"壞代號\"},{\"Code\":\"1101\",\"Name\":\"台泥\"},"
            + "{\"Code\":\"2412\",\"Name\":\"中華電\"},{\"Code\":\"2886\",\"Name\":\"兆豐金\"}]";
    static final String TPEX_CO = "[{\"SecuritiesCompanyCode\":\"6488\",\"CompanyAbbreviation\":\"環球晶\",\"x\":1},"
            + "{\"SecuritiesCompanyCode\":\"3008\",\"CompanyAbbreviation\":\"大立光\"}]";
    static final String TPEX_Q = "[{\"SecuritiesCompanyCode\":\"006201\",\"CompanyName\":\"元大富櫃50\"},"
            + "{\"SecuritiesCompanyCode\":\"030001\",\"CompanyName\":\"某某購01\"},"
            + "{\"SecuritiesCompanyCode\":\"6488\",\"CompanyName\":\"環球晶圓股份\"}]";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final class FakeFetch implements TwStockDirectory.Fetcher {
        final Map<String, String> bodies = new HashMap<>();
        final List<String> calls = new ArrayList<>();

        FakeFetch all() {
            bodies.put(TwStockDirectory.TWSE_URL, TWSE);
            bodies.put(TwStockDirectory.TPEX_COMPANY_URL, TPEX_CO);
            bodies.put(TwStockDirectory.TPEX_QUOTES_URL, TPEX_Q);
            return this;
        }

        @Override
        public InputStream open(String url) throws IOException {
            calls.add(url);
            String b = bodies.get(url);
            if (b == null) {
                throw new java.net.ConnectException("offline");
            }
            return new ByteArrayInputStream(b.getBytes(StandardCharsets.UTF_8));
        }
    }

    private TwStockDirectory dir(Path cache, FakeFetch f, AtomicLong now, String bundledTsv) {
        return new TwStockDirectory(cache, f, now::get,
                bundledTsv == null ? null : () -> new ByteArrayInputStream(bundledTsv.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void parsesBothMarketsAndStripsStar() throws Exception {
        Path cache = tmp.getRoot().toPath().resolve("names.tsv");
        TwStockDirectory d = dir(cache, new FakeFetch().all(), new AtomicLong(100_000), null);
        assertTrue(d.refreshIfStale());
        assertEquals("國巨", d.nameOf("2327.TW"));
        assertEquals("台積電", d.nameOf("2330.TW"));
        assertEquals("環球晶", d.nameOf("6488.TWO"));
        assertEquals("元大富櫃50", d.nameOf("006201.TWO"));
        assertNull("權證不收", d.nameOf("030001.TWO"));
        assertNull("怪代號不收", d.nameOf("2887Z1.TW"));
        assertEquals("上櫃", d.search("環球晶", 5).get(0).market);
        assertEquals("上市", d.search("國巨", 5).get(0).market);
    }

    @Test
    public void searchRanksExactThenPrefixThenContains() {
        Map<String, StockEntry> m = new java.util.LinkedHashMap<>();
        m.put("2327.TW", new StockEntry("2327.TW", "國巨", "上市"));
        m.put("2330.TW", new StockEntry("2330.TW", "台積電", "上市"));
        m.put("2331.TW", new StockEntry("2331.TW", "精英", "上市"));
        m.put("9999.TW", new StockEntry("9999.TW", "新國巨星", "上市"));
        m.put("1234.TW", new StockEntry("1234.TW", "國巨科技", "上市"));
        String tsv = TwStockDirectory.toTsv(m, 0);
        TwStockDirectory d = dir(null, new FakeFetch(), new AtomicLong(0), tsv);
        d.load();
        List<StockEntry> r = d.search("國巨", 8);
        assertEquals("2327.TW", r.get(0).symbol);
        assertEquals("1234.TW", r.get(1).symbol);
        assertEquals("9999.TW", r.get(2).symbol);
        assertEquals("2330.TW", d.search("233", 8).get(0).symbol);
        assertEquals(2, d.search("233", 8).size());
        assertEquals("2330.TW", d.search("台積", 8).get(0).symbol);
        assertTrue(d.search("不存在的公司", 8).isEmpty());
        assertTrue(d.search("  ", 8).isEmpty());
    }

    @Test
    public void traditionalVariantMatches() {
        Map<String, StockEntry> m = new java.util.LinkedHashMap<>();
        m.put("1101.TW", new StockEntry("1101.TW", "臺泥", "上市"));
        TwStockDirectory d = dir(null, new FakeFetch(), new AtomicLong(0), TwStockDirectory.toTsv(m, 0));
        d.load();
        assertEquals("1101.TW", d.search("台泥", 5).get(0).symbol);
        assertEquals("1101.TW", d.search("臺泥", 5).get(0).symbol);
    }

    @Test
    public void refreshesAtMostOncePerDay() throws Exception {
        Path cache = tmp.getRoot().toPath().resolve("sub/names.tsv");
        FakeFetch f = new FakeFetch().all();
        AtomicLong now = new AtomicLong(1_000_000);
        TwStockDirectory d = dir(cache, f, now, null);
        assertTrue(d.refreshIfStale());
        assertEquals(3, f.calls.size());
        assertTrue(Files.isRegularFile(cache));
        assertFalse(d.refreshIfStale());
        now.addAndGet(23 * 3600);
        assertFalse(d.refreshIfStale());
        assertEquals(3, f.calls.size());
        // 重開程式：讀快取，一天內不再抓
        TwStockDirectory d2 = dir(cache, f, now, null);
        assertFalse(d2.refreshIfStale());
        assertEquals("台積電", d2.nameOf("2330.TW"));
        assertEquals(3, f.calls.size());
        // 超過一天才再抓
        now.addAndGet(2 * 3600);
        d2.refreshIfStale();
        assertEquals(6, f.calls.size());
    }

    @Test
    public void offlineUsesCacheThenBundledAndRetriesLater() throws Exception {
        Path cache = tmp.getRoot().toPath().resolve("names.tsv");
        AtomicLong now = new AtomicLong(10_000_000);
        TwStockDirectory online = dir(cache, new FakeFetch().all(), now, null);
        online.refreshIfStale();

        // 兩天後離線：沿用快取
        now.addAndGet(48 * 3600);
        FakeFetch off = new FakeFetch();
        TwStockDirectory d = dir(cache, off, now, null);
        assertFalse(d.refreshIfStale());
        assertEquals("國巨", d.nameOf("2327.TW"));
        assertFalse(off.calls.isEmpty());
        // 一小時內不重試
        int before = off.calls.size();
        d.refreshIfStale();
        assertEquals(before, off.calls.size());
        now.addAndGet(3601);
        d.refreshIfStale();
        assertTrue(off.calls.size() > before);

        // 沒有快取也沒網路：用內附名單
        Path none = tmp.getRoot().toPath().resolve("none.tsv");
        String bundled = "#v1\t0\n2330.TW\t台積電\t上市\n";
        TwStockDirectory b = dir(none, new FakeFetch(), now, bundled);
        assertFalse(b.refreshIfStale());
        assertEquals("台積電", b.nameOf("2330.TW"));
        assertEquals(1, b.search("台積電", 5).size());
    }

    @Test
    public void onePartFailingKeepsOldPartAndRetries() throws Exception {
        Path cache = tmp.getRoot().toPath().resolve("names.tsv");
        AtomicLong now = new AtomicLong(5_000_000);
        dir(cache, new FakeFetch().all(), now, null).refreshIfStale();
        now.addAndGet(30 * 3600);
        FakeFetch f = new FakeFetch().all();
        f.bodies.remove(TwStockDirectory.TPEX_COMPANY_URL);
        f.bodies.put(TwStockDirectory.TWSE_URL, "[{\"Code\":\"2330\",\"Name\":\"台積電新\"}]");
        TwStockDirectory d = dir(cache, f, now, null);
        assertTrue(d.refreshIfStale());
        assertEquals("台積電新", d.nameOf("2330.TW"));
        assertEquals("環球晶", d.nameOf("6488.TWO"));
        // 沒有整組成功，不算今天已更新：重開後仍會再試
        FakeFetch again = new FakeFetch().all();
        TwStockDirectory d2 = dir(cache, again, now, null);
        assertTrue(d2.refreshIfStale());
        assertFalse(again.calls.isEmpty());
    }

    @Test
    public void bundledListHasMainStocks() throws Exception {
        Map<String, StockEntry> m = new java.util.LinkedHashMap<>();
        try (InputStream in = TwStockDirectoryTest.class.getResourceAsStream(DefaultNameSearch.BUNDLED)) {
            TwStockDirectory.readTsv(in, m);
        }
        assertTrue(m.size() > 2000);
        assertEquals("台積電", m.get("2330.TW").name);
        assertEquals("國巨", m.get("2327.TW").name);
        assertEquals("元大台灣50", m.get("0050.TW").name);
        assertEquals("上櫃", m.get("6488.TWO").market);
    }
}
