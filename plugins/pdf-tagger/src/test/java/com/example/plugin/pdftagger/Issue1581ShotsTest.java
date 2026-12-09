package com.example.plugin.pdftagger;

import com.example.plugin.PluginTheme;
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

/**
 * #1581 截圖（只在 {@code -Dshots1581=true} 時跑，會改全域 UIManager）：PDF 標籤改用外掛 API v5 後，
 * 日間（Swing 預設，主題取自 UIManager）與夜間（核心 NightTheme，主題取自 NightTheme.pluginTheme）
 * 的未開啟、開啟中、執行中三種狀態。
 */
public class Issue1581ShotsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void shots() throws Exception {
        Assume.assumeTrue(Boolean.getBoolean("shots1581"));
        Path pdfs = tmp.newFolder("合約範本").toPath();
        shoot(pdfs, "pdf-day", false);
        SwingUtilities.invokeAndWait(NightTheme::installLook);
        shoot(pdfs, "pdf-night", true);
    }

    private void shoot(Path pdfs, String prefix, boolean night) throws Exception {
        PdfTaggerApiV5Test outer = new PdfTaggerApiV5Test();
        PdfTaggerApiV5Test.Ctx ctx = outer.new Ctx(tmp.newFolder(prefix).toPath());
        ctx.theme = night ? NightTheme.pluginTheme() : PluginTheme.fromUIManager();
        java.util.concurrent.CountDownLatch gate = new java.util.concurrent.CountDownLatch(1);
        PdfTaggerPanel[] p = new PdfTaggerPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            p[0] = new PdfTaggerPanel(u -> {
                try {
                    gate.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }, s -> { }, () -> "", v -> { }, ctx);
            if (night) {
                NightTheme.apply(p[0]);
            }
            write(p[0], prefix + "-1-no-folder.png");
            p[0].setFolder(pdfs, false);
            write(p[0], prefix + "-2-idle.png");
            p[0].openEditor();
            write(p[0], prefix + "-3-opening.png");
        });
        gate.countDown();
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            boolean[] done = new boolean[1];
            SwingUtilities.invokeAndWait(() -> done[0] = !p[0].isOpening());
            if (done[0]) {
                break;
            }
            Thread.sleep(20);
        }
        SwingUtilities.invokeAndWait(() -> {
            write(p[0], prefix + "-4-running.png");
            p[0].stopServer();
        });
    }

    private static void write(PdfTaggerPanel component, String name) {
        try {
            component.setSize(640, 300);
            component.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(component, 640, 300, ClassicBevel.FACE);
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
