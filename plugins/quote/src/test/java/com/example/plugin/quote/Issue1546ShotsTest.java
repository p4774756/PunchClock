package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

/** #1546 行情分頁離線截圖（固定 JSON，不連網）。 */
public class Issue1546ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void renderPanel() throws Exception {
        QuoteSource src = (symbol, range) -> {
            String name;
            if ("5d".equals(range)) {
                name = symbol.equals("2330.TW") ? "tw-5d.json" : symbol.equals("6488.TWO") ? "6488two.json" : "aapl-5d.json";
            } else {
                name = symbol.equals("AAPL") ? "aapl-1d-1y.json" : "tw-1d-3mo.json";
            }
            try {
                return ChartData.parse(Fixtures.read(name));
            } catch (IOException e) {
                throw e;
            }
        };
        AtomicReference<String> store = new AtomicReference<>("2330.TW\n6488.TWO\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, () -> 0L);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "GLOBALWAFERS CO LTD".equals(panel.valueForTest(1, 1)));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 30);
            // 第一次離屏繪製會觸發「顯示時抓一次」，等它跑完再正式截圖
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 600, "quote-day.png"));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && panel.statusForTest().startsWith("更新於"));
            SwingUtilities.invokeAndWait(() -> {
                panel.chartForTest().hoverForTest(5);
                write(panel, 860, 600, "quote-day.png");
                write(panel, 560, 560, "quote-narrow.png");
                panel.selectRowForTest(2);
            });
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 200);
            SwingUtilities.invokeAndWait(() -> panel.setPeriodForTest(Candles.Period.WEEK));
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 40
                    && panel.chartForTest().candleCountForTest() < 60);
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 600, "quote-week.png"));
            SwingUtilities.invokeAndWait(() -> panel.setPeriodForTest(Candles.Period.MONTH));
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 10
                    && panel.chartForTest().candleCountForTest() < 15);
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 600, "quote-month.png"));
        } finally {
            panel.stop();
        }
    }

    private static void write(JPanel component, int w, int h, String name) {
        try {
            component.setSize(w, h);
            component.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(component, w, h, ClassicBevel.FACE);
            Path dir = Paths.get("target", "shots-1546");
            Files.createDirectories(dir);
            ImageIO.write(img, "png", dir.resolve(name).toFile());
            Path keep = Paths.get("/workspace/batch4/shots/1546");
            if (Files.isDirectory(keep)) {
                ImageIO.write(img, "png", keep.resolve(name).toFile());
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
