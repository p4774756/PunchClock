package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1855 截圖（加 -Dshots1855=true 才執行；用 -Dshots1855.theme=classic／bbs 選主題）：K 線上方的現價／漲跌／漲跌幅、Shift 拖曳區間、
 * 以及自選清單選取列對比，經典灰底與 BBS 深黑兩個主題。寫到 target/shots-1855，/workspace/quote-kline-pw 存在時也寫一份。
 */
public class Issue1855ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
        // 主題在類別載入時鎖定，所以一次只能拍一個主題：-Dshots1855.theme=classic 或 bbs（預設 bbs）
        System.setProperty("syshelper.theme", System.getProperty("shots1855.theme", "bbs"));
    }

    @Test
    public void shots() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("shots1855"));
        boolean night = !"classic".equals(System.getProperty("shots1855.theme", "bbs"));
        if (night) {
            SwingUtilities.invokeAndWait(NightTheme::installLook);
        }
        shoot(night ? "bbs" : "classic", night);
    }

    private void shoot(String prefix, boolean night) throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\n^TWII\nAAPL");
        try {
            if (night) {
                SwingUtilities.invokeAndWait(() -> NightTheme.apply(p));
            }
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest() && !"—".equals(p.valueForTest(2, 2)));
            // 清單選取列（紅／綠文字在選取底色上的對比）
            for (int row = 0; row < 3; row++) {
                final int r = row;
                SwingUtilities.invokeAndWait(() -> p.selectRowForTest(r));
                Thread.sleep(300);
                SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(0));
                SwingUtilities.invokeAndWait(() -> write(p, 860, 420, prefix + "-list-selected-row" + r + ".png"));
            }
            for (int row0 = 0; row0 < 3; row0++) {
                final int row = row0;
                Issue1690PanelTest.selectAndWait(p, row);
                SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(1));
                Thread.sleep(300);
                SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-day-row" + row + "-nosel.png"));
                drag(p, 860, 640, 0.25, 0.7);
                SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-day-row" + row + "-range.png"));
            }
            // 週 K、月 K（第一檔）
            Issue1690PanelTest.selectAndWait(p, 0);
            for (Candles.Period per : new Candles.Period[] {Candles.Period.WEEK, Candles.Period.MONTH}) {
                SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(per));
                QuotePanelTest.waitUntil(() -> p.chartForTest().messageForTest() == null && p.chartForTest().candleCountForTest() > 0);
                Thread.sleep(300);
                drag(p, 860, 640, 0.2, 0.8);
                SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-" + per.name().toLowerCase() + "-range.png"));
            }
            // 放大後平移、往左拖（反向）選區間，以及窄視窗
            SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(Candles.Period.DAY));
            QuotePanelTest.waitUntil(() -> p.chartForTest().messageForTest() == null && p.chartForTest().candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> p.chartForTest().setViewForTest(60, 20));
            Thread.sleep(200);
            drag(p, 860, 640, 0.8, 0.3);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-day-zoomed-reverse-range.png"));
            SwingUtilities.invokeAndWait(() -> p.chartForTest().clearSelection());
            SwingUtilities.invokeAndWait(() -> p.chartForTest().setViewForTest(60, 0));
            drag(p, 340, 640, 0.2, 0.85);
            SwingUtilities.invokeAndWait(() -> write(p, 340, 640, prefix + "-kline-narrow-range.png"));
        } finally {
            p.stop();
        }
    }

    /** 以真實的 Shift 拖曳事件在圖上由 fromFrac 拖到 toFrac（可視寬度的比例）。 */
    private static void drag(QuotePanel p, int w, int h, double fromFrac, double toFrac) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            KLineChart ch = p.chartForTest();
            p.setSize(w, h);
            p.doLayout();
            WindowChrome.renderOffscreen(p, w, h, ClassicBevel.FACE);
            int plotW = ch.getWidth() - ch.rightAxisForTest() - 8;
            ch.shiftDragForTest(8 + (int) (plotW * fromFrac), 8 + (int) (plotW * toFrac));
        });
    }

    static void write(QuotePanel panel, int w, int h, String name) {
        try {
            panel.setSize(w, h);
            panel.doLayout();
            WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            for (Path d : new Path[] {Paths.get("target", "shots-1855"), Paths.get("/workspace/quote-kline-pw")}) {
                if (d.isAbsolute() && !Files.isDirectory(d)) {
                    continue;
                }
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
