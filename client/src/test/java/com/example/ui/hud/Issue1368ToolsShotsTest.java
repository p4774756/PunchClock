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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1368 工具頁：每個外掛有自己的像素圖示、精簡卡片依寬度換欄。 */
public class Issue1368ToolsShotsTest {

    private static List<AnimeShell.ExtraNavItem> items() {
        return List.of(
                new AnimeShell.ExtraNavItem("pixel-aquarium", "水族箱", "低調的像素魚缸；啟用連線後與大家共養同一缸", "plugin", 5),
                new AnimeShell.ExtraNavItem("json-sql-formatter", "格式化", "離線 JSON／SQL 排版、壓縮、跳脫與語法檢查，內容不會離開這台電腦", "plugin", 6),
                new AnimeShell.ExtraNavItem("git-tools", "Git", "查看多個本機 Git 專案的分支與變更，fetch／pull／stash，匯出與套用 patch", "plugin", 7),
                new AnimeShell.ExtraNavItem("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）", "plugin", 8),
                new AnimeShell.ExtraNavItem("taiwan-id", "身分證", "產生與驗證臺灣身分證字號（僅供開發測試）", "id-card", 9),
                new AnimeShell.ExtraNavItem("acupoints", "穴位", "查十四經穴位與部位圖", "plugin", 10),
                new AnimeShell.ExtraNavItem("quote", "行情", "查看自選股與匯率報價", "plugin", 11));
    }

    @Test
    public void eachPluginGetsItsOwnPixelIcon() {
        Set<String> icons = new HashSet<>();
        Set<Integer> digests = new HashSet<>();
        for (AnimeShell.ExtraNavItem item : items()) {
            String icon = TabNavIcon.iconForPlugin(item.id(), item.iconId());
            assertNotEquals(item.id(), "plugin", icon);
            assertTrue(icon, TabNavIcon.load(icon).ready());
            icons.add(icon);
            digests.add(TabNavIcon.load(icon).pixelDigest());
        }
        assertEquals(items().size(), icons.size());
        assertEquals("每張卡片圖示像素都不同（#1641 穴位、行情不再共用拼圖）", items().size(), digests.size());
        assertEquals("acupoint", TabNavIcon.iconForPlugin("acupoints", "plugin"));
        assertEquals("candlestick", TabNavIcon.iconForPlugin("quote", "plugin"));
        int plugin = TabNavIcon.load("plugin").pixelDigest();
        assertNotEquals(plugin, TabNavIcon.load("acupoint").pixelDigest());
        assertNotEquals(plugin, TabNavIcon.load("candlestick").pixelDigest());
        assertEquals("plugin", TabNavIcon.iconForPlugin("someone-else", "plugin"));
    }

    @Test
    public void cardsFillWidthAndWriteShots() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : new int[] {340, 640}) {
                    int shotH = 520;
                    ToolsLauncherPanel panel = new ToolsLauncherPanel();
                    panel.setItems(items(), i -> { });
                    panel.setSize(w, shotH);
                    layoutAll(panel);
                    layoutAll(panel);
                    Component first = panel.cardForTests(0);
                    Component last = panel.cardForTests(items().size() - 1);
                    int expectedW = ToolsLauncherPanel.cardWidthFor(first.getParent().getWidth());
                    assertEquals("卡片寬度固定，不隨欄寬拉伸", expectedW, first.getWidth());
                    assertEquals("同一視窗下每張卡片一樣寬", first.getWidth(), last.getWidth());
                    assertTrue("不能超出右邊", SwingUtilities.convertPoint(first.getParent(), first.getX() + first.getWidth(), 0, panel).x <= w);
                    assertEquals(ToolsLauncherPanel.CARD_H, last.getHeight());
                    BufferedImage img = new BufferedImage(w, shotH, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics();
                    panel.paint(g);
                    g.dispose();
                    Path dir = Paths.get("target", "shots-1368");
                    Files.createDirectories(dir);
                    ImageIO.write(img, "png", dir.resolve("tools-" + w + ".png").toFile());
                    String extra = System.getProperty("issue1641.shots");
                    if (extra != null && !extra.isEmpty()) {
                        Files.createDirectories(Paths.get(extra));
                        ImageIO.write(img, "png", Paths.get(extra).resolve("tools-" + w + ".png").toFile());
                    }
                    Path keep = Paths.get("/workspace/batch3/shots/1368");
                    if (Files.isDirectory(keep)) {
                        ImageIO.write(img, "png", keep.resolve("tools-" + w + ".png").toFile());
                    }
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
