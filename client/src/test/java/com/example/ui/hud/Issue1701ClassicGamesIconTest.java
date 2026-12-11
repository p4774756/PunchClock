package com.example.ui.hud;

import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1701 經典遊戲外掛在工具頁有自己的像素圖示（遊戲手把），不跟其他外掛撞圖；沒裝外掛時主程式照常。 */
public class Issue1701ClassicGamesIconTest {

    @Test
    public void classicGamesPluginGetsGamepadIcon() {
        String icon = TabNavIcon.iconForPlugin("classicgames", "plugin");
        assertEquals("gamepad", icon);
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("classicgames", "id-card"));
        TabNavIcon pad = TabNavIcon.load(icon);
        assertTrue(pad.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        for (String other : new String[] {"plugin", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint",
                "candlestick", "dos-prompt", "terminal"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), pad.pixelDigest());
        }
    }

    @Test
    public void writesToolsShotWithClassicGamesCard() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                ToolsLauncherPanel panel = new ToolsLauncherPanel();
                panel.setItems(List.of(
                        new AnimeShell.ExtraNavItem("dosbox", "DOS 模擬器",
                                "執行本機的經典 DOS 程式（掛載資料夾或 ZIP，預設靜音）", "plugin", 8),
                        new AnimeShell.ExtraNavItem("bbs", "BBS 終端機",
                                "80×24 彩色文字終端機，連自家 BBS 站或 PTT（預設靜音）", "plugin", 9),
                        new AnimeShell.ExtraNavItem("classicgames", "經典遊戲",
                                "用開源引擎啟動經典遊戲（獨立視窗，需自備遊戲資料）", "plugin", 10)), i -> { });
                panel.setSize(640, 300);
                layoutAll(panel);
                layoutAll(panel);
                BufferedImage img = new BufferedImage(640, 300, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                panel.paint(g);
                g.dispose();
                Path dir = Paths.get("target", "shots-1701");
                Files.createDirectories(dir);
                ImageIO.write(img, "png", dir.resolve("tools-classicgames.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }
}
