package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * #1688／#1690 截圖（離線）：指數中文名稱＋選取列對比（#1556 規則）、「K 線」與「指標與說明」子分頁的一般與窄寬度。
 * 寫到 target/shots-1690，有 /workspace/screenshots-1690 時也寫一份。
 */
public class Issue1690ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void shots() throws Exception {
        QuotePanel p = Issue1690PanelTest.panel("^TWII\n^SOX\n^N225\n^KS11\n2330.TW\nAAPL");
        try {
            SwingUtilities.invokeAndWait(() -> p.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest() && !"—".equals(p.valueForTest(3, 2)));
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "warm.png"));
            QuotePanelTest.waitUntil(() -> !p.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "01-list-indices-unselected.png"));
            for (int row = 0; row < 6; row++) {
                Issue1690PanelTest.selectAndWait(p, row);
                String name = String.format("02-list-selected-row%d-%s.png", row,
                        String.valueOf(p.valueForTest(row, 0)).replace("^", "").replace(".", ""));
                SwingUtilities.invokeAndWait(() -> write(p, 860, 640, name));
            }
            Issue1690PanelTest.selectAndWait(p, 4);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "03-kline-normal.png"));
            SwingUtilities.invokeAndWait(() -> p.chartForTest().hoverForTest(10));
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "03-kline-normal-hover.png"));
            SwingUtilities.invokeAndWait(() -> p.chartForTest().hoverForTest(0));
            SwingUtilities.invokeAndWait(() -> write(p, 340, 640, "04-kline-narrow.png"));
            SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(Candles.Period.WEEK));
            QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0);
            Thread.sleep(200);
            SwingUtilities.invokeAndWait(() -> write(p, 860, 640, "03-kline-normal-week.png"));
            SwingUtilities.invokeAndWait(() -> p.setPeriodForTest(Candles.Period.DAY));
            QuotePanelTest.waitUntil(() -> p.chartForTest().candleCountForTest() > 0);
            Thread.sleep(200);

            SwingUtilities.invokeAndWait(() -> p.detailTabsForTest().setSelectedIndex(2));
            shootIndicators(p, 860, "05-indicators-normal");
            shootIndicators(p, 340, "06-indicators-narrow");
            Issue1690PanelTest.selectAndWait(p, 0);
            shootIndicators(p, 860, "07-indicators-index-twii");
            Issue1690PanelTest.selectAndWait(p, 5);
            shootIndicators(p, 860, "08-indicators-aapl");
        } finally {
            p.stop();
        }
    }

    /** 從上到下捲動截圖，直到最底。 */
    private static void shootIndicators(QuotePanel p, int w, String prefix) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            write(p, w, 640, null);
            Issue1690PanelTest.checkCards(p.indicatorsForTest());
        });
        JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, p.indicatorsForTest());
        int[] part = {1};
        while (true) {
            final int n = part[0];
            SwingUtilities.invokeAndWait(() -> write(p, w, 640, prefix + "-" + n + ".png"));
            boolean[] done = {false};
            SwingUtilities.invokeAndWait(() -> {
                javax.swing.JViewport vp = sp.getViewport();
                int y = vp.getViewPosition().y;
                int max = p.indicatorsForTest().getHeight() - vp.getHeight();
                if (y >= max) {
                    done[0] = true;
                    vp.setViewPosition(new java.awt.Point(0, 0));
                } else {
                    vp.setViewPosition(new java.awt.Point(0, Math.min(max, y + vp.getHeight() - 40)));
                }
            });
            if (done[0] || part[0] >= 8) {
                break;
            }
            part[0]++;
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
            List<Path> dirs = new ArrayList<>();
            dirs.add(Paths.get("target", "shots-1690"));
            Path keep = Paths.get("/workspace/screenshots-1690");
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
