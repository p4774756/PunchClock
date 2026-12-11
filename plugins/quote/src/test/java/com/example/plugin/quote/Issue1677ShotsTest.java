package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * #1677 截圖（離線）：日股、韓股混在台股美股的自選表格裡，未選取與選取列（#1556 規則：選取底上的漲跌色要清楚）。
 * 寫到 target/shots-1677，有 /workspace/screenshots-1683 時也寫一份。
 */
public class Issue1677ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void shots() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("7203.T", "toyota-5d.json")
                .put("005930.KS", "samsung-5d.json").put("2330.TW", "tw-5d.json").put("AAPL", "aapl-5d.json");
        AtomicReference<String> store = new AtomicReference<>("7203.T\n005930.KS\n2330.TW\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, new Issue1556ShotsTest.ShotNames(),
                () -> 0L);
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "176,500".equals(panel.valueForTest(1, 2)));
            SwingUtilities.invokeAndWait(() -> write(panel, "warm.png"));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-unselected.png"));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            QuotePanelTest.waitUntil(() -> panel.chartForTest().candleCountForTest() > 0);
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-selected.png"));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-selected-toyota.png"));
        } finally {
            panel.stop();
        }
    }

    private static void write(QuotePanel panel, String name) {
        try {
            panel.setSize(860, 520);
            panel.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(panel, 860, 520, ClassicBevel.FACE);
            List<Path> dirs = new ArrayList<>();
            dirs.add(Paths.get("target", "shots-1677"));
            Path keep = Paths.get("/workspace/screenshots-1683");
            if (Files.isDirectory(keep) && !name.equals("warm.png")) {
                dirs.add(keep);
            }
            for (Path d : dirs) {
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
