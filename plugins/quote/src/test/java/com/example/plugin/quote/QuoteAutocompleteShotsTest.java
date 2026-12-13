package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** 自選搜尋自動補全下拉清單截圖：只有 -Dquote.ac.shot=輸出檔 且非 headless（Xvfb）時，真的打開彈出選單再用 Robot 截整個畫面。 */
public class QuoteAutocompleteShotsTest {

    static final class NvNames implements NameSearch {
        @Override
        public List<StockEntry> local(String q) {
            return new ArrayList<>();
        }

        @Override
        public boolean needsRemote(String q) {
            return true;
        }

        @Override
        public List<StockEntry> remote(String q) throws IOException {
            if (q.toLowerCase().startsWith("nv")) {
                return Arrays.asList(
                        new StockEntry("NVDA", "NVIDIA Corporation", "NASDAQ"),
                        new StockEntry("NVD", "GraniteShares 2x Short NVDA Daily ETF", "NASDAQ"),
                        new StockEntry("NVDL", "GraniteShares 2x Long NVDA Daily ETF", "NASDAQ"),
                        new StockEntry("NVDX", "T-Rex 2X Long NVIDIA Daily Target ETF", "BATS"),
                        new StockEntry("NVDU", "Direxion Daily NVDA Bull 2X Shares", "NASDAQ"));
            }
            return new ArrayList<>();
        }

        @Override
        public String nameOf(String symbol) {
            return null;
        }
    }

    @Test
    public void shot() throws Exception {
        String out = System.getProperty("quote.ac.shot");
        Assume.assumeTrue(out != null && !java.awt.GraphicsEnvironment.isHeadless());
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        AtomicReference<String> store = new AtomicReference<>("2330.TW\n6488.TWO\nAAPL");
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, new NvNames(), () -> 0L);
        panel.setRequireFocusForTest(false);
        JFrame frame = new JFrame("SysHelper");
        try {
            SwingUtilities.invokeAndWait(() -> {
                NightTheme.apply(panel);
                frame.setUndecorated(true);
                frame.getContentPane().setBackground(ClassicBevel.FACE);
                frame.add(panel);
                frame.setSize(860, 520);
                frame.setLocation(20, 20);
                frame.setVisible(true);
            });
            Thread.sleep(800);
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("nvidia");
                panel.searchNowForTest();
            });
            QuotePanelTest.waitUntil(() -> panel.candidatesForTest().size() >= 5 && panel.popupVisibleForTest());
            SwingUtilities.invokeAndWait(() -> {
                panel.downForTest();
                panel.downForTest();
            });
            Thread.sleep(500);
            Robot robot = new Robot();
            Rectangle all = new Rectangle(0, 0, 900, 560);
            BufferedImage img = robot.createScreenCapture(all);
            ImageIO.write(img, "png", Paths.get(out).toFile());
            System.out.println("popup visible=" + panel.popupVisibleForTest() + " candidates=" + panel.candidatesForTest());
        } finally {
            SwingUtilities.invokeAndWait(frame::dispose);
            panel.stop();
        }
    }
}
