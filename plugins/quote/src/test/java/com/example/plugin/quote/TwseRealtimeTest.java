package com.example.plugin.quote;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1565 證交所即時報價解析（固定 JSON，不連網）。 */
public class TwseRealtimeTest {

    /** 實際回應的樣子（2026-12-09 09:24 國巨）：成交價在 trade 物件裡。 */
    static final String LIVE = "{\"msgArray\":[{\"@\":\"2327.tw\",\"tv\":\"-\",\"pz\":\"-\",\"d\":\"20261209\",\"c\":\"2327\","
            + "\"%\":\"09:24:00\",\"tlong\":\"1796779440000\",\"h\":\"368.0000\",\"l\":\"351.0000\",\"n\":\"國巨*\","
            + "\"o\":\"353.0000\",\"ex\":\"tse\",\"trade\":{\"t\":\"09:23:40\",\"v\":1,\"z\":\"360.0000\",\"ft\":20},"
            + "\"t\":\"09:24:00\",\"v\":\"8578\",\"y\":\"358.0000\",\"z\":\"-\"}],\"rtcode\":\"0000\"}";
    /** 一般型態：成交價就在 z。 */
    static final String PLAIN = "{\"msgArray\":[{\"d\":\"20261209\",\"t\":\"10:01:05\",\"z\":\"541.0000\",\"y\":\"533.0000\","
            + "\"o\":\"-\",\"h\":\"545.0000\",\"l\":\"-\",\"v\":\"100\"}]}";
    static final String NO_TRADE = "{\"msgArray\":[{\"d\":\"20261209\",\"t\":\"08:59:00\",\"z\":\"-\",\"y\":\"358.0000\"}]}";

    @Test
    public void parsesTradeObjectAndFields() {
        TwseRealtime.Quote q = TwseRealtime.parse(LIVE);
        assertEquals(360.0, q.price, 0.0001);
        assertEquals(358.0, q.previousClose, 0.0001);
        assertEquals(353.0, q.open, 0.0001);
        assertEquals(368.0, q.high, 0.0001);
        assertEquals(351.0, q.low, 0.0001);
        assertEquals(8_578_000L, q.volume);
        assertEquals(java.time.LocalDate.of(2026, 12, 9), q.date);
        // 成交時間 09:23:40（台北）
        assertEquals(SessionLabelTest.tpe(12, 9, 9, 23) + 40, q.time);
    }

    @Test
    public void parsesPlainFormAndMissingFieldsAreNan() {
        TwseRealtime.Quote q = TwseRealtime.parse(PLAIN);
        assertEquals(541.0, q.price, 0.0001);
        assertTrue(Double.isNaN(q.open));
        assertTrue(Double.isNaN(q.low));
        assertEquals(545.0, q.high, 0.0001);
        assertEquals(SessionLabelTest.tpe(12, 9, 10, 1) + 5, q.time);
    }

    @Test
    public void noTradeOrBrokenBodiesGiveNull() {
        assertNull(TwseRealtime.parse(NO_TRADE));
        assertNull(TwseRealtime.parse(""));
        assertNull(TwseRealtime.parse("not json"));
        assertNull(TwseRealtime.parse("{\"msgArray\":[]}"));
        assertNull(TwseRealtime.parse("{\"msgArray\":[{\"z\":\"10\"}]}"));
    }

    @Test
    public void symbolMapping() {
        assertEquals("tse_2330.tw", TwseRealtime.exCh("2330.TW"));
        assertEquals("otc_6488.tw", TwseRealtime.exCh("6488.TWO"));
        assertEquals("tse_00878.tw", TwseRealtime.exCh("00878.TW"));
        assertNull(TwseRealtime.exCh("AAPL"));
        assertNull(TwseRealtime.exCh("^GSPC"));
        assertNull(TwseRealtime.exCh(null));
    }
}
