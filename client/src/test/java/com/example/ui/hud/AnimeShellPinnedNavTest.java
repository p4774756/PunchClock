package com.example.ui.hud;

import com.example.plugin.host.PluginIds;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1676／#1785 所有外掛一律列在「工具」頁；在卡片上按小釘選鈕才多一個底部列入口（工具頁仍保留）。 */
public class AnimeShellPinnedNavTest {

    private static final String TW_ID = "taiwan-id";
    private static final String QUOTE = "quote";
    private static final String GIT = "git-tools";

    /** 分頁索引沿用內建：排程 0、設定 1、好友 2、日誌 3，外掛從 4 起。 */
    private static AnimeShell newShell(JTabbedPane tabs) {
        for (int i = 0; i < 7; i++) {
            tabs.addTab("t" + i, new JPanel());
        }
        AnimeShell shell = new AnimeShell(null, tabs);
        shell.setExtraNavItems(List.of(
                new AnimeShell.ExtraNavItem(TW_ID, "身分證", "產生與驗證臺灣身分證字號", "id-card", 4),
                new AnimeShell.ExtraNavItem(QUOTE, "行情", "查看自選股與匯率報價", "plugin", 5),
                new AnimeShell.ExtraNavItem(GIT, "Git", "查看多個本機 Git 專案", "plugin", 6)));
        shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
        shell.doLayout();
        return shell;
    }

    private static void click(AnimeShell shell, int slot) {
        Rectangle box = shell.tabHitBox(slot);
        shell.dispatchEvent(new MouseEvent(shell, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK,
                box.x + box.width / 2, box.y + box.height / 2, 1, false, MouseEvent.BUTTON1));
    }

