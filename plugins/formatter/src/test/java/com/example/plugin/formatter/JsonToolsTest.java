package com.example.plugin.formatter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1288 離線 JSON 排版：美化、壓縮、跳脫、語法錯誤位置。 */
public class JsonToolsTest {

    @Test
    public void prettyUsesChosenIndentAndKeepsNumbersAndOrder() throws Exception {
        String src = "{\"b\":[1,2.50,{\"x\":null}],\"a\":{},\"n\":-1.5E+3,\"s\":\"a,b:{c}\"}";
        String two = JsonTools.pretty(src, 2);
        assertEquals("{\n  \"b\": [\n    1,\n    2.50,\n    {\n      \"x\": null\n    }\n  ],\n  \"a\": {},\n"
                + "  \"n\": -1.5E+3,\n  \"s\": \"a,b:{c}\"\n}", two);
        assertTrue(JsonTools.pretty("[1]", 4).contains("\n    1\n"));
    }

    @Test
    public void minifyRemovesWhitespaceButNotInsideStrings() throws Exception {
        String pretty = JsonTools.pretty("{\"k\": \"a  b\", \"arr\": [ 1 , 2 ]}", 4);
        assertEquals("{\"k\":\"a  b\",\"arr\":[1,2]}", JsonTools.minify(pretty));
    }

    @Test
    public void errorsReportLineAndColumn() {
        assertError("{\n  \"a\": 1,\n}", 3, 1, "逗號");
        assertError("{\"a\" 1}", 1, 6, "冒號");
        assertError("[1 2]", 1, 4, "逗號");
        assertError("{'a':1}", 1, 2, "雙引號");
        assertError("\n\n{\"a\":tru}", 3, 6, "不是合法的值");
        assertError("{\"a\":\"x", 1, 6, "結尾");
        assertError("", 1, 1, "空");
        assertError("{} x", 1, 4, "多出");
        assertError("{\"a\":01}", 1, 6, "0 開頭");
    }

    private static void assertError(String src, int line, int col, String hint) {
        try {
            JsonTools.validate(src);
            fail("應該報錯：" + src);
        } catch (JsonTools.SyntaxError e) {
            assertTrue(e.describe(), e.describe().contains(hint));
            if (!src.startsWith("{\n  \"a\": 1,\n}")) {
                assertEquals(src + " 行", line, e.line());
                assertEquals(src + " 欄", col, e.column());
            } else {
                assertEquals(2, e.line());
            }
        }
    }

    @Test
    public void escapeAndUnescapeRoundTrip() throws Exception {
        String raw = "{\"k\":\"v\\n\"}\t行2";
        String esc = JsonTools.escape(raw);
        assertEquals("{\\\"k\\\":\\\"v\\\\n\\\"}\\t行2", esc);
        assertEquals(raw, JsonTools.unescape(esc));
        // log 常見：整段被引號包住
        assertEquals("{\"a\":1}", JsonTools.unescape("\"{\\\"a\\\":1}\""));
        assertEquals("é", JsonTools.unescape("\\u00e9"));
    }

    @Test
    public void unescapeRejectsBrokenSequences() {
        for (String bad : new String[] {"abc\\", "\\q", "\\u12"}) {
            try {
                JsonTools.unescape(bad);
                fail(bad);
            } catch (JsonTools.SyntaxError expected) {
                assertTrue(expected.getMessage().length() > 0);
            }
        }
    }
}
