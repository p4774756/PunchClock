package com.example.ui.hud;

import com.example.ui.UiFonts;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1434 工具頁外掛卡片：固定尺寸、靠左換行，窄視窗才縮寬，說明最多兩行。 */
public class Issue1434ToolsCardLayoutTest {

    private static final int[] SHOT_WIDTHS = {340, 380, 720, 980};
    private static final int SHOT_HEIGHT = 500;
    private static final String GIT_DESC =
            "查看多個本機 Git 專案的分支與變更，fetch／pull／stash，匯出與套用 patch";

    private static List<AnimeShell.ExtraNavItem> items() {
        return List.of(
                new AnimeShell.ExtraNavItem("git-tools", "Git", GIT_DESC, "plugin", 7),
                new AnimeShell.ExtraNavItem("demo-widget", "示範小工具", "示範用的外掛說明", "plugin", 5),
                new AnimeShell.ExtraNavItem("json-sql-formatter", "格式化", "離線 JSON／SQL 排版、壓縮、跳脫與語法檢查，內容不會離開這台電腦", "plugin", 6),
                new AnimeShell.ExtraNavItem("pdf-tagger", "PDF 標籤", "幫 PDF 表單標 AcroForm 欄位（本機資料夾直接讀寫）", "plugin", 8),
                new AnimeShell.ExtraNavItem("taiwan-id", "身分證", "產生與驗證臺灣身分證字號（僅供開發測試）", "id-card", 9));
    }

    @Test
    public void cardsKeepFixedSizeAndWrapAtStandardWidths() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                for (int w : SHOT_WIDTHS) {
                    ToolsLauncherPanel panel = layoutPanel(w, SHOT_HEIGHT, items());
                    assertLayout(panel, w);
                    writeShot(panel, w, SHOT_HEIGHT);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void cardShrinksWidthOnlyWhenWindowIsNarrowerThanOneCard() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            int panelW = 240;
            ToolsLauncherPanel panel = layoutPanel(panelW, 400, items());
            Component first = panel.cardForTests(0);
            assertNotNull(first);
            int gridW = first.getParent().getWidth();
            assertTrue("格子應窄於固定卡片寬", gridW < ToolsLauncherPanel.CARD_W);
            assertEquals(gridW, first.getWidth());
            assertEquals(ToolsLauncherPanel.CARD_H, first.getHeight());
            for (int i = 0; i < panel.cardCountForTests(); i++) {
                Component card = panel.cardForTests(i);
                assertEquals(first.getWidth(), card.getWidth());
                assertEquals(ToolsLauncherPanel.CARD_H, card.getHeight());
                assertEquals(0, card.getX());
            }
        });
    }

    @Test
    public void descriptionsWrapToTwoLinesThenEllipsisAndTooltipKeepsFullText() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scratch.createGraphics();
            try {
                g.setFont(UiFonts.chinesePlain(11));
                FontMetrics fm = g.getFontMetrics();
                int textW = 206;
                List<String> shortLines = ToolsLauncherPanel.fitTwoLines("短暫說明", fm, textW);
                assertEquals(List.of("短暫說明"), shortLines);

                List<String> wrapped = ToolsLauncherPanel.fitTwoLines(GIT_DESC, fm, textW);
                assertTrue("說明最多兩行", wrapped.size() <= 2);
                assertFalse(wrapped.isEmpty());
                assertTrue("第一行應取自原文開頭", GIT_DESC.startsWith(wrapped.get(0).trim()));
                for (String line : wrapped) {
                    assertTrue(fm.stringWidth(line) <= textW);
                }
                // 窄欄位一定放不下全文，第二行要有省略號
                List<String> longLines = ToolsLauncherPanel.fitTwoLines(GIT_DESC, fm, 80);
                assertEquals(2, longLines.size());
                assertTrue("第二行應截斷", longLines.get(1).endsWith("…"));
                assertTrue(fm.stringWidth(longLines.get(0)) <= 80);
                assertTrue(fm.stringWidth(longLines.get(1)) <= 80);
            } finally {
                g.dispose();
            }

            ToolsLauncherPanel panel = layoutPanel(720, 400, items());
            javax.swing.JComponent git = panel.cardForTests(0);
            assertNotNull(git);
            assertEquals("Git：" + GIT_DESC, git.getToolTipText());
        });
    }

    private static ToolsLauncherPanel layoutPanel(int width, int height, List<AnimeShell.ExtraNavItem> items) {
        ToolsLauncherPanel panel = new ToolsLauncherPanel();
        panel.setItems(items, i -> { });
        panel.setSize(width, height);
        layoutAll(panel);
        layoutAll(panel);
        return panel;
    }

    private static void assertLayout(ToolsLauncherPanel panel, int panelWidth) {
        int count = panel.cardCountForTests();
        assertEquals(5, count);
        Component first = panel.cardForTests(0);
        assertNotNull(first);
        int gridW = first.getParent().getWidth();
        int expectedW = ToolsLauncherPanel.cardWidthFor(gridW);
        int cols = ToolsLauncherPanel.columnsFor(gridW);
        assertEquals(expectedW, first.getWidth());
        assertEquals(ToolsLauncherPanel.CARD_H, first.getHeight());
        if (panelWidth >= 340) {
            assertEquals("一般寬度應維持固定卡片寬，不可被拉伸", ToolsLauncherPanel.CARD_W, first.getWidth());
        }
        if (panelWidth <= 380) {
            assertEquals("窄視窗應單欄", 1, cols);
        } else if (panelWidth == 720) {
            assertEquals("720 應可放兩張", 2, cols);
        } else if (panelWidth == 980) {
            assertEquals("980 應可放三張", 3, cols);
        }

        int prevRow = -1;
        int expectedX = 0;
        // #1728 這組項目都是「工具」類，卡片上方有一列分區標題
        int sectionTop = ToolsLauncherPanel.HEADER_H + ToolsLauncherPanel.CARD_GAP;
        for (int i = 0; i < count; i++) {
            Component card = panel.cardForTests(i);
            assertEquals("每張卡片同寬 @" + panelWidth, expectedW, card.getWidth());
            assertEquals("每張卡片同高 @" + panelWidth, ToolsLauncherPanel.CARD_H, card.getHeight());
            int col = i % cols;
            int row = i / cols;
            assertEquals("靠左、間距一致 x @" + panelWidth + " i=" + i,
                    col * (expectedW + ToolsLauncherPanel.CARD_GAP), card.getX());
            assertEquals("列距一致 y @" + panelWidth + " i=" + i,
                    sectionTop + row * (ToolsLauncherPanel.CARD_H + ToolsLauncherPanel.CARD_GAP), card.getY());
            int right = SwingUtilities.convertPoint(
                    card.getParent(), card.getX() + card.getWidth(), 0, panel).x;
            assertTrue("不能超出右邊 @" + panelWidth, right <= panelWidth);
            if (row != prevRow) {
                assertEquals("每一列都從左邊開始", 0, card.getX());
                prevRow = row;
            }
            if (col == 0) {
                assertEquals(0, card.getX());
            }
        }
    }

    private static void writeShot(ToolsLauncherPanel panel, int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        panel.paint(g);
        g.dispose();
        Path dir = Paths.get("target", "shots-1434");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve("tools-" + width + ".png").toFile());
        // 本機工作目錄才另外存一份；CI 沒有 /workspace，不可嘗試建立。
        Path keep = Paths.get("/workspace/batch3/shots/1434");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve("tools-" + width + ".png").toFile());
        }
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
