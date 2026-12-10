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

/** #1656 BBS 終端機外掛在工具頁有自己的像素圖示（終端機視窗 &gt;_），不跟其他外掛撞圖。 */
public class Issue1656BbsIconTest {

    @Test
    public void bbsPluginGetsTerminalIcon() {
        String icon = TabNavIcon.iconForPlugin("bbs", "plugin");
        assertEquals("terminal", icon);
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("bbs", "id-card"));
        TabNavIcon term = TabNavIcon.load(icon);
        assertTrue(term.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        for (String other : new String[] {"plugin", "fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint",
                "candlestick", "gamepad", "dos-prompt"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), term.pixelDigest());
        }
    }

    @Test
    public void writesToolsShotWithBbsCard() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                ToolsLauncherPanel panel = new ToolsLauncherPanel();
                panel.setItems(List.of(
                        new AnimeShell.ExtraNavItem("git-tools", "Git", "查看多個本機 Git 專案", "plugin", 7),
                        new AnimeShell.ExtraNavItem("dosbox", "DOS 模擬器",
                                "執行本機的經典 DOS 程式（掛載資料夾或 ZIP，預設靜音）", "plugin", 8),
                        new AnimeShell.ExtraNavItem("bbs", "BBS 終端機",
                                "80×24 彩色文字終端機，連自家 BBS 站或 PTT（預設靜音）", "plugin", 9)), i -> { });
                panel.setSize(640, 300);
                layoutAll(panel);
                layoutAll(panel);
                BufferedImage img = new BufferedImage(640, 300, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                panel.paint(g);
                g.dispose();
                Path dir = Paths.get("target", "shots-1656");
                Files.createDirectories(dir);
                ImageIO.write(img, "png", dir.resolve("tools-bbs.png").toFile());
                Path keep = Paths.get("/workspace/batch15/shots");
                if (Files.isDirectory(keep)) {
                    ImageIO.write(img, "png", keep.resolve("tools-bbs-icon.png").toFile());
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
