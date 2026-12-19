package com.example.ui.hud;

import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 額外外掛分頁接入底部分頁列時，內建五個項目的索引與徽章行為必須維持不變。 */
public class AnimeShellPluginNavTest {

    /** 身分證外掛已拆成外部 jar（#1361）；這裡只需要它的分頁常數。 */
    private static final class TaiwanIdPlugin {
        static final String ID = "taiwan-id";
        static final String NAV_LABEL = "身分證";
        static final String TOOLTIP = "產生與驗證臺灣身分證字號（僅供開發測試）";
        static final String NAV_ICON = "id-card";
    }

    @Test
    public void extraPluginsAreGroupedUnderOneToolsSlotAndOpenFromItsCards() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            // #1676 之前「定時」「好友傳檔」固定在底部列；這裡驗證工具頁籤與卡片，所以先把兩者釘上去。
            shell.setPinnedPluginIds(java.util.Set.of(
                    com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
            shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
            shell.doLayout();
            assertEquals(5, AnimeShell.navCount());
            assertEquals("定時、好友傳檔也在工具頁（#1785）：首頁、定時、好友傳檔、工具、日誌、設定", 6,
                    shell.visibleNavSlotCountForTests());
            assertEquals(-1, AnimeShell.tabForNav(0));
            assertEquals(0, AnimeShell.tabForNav(1));
            assertEquals(2, AnimeShell.tabForNav(2));
            assertEquals(3, AnimeShell.tabForNav(3));
            assertEquals(1, AnimeShell.tabForNav(4));
            assertEquals("內建定時、好友傳檔也算工具頁卡片", 6, tabs.getTabCount());

            shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                    TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, TaiwanIdPlugin.TOOLTIP,
                    TaiwanIdPlugin.NAV_ICON, 4)));
            shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
            shell.doLayout();

            assertEquals(5, AnimeShell.navCount());
            assertEquals(6, shell.visibleNavSlotCountForTests());
            assertEquals(1, shell.extraNavCountForTests());
            // 首頁、排程、好友傳檔、工具、日誌、設定：外掛收進「工具」，不再各佔一格
            assertEquals(0, shell.navIdForSlotForTests(0));
            assertEquals(1, shell.navIdForSlotForTests(1));
            assertEquals(2, shell.navIdForSlotForTests(2));
            assertEquals(shell.toolsNavIdForTests(), shell.navIdForSlotForTests(3));
            assertEquals(3, shell.navIdForSlotForTests(4));
            assertEquals(4, shell.navIdForSlotForTests(5));
            assertEquals("工具頁籤接在最後面", 6, tabs.getTabCount());
            assertEquals(5, shell.toolsTabIndexForTests());
            assertEquals(3, shell.toolsPanelForTests().cardCountForTests());

            Rectangle toolsBox = shell.tabHitBox(3);
            assertTrue(toolsBox.width > 20);
            for (int slot = 0; slot < 6; slot++) {
                if (slot != 3) {
                    assertFalse("slot " + slot + " overlaps tools",
                            shell.tabHitBox(slot).intersects(toolsBox));
                }
            }

            MouseEvent hover = new MouseEvent(
                    shell, MouseEvent.MOUSE_MOVED, 0, 0,
                    toolsBox.x + toolsBox.width / 2, toolsBox.y + toolsBox.height / 2,
                    0, false);
            assertEquals("工具：定時、好友傳檔、" + TaiwanIdPlugin.NAV_LABEL, shell.getToolTipText(hover));

            // 點「工具」→ 開啟工具清單
            click(shell, toolsBox.x + toolsBox.width / 2, toolsBox.y + toolsBox.height / 2);
            assertFalse(shell.isHoldingHome());
            assertEquals(5, tabs.getSelectedIndex());

            // 點卡片 → 直接切進外掛畫面，內容上方出現返回列
            javax.swing.JComponent card = shell.toolsPanelForTests().cardForPluginIdForTests(TaiwanIdPlugin.ID);
            pressRelease(card, 5, 5, 5, 5);
            assertEquals(4, tabs.getSelectedIndex());
            shell.doLayout();
            assertTrue("返回列把內容往下推", tabs.getY() > 0);

            // 點上方「← 工具」→ 回清單
            click(shell, 20, 8);
            assertEquals(5, tabs.getSelectedIndex());
            shell.doLayout();
            assertEquals(0, tabs.getY());

            // 隱藏排程後，工具與好友傳檔 nav id 仍不變
            shell.setCheckInUiVisible(false);
            assertEquals(5, shell.visibleNavSlotCountForTests());
            assertEquals(2, shell.navIdForSlotForTests(1));
            assertEquals(shell.toolsNavIdForTests(), shell.navIdForSlotForTests(2));
            shell.setCheckInUiVisible(true);
            assertEquals(6, shell.visibleNavSlotCountForTests());
        });
    }

    /** #1455：第一次進工具頁只送 press + release（沒有 clicked）也要一下就開；放開前移出卡片不開。 */
    @Test
    public void toolsCardOpensOnReleaseWithoutClickedEventAndIsNotFocusable() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            // #1676 之前「定時」「好友傳檔」固定在底部列；這裡驗證工具頁籤與卡片，所以先把兩者釘上去。
            shell.setPinnedPluginIds(java.util.Set.of(
                    com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
            shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                    TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, "", TaiwanIdPlugin.NAV_ICON, 4)));
            shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
            shell.doLayout();
            Rectangle toolsBox = shell.tabHitBox(3);
            click(shell, toolsBox.x + toolsBox.width / 2, toolsBox.y + toolsBox.height / 2);
            assertEquals(5, tabs.getSelectedIndex());

            javax.swing.JComponent card = shell.toolsPanelForTests().cardForPluginIdForTests(TaiwanIdPlugin.ID);
            assertFalse("卡片不搶焦點，第一次點擊才不會被拿去要焦點", card.isFocusable());
            card.setSize(card.getPreferredSize());

            // 放開前指標移出卡片：不開
            pressRelease(card, 5, 5, card.getWidth() + 40, card.getHeight() + 40);
            assertEquals(5, tabs.getSelectedIndex());
            // 右鍵不開
            card.dispatchEvent(new MouseEvent(card, MouseEvent.MOUSE_RELEASED, 0,
                    MouseEvent.BUTTON3_DOWN_MASK, 5, 5, 1, true, MouseEvent.BUTTON3));
            assertEquals(5, tabs.getSelectedIndex());
            // 微移但仍在卡片內：開
            pressRelease(card, 5, 5, 9, 8);
            assertEquals(4, tabs.getSelectedIndex());

            // 返回後再點一次仍是一下
            shell.doLayout();
            click(shell, 20, 8);
            assertEquals(5, tabs.getSelectedIndex());
            pressRelease(card, 6, 6, 6, 6);
            assertEquals(4, tabs.getSelectedIndex());
        });
    }

    private static void pressRelease(javax.swing.JComponent card, int px, int py, int rx, int ry) {
        if (card.getWidth() == 0) {
            card.setSize(card.getPreferredSize());
        }
        card.dispatchEvent(new MouseEvent(card, MouseEvent.MOUSE_PRESSED, 0,
                MouseEvent.BUTTON1_DOWN_MASK, px, py, 1, false, MouseEvent.BUTTON1));
        card.dispatchEvent(new MouseEvent(card, MouseEvent.MOUSE_RELEASED, 0,
                0, rx, ry, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void toolsSlotDisappearsWhenNoPluginIsEnabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            // #1676 之前「定時」「好友傳檔」固定在底部列；這裡驗證工具頁籤與卡片，所以先把兩者釘上去。
            shell.setPinnedPluginIds(java.util.Set.of(
                    com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
            shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                    TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, "", TaiwanIdPlugin.NAV_ICON, 4)));
            assertEquals(6, shell.visibleNavSlotCountForTests());
            shell.setHiddenPluginIds(java.util.Set.of(TaiwanIdPlugin.ID));
            assertEquals("內建定時、好友傳檔仍在工具頁", 6, shell.visibleNavSlotCountForTests());
            assertEquals(2, shell.toolsPanelForTests().cardCountForTests());
            shell.setHiddenPluginIds(java.util.Set.of(TaiwanIdPlugin.ID,
                    com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
            assertEquals("全部停用時「工具」仍在（外掛管理在工具頁）", 4, shell.visibleNavSlotCountForTests());
            assertEquals(0, shell.toolsPanelForTests().cardCountForTests());
            shell.setExtraNavItems(List.of());
            assertEquals(6, tabs.getTabCount());
        });
    }

    @Test
    public void showToolsOpensToolsPageWithoutManageButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                    TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, "", TaiwanIdPlugin.NAV_ICON, 4)));
            shell.showTools();
            assertEquals(shell.toolsTabIndexForTests(), tabs.getSelectedIndex());
            assertFalse(shell.isHoldingHome());
            assertNull(findNamed(shell.toolsPanelForTests(), "toolsManagePlugins"));
        });
    }

    private static java.awt.Component findNamed(java.awt.Container root, String name) {
        for (java.awt.Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof java.awt.Container) {
                java.awt.Component hit = findNamed((java.awt.Container) c, name);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    private static void click(AnimeShell shell, int x, int y) {
        shell.dispatchEvent(new MouseEvent(
                shell, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK,
                x, y, 1, false, MouseEvent.BUTTON1));
    }

    @Test
    public void extraNavLabelFitsAtMinimumWidth() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scratch.createGraphics();
            try {
                g.setFont(com.example.ui.UiFonts.chinesePlain(11));
                FontMetrics fm = g.getFontMetrics();
                AnimeShell shell = new AnimeShell(null, new JTabbedPane());
                // #1676 之前「定時」「好友傳檔」固定在底部列；這裡驗證工具頁籤與卡片，所以先把兩者釘上去。
                shell.setPinnedPluginIds(java.util.Set.of(
                        com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
                shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                        TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, TaiwanIdPlugin.TOOLTIP,
                        TaiwanIdPlugin.NAV_ICON, 4)));
                int slots = shell.visibleNavSlotCountForTests();
                assertEquals(6, slots);
                int slotW = Math.max(36, ShellDimensions.MIN_WIDTH / slots);
                assertTrue(fm.stringWidth(TaiwanIdPlugin.NAV_LABEL) <= slotW);
                assertTrue(fm.stringWidth("好友傳檔") <= slotW);
            } finally {
                g.dispose();
            }
        });
    }

    @Test
    public void pluginNavIconsLoad() {
        for (String id : new String[] {"id-card", "plugin"}) {
            TabNavIcon idle = TabNavIcon.load(id);
            TabNavIcon active = TabNavIcon.loadActive(id);
            assertNotNull(idle);
            assertNotNull(active);
            assertTrue(id, idle.ready());
            assertTrue(id, active.ready());
            assertNotEquals(id, idle.pixelDigest(), active.pixelDigest());
        }
        assertEquals("id-card", new AnimeShell.ExtraNavItem("x", "x", "", "id-card", 4).iconId());
    }
}
