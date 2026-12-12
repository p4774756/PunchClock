package com.example.plugin.shatteredpd;

import com.example.plugin.PluginSettings;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1781 破碎的像素地牢：尚未下載遊戲時的面板（Windows 平台假資料，不連網）。只有帶 {@code -Dvisual.out=資料夾} 時才輸出，
 * 給人工檢查用（還沒加進 CI 基準截圖清單）。
 */
public class ShatteredPdVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void notInstalled() throws Exception {
        String o = System.getProperty("visual.out");
        Assume.assumeTrue(o != null && !o.isBlank());
        Path out = Paths.get(o);
        Path base = Files.createTempDirectory("shatteredpd-visual");
        Path dataDir = Files.createDirectories(base.resolve("plugins-data").resolve("shatteredpd"));
        EngineInstaller installer = new EngineInstaller(base.resolve("classic-games"), Platform.WINDOWS_X64,
                new TestSupport.FakeNet(), new TestSupport.FakeRunner());
        SwingUtilities.invokeAndWait(() -> {
            ShatteredPdPanel panel = new ShatteredPdPanel(dataDir, PluginSettings.inDir(dataDir), s -> { }, TestSupport.SYNC,
                    new TestSupport.FakeRemote(), installer, new TestSupport.FakeRunner(),
                    new TestSupport.FakeLauncher(), new ShatteredPdGame(Platform.WINDOWS_X64, base.resolve("jre")));
            panel.setSize(640, 420);
            panel.doLayout();
            BufferedImage img = WindowChrome.renderOffscreen(panel, 640, 420, ClassicBevel.FACE);
            try {
                Files.createDirectories(out);
                ImageIO.write(img, "png", out.resolve("shatteredpd-not-installed.png").toFile());
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
