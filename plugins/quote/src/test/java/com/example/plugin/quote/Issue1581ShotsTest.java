package com.example.plugin.quote;

import com.example.plugin.PluginSettings;
import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

/**
 * #1581 截圖（離線，只在 {@code -Dshots1581=true} 時跑，因為會改全域 UIManager）：
 * 自選清單改存在外掛設定檔後，日間（Swing 預設）與夜間（核心 NightTheme）下的表格與選取列。
 */
public class Issue1581ShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shots() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("shots1581"));
        PluginSettings settings = PluginSettings.inDir(tmp.newFolder("plugins-data", "quote").toPath());
        // 模擬舊版 java.util.prefs 裡的自選清單第一次被帶過來
        settings.adoptOnce("prefs", () -> Map.of(Watchlist.KEY, "2330.TW\n6488.TWO\nAAPL"));
        shoot(settings, "quote-day");
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        shoot(settings, "quote-night");
    }

    private void shoot(PluginSettings settings, String prefix) throws Exception {
        Fixtures.FakeSource src = new Fixtures.FakeSource().put("6488.TWO", "6488two.json").put("2330.TW", "tw-5d.json")
                .put("AAPL", "aapl-5d.json");
        QuotePanel[] holder = new QuotePanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new QuotePanel(new Watchlist(settings), src,
                new Issue1556ShotsTest.ShotNames(), () -> 0L));
        QuotePanel panel = holder[0];
        panel.setRequireFocusForTest(false);
        try {
            SwingUtilities.invokeAndWait(() -> {
                if (prefix.endsWith("night")) {
                    NightTheme.apply(panel);
                }
                panel.refreshQuotes(true);
            });
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest() && "-10.00".equals(panel.valueForTest(0, 3)));
            SwingUtilities.invokeAndWait(() -> write(panel, prefix + "-warm.png"));
            QuotePanelTest.waitUntil(() -> !panel.refreshingForTest());
            SwingUtilities.invokeAndWait(() -> write(panel, prefix + "-unselected.png"));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(0));
            SwingUtilities.invokeAndWait(() -> write(panel, prefix + "-selected-down-2330.png"));
            SwingUtilities.invokeAndWait(() -> panel.selectRowForTest(1));
            SwingUtilities.invokeAndWait(() -> write(panel, prefix + "-selected-up-6488.png"));
        } finally {
            panel.stop();
        }
    }

    private static void write(QuotePanel component, String name) {
        try {
            component.setSize(860, 520);
            component.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(component, 860, 520, ClassicBevel.FACE);
            for (Path d : new Path[] {Paths.get("target", "shots-1581"), Paths.get("/workspace/batch6/shots/1581")}) {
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
