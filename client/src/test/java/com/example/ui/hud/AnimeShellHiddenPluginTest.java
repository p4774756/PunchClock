package com.example.ui.hud;

import com.example.plugin.PluginTabs;
import com.example.plugin.host.PluginIds;
import org.junit.Test;

import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「設定 → 外掛」關閉外掛：底部入口立刻隱藏／恢復，分頁索引與核心項目不受影響。 */
public class AnimeShellHiddenPluginTest {

    /** 身分證外掛已拆成外部 jar（#1361）；這裡只需要它的分頁常數。 */
    private static final class TaiwanIdPlugin {
        static final String ID = "taiwan-id";
        static final String NAV_LABEL = "身分證";
        static final String TOOLTIP = "產生與驗證臺灣身分證字號（僅供開發測試）";
        static final String NAV_ICON = "id-card";
    }

    private static AnimeShell newShell(JTabbedPane tabs) {
        for (int i = 0; i < 5; i++) {
            tabs.addTab("t" + i, new JPanel());
        }
        AnimeShell shell = new AnimeShell(null, tabs);
        // #1676 之前「定時」「好友傳檔」固定在底部列；這裡驗證的是隱藏邏輯，所以先把兩者釘上去。
        shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER));
        shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, TaiwanIdPlugin.TOOLTIP,
                TaiwanIdPlugin.NAV_ICON, 4)));
        shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
        shell.doLayout();
        return shell;
    }

    private static String labels(AnimeShell shell) {
        StringBuilder sb = new StringBuilder();
        for (int slot = 0; slot < shell.visibleNavSlotCountForTests(); slot++) {
            if (slot > 0) {
                sb.append(',');
            }
            int id = shell.navIdForSlotForTests(slot);
            sb.append(shell.navLabelForSlotForTests(slot));
        }
        return sb.toString();
    }

    @Test
    public void hidingAndReEnablingExtraPluginRestoresItsSlot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));

            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID));
            assertEquals("定時、好友傳檔仍在工具頁（#1785）", "首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));

            shell.setHiddenPluginIds(Set.of());
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));
            // 反覆切換結果一致
            for (int i = 0; i < 4; i++) {
                shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID));
                shell.setHiddenPluginIds(Set.of());
            }
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));
        });
    }

    @Test
    public void hidingBuiltInSchedulePeerKeepsTabIndices() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);

            shell.setHiddenPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER));
            assertEquals("首頁,工具,日誌,設定", labels(shell));
            // 分頁索引（排程 0、設定 1、好友 2、日誌 3、外掛 4）完全不變
            assertEquals(0, AnimeShell.tabForNav(1));
            assertEquals(2, AnimeShell.tabForNav(2));
            assertEquals(3, AnimeShell.tabForNav(3));
            assertEquals(1, AnimeShell.tabForNav(4));
            shell.openTab(3);
            assertFalse(shell.isHoldingHome());
            assertEquals(3, tabs.getSelectedIndex());
            shell.openTab(1);
            assertEquals(1, tabs.getSelectedIndex());
            shell.openTab(4);
            assertEquals(4, tabs.getSelectedIndex());

            shell.setHiddenPluginIds(Set.of(PluginIds.PEER_TRANSFER));
            assertEquals("首頁,定時,工具,日誌,設定", labels(shell));
            shell.setHiddenPluginIds(Set.of());
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));
        });
    }

    @Test
    public void startupWithDisabledPluginBeforeExtrasAreBound() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            for (int i = 0; i < 5; i++) {
                tabs.addTab("t" + i, new JPanel());
            }
            AnimeShell shell = new AnimeShell(null, tabs);
            shell.setPinnedPluginIds(Set.of(PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER));
            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID, PluginIds.SCHEDULE));
            shell.setExtraNavItems(List.of(new AnimeShell.ExtraNavItem(
                    TaiwanIdPlugin.ID, TaiwanIdPlugin.NAV_LABEL, "", TaiwanIdPlugin.NAV_ICON, 4)));
            shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
            shell.doLayout();
            assertEquals("首頁,好友傳檔,工具,日誌,設定", labels(shell));
            // 日誌、設定仍開到原本的分頁
            shell.openTab(3);
            assertEquals(3, tabs.getSelectedIndex());
            shell.openTab(1);
            assertEquals(1, tabs.getSelectedIndex());
        });
    }

    @Test
    public void coreNavItemsAreNeverHidden() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setHiddenPluginIds(Set.of(
                    PluginTabs.SETTINGS_ID, PluginTabs.LOG_ID, "home", "首頁", "日誌", "設定",
                    PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER, TaiwanIdPlugin.ID));
            assertEquals("首頁,工具,日誌,設定", labels(shell));
            shell.setHiddenPluginIds(Set.of("unknown-plugin"));
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));
        });
    }

    @Test
    public void hidingTheCurrentTabReturnsHome() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            shell.openTab(4);
            assertFalse(shell.isHoldingHome());
            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID));
            assertTrue(shell.isHoldingHome());

            shell.openTab(0);
            assertFalse(shell.isHoldingHome());
            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID, PluginIds.SCHEDULE));
            assertTrue(shell.isHoldingHome());

            // 在設定頁（沒被隱藏）時關閉別的外掛，不會把人踢回首頁
            shell.openTab(1);
            shell.setHiddenPluginIds(Set.of(PluginIds.SCHEDULE));
            assertFalse(shell.isHoldingHome());
            assertEquals(1, tabs.getSelectedIndex());
        });
    }

    @Test
    public void openingAHiddenPluginTabFallsBackToHome() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JTabbedPane tabs = new JTabbedPane();
            AnimeShell shell = newShell(tabs);
            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID, PluginIds.PEER_TRANSFER));
            shell.showHome();
            shell.openTab(4);
            assertTrue(shell.isHoldingHome());
            shell.openTab(2);
            assertTrue(shell.isHoldingHome());
            shell.setHiddenPluginIds(Set.of());
            shell.openTab(4);
            assertFalse(shell.isHoldingHome());
            assertEquals(4, tabs.getSelectedIndex());
        });
    }

    @Test
    public void pluginHidingAndCheckInUiHidingStackWithoutConflict() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = newShell(new JTabbedPane());
            shell.setCheckInUiVisible(false);
            shell.setHiddenPluginIds(Set.of(TaiwanIdPlugin.ID));
            assertEquals("首頁,好友傳檔,工具,日誌,設定", labels(shell));
            shell.setCheckInUiVisible(true);
            assertEquals("首頁,定時,好友傳檔,工具,日誌,設定", labels(shell));
            shell.setHiddenPluginIds(Set.of(PluginIds.SCHEDULE));
            shell.setCheckInUiVisible(true);
            assertEquals("首頁,好友傳檔,工具,日誌,設定", labels(shell));
        });
    }
}
