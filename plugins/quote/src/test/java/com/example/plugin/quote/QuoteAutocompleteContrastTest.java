package com.example.plugin.quote;

import com.example.plugin.ui.StateColors;
import org.junit.Test;

import java.awt.Color;
import java.awt.Component;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 自選搜尋自動補全下拉清單：BBS 深黑與經典灰底，一般列與選取列的每一段文字對比都 ≥ 4.5。 */
public class QuoteAutocompleteContrastTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static final Pattern FONT = Pattern.compile("<font color=\"#([0-9a-f]{6})\">([^<]*)</font>");

    private static void checkHtml(String label, String html, Color bg) {
        Matcher m = FONT.matcher(html);
        int parts = 0;
        while (m.find()) {
            Color fg = new Color(Integer.parseInt(m.group(1), 16));
            double ratio = StateColors.contrast(fg, bg);
            assertTrue(label + " '" + m.group(2) + "' " + fg + " on " + bg + " ratio=" + ratio,
                    ratio >= StateColors.MIN_CONTRAST);
            parts++;
        }
        assertTrue(label + " has colored parts: " + html, parts > 0);
    }

    private static void checkPalette(String theme, QuotePalette pal) {
        StockEntry nvda = new StockEntry("NVDA", "NVIDIA Corporation", "NASDAQ");
        StockEntry tsmc = new StockEntry("2330.TW", "台積電", "上市");
        StockEntry noName = new StockEntry("AAPL", "", "NASDAQ");
        for (StockEntry e : new StockEntry[] {nvda, tsmc, noName}) {
            checkHtml(theme + " normal", QuotePanel.candidateHtml(e, false, pal), pal.acBg);
            checkHtml(theme + " selected", QuotePanel.candidateHtml(e, true, pal), pal.acSelBg);
        }
        checkHtml(theme + " message", QuotePanel.candidateHtml("找不到符合的股票", false, pal), pal.acBg);
        // 底色本身：深色主題是深底、經典是淺底
        assertEquals(theme, theme.equals("dark"), StateColors.luminance(pal.acBg) < 0.179);
    }

    @Test
    public void darkPaletteReadable() {
        checkPalette("dark", QuotePalette.of(true));
    }

    @Test
    public void classicPaletteReadable() {
        checkPalette("classic", QuotePalette.of(false));
    }

    /** 實際 renderer 畫出來的底色與文字，在目前主題下也要可讀；彈出選單本身底色跟著主題。 */
    @Test
    public void rendererUsesCurrentTheme() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> store = new java.util.concurrent.atomic.AtomicReference<>("2330.TW");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), new Fixtures.FakeSource(), () -> 0L);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                QuotePalette pal = QuotePalette.current();
                javax.swing.JList<Object> list = new javax.swing.JList<>();
                QuotePanel.CandidateRenderer r = new QuotePanel.CandidateRenderer();
                StockEntry nvda = new StockEntry("NVDA", "NVIDIA Corporation", "NASDAQ");
                for (boolean sel : new boolean[] {false, true}) {
                    Component c = r.getListCellRendererComponent(list, nvda, 0, sel, false);
                    Color bg = c.getBackground();
                    assertEquals(sel ? pal.acSelBg : pal.acBg, bg);
                    checkHtml("renderer sel=" + sel, ((javax.swing.JLabel) c).getText(), bg);
                    assertTrue(!Color.WHITE.equals(bg) || !pal.dark);
                }
                Component msg = r.getListCellRendererComponent(list, "找不到符合的股票", 0, false, false);
                checkHtml("renderer message", ((javax.swing.JLabel) msg).getText(), msg.getBackground());
                assertEquals(pal.acBg, panel.popupForTest().getBackground());
            });
        } finally {
            panel.stop();
        }
    }
}
