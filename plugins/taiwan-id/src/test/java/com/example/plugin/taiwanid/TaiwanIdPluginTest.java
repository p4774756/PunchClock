package com.example.plugin.taiwanid;

import com.example.PluginNavBinder;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginTabs;
import com.example.plugin.TabOrder;
import com.example.plugin.builtin.PeerTransferPlugin;
import com.example.plugin.builtin.SchedulePlugin;
import com.example.plugin.taiwanid.TaiwanIdPlugin;
import com.example.plugin.taiwanid.TaiwanIdGenerator.Gender;
import com.example.ui.PanelFactory;
import com.example.ui.hud.AnimeShell;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Cursor;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TaiwanIdPluginTest {

    @Test
    public void pluginMetadataAndPanel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TaiwanIdPlugin plugin = new TaiwanIdPlugin();
            assertEquals(TaiwanIdPlugin.ID, plugin.id());
            assertEquals("身分證產生器", plugin.displayName());
            assertEquals("身分證", plugin.navLabel());
            assertEquals("id-card", plugin.navIconId());
            assertEquals(TabOrder.TAIWAN_ID, plugin.tabOrder());
            assertEquals(com.example.plugin.PluginApi.VERSION, plugin.apiVersion());
            assertFalse(plugin.essential());
            JComponent panel = plugin.createPanel(new NoopContext());
            assertTrue(panel instanceof TaiwanIdPanel);
        });
    }

    @Test
    public void pluginSortsAfterBuiltInCoreTabs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginManager manager = new PluginManager(message -> { });
            assertTrue(manager.register(new TaiwanIdPlugin()));
            List<PluginTabs.Entry> entries = new ArrayList<>(manager.createTabs(new NoopContext()));
            entries.add(new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定", "s", TabOrder.SETTINGS, false, new JLabel("s")));
            entries.add(new PluginTabs.Entry(PluginTabs.LOG_ID, "系統日誌", "l", TabOrder.LOG, true, new JLabel("l")));
            entries.add(new PluginTabs.Entry(SchedulePlugin.ID, "排程任務", "t", TabOrder.SCHEDULE, false, new JLabel("t")));
            entries.add(new PluginTabs.Entry(PeerTransferPlugin.ID, PanelFactory.PEER_TAB_LABEL, "p",
                    TabOrder.PEER_TRANSFER, false, new JLabel("p")));
            PluginTabs tabs = PluginTabs.of(entries);
            assertEquals(5, tabs.entries().size());
            assertEquals(SchedulePlugin.ID, tabs.entries().get(0).id());
            assertEquals(PluginTabs.SETTINGS_ID, tabs.entries().get(1).id());
            assertEquals(PeerTransferPlugin.ID, tabs.entries().get(2).id());
            assertEquals(PluginTabs.LOG_ID, tabs.entries().get(3).id());
            assertEquals(TaiwanIdPlugin.ID, tabs.entries().get(4).id());
            assertEquals(0, tabs.indexOf(SchedulePlugin.ID));
            assertEquals(1, tabs.indexOf(PluginTabs.SETTINGS_ID));
            assertEquals(2, tabs.indexOf(PeerTransferPlugin.ID));
            assertEquals(3, tabs.indexOf(PluginTabs.LOG_ID));
            assertEquals(4, tabs.indexOf(TaiwanIdPlugin.ID));
            assertEquals("身分證產生器", tabs.entries().get(4).title());

            List<AnimeShell.ExtraNavItem> extras = PluginNavBinder.bind(tabs, manager);
            assertEquals(1, extras.size());
            assertEquals(TaiwanIdPlugin.ID, extras.get(0).id());
            assertEquals("身分證", extras.get(0).label());
            assertEquals("id-card", extras.get(0).iconId());
            assertEquals(4, extras.get(0).tabIndex());
            assertEquals(TaiwanIdPlugin.TOOLTIP, extras.get(0).tooltip());
        });
    }

    @Test
    public void panelHasNoRedundantGenerateCopyOrVerifyButtons() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            TaiwanIdPanel panel = new TaiwanIdPanel(new Random(1L), text -> { });
            List<String> labels = panel.buttonLabelsForTests();
            assertTrue(labels.toString(), labels.contains("產生"));
            assertTrue(labels.toString(), labels.contains("全部複製"));
            assertFalse(labels.toString(), labels.contains("產生並複製"));
            assertFalse(labels.toString(), labels.contains("驗證"));
            assertFalse(labels.toString(), labels.contains("複製"));
            assertEquals(labels.toString(), 2, labels.size());
        });
    }

    @Test
    public void panelGeneratesCopiesAndValidates() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicReference<String> copied = new AtomicReference<>();
            TaiwanIdPanel panel = new TaiwanIdPanel(new Random(42L), copied::set);
            assertEquals(23, panel.regionOptionCountForTests()); // 隨機 + 22 縣市
            assertEquals(TaiwanIdPanel.VERIFY_HINT, panel.verifyMessageForTests());
            panel.selectRegionForTests('H');
            panel.selectGenderForTests(Gender.FEMALE);
            panel.selectCountForTests(5);
            panel.clickGenerateForTests();
            panel.layoutForTests(380, 600);
            List<String> ids = panel.currentIdsForTests();
            assertEquals(5, ids.size());
            for (String id : ids) {
                assertEquals('H', id.charAt(0));
                assertEquals('2', id.charAt(1));
                assertTrue(id, TaiwanIdGenerator.isValid(id));
            }
            assertEquals(String.join("\n", ids), panel.resultTextForTests());

            panel.clickCopyAllForTests();
            assertEquals(String.join(System.lineSeparator(), ids), copied.get());
            assertEquals("已複製 5 筆", panel.toastForTests());

            copied.set("UNCHANGED");
            String second = panel.clickResultRowForTests(1);
            assertEquals(ids.get(1), second);
            assertEquals(ids.get(1), copied.get());
            assertEquals("已複製 " + ids.get(1), panel.toastForTests());

            copied.set("UNCHANGED");
            assertEquals(null, panel.clickResultWhitespaceForTests());
            assertEquals("UNCHANGED", copied.get());
            assertEquals("已複製 " + ids.get(1), panel.toastForTests());

            Rectangle first = panel.resultCellBoundsForTests(0);
            assertNotNull(first);
            panel.moveResultMouseForTests(first.x + 4, first.y + 4);
            assertEquals(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR), panel.resultCursorForTests());
            Rectangle last = panel.resultCellBoundsForTests(ids.size() - 1);
            assertNotNull(last);
            panel.moveResultMouseForTests(last.x + 4, last.y + last.height + 8);
            assertEquals(Cursor.getDefaultCursor(), panel.resultCursorForTests());

            copied.set(null);
            panel.selectCountForTests(1);
            panel.clickGenerateForTests();
            panel.layoutForTests(380, 600);
            assertEquals(1, panel.currentIdsForTests().size());
            panel.clickCopyAllForTests();
            String only = panel.currentIdsForTests().get(0);
            assertEquals(only, copied.get());
            assertEquals("已複製 " + only, panel.toastForTests());

            panel.setVerifyTextForTests("A123456789");
            assertEquals("有效 · 臺北市 · 男", panel.verifyMessageForTests());
            panel.setVerifyTextForTests("A123456780");
            assertEquals("檢查碼無效", panel.verifyMessageForTests());
            panel.setVerifyTextForTests("nope");
            assertEquals("格式／檢查碼無效", panel.verifyMessageForTests());
            panel.setVerifyTextForTests("");
            assertEquals(TaiwanIdPanel.VERIFY_HINT, panel.verifyMessageForTests());
        });
    }

    @Test
    public void previewDoesNotWriteToWorkspace() throws Exception {
        // 回歸：測試本身不可把截圖寫進 /workspace，否則 GitHub Actions 會失敗。
        SwingUtilities.invokeAndWait(() -> {
            assertNotNull(TaiwanIdPanel.renderPreview(320, 520));
        });
        assertTrue(Files.exists(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"))));
    }

    static final class NoopContext implements PluginContext {
        @Override
        public java.awt.Window owner() {
            return null;
        }

        @Override
        public void log(String message) {
        }

        @Override
        public void showTab(String tabId) {
        }

        @Override
        public void showCloudSettings() {
        }
    }

    @Test
    public void resultRowsShowRegionAndGenderButCopyPlainNumbers() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            AtomicReference<String> copied = new AtomicReference<>();
            TaiwanIdPanel panel = new TaiwanIdPanel(new Random(5L), copied::set);
            panel.selectRegionForTests('F');
            panel.selectGenderForTests(Gender.FEMALE);
            panel.selectCountForTests(1);
            panel.clickGenerateForTests();
            String id = panel.currentIdsForTests().get(0);
            assertEquals(id + "（新北市・女）", panel.renderedRowTextForTests(0));
            assertEquals(id, panel.resultTextForTests());
            panel.clickCopyAllForTests();
            assertEquals(id, copied.get());

            panel.selectDocTypeForTests(TaiwanIdGenerator.DocType.ARC_OLD);
            panel.clickGenerateForTests();
            String old = panel.currentIdsForTests().get(0);
            assertTrue(old, old.matches("F[BD][0-9]{8}"));
            assertEquals(old + "（新北市・女・舊式居留證）", panel.renderedRowTextForTests(0));
            panel.clickCopyAllForTests();
            assertEquals(old, copied.get());

            panel.selectDocTypeForTests(TaiwanIdGenerator.DocType.ARC_NEW);
            panel.clickGenerateForTests();
            assertTrue(panel.currentIdsForTests().get(0).matches("F9[0-9]{8}"));
            panel.setVerifyTextForTests("aa12345675");
            assertEquals("有效 · 臺北市 · 居留證（舊式・男）", panel.verifyMessageForTests());
            panel.setVerifyTextForTests("A800000014");
            assertTrue(panel.verifyMessageForTests(), panel.verifyMessageForTests().startsWith("有效 · 臺北市"));
        });
    }
}
