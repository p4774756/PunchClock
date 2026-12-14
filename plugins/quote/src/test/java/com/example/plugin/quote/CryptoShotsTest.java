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
import java.util.concurrent.atomic.AtomicReference;

/**
 * 行情 1.7.0 加密貨幣截圖（加 -DshotsCrypto=true 才執行；-DshotsCrypto.theme=classic／bbs）：
 * 自選清單選取加密貨幣列的對比，以及 BTC-USD 的 K 線與 Shift 拖曳區間。
 */
public class CryptoShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("syshelper.theme", System.getProperty("shotsCrypto.theme", "bbs"));
    }

    @Test
    public void shots() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("shotsCrypto"));
        boolean night = !"classic".equals(System.getProperty("shotsCrypto.theme", "bbs"));
        if (night) {
            SwingUtilities.invokeAndWait(NightTheme::installLook);
        }
        String prefix = night ? "bbs" : "classic";
        Fixtures.FakeSource src = Issue1690PanelTest.source().put("BTC-USD", "btc-usd-1y.json")
                .put("ETH-USD", "btc-usd-5d.json");
        AtomicReference<String> store = new AtomicReference<>("2330.TW\nBTC-USD\nAAPL\nETH-USD");
        QuotePanel p = new QuotePanel(new Watchlist(store::get, store::set), src, Issue1690PanelTest.names(),
                Issue1690PanelTest.offlineFundamentals(), () -> 0L);
        p.setRequireFocusForTest(false);
        try {
            if (night) {
                SwingUtilities.invokeAndWait(() -> NightTheme.apply(p));
            }
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest() && !"—".equals(p.valueForTest(3, 2)));
            for (int row : new int[] {1, 3}) {
                final int r = row;
                SwingUtilities.invokeAndWait(() -> p.selectRowForTest(r));
                Thread.sleep(300);
                SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(0));
                SwingUtilities.invokeAndWait(() -> write(p, 860, 420, prefix + "-list-selected-crypto-row" + r + ".png"));
            }
            Issue1690PanelTest.selectAndWait(p, 1);
            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(1));
            Thread.sleep(400);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-btc-usd.png"));
            SwingUtilities.invokeAndWait(() -> {
                p.setSize(860, 640);
                p.doLayout();
                WindowChrome.renderOffscreen(p, 860, 640, ClassicBevel.FACE);
                KLineChart ch = p.chartForTest();
                int plotW = ch.getWidth() - ch.rightAxisForTest() - 8;
                ch.shiftDragForTest(8 + (int) (plotW * 0.3), 8 + (int) (plotW * 0.85));
            });
            Thread.sleep(200);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, prefix + "-kline-btc-usd-range.png"));
        } finally {
            p.stop();
        }
    }

    static void write(QuotePanel panel, int w, int h, String name) {
        try {
            panel.setSize(w, h);
            panel.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            for (Path d : new Path[] {Paths.get("target", "shots-crypto"), Paths.get("/workspace/quote-crypto-pw")}) {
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
