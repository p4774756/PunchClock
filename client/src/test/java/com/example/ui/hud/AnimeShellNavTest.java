package com.example.ui.hud;

import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;

import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class AnimeShellNavTest {

    /** #1676 之前「定時」「好友傳檔」固定在底部列；這些測試要驗的是底部列本身，所以先把兩者釘上去。 */
    private static AnimeShell pinCore(AnimeShell shell) {
        shell.setPinnedPluginIds(java.util.Set.of(
                com.example.plugin.host.PluginIds.SCHEDULE, com.example.plugin.host.PluginIds.PEER_TRANSFER));
        return shell;
    }

    @Test
    public void iconTabsKeepTabIndexes() {
        assertEquals(5, AnimeShell.navCount());
        assertEquals("首頁", AnimeShell.navLabel(0));
        assertEquals("定時", AnimeShell.navLabel(1));
        assertEquals("好友傳檔", AnimeShell.navLabel(2));
        assertEquals("日誌", AnimeShell.navLabel(3));
        assertEquals("設定", AnimeShell.navLabel(4));
        assertEquals(-1, AnimeShell.tabForNav(0));
        assertEquals(0, AnimeShell.tabForNav(1));
        assertEquals(2, AnimeShell.tabForNav(2));
        assertEquals(3, AnimeShell.tabForNav(3));
        assertEquals(1, AnimeShell.tabForNav(4));
        for (int i = 0; i < AnimeShell.navCount(); i++) {
            assertFalse("nav should not include a dedicated album tab",
                    "相簿".equals(AnimeShell.navLabel(i)));
        }
    }

    @Test
    public void tabRowsDoNotOverlap() {
        int w = ShellDimensions.DEFAULT_WIDTH;
        int h = ShellDimensions.DEFAULT_HEIGHT;
        AnimeShell shell = new AnimeShell(null, new JTabbedPane());
        shell.setSize(w, h);
        int slots = shell.visibleNavSlotCountForTests();
        for (int i = 0; i < slots; i++) {
            Rectangle a = shell.tabHitBox(i);
            assertTrue(a.width > 20);
            assertTrue(a.width * slots <= w + 4);
            assertTrue(a.y + a.height <= h);
            for (int j = i + 1; j < slots; j++) {
                Rectangle b = shell.tabHitBox(j);
                assertTrue(!a.intersects(b));
            }
        }
    }

    @Test
    public void failureBubbleOpensLog() {
        HomeBoard board = new HomeBoard();
        board.layout(new Rectangle(0, 48, 360, 400));
        board.setBubble(new HomeBubbleFormat.BubbleLine("有任務失敗了", true));
        assertTrue(board.bubbleOpensLog());
    }

    @Test
    public void navIconsExposeTooltips() {
        AnimeShell shell = pinCore(new AnimeShell(null, new JTabbedPane()));
        shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
        shell.doLayout();
        int slots = shell.visibleNavSlotCountForTests();
        for (int slot = 0; slot < slots; slot++) {
            int navId = shell.navIdForSlotForTests(slot);
            Rectangle box = shell.tabHitBox(slot);
            MouseEvent event = new MouseEvent(
                    shell, MouseEvent.MOUSE_MOVED, 0, 0,
                    box.x + box.width / 2, box.y + box.height / 2,
                    0, false);
            if (navId == shell.toolsNavIdForTests()) {
                assertTrue("工具格的提示列出工具頁的外掛", shell.getToolTipText(event).startsWith("工具："));
                continue;
            }
            assertEquals(AnimeShell.navTooltip(navId), shell.getToolTipText(event));
        }
    }

    @Test
    public void shellPreviewRendersWithoutError() {
        assertTrue(AnimeShell.renderShellPreview(380, 520).getWidth() > 0);
    }

    @Test
    public void nonHomeShellFillsPanelGray() {
        BufferedImage tab = AnimeShell.renderShellPreview(380, 520, 1);
        Color sample = new Color(tab.getRGB(4, 4), true);
        // #1809 跟著主題的面板底色（BBS 深黑或經典灰）
        assertEquals(com.example.ui.CandyTheme.PANEL.getRGB() | 0xFF000000, sample.getRGB() | 0xFF000000);
    }

    @Test
    public void navFillIconsLoad() {
        for (int i = 0; i < AnimeShell.navCount(); i++) {
            String id = TabNavIcon.navIconId(i);
            TabNavIcon idle = TabNavIcon.load(id);
            TabNavIcon active = TabNavIcon.loadActive(id);
            assertNotNull(idle);
            assertNotNull(active);
            assertTrue("icon " + id, idle.ready());
            assertTrue("active " + id, active.ready());
            assertTrue(idle.partCount() > 0);
            assertTrue(active.partCount() > 0);
            assertTrue("active differs from idle for " + id, active.pixelDigest() != idle.pixelDigest());
        }
    }

    @Test
    public void navInactiveLabelColors() {
        Color muted = com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_MUTED, new Color(64, 64, 64));
        assertEquals(muted, AnimeShell.navLabelColor("home"));
        assertEquals(muted, AnimeShell.navLabelColor("calendar-clock"));
        assertEquals(muted, AnimeShell.navLabelColor("folder-up"));
        assertEquals(muted, AnimeShell.navLabelColor("image"));
        assertEquals(muted, AnimeShell.navLabelColor("notebook-text"));
        assertEquals(muted, AnimeShell.navLabelColor("settings"));
    }

    @Test
    public void glyphStringsRetired() {
        try {
            AnimeShell.class.getDeclaredMethod("tabGlyph", int.class);
            fail("tabGlyph should be removed");
        } catch (NoSuchMethodException expected) {
            // expected
        }
    }

    @Test
    public void hiddenCheckInUiOmitsScheduleNavSlot() {
        JTabbedPane tabs = new JTabbedPane();
        for (int i = 0; i < 4; i++) {
            tabs.addTab("", new javax.swing.JPanel());
        }
        AnimeShell shell = pinCore(new AnimeShell(null, tabs));
        shell.setCheckInUiVisible(false);
        assertEquals(5, shell.visibleNavSlotCountForTests());
        assertEquals("好友傳檔", AnimeShell.navLabel(shell.navIdForSlotForTests(1)));
        shell.openTab(0);
        assertTrue(shell.isHoldingHome());
        shell.setCheckInUiVisible(true);
        assertEquals(6, shell.visibleNavSlotCountForTests());
    }

    @Test
    public void albumHasNoDedicatedNavSlot() {
        JTabbedPane tabs = new JTabbedPane();
        for (int i = 0; i < 5; i++) {
            tabs.addTab("", new javax.swing.JPanel());
        }
        AnimeShell shell = pinCore(new AnimeShell(null, tabs));
        assertEquals(6, shell.visibleNavSlotCountForTests());
        assertEquals("日誌", shell.navLabelForSlotForTests(4));
        assertEquals("設定", shell.navLabelForSlotForTests(5));
        for (int slot = 0; slot < shell.visibleNavSlotCountForTests(); slot++) {
            assertFalse("album must not appear as a bottom nav tab",
                    "相簿".equals(shell.navLabelForSlotForTests(slot)));
        }
    }

    @Test
    public void navLabelsFitAtMinimumWidth() {
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scratch.createGraphics();
        try {
            g.setFont(com.example.ui.UiFonts.chinesePlain(11));
            FontMetrics fm = g.getFontMetrics();
            AnimeShell shell = pinCore(new AnimeShell(null, new JTabbedPane()));
            int slots = shell.visibleNavSlotCountForTests();
            int slotW = Math.max(36, ShellDimensions.MIN_WIDTH / slots);
            for (int slot = 0; slot < slots; slot++) {
                assertTrue(fm.stringWidth(shell.navLabelForSlotForTests(slot)) <= slotW);
            }
        } finally {
            g.dispose();
        }
    }

    @Test
    public void hideTabStripBlocksKeyboardNavigation() {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("a", new JPanel());
        tabs.addTab("b", new JPanel());
        AnimeShell.hideTabStrip(tabs);
        assertFalse(tabs.isFocusable());
        assertFalse(tabs.isRequestFocusEnabled());
        tabs.setSelectedIndex(1);
        assertEquals(1, tabs.getSelectedIndex());
    }


    @Test
    public void hideTabStripPaintsContinuousTopContentBorder() {
        BufferedImage first = paintHiddenTabs(0);
        BufferedImage second = paintHiddenTabs(1);
        int width = first.getWidth();
        // 頂端幾列在切換選中分頁後應相同：沒有隨選中分頁移動的缺口。
        int mismatches = 0;
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < width; x++) {
                if (first.getRGB(x, y) != second.getRGB(x, y)) {
                    mismatches++;
                }
            }
        }
        assertTrue("hidden tab strip should not leave a moving top-border notch, mismatches=" + mismatches,
                mismatches == 0);
    }

    private static BufferedImage paintHiddenTabs(int selected) {
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("好友與傳檔", new JPanel());
        tabs.addTab("系統日誌", new JPanel());
        tabs.addTab("排程", new JPanel());
        tabs.setSize(360, 240);
        AnimeShell.hideTabStrip(tabs);
        tabs.setSelectedIndex(selected);
        tabs.doLayout();
        BufferedImage image = new BufferedImage(360, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 360, 240);
            tabs.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }
}
