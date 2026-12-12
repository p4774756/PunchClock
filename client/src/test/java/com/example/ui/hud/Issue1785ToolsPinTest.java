package com.example.ui.hud;

import com.example.plugin.host.PluginIds;
import org.junit.Test;

import javax.imageio.ImageIO;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1785 「工具」頁顯示所有已安裝外掛；每張卡片右上角有小釘選鈕，點它只切換釘選、不開啟外掛。 */
public class Issue1785ToolsPinTest {

    private static final String QUOTE = "quote";
    private static final String BBS = "bbs";
    private static final String GIT = "git-tools";

    private static AnimeShell newShell(JTabbedPane tabs) {
        for (int i = 0; i < 7; i++) {
            tabs.addTab("t" + i, new JPanel());
        }
        AnimeShell shell = new AnimeShell(null, tabs);
        shell.setExtraNavItems(List.of(
                new AnimeShell.ExtraNavItem(QUOTE, "行情", "查看自選股與匯率報價", "plugin", 4),
                new AnimeShell.ExtraNavItem(BBS, "BBS", "連線 BBS 站台瀏覽看板", "plugin", 5),
                new AnimeShell.ExtraNavItem(GIT, "Git", "查看多個本機 Git 專案", "plugin", 6)));
        shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
        layoutAll(shell);
        return shell;
    }

