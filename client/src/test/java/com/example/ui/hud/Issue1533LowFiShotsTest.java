package com.example.ui.hud;

import com.example.ui.AboutPanel;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** #1533 截圖：-Dpc.shots.dir=... 時輸出首頁與關於頁畫面，平常略過。 */
public class Issue1533LowFiShotsTest {

    @Test
    public void renderShots() throws Exception {
        String out = System.getProperty("pc.shots.dir");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        Path dir = Files.createTempDirectory("pc1533-shots");
        Path seed = Paths.get(System.getProperty("pc1533.seed", "../server/src/main/resources/illustration-seed/h.jpg"));
        Files.copy(seed, dir.resolve("h.jpg"));
        var lib = HomeIllustrationTestLibs.from(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                AnimeShell shell = new AnimeShell(null, new JTabbedPane());
                shell.setSize(409, 650);
                shell.showHome();
                shell.configureHomeIllustrations(lib, 0, false);
                shell.awaitHomeAlbumForTests();
                shell.doLayout();
                ImageIO.write(shell.paintHomeFrameForTests(), "png", outDir.resolve("1533-home.png").toFile());

                java.awt.Font f = new java.awt.Font("Dialog", java.awt.Font.PLAIN, 12);
                AboutPanel about = new AboutPanel(f, f.deriveFont(java.awt.Font.BOLD), s -> { });
                about.setSize(about.getPreferredSize().width + 40, about.getPreferredSize().height + 20);
                layoutTree(about);
                BufferedImage img = new BufferedImage(about.getWidth(), about.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                about.paint(g);
                g.dispose();
                ImageIO.write(img, "png", outDir.resolve("1533-about.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void layoutTree(java.awt.Component c) {
        c.doLayout();
        if (c instanceof java.awt.Container) {
            java.awt.Container k = (java.awt.Container) c;
            for (java.awt.Component child : k.getComponents()) {
                layoutTree(child);
            }
        }
    }
}
