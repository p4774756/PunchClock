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

/** #1649 DOS 模擬器外掛在工具頁有自己的像素圖示（C:\> 小螢幕），不共用預設拼圖。 */
public class Issue1649DosIconTest {

    @Test
    public void dosboxPluginGetsDosPromptIcon() {
        String icon = TabNavIcon.iconForPlugin("dosbox", "plugin");
        assertEquals("dos-prompt", icon);
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("dosbox", "id-card"));
        TabNavIcon dos = TabNavIcon.load(icon);
        assertTrue(dos.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        for (String other : new String[] {"plugin", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint", "candlestick", "gamepad"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), dos.pixelDigest());
        }
    }

    @Test
    public void writesToolsShotWithDosCard() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                ToolsLauncherPanel panel = new ToolsLauncherPanel();
                panel.setItems(List.of(
                        new AnimeShell.ExtraNavItem("pixel-aquarium", "水族箱", "低調的像素魚缸", "plugin", 5),
                        new AnimeShell.ExtraNavItem("git-tools", "Git", "查看多個本機 Git 專案", "plugin", 7),
                        new AnimeShell.ExtraNavItem("dosbox", "DOS 模擬器",
                                "執行本機的經典 DOS 程式（掛載資料夾或 ZIP，預設靜音）", "plugin", 8)), i -> { });
                panel.setSize(640, 300);
                layoutAll(panel);
                layoutAll(panel);
                BufferedImage img = new BufferedImage(640, 300, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                panel.paint(g);
                g.dispose();
                Path dir = Paths.get("target", "shots-1649");
                Files.createDirectories(dir);
                ImageIO.write(img, "png", dir.resolve("tools-dos.png").toFile());
                Path keep = Paths.get("/workspace/batch13/shots");
                if (Files.isDirectory(keep)) {
                    ImageIO.write(img, "png", keep.resolve("tools-dos-icon.png").toFile());
                }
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