    private static void layoutAll(Component c) {
        c.doLayout();
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                layoutAll(k);
            }
        }
    }

    private static void click(JComponent target, int x, int y) {
        target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_PRESSED, 0,
                MouseEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));
        target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_RELEASED, 0,
                0, x, y, 1, false, MouseEvent.BUTTON1));
    }

    private static ToolsLauncherPanel tools(AnimeShell shell) {
        ToolsLauncherPanel panel = shell.toolsPanelForTests();
        panel.setSize(640, 480);
        layoutAll(panel);
        layoutAll(panel);
        return panel;
    }

    @Test
    public void toolsPageListsEveryEnabledPluginIncludingPinnedOnes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setPinnedPluginIds(Set.of(QUOTE, BBS));
            assertEquals(List.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, QUOTE, BBS, GIT),
                    shell.launcherItemIdsForTests());
            assertEquals("首頁,行情,BBS,工具,日誌,設定", shell.navLabelsForTests());
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());

            shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, QUOTE, BBS, GIT));
            assertEquals(5, shell.toolsPanelForTests().cardCountForTests());

            // 停用的外掛仍不顯示
            shell.setHiddenPluginIds(Set.of(BBS));
            assertFalse(shell.launcherItemIdsForTests().contains(BBS));
            assertEquals(4, shell.toolsPanelForTests().cardCountForTests());
        });
    }

    @Test
    public void everyCardHasASmallPinToggleInItsTopRightCorner() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setPinnedPluginIds(Set.of(QUOTE));
            ToolsLauncherPanel panel = tools(shell);
            for (String id : shell.launcherItemIdsForTests()) {
                JComponent card = panel.cardForPluginIdForTests(id);
                ToolsLauncherPanel.PinToggle pin = panel.pinToggleForTests(id);
                assertNotNull(id, pin);
                assertTrue(pin.getParent() == card);
                Rectangle b = pin.getBounds();
                assertEquals(ToolsLauncherPanel.PIN_SIZE, b.width);
                assertEquals(ToolsLauncherPanel.PIN_SIZE, b.height);
                assertEquals("貼著右上角", card.getWidth() - ToolsLauncherPanel.PIN_MARGIN, b.x + b.width);
                assertEquals(ToolsLauncherPanel.PIN_MARGIN, b.y);
                assertTrue("在卡片內", new Rectangle(0, 0, card.getWidth(), card.getHeight()).contains(b));
                // 圖示（左側 8px 起、32px 寬）與釘選鈕不重疊
                assertTrue("不遮擋圖示", b.x >= 8 + 32);
            }
            assertTrue(panel.pinToggleForTests(QUOTE).isPinned());
            assertEquals("取消釘選", panel.pinToggleForTests(QUOTE).getToolTipText());
            assertFalse(panel.pinToggleForTests(GIT).isPinned());
            assertEquals("釘選到底部列", panel.pinToggleForTests(GIT).getToolTipText());
        });
    }

    @Test
    public void clickingThePinTogglesPinAndUpdatesBottomBarWithoutOpeningThePlugin() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            List<String> calls = new ArrayList<>();
            // 與 App 相同：回呼把釘選清單套回殼層
            Set<String> pinned = new java.util.LinkedHashSet<>();
            shell.setPinToggleHandler((id, on) -> {
                calls.add(id + "=" + on);
                if (on) {
                    pinned.add(id);
                } else {
                    pinned.remove(id);
                }
                shell.setPinnedPluginIds(pinned);
            });
            tabs.setSelectedIndex(shell.toolsTabIndexForTests());
            int toolsTab = tabs.getSelectedIndex();
            ToolsLauncherPanel panel = tools(shell);
            JComponent card = panel.cardForPluginIdForTests(BBS);
            Rectangle pin = panel.pinToggleForTests(BBS).getBounds();

            // 點小釘選鈕（事件送給卡片，由 Swing 轉給最深的子元件）
            ToolsLauncherPanel.PinToggle toggle = panel.pinToggleForTests(BBS);
            click(toggle, pin.width / 2, pin.height / 2);
            assertEquals(List.of("bbs=true"), calls);
            assertEquals("沒有開啟外掛", toolsTab, tabs.getSelectedIndex());
            assertEquals("首頁,BBS,工具,日誌,設定", shell.navLabelsForTests());
            assertTrue(panel.pinToggleForTests(BBS).isPinned());
            assertEquals("取消釘選", panel.pinToggleForTests(BBS).getToolTipText());
            assertEquals("釘選後卡片仍在", 5, panel.cardCountForTests());

            // 再點一次取消（釘選後卡片重建，重新排版）
            panel = tools(shell);
            click(panel.pinToggleForTests(BBS), 3, 3);
            assertEquals(List.of("bbs=true", "bbs=false"), calls);
            assertEquals(toolsTab, tabs.getSelectedIndex());
            assertEquals("首頁,工具,日誌,設定", shell.navLabelsForTests());
            assertFalse(panel.pinToggleForTests(BBS).isPinned());

            // 點卡片其他區域照舊開啟外掛（且不改釘選）
            panel = tools(shell);
            card = panel.cardForPluginIdForTests(BBS);
            click(card, 20, 30);
            assertEquals(5, tabs.getSelectedIndex());
            assertEquals(2, calls.size());
        });
    }

    @Test
    public void rightClickOrReleaseOutsideThePinDoesNotToggle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            List<String> calls = new ArrayList<>();
            shell.setPinToggleHandler((id, on) -> calls.add(id));
            ToolsLauncherPanel panel = tools(shell);
            ToolsLauncherPanel.PinToggle pin = panel.pinToggleForTests(GIT);
            pin.dispatchEvent(new MouseEvent(pin, MouseEvent.MOUSE_RELEASED, 0, 0, 3, 3, 1, false, MouseEvent.BUTTON3));
            pin.dispatchEvent(new MouseEvent(pin, MouseEvent.MOUSE_RELEASED, 0, 0, -4, 3, 1, false, MouseEvent.BUTTON1));
            assertTrue(calls.isEmpty());
            assertFalse(pin.isPinned());
        });
    }

    @Test
    public void pinStateSyncsFromConfigWithoutFiringTheHandler() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            List<String> calls = new ArrayList<>();
            shell.setPinToggleHandler((id, on) -> calls.add(id));
            shell.setPinnedPluginIds(Set.of(GIT));
            ToolsLauncherPanel panel = tools(shell);
            assertTrue(panel.pinToggleForTests(GIT).isPinned());
            assertFalse(panel.pinToggleForTests(QUOTE).isPinned());
            shell.setPinnedPluginIds(Set.of());
            assertFalse(panel.pinToggleForTests(GIT).isPinned());
            assertTrue(calls.isEmpty());
        });
    }

    @Test
    public void writeShots() throws Exception {
        String dir = System.getenv("ISSUE1785_SHOTS");
        Path out = dir == null || dir.isBlank() ? Paths.get("target", "shots-1785") : Paths.get(dir);
        SwingUtilities.invokeAndWait(() -> {
            try {
                Files.createDirectories(out);
                for (int width : new int[] {ShellDimensions.DEFAULT_WIDTH, ShellDimensions.MIN_WIDTH}) {
                    JTabbedPane tabs = new JTabbedPane();
                    AnimeShell.hideTabStrip(tabs);
                    AnimeShell shell = newShell(tabs);
                    shell.setSize(width, ShellDimensions.DEFAULT_HEIGHT);
                    shell.openTab(shell.toolsTabIndexForTests());
                    shell.setFriendNavUnread(2);
                    shell.setPinnedPluginIds(Set.of(PluginIds.PEER_TRANSFER, QUOTE));
                    layoutAll(shell);
                    String suffix = width == ShellDimensions.DEFAULT_WIDTH ? "" : "-narrow";
                    ImageIO.write(shell.paintHomeFrameForTests(), "png",
                            out.resolve("tools-pin" + suffix + ".png").toFile());
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
