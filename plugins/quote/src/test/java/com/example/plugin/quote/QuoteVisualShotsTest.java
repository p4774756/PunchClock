package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

/**
 * #1618 行情分頁固定截圖：假報價、固定時鐘，未選取與選取列（下跌、上漲）各一張，確認選取底上的漲跌色仍清楚。
 * 只有帶 {@code -Dvisual.out=資料夾} 時才輸出。
 */
public class QuoteVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void quoteTable() throws Exception {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path dir = Paths.get(out);
        Files.createDirectories(dir);
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        AtomicReference<String> store = new AtomicReference<>("2330.TW\n6488.TWO\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, new Issue1556ShotsTest.ShotNames(),
                () -> 0L);
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(0, 3)));
            SwingUtilities.invokeAndWait(() -> render(panel));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> write(dir, "quote-table.png", render(panel)));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            SwingUtilities.invokeAndWait(() -> write(dir, "quote-table-selected-down.png", render(panel)));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            // #1654：K 線是背景載入的，等它畫出來再截圖，避免有時停在「讀取中…」造成基準比對時好時壞。
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> write(dir, "quote-table-selected-up.png", render(panel)));
            // #1782：雙擊後的「K 線」分頁（上方標的下拉選單＋滿版 K 線）
            SwingUtilities.invokeAndWait(() -> panel.openChartForTest(0));
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 0);
            SwingUtilities.invokeAndWait(() -> write(dir, "quote-chart-tab.png", render(panel)));
        } finally {
            panel.stop();
        }
    }

    private static BufferedImage render(QuotePanel panel) {
        panel.setSize(860, 520);
        panel.doLayout();
        return WindowChrome.renderOffscreen(panel, 860, 520, ClassicBevel.FACE);
    }

    private static void write(Path dir, String name, BufferedImage img) {
        try {
            ImageIO.write(img, "png", dir.resolve(name).toFile());
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
