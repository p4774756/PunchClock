package com.example.plugin.bbs;

import com.example.plugin.PluginSettings;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * #1752 BBS 終端機：未連線時的站台列與終端畫面。
 * 只有帶 {@code -Dvisual.out=資料夾} 時才輸出，跟 client/src/test/resources/visual-baseline/ 逐像素比對。
 */
public class BbsVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void idle() throws Exception {
        Path out = outDir();
        SiteStore sites = new SiteStore(PluginSettings.inDir(freshDir("bbs")), null);
        BbsPanel.Connector connector = (site, listener) -> new BbsPanelLifecycleTest.FakeTransport(listener);
        edt(() -> {
            BbsPanel panel = new BbsPanel(sites, s -> { }, BbsPanelLifecycleTest.SYNC, connector);
            write(out, "bbs-idle.png", panel, 640, 420);
        });
    }

    @Test
    public void siteManager() throws Exception {
        Path out = outDir();
        SiteStore sites = new SiteStore(PluginSettings.inDir(freshDir("bbs-sites")), null);
        BbsPanel.Connector connector = (site, listener) -> new BbsPanelLifecycleTest.FakeTransport(listener);
        edt(() -> {
            BbsPanel panel = new BbsPanel(sites, s -> { }, BbsPanelLifecycleTest.SYNC, connector);
            panel.showManager(true);
            write(out, "bbs-site-manager.png", panel, 640, 420);
        });
    }

    static Path outDir() {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        return Paths.get(out);
    }

    /** 固定在 target 底下（不用亂數暫存資料夾），畫面上若出現路徑也穩定。 */
    static Path freshDir(String name) throws Exception {
        Path dir = Paths.get("target", "visual-data", name).toAbsolutePath();
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(dir);
        return dir;
    }

    static void write(Path out, String name, JComponent c, int w, int h) throws Exception {
        c.setSize(w, h);
        c.doLayout();
        BufferedImage img = WindowChrome.renderOffscreen(c, w, h, ClassicBevel.FACE);
        Files.createDirectories(out);
        ImageIO.write(img, "png", out.resolve(name).toFile());
    }

    interface EdtJob {
        void run() throws Exception;
    }

    static void edt(EdtJob job) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                job.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
