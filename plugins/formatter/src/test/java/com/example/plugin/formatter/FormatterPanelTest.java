package com.example.plugin.formatter;

import com.example.plugin.formatter.FormatterPlugin;
import com.example.plugin.TabOrder;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1288 JSON / SQL 格式化分頁與外掛註冊資訊（headless，不開視窗）。 */
public class FormatterPanelTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void pluginMetadata() {
        FormatterPlugin p = new FormatterPlugin();
        assertEquals("json-sql-formatter", p.id());
        assertEquals("JSON/SQL 格式化", p.displayName());
        assertEquals(TabOrder.FORMATTER, p.tabOrder());
        assertTrue(p.fillsHeight());
        assertTrue(TabOrder.FORMATTER > TabOrder.PDF_TAGGER && TabOrder.FORMATTER < TabOrder.EXTERNAL_START);
        assertTrue(p.tooltip().contains("離線"));
    }

    @Test
    public void jsonFlowFormatMinifyEscapeAndCopy() {
        List<String> copied = new ArrayList<>();
        FormatterPanel panel = new FormatterPanel(copied::add, () -> "{\"a\":[1,2]}");
        assertEquals(FormatterPanel.Mode.JSON, panel.mode());
        panel.pasteAndFormat();
        assertEquals("{\n  \"a\": [\n    1,\n    2\n  ]\n}", panel.outputText());
        assertTrue(panel.statusText(), panel.statusText().contains("格式正確"));
        panel.minify();
        assertEquals("{\"a\":[1,2]}", panel.outputText());
        panel.copyResult();
        assertEquals(List.of("{\"a\":[1,2]}"), copied);

        panel.setInput("{\"a\":1,}");
        panel.format();
        assertEquals("", panel.outputText());
        assertTrue(panel.statusText(), panel.statusText().contains("第 1 行第 7 欄"));

        panel.setInput("say \"hi\"");
        panel.escape();
        assertEquals("say \\\"hi\\\"", panel.outputText());
        panel.setInput(panel.outputText());
        panel.unescape();
        assertEquals("say \"hi\"", panel.outputText());

        panel.clearAll();
        assertEquals("", panel.outputText());
        panel.copyResult();
        assertTrue(panel.statusText().contains("沒有結果"));
    }

    @Test
    public void sqlModeFormatsAndMinifies() {
        FormatterPanel panel = new FormatterPanel(s -> { }, () -> "");
        panel.setMode(FormatterPanel.Mode.SQL);
        assertEquals(FormatterPanel.Mode.SQL, panel.mode());
        panel.setInput("select a,b from t where x=1");
        panel.format();
        assertEquals("SELECT a,\n    b\nFROM t\nWHERE x = 1", panel.outputText());
        panel.minify();
        assertFalse(panel.outputText().contains("\n"));
        panel.pasteAndFormat();
        assertNotNull(panel.statusText());
        assertTrue(panel.statusText().contains("剪貼簿"));
    }
}
