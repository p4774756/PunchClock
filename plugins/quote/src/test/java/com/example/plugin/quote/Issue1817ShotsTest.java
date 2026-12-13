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

/** #1817 截圖：BBS 深黑主題的「指標與說明」與 K 線（平移後 Y 軸、52週低不裁切）。寫到 target/shots-1817，/workspace 存在時也寫 verify-*.png。 */
public class Issue1817ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void shots() throws Exception {
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\nAAPL");
        SwingUtilities.invokeAndWait(() -> NightTheme.apply(p));
        try {
            Issue1690PanelTest.selectAndWait(p, 0);
            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(2));
            Thread.sleep(150);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "verify-stock-metrics.png"));
            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(1));
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, null));
            SwingUtilities.invokeAndWait(() -> {
                p.chartForTest().setViewForTest(60, 0);
                write(p, 860, 640, "kline-before-pan.png");
                p.chartForTest().panToForTest(25);
                write(p, 860, 640, "verify-stock-kline.png");
            });
        } finally {
            p.stop();
        }
    }

    static void write(QuotePanel panel, int w, int h, String name) {
        try {
            panel.setSize(w, h);
            panel.doLayout();
            WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            if (name == null) {
                return;
            }
            Path d = Paths.get("target", "shots-1817");
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
            Path ws = Paths.get("/workspace");
            if (name.startsWith("verify-") && Files.isDirectory(ws) && Files.isWritable(ws)) {
                ImageIO.write(img, "png", ws.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
