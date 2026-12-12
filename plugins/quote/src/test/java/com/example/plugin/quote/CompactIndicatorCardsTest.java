package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 指標格精簡：格子上只放名稱、「?」與數值；白話說明與補充資料改放滑鼠提示，點「?」也看得到。 */
public class CompactIndicatorCardsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    static boolean hasTextArea(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof JTextArea) {
                return true;
            }
            if (k instanceof Container && hasTextArea((Container) k)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void cardsAreCompactAndExplanationsLiveInTooltips() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        try {
            Issue1690PanelTest.selectAndWait(p, 0);
            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(1));
            SwingUtilities.invokeAndWait(() -> {
                WindowChrome.renderOffscreen(p, 860, 640, ClassicBevel.FACE);
                WindowChrome.renderOffscreen(p, 860, 640, ClassicBevel.FACE);
            });
            IndicatorPanel ind = p.indicatorsForTest();
            // 面板讀取在 EDT 上做，避免背景更新同時重建格子
            SwingUtilities.invokeAndWait(() -> check(p, ind));
        } finally {
            p.stop();
        }
    }

    static void check(QuotePanel p, IndicatorPanel ind) {
            for (JComponent c : ind.cardsForTest()) {
                assertFalse("格子上不再放白話說明段落", hasTextArea(c));
            }
            String visible = ind.allTextForTest();
            for (MetricText.Metric m : new MetricText.Metric[] {MetricText.DAY_RANGE, MetricText.PE, MetricText.YIELD,
                    MetricText.MA20, MetricText.INSTITUTIONAL}) {
                assertFalse(m.name + " 的說明不應直接顯示", visible.contains(m.brief));
                JComponent card = ind.cardForTest(m.name);
                assertNotNull(card);
                String tip = ind.tooltipForTest(m.name);
                assertNotNull(tip);
                assertTrue(tip.startsWith("<html>"));
                assertTrue(tip.contains(m.brief));
                assertTrue(tip.contains(m.detail));
                // 卡片與每個子元件（名稱、「?」、數值）都有同一段提示，滑到哪裡都看得到
                assertEquals(3, card.getComponentCount());
                for (Component k : card.getComponents()) {
                    assertEquals(tip, ((JComponent) k).getToolTipText());
                }
                JComponent help = ind.helpForTest(m.name);
                assertEquals(IndicatorPanel.HELP_MARK, ((javax.swing.JLabel) help).getText());
                assertTrue("「?」在格子內", help.getX() + help.getWidth() <= card.getWidth());
                // 單行格子：高度只比一行字多一點
                assertTrue(m.name + " 格子應為單行，高 " + card.getHeight(), card.getHeight() <= 34);
            }
            // 補充資料（資料月份、均線位置）進提示
            String rev = ind.tooltipForTest(MetricText.REVENUE.name);
            assertTrue(rev, rev.contains("資料月份 2026/10"));
            String ma = ind.tooltipForTest(MetricText.MA20.name);
            assertTrue(ma, ma.contains("現價在均線"));

            // 點「?」：同一段說明，提示框不搶焦點
            String clicked = ind.clickHelpForTest(MetricText.PE.name);
            assertNotNull(clicked);
            assertTrue(clicked, clicked.startsWith(MetricText.PE.name));
            assertTrue(clicked.contains(MetricText.PE.brief));
            assertTrue(clicked.contains(MetricText.PE.detail));
            String clickedRev = ind.clickHelpForTest(MetricText.REVENUE.name);
            assertTrue(clickedRev, clickedRev.contains("資料月份 2026/10"));
            WindowChrome.renderOffscreen(p, p.getWidth(), p.getHeight(), ClassicBevel.FACE);
            Issue1690PanelTest.checkCards(ind);

            // 窄寬度也維持精簡、不截字
            WindowChrome.renderOffscreen(p, 340, 640, ClassicBevel.FACE);
            WindowChrome.renderOffscreen(p, 340, 640, ClassicBevel.FACE);
            WindowChrome.renderOffscreen(p, p.getWidth(), p.getHeight(), ClassicBevel.FACE);
            Issue1690PanelTest.checkCards(ind);
    }
}
