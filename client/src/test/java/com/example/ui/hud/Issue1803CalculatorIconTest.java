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

/** #1803 計算機外掛在工具頁卡片與底部導覽列有自己的像素圖示（螢幕＋按鍵格），不再用通用拼圖圖示。 */
public class Issue1803CalculatorIconTest {

    @Test
    public void calculatorPluginGetsCalculatorIcon() {
        String icon = TabNavIcon.iconForPlugin("calculator", "plugin");
        assertEquals("calculator", icon);
        assertEquals("未指定圖示時也一樣", "calculator", TabNavIcon.iconForPlugin("calculator", null));
        assertEquals("外掛自己指定圖示時照用", "id-card", TabNavIcon.iconForPlugin("calculator", "id-card"));
        TabNavIcon calc = TabNavIcon.load(icon);
        assertTrue(calc.ready());
        assertTrue(TabNavIcon.loadActive(icon).ready());
        assertNotEquals("不是通用拼圖圖示", TabNavIcon.load("plugin").pixelDigest(), calc.pixelDigest());
        for (String other : new String[] {"fish", "git-branch", "braces", "pdf-tag", "id-card", "acupoint",
                "candlestick", "terminal", "gamepad"}) {
            assertNotEquals(other, TabNavIcon.load(other).pixelDigest(), calc.pixelDigest());
        }
        assertEquals("其他沒指定圖示的外掛仍用通用圖示", "plugin", TabNavIcon.iconForPlugin("peer-transfer", "plugin"));
    }

    @Test
    public void writesToolsShotWithCalculatorCard() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                ToolsLauncherPanel panel = new ToolsLauncherPanel();
                panel.setItems(List.of(
                        new AnimeShell.ExtraNavItem("acupoints", "穴位", "查十四經穴位與部位圖", "plugin", 5),
                        new AnimeShell.ExtraNavItem("quote", "行情", "查看自選股與匯率報價", "plugin", 6),
                        new AnimeShell.ExtraNavItem("calculator", "計算機", "簡單的四則運算計算機，完全離線", "plugin", 7),
                        new AnimeShell.ExtraNavItem("bbs", "BBS 終端機", "連線到 BBS 站台", "plugin", 8)),
                        i -> { });
                panel.setSize(640, 360);
                layoutAll(panel);
                layoutAll(panel);
                BufferedImage img = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                panel.paint(g);
                g.dispose();
                Path dir = Paths.get("target", "shots-1803");
                Files.createDirectories(dir);
                ImageIO.write(img, "png", dir.resolve("tools-calculator.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void writesShellShotWithCalculatorPinnedToBottomNav() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
                for (int i = 0; i < 6; i++) {
                    tabs.addTab("t" + i, new javax.swing.JPanel());
                }
                AnimeShell shell = new AnimeShell(null, tabs);
                shell.setExtraNavItems(List.of(
                        new AnimeShell.ExtraNavItem("calculator", "計算機", "簡單的四則運算計算機", "plugin", 5),
                        new AnimeShell.ExtraNavItem("bbs", "BBS 終端機", "連線到 BBS 站台", "plugin", 6)));
                shell.setPinnedPluginIds(java.util.Set.of("calculator"));
                int w = ShellDimensions.DEFAULT_WIDTH;
                int h = ShellDimensions.DEFAULT_HEIGHT;
                shell.setSize(w, h);
                shell.doLayout();
                shell.doLayout();
                BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                shell.paint(g);
                g.dispose();
                Path dir = Paths.get("target", "shots-1803");
                Files.createDirectories(dir);
                ImageIO.write(img, "png", dir.resolve("shell-calculator-pinned.png").toFile());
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
