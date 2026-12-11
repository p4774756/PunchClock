package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertTrue;

/** #1693：行情表格在核心主題下有表頭分隔線與內容欄線；未選取／選取紅綠字列都截圖（寫到 target 與 /workspace/screenshots-1693）。 */
public class Issue1693ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void shots() throws Exception {
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        AtomicReference<String> store = new AtomicReference<>("2330.TW\n6488.TWO\nAAPL");
        QuotePanel[] holder = new QuotePanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new QuotePanel(new Watchlist(store::get, store::set), src,
                new Issue1556ShotsTest.ShotNames(), () -> 0L));
        QuotePanel panel = holder[0];
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                NightTheme.apply(panel);
                panel.refreshQuotes(true);
            });
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(0, 3)));
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-warm.png"));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(panel.tableForTest().getShowVerticalLines());
                write(panel, "quote-unselected.png");
            });
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-selected-down-2330.png"));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            SwingUtilities.invokeAndWait(() -> write(panel, "quote-selected-up-6488.png"));
        } finally {
            panel.stop();
        }
    }

    private static void write(QuotePanel component, String name) {
        try {
            component.setSize(860, 480);
            component.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(component, 860, 480, ClassicBevel.FACE);
            for (Path d : new Path[] {Paths.get("target", "shots-1693"), Paths.get("/workspace/screenshots-1693")}) {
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
