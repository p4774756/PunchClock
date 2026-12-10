package com.example.plugin.aquarium;

import org.junit.Assume;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * #1618 像素水族箱固定截圖：離線（沒有伺服器魚群）、固定白天時段與時鐘。
 * 只有帶 {@code -Dvisual.out=資料夾} 時才輸出。
 */
public class AquariumVisualShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void emptyTankDaytime() throws Exception {
        String out = System.getProperty("visual.out");
        Assume.assumeTrue(out != null && !out.isBlank());
        Path dir = Paths.get(out);
        Files.createDirectories(dir);
        BufferedImage[] img = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot()
                    .node("test-aq-visual-" + System.nanoTime());
            try {
                AquariumPanel p = AqShots.panel(640, 436, prefs);
                p.setHourForTests(10.0);
                p.setClockForTests(() -> 1_700_000_000_000L);
                // 建立面板時已用真實時刻畫過一次小畫布；固定時段後重畫，基準圖才不會跟著 CI 執行的時刻變暗變亮
                p.advance(0.0);
                img[0] = AqShots.paintPanel(p);
            } finally {
                try {
                    prefs.removeNode();
                } catch (java.util.prefs.BackingStoreException ignored) {
                    // 測試清理
                }
            }
        });
        ImageIO.write(img[0], "png", dir.resolve("aquarium-tank.png").toFile());
    }
}
