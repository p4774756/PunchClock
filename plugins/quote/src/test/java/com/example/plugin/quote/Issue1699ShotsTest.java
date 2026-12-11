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

/** #1699：K 線縮放／平移／窄視窗多位數價格截圖（寫到 target/shots-1699 與 /workspace/screenshots-1699）。 */
public class Issue1699ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void shots() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("2330.TW\n^TWII\nAAPL");
        try {
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest() && !"—".equals(p.valueForTest(1, 2)));
            Issue1690PanelTest.selectAndWait(p, 0);
            Thread.sleep(500);
            // 每張圖都在同一個 EDT 工作裡「塞資料→設定檢視→截圖」，避免背景載入蓋掉
            shot(p, 860, 640, 600, 100, -1, 0, null, "01-default.png");
            shot(p, 860, 640, 600, 100, 0, 0, null, "02-full-all.png");
            shot(p, 860, 640, 600, 100, 60, 0, null, "03-zoomed-latest.png");
            shot(p, 860, 640, 600, 100, 60, 0, 7, "03b-zoomed-hover.png");
            shot(p, 860, 640, 600, 100, 60, 330, null, "04-panned-old-high.png");
            shot(p, 860, 640, 600, 100, 25, 120, null, "05-min-bars.png");
            // 窄視窗＋多位數價格：121.59、23,500、185,000、1,250,000
            double[] bases = {121.59, 23500, 185000, 1_250_000};
            for (int i = 0; i < bases.length; i++) {
                shot(p, 340, 640, 300, bases[i], 80, 0, null, "06-narrow-" + i + "-" + (long) bases[i] + ".png");
            }
            // 較高的窄視窗，看右側價格標籤與邊框的距離
            shot(p, 340, 980, 300, 121.59, 80, 0, null, "06b-narrow-tall-121.png");
            shot(p, 340, 980, 300, 185000, 80, 0, null, "06b-narrow-tall-185000.png");
            shot(p, 340, 980, 300, 23500, 30, 40, null, "06b-narrow-tall-23500-zoomed.png");
            // 真實 5 位數指數（加權）窄視窗
            Issue1690PanelTest.selectAndWait(p, 1);
            Thread.sleep(500);
            SwingUtilities.invokeAndWait(() -> write(p, 340, 640, "07-narrow-twii-default.png"));
            SwingUtilities.invokeAndWait(() -> p.chartForTest().setViewForTest(30, 0));
            SwingUtilities.invokeAndWait(() -> write(p, 340, 640, "08-narrow-twii-zoomed.png"));
        } finally {
            p.stop();
        }
    }

    /** visible：-1＝預設、0＝全部、其他＝可視根數。 */
    static void shot(QuotePanel p, int w, int h, int n, double base, int visible, int end, Integer hoverFromEnd, String name)
            throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            KLineChart c = p.chartForTest();
            c.setData(Issue1699Support.series(n, base, 5), 28800, Candles.Period.DAY);
            p.setSize(w, h);
            p.doLayout();
            WindowChrome.renderOffscreen(p, w, h, ClassicBevel.FACE);
            if (visible == 0) {
                c.zoomAll();
            } else if (visible > 0) {
                c.setViewForTest(visible, end);
            }
            if (hoverFromEnd != null) {
                c.hoverForTest(hoverFromEnd);
            }
            write(p, w, h, name);
        });
    }

    static void write(QuotePanel panel, int w, int h, String name) {
        try {
            panel.setSize(w, h);
            panel.doLayout();
            WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
            List<Path> dirs = new ArrayList<>();
            dirs.add(Paths.get("target", "shots-1699"));
            Path keep = Paths.get("/workspace/screenshots-1699");
            if (Files.isDirectory(keep)) {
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