    private static void pressRelease(javax.swing.JComponent card) {
        if (card.getWidth() == 0) {
            card.setSize(card.getPreferredSize());
        }
        card.dispatchEvent(new MouseEvent(card, MouseEvent.MOUSE_PRESSED, 0,
                MouseEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, MouseEvent.BUTTON1));
        card.dispatchEvent(new MouseEvent(card, MouseEvent.MOUSE_RELEASED, 0,
                0, 5, 5, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void defaultBottomBarOnlyHasCoreItemsAndEveryPluginLivesInTools() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            assertEquals(List.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TW_ID, QUOTE, GIT),
                    shell.launcherItemIdsForTests());
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());
            assertTrue(shell.pinnedPluginIds().isEmpty());
        });
    }

    @Test
    public void pinningTakesEffectImmediatelyAndOpensWithoutBackBar() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);

            shell.setPinnedPluginIds(Set.of(QUOTE));
            assertEquals("首頁,行情,工具,日誌,設定", shell.navLabelsForTests());
            assertTrue("釘選後仍留在工具頁（#1785）", shell.launcherItemIdsForTests().contains(QUOTE));
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());

            click(shell, 1);
            assertFalse(shell.isHoldingHome());
            assertEquals(5, tabs.getSelectedIndex());
            assertFalse("釘在底部列的外掛不出現「← 工具」返回列", shell.isBackBarVisibleForTests());
            shell.doLayout();
            assertEquals(0, tabs.getY());

            // 從工具進去的外掛仍有返回列
            shell.showHome();
            click(shell, 2);
            assertEquals(shell.toolsTabIndexForTests(), tabs.getSelectedIndex());
            pressRelease(shell.toolsPanelForTests().cardForPluginIdForTests(GIT));
            assertEquals(6, tabs.getSelectedIndex());
            assertTrue(shell.isBackBarVisibleForTests());
        });
    }

    @Test
    public void unpinningMovesPluginBackIntoTools() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setPinnedPluginIds(Set.of(QUOTE, TW_ID));
            assertEquals("首頁,身分證,行情,工具,日誌,設定", shell.navLabelsForTests());
            shell.setPinnedPluginIds(Set.of(TW_ID));
            assertEquals("首頁,身分證,工具,日誌,設定", shell.navLabelsForTests());
            assertTrue(shell.launcherItemIdsForTests().contains(QUOTE));
            shell.setPinnedPluginIds(Set.of());
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            // 反覆切換結果一致
            for (int i = 0; i < 4; i++) {
                shell.setPinnedPluginIds(Set.of(GIT));
                shell.setPinnedPluginIds(Set.of());
            }
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());
        });
    }

    @Test
    public void scheduleAndPeerTransferCanBePinnedLikeAnyOtherPlugin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, GIT));
            // 底部列順序：定時、好友傳檔（內建順序）→ 其他外掛 → 工具
            assertEquals("首頁,定時,好友傳檔,Git,工具,日誌,設定", shell.navLabelsForTests());
            click(shell, 1);
            assertEquals(0, tabs.getSelectedIndex());
            assertFalse(shell.isBackBarVisibleForTests());
            click(shell, 2);
            assertEquals(2, tabs.getSelectedIndex());
            assertFalse(shell.isBackBarVisibleForTests());

            shell.setPinnedPluginIds(Set.of());
            shell.openTab(2);
            assertTrue("好友傳檔收進工具後，從工具進去有返回列", shell.isBackBarVisibleForTests());
        });
    }

    @Test
    public void toolsTabStaysWhenEveryEnabledPluginIsPinnedAndHidesOnlyWhenNoneEnabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            int withTools = tabs.getTabCount();
            shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TW_ID, QUOTE, GIT));
            assertEquals("全部釘上去，工具頁仍是完整總覽", "首頁,定時,好友傳檔,身分證,行情,Git,工具,日誌,設定",
                    shell.navLabelsForTests());
            assertEquals(withTools, tabs.getTabCount());
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());

            // 取消其中一個 → 底部列少一格，工具頁卡片數不變
            shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TW_ID, QUOTE));
            assertEquals("首頁,定時,好友傳檔,身分證,行情,工具,日誌,設定", shell.navLabelsForTests());
            assertEquals(withTools, tabs.getTabCount());
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());

            // 全部外掛都停用 → 工具頁才消失
            shell.setHiddenPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TW_ID, QUOTE, GIT));
            // 外掛管理整合在「工具」頁：全部停用時「工具」仍留在底部列，方便重新啟用或下載安裝
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            assertTrue(shell.toolsTabIndexForTests() >= 0);
        });
    }

    @Test
    public void disablingKeepsPinPreferenceAndReEnablingRestoresIt() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            shell.setPinnedPluginIds(Set.of(QUOTE));
            assertEquals("首頁,行情,工具,日誌,設定", shell.navLabelsForTests());

            shell.setHiddenPluginIds(Set.of(QUOTE));
            assertEquals("停用後從底部列消失", "首頁,工具,日誌,設定", shell.navLabelsForTests());
            assertFalse(shell.launcherItemIdsForTests().contains(QUOTE));
            assertEquals(Set.of(QUOTE), shell.pinnedPluginIds());

            shell.setHiddenPluginIds(Set.of());
            assertEquals("重新啟用後保留釘選", "首頁,行情,工具,日誌,設定", shell.navLabelsForTests());

            // 停用目前開著的釘選外掛 → 回首頁
            click(shell, 1);
            assertFalse(shell.isHoldingHome());
            shell.setHiddenPluginIds(Set.of(QUOTE));
            assertTrue(shell.isHoldingHome());
        });
    }

    @Test
    public void unknownPinnedIdsAreIgnored() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setPinnedPluginIds(Set.of("removed-plugin", "settings", "log"));
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            shell.setPinnedPluginIds(null);
            assertTrue(shell.pinnedPluginIds().isEmpty());
        });
    }

    @Test
    public void peerUnreadBadgeShowsOnToolsSlotWhenUnpinnedAndOnOwnSlotWhenPinned() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setFriendNavUnread(3);
            assertEquals("工具頁的好友傳檔卡片帶未讀數", 3,
                    shell.toolsPanelForTests().unreadForTests(PluginIds.PEER_TRANSFER));
            int toolsSlot = 1;
            assertTrue("未釘選：徽章畫在「工具」格", hasBadge(shell, toolsSlot));
            assertFalse(hasBadge(shell, 2));

            shell.setPinnedPluginIds(Set.of(PluginIds.PEER_TRANSFER));
            assertEquals("首頁,好友傳檔,工具,日誌,設定", shell.navLabelsForTests());
            assertTrue("釘選：徽章畫在好友傳檔自己的格子", hasBadge(shell, 1));
            assertFalse("不再重複畫在工具格", hasBadge(shell, 2));

            shell.setPinnedPluginIds(Set.of());
            assertTrue(hasBadge(shell, 1));
            shell.setFriendNavUnread(0);
            assertFalse(hasBadge(shell, 1));
            assertEquals(0, shell.toolsPanelForTests().unreadForTests(PluginIds.PEER_TRANSFER));

            // 好友傳檔停用：工具格不再顯示它的未讀
            shell.setFriendNavUnread(2);
            shell.setHiddenPluginIds(Set.of(PluginIds.PEER_TRANSFER));
            assertFalse(hasBadge(shell, 1));
        });
    }

    @Test
    public void toolsCardPaintsUnreadBadgeForPeerTransfer() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            javax.swing.JComponent card = shell.toolsPanelForTests().cardForPluginIdForTests(PluginIds.PEER_TRANSFER);
            card.setSize(ToolsLauncherPanel.CARD_W, ToolsLauncherPanel.CARD_H);
            int before = redPixels(paint(card));
            shell.setFriendNavUnread(1);
            int after = redPixels(paint(card));
            assertTrue("未讀後卡片右上角出現紅點 " + before + "→" + after, after > before + 20);
        });
    }

    @Test
    public void manyPinnedPluginsStayInsideTheBarAtMinimumWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int width : new int[] {ShellDimensions.MIN_WIDTH, ShellDimensions.DEFAULT_WIDTH}) {
                JTabbedPane tabs = new JTabbedPane();
                for (int i = 0; i < 12; i++) {
                    tabs.addTab("t" + i, new JPanel());
                }
                AnimeShell shell = new AnimeShell(null, tabs);
                List<AnimeShell.ExtraNavItem> extras = new ArrayList<>();
                List<String> ids = new ArrayList<>(List.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER));
                for (int i = 0; i < 6; i++) {
                    extras.add(new AnimeShell.ExtraNavItem("p" + i, "外掛名稱" + i, "", "plugin", 4 + i));
                    ids.add("p" + i);
                }
                shell.setExtraNavItems(extras);
                shell.setPinnedPluginIds(ids);
                shell.setSize(width, ShellDimensions.DEFAULT_HEIGHT);
                shell.doLayout();
                int slots = shell.visibleNavSlotCountForTests();
                assertEquals("首頁+8 個外掛+工具+日誌+設定", 12, slots);
                int covered = 0;
                Rectangle previous = null;
                for (int slot = 0; slot < slots; slot++) {
                    Rectangle box = shell.tabHitBox(slot);
                    assertTrue("slot " + slot + " 在視窗內 " + box, box.x >= 0 && box.x + box.width <= width);
                    assertTrue(box.width >= 20);
                    if (previous != null) {
                        assertFalse("不重疊", previous.intersects(box));
                        assertEquals("格子緊鄰", previous.x + previous.width, box.x);
                    }
                    previous = box;
                    covered += box.width;
                }
                assertEquals("整條列剛好分完", width, covered);
                // 畫一次不能丟例外
                shell.paintHomeFrameForTests();
            }
        });
    }

    @Test
    public void writeShots() throws Exception {
        String dir = System.getenv("ISSUE1676_SHOTS");
        Path out = dir == null || dir.isBlank() ? Paths.get("target", "shots-1676") : Paths.get(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Files.createDirectories(out);
                for (int width : new int[] {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    JTabbedPane tabs = new JTabbedPane();
                    AnimeShell.hideTabStrip(tabs);
                    AnimeShell shell = newShell(tabs);
                    shell.setSize(width, ShellDimensions.DEFAULT_HEIGHT);
                    shell.doLayout();
                    String suffix = width == ShellDimensions.DEFAULT_WIDTH ? "" : "-narrow";
                    // 預設：首頁 | 工具 | 日誌 | 設定，進工具頁看到所有外掛卡片
                    shell.openTab(shell.toolsTabIndexForTests());
                    shell.setFriendNavUnread(2);
                    shell.setSize(width, ShellDimensions.DEFAULT_HEIGHT);
                    layoutAll(shell);
                    ImageIO.write(shell.paintHomeFrameForTests(), "png",
                            out.resolve("nav-default" + suffix + ".png").toFile());

                    // 釘 好友傳檔、行情、Git
                    shell.setPinnedPluginIds(Set.of(PluginIds.PEER_TRANSFER, QUOTE, GIT));
                    layoutAll(shell);
                    ImageIO.write(shell.paintHomeFrameForTests(), "png",
                            out.resolve("nav-pinned" + suffix + ".png").toFile());

                    // 點底部列上的「行情」：直接進去，沒有「← 工具」返回列
                    shell.openTab(5);
                    layoutAll(shell);
                    assertFalse(shell.isBackBarVisibleForTests());
                    ImageIO.write(shell.paintHomeFrameForTests(), "png",
                            out.resolve("nav-pinned-open" + suffix + ".png").toFile());
                }
                // 全部釘上去（8 個外掛）：最窄視窗也要排得下、字不切掉
                JTabbedPane tabs = new JTabbedPane();
                AnimeShell.hideTabStrip(tabs);
                AnimeShell shell = newShell(tabs);
                shell.setSize(ShellDimensions.MIN_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
                shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TW_ID, QUOTE, GIT));
                shell.setFriendNavUnread(12);
                shell.showHome();
                layoutAll(shell);
                ImageIO.write(shell.paintHomeFrameForTests(), "png", out.resolve("nav-pinned-all-narrow.png").toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void layoutAll(Component c) {
        c.doLayout();
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                layoutAll(k);
            }
        }
    }

    private static BufferedImage paint(javax.swing.JComponent c) {
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.LIGHT_GRAY);
            g.fillRect(0, 0, c.getWidth(), c.getHeight());
            c.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private static int redPixels(BufferedImage image) {
        int n = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color c = new Color(image.getRGB(x, y));
                if (c.getRed() >= 160 && c.getGreen() <= 60 && c.getBlue() <= 60) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 這一格右上角有沒有未讀紅點（看 {@code paintNavUnreadBadge} 的位置）。 */
    private static boolean hasBadge(AnimeShell shell, int slot) {
        BufferedImage image = shell.paintHomeFrameForTests();
        Rectangle box = shell.tabHitBox(slot);
        // 圓點中央可能有白色數字，取圓點左緣內側
        int cx = box.x + box.width - 8 - 6 + 1;
        int cy = box.y + 6 + 4;
        Color c = new Color(image.getRGB(cx, cy));
        assertNotEquals(-1, image.getRGB(cx, cy));
        return c.getRed() >= 150 && c.getGreen() <= 70 && c.getBlue() <= 70;
    }
}
