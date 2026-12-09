package com.example.ui.hud;

import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1621 截圖：設定檔記住第二張插圖時，「重開 App」的首頁顯示同一張；按換圖後換到第三張。
 * 只在設定 {@code -Dpc.shots.dir=...} 時輸出。
 */
public class Issue1621HomeRelaunchShotTest {

    @Test
    public void relaunchShowsRememberedIllustration() throws Exception {
        String out = System.getProperty("pc.shots.dir");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path seedDir = Paths.get("../server/src/main/resources/illustration-seed");
        File[] seeds = seedDir.toFile().listFiles((d, n) -> n.endsWith(".jpg"));
        Assume.assumeTrue(seeds != null && seeds.length >= 3);
        Arrays.sort(seeds);
        Path outDir = Paths.get(out);
        Files.createDirectories(outDir);
        Path dir = Files.createTempDirectory("pc1621-shots");
        for (int i = 0; i < 3; i++) {
            Files.copy(seeds[i].toPath(), dir.resolve("s" + i + "-" + seeds[i].getName()));
        }
        var lib = HomeIllustrationTestLibs.from(dir);
        String remembered = ("s1-" + seeds[1].getName()).replace(".jpg", "").toLowerCase(java.util.Locale.ROOT);
        SwingUtilities.invokeAndWait(() -> {
            try {
                AnimeShell shell = new AnimeShell(null, new JTabbedPane());
                shell.setSize(409, 650);
                shell.showHome();
                shell.setPreferredHomeIllustration(remembered);
                shell.configureHomeIllustrations(lib, false);
                shell.awaitHomeAlbumForTests();
                shell.doLayout();
                assertEquals(remembered, shell.currentHomeIllustrationId());
                ImageIO.write(shell.paintHomeFrameForTests(), "png", outDir.resolve("1621-home-after-launch.png").toFile());
                assertTrue(shell.cycleHomeDisplay());
                shell.settleHomeAlbumForTests();
                ImageIO.write(shell.paintHomeFrameForTests(), "png", outDir.resolve("1621-home-after-swap.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
