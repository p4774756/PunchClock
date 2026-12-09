package com.example.plugin.quote;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** #1556 截圖（離線）：名稱查詢下拉、中文名稱、選取列漲跌色。檔案寫到 target 與 /workspace/batch5/shots/1556（有這個資料夾才寫）。 */
public class Issue1556ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    /** 名單用內附的真實台股名單；美股查詢回固定的 Yahoo 回應內容。 */
    static final class ShotNames implements NameSearch {
        private final TwStockDirectory dir = new TwStockDirectory(null, u -> {
            throw new java.io.IOException("offline");
        }, () -> 0L, () -> DefaultNameSearch.class.getResourceAsStream(DefaultNameSearch.BUNDLED));

        @Override
        public List<StockEntry> local(String q) {
            dir.load();
            return dir.search(q, 8);
        }

        @Override
        public boolean needsRemote(String q) {
            return q.chars().allMatch(c -> c < 128) && q.chars().anyMatch(Character::isLetter);
        }

        @Override
        public List<StockEntry> remote(String q) throws java.io.IOException {
            return YahooSearch.parse("{\"quotes\":["
                    + "{\"quoteType\":\"EQUITY\",\"symbol\":\"AAPL\",\"longname\":\"Apple Inc.\",\"exchDisp\":\"NASDAQ\"},"
                    + "{\"quoteType\":\"EQUITY\",\"symbol\":\"APLE\",\"longname\":\"Apple Hospitality REIT, Inc.\",\"exchDisp\":\"NYSE\"},"
                    + "{\"quoteType\":\"ETF\",\"symbol\":\"APLY\",\"longname\":\"YieldMax AAPL Option Income Strategy ETF\",\"exchDisp\":\"NYSE Arca\"}]}");
        }

        @Override
        public String nameOf(String symbol) {
            dir.load();
            return dir.nameOf(symbol);
        }
    }

    @Test
    public void shots() throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        AtomicReference<String> store = new AtomicReference<>("2330.TW\n6488.TWO\nAAPL");
        QuotePanel panel = new QuotePanel(new Watchlist(store::get, store::set), src, new ShotNames(), () -> 0L);
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> panel.refreshQuotes(true));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(0, 3)));
            // 第一次離屏繪製會觸發「顯示時抓一次」，先等它跑完
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "warm.png", null));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());

            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "table-unselected.png", null));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "table-selected-down-2330.png", null));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "table-selected-up-6488.png", null));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(2));
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "table-selected-up-aapl.png", null));

            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("國巨");
                panel.searchNowForTest();
            });
            QuotePanelTest.waitUntil(() -> !panel.candidatesForTest().isEmpty());
            SwingUtilities.invokeAndWait(() -> {
                panel.downForTest();
                write(panel, 860, 520, "dropdown-guoju.png", panel);
            });
            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("apple");
                panel.searchNowForTest();
            });
            QuotePanelTest.waitUntil(() -> panel.candidatesForTest().size() >= 3);
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "dropdown-apple.png", panel));
            SwingUtilities.invokeAndWait(() -> {
                panel.setInputForTest("不存在的公司");
                panel.searchNowForTest();
            });
            QuotePanelTest.waitUntil(() -> panel.candidatesForTest().size() == 1);
            SwingUtilities.invokeAndWait(() -> write(panel, 860, 520, "dropdown-notfound.png", panel));
        } finally {
            panel.stop();
        }
    }

    private static void write(QuotePanel component, int w, int h, String name, QuotePanel withPopup) {
        try {
            component.setSize(w, h);
            component.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(component, w, h, ClassicBevel.FACE);
            if (withPopup != null) {
                Point where = new Point();
                BufferedImage pop = component.popupImageForTest(where);
                Graphics2D g = img.createGraphics();
                g.drawImage(pop, where.x, where.y, null);
                g.dispose();
            }
            List<Path> dirs = new ArrayList<>();
            dirs.add(Paths.get("target", "shots-1556"));
            Path keep = Paths.get("/workspace/batch5/shots/1556");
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
