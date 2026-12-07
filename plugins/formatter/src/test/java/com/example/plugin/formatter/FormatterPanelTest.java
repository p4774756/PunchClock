package com.example.plugin.formatter;

import com.example.plugin.formatter.FormatterPlugin;
import com.example.plugin.TabOrder;
import org.junit.Test;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.prefs.Preferences;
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

    // ===== #1456 顯示隱藏字元 =====

    private static final String SAMPLE = "{\"a\" :\t1,\r\n \"b\":\u3000\"x\u00A0y\u200Bz\"  \n}";

    private static Preferences scratchPrefs() throws Exception {
        Preferences p = Preferences.userRoot().node("com/example/punchclock/formatter-test-" + System.nanoTime());
        p.clear();
        return p;
    }

    @Test
    public void invisibleSwitchesDefaultOffAndPersist() throws Exception {
        Preferences prefs = scratchPrefs();
        try {
            FormatterPanel panel = new FormatterPanel(s -> { }, () -> "", prefs);
            assertFalse(panel.invisibleOptions().any());
            FormatterPanel.ToggleChip nl = panel.chipForTest(FormatterPanel.NEWLINE_LABEL);
            FormatterPanel.ToggleChip sp = panel.chipForTest(FormatterPanel.SPECIAL_LABEL);
            assertNotNull(nl);
            assertNotNull(panel.chipForTest(FormatterPanel.TAB_LABEL));
            assertNotNull(panel.chipForTest(FormatterPanel.SPACE_LABEL));
            nl.doClick();
            sp.doClick();
            assertTrue(panel.invisibleOptions().newline);
            assertTrue(panel.invisibleOptions().special);
            assertFalse(panel.invisibleOptions().tab);
            assertFalse(panel.invisibleOptions().space);
            // 重開外掛（新面板、同一個 Preferences）：開關狀態相同
            FormatterPanel reopened = new FormatterPanel(s -> { }, () -> "", prefs);
            assertEquals(new InvisibleChars.Options(true, false, false, true), reopened.invisibleOptions());
            assertTrue(reopened.chipForTest(FormatterPanel.NEWLINE_LABEL).isSelected());
            reopened.chipForTest(FormatterPanel.NEWLINE_LABEL).doClick();
            assertEquals(new InvisibleChars.Options(false, false, false, true),
                    new FormatterPanel(s -> { }, () -> "", prefs).invisibleOptions());
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void markersNeverEnterTextOrClipboardEvenWhenAllSwitchesAreOn() throws Exception {
        Preferences prefs = scratchPrefs();
        try {
            List<String> copied = new ArrayList<>();
            FormatterPanel panel = new FormatterPanel(copied::add, () -> "", prefs);
            for (String label : new String[] {FormatterPanel.NEWLINE_LABEL, FormatterPanel.TAB_LABEL,
                    FormatterPanel.SPACE_LABEL, FormatterPanel.SPECIAL_LABEL}) {
                panel.chipForTest(label).doClick();
            }
            assertTrue(panel.invisibleOptions().newline && panel.invisibleOptions().tab
                    && panel.invisibleOptions().space && panel.invisibleOptions().special);

            panel.setInput("{\"a\"\t:\t[1, 2], \"b\": \"x\u3000y\u00A0z\u200B\"}  ");
            String before = panel.inputText();
            panel.format();
            String formatted = panel.outputText();
            assertFalse("輸入是合法 JSON，應該有結果", formatted.isEmpty());
            assertEquals("開啟顯示後原文不變", before, panel.inputText());
            // 同樣的輸入在全部關閉時排出來的結果必須完全一樣
            FormatterPanel plain = new FormatterPanel(s -> { }, () -> "", scratchPrefs());
            plain.setInput("{\"a\"\t:\t[1, 2], \"b\": \"x\u3000y\u00A0z\u200B\"}  ");
            plain.format();
            assertEquals(plain.outputText(), formatted);

            panel.copyResult();
            assertEquals(List.of(formatted), copied);
            for (String marker : new String[] {"\u21B5", "\u2192", "\u00B7", "\u240D", "CR"}) {
                assertFalse("結果不可含標記 " + marker, formatted.contains(marker));
                assertFalse("原文不可含標記 " + marker, panel.inputText().contains(marker));
                assertFalse("剪貼簿不可含標記 " + marker, copied.get(0).contains(marker));
            }

            panel.setInput("a\"b\tc");
            panel.minify();
            panel.setInput("say \"hi\"\t");
            panel.escape();
            assertEquals("say \\\"hi\\\"\\t", panel.outputText());
            panel.unescape();
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    public void togglingDoesNotTouchTextAndPaintsMarkersOnlyWhenOn() throws Exception {
        Preferences prefs = scratchPrefs();
        try {
            FormatterPanel panel = new FormatterPanel(s -> { }, () -> "", prefs);
            javax.swing.JTextArea in = panel.inputAreaForTest();
            panel.setInput(SAMPLE);
            String raw = in.getText();
            in.setSize(520, 180);
            BufferedImage off = paint(in);
            panel.chipForTest(FormatterPanel.NEWLINE_LABEL).doClick();
            panel.chipForTest(FormatterPanel.TAB_LABEL).doClick();
            panel.chipForTest(FormatterPanel.SPACE_LABEL).doClick();
            panel.chipForTest(FormatterPanel.SPECIAL_LABEL).doClick();
            BufferedImage on = paint(in);
            assertEquals("開關只影響畫面，文字不變", raw, in.getText());
            assertTrue("開啟後應該多畫出標記", differs(off, on));
            for (String label : new String[] {FormatterPanel.NEWLINE_LABEL, FormatterPanel.TAB_LABEL,
                    FormatterPanel.SPACE_LABEL, FormatterPanel.SPECIAL_LABEL}) {
                panel.chipForTest(label).doClick();
            }
            assertEquals("關掉後文字不變", raw, in.getText());
            assertFalse("全部關掉後畫面回到原樣", differs(off, paint(in)));
        } finally {
            prefs.removeNode();
        }
    }

    private static BufferedImage paint(javax.swing.JTextArea area) {
        BufferedImage img = new BufferedImage(area.getWidth(), area.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        area.doLayout();
        area.paint(g);
        g.dispose();
        return img;
    }

    private static boolean differs(BufferedImage a, BufferedImage b) {
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }
}
