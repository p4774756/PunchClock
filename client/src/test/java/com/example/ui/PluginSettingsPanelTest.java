package com.example.ui;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PluginSettingsPanelTest {

    private static SysHelperPlugin plugin(String id, String name, String tip) {
        return new SysHelperPlugin() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return name;
            }

            @Override
            public String tooltip() {
                return tip;
            }

            @Override
            public int tabOrder() {
                return 1;
            }

            @Override
            public JComponent createPanel(PluginContext context) {
                return new JLabel(id);
            }
        };
    }

    private static List<String> allText(Container root) {
        List<String> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Component c, List<String> out) {
        if (c instanceof JLabel && ((JLabel) c).getText() != null) {
            out.add(((JLabel) c).getText());
        }
        if (c instanceof javax.swing.AbstractButton && ((javax.swing.AbstractButton) c).getText() != null) {
            out.add(((javax.swing.AbstractButton) c).getText());
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                collect(child, out);
            }
        }
    }

    @Test
    public void listsEveryPluginWithSwitchOnByDefault() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(
                    plugin("a", "定時工作", "設定時間"),
                    plugin("b", "好友與傳檔", ""),
                    plugin("c", "臺灣身分證產生器", "產生字號")), (id, on) -> { });
            assertEquals(Arrays.asList("a", "b", "c"), panel.pluginIds());
            for (String id : panel.pluginIds()) {
                JToggleButton toggle = panel.switchFor(id);
                assertTrue("#1368 改成一般勾選框", toggle instanceof CandyCheckBox);
                assertTrue(id, toggle.isSelected());
            }
            String text = String.join("|", allText(panel));
            assertTrue(text, text.contains("定時工作"));
            assertTrue(text, text.contains("好友與傳檔"));
            assertTrue(text, text.contains("臺灣身分證產生器"));
            assertTrue(text, text.contains("設定時間"));
            assertTrue(text, text.contains("產生字號"));
            // #1750 底部常駐說明改成勾選框的 tooltip
            assertFalse("不再常駐底部說明", text.contains("只隱藏分頁"));
            assertTrue(panel.switchFor("a").getToolTipText().contains("只隱藏分頁"));
        });
    }

    /** #1368 PR2：外部外掛有「移除」，按了變成「重啟後移除」可以復原；內建的沒有移除鈕。 */
    @Test
    public void pendingRemovalShowsRelaunchButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> relaunchCalls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", "")),
                    (id, on) -> { });
            panel.setRelaunchHandler(() -> relaunchCalls.add("go"));
            panel.setRemoveHandler((id, remove) -> true);
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0"));
            panel.removeButtonFor("pdf-tagger").doClick();
            String text = String.join("|", allText(panel));
            assertTrue(text, text.contains(PluginSettingsPanel.RELAUNCH_LABEL));
            assertTrue(text.contains("重啟後移除"));
        });
    }

    @Test
    public void externalPluginsCanBeScheduledForRemovalAndUndone() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> calls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("core", "內建", ""), plugin("pdf-tagger", "PDF 標籤", "")),
                    (id, on) -> { });
            panel.setRemoveHandler((id, remove) -> calls.add(id + "=" + remove));
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0"));
            assertFalse(panel.removeButtonFor("core").isVisible());
            assertTrue(panel.removeButtonFor("pdf-tagger").isVisible());

            panel.removeButtonFor("pdf-tagger").doClick();
            assertTrue(panel.isRemovalPending("pdf-tagger"));
            assertTrue(panel.versionTextFor("pdf-tagger").contains("重啟後移除"));
            assertEquals("復原", panel.removeButtonFor("pdf-tagger").getText());

            panel.removeButtonFor("pdf-tagger").doClick();
            assertFalse(panel.isRemovalPending("pdf-tagger"));
            assertEquals("移除", panel.removeButtonFor("pdf-tagger").getText());
            assertEquals(Arrays.asList("pdf-tagger=true", "pdf-tagger=false"), calls);
        });
    }

    @Test
    public void statusBarPlainTextDropsHtml() {
        assertEquals("[正常] 已連線 a<b & c", CompactShellPanels.plainText("<html>[正常]&nbsp;已連線<br>a&lt;b &amp; c</html>"));
        assertEquals("", CompactShellPanels.plainText(null));
        assertEquals("純文字", CompactShellPanels.plainText(" 純文字 "));
    }

    /** #1361 外部外掛顯示版本，載入略過與更新提示安靜地放在一行。 */
    @Test
    public void showsExternalVersionsAndQuietNotes() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<PluginCatalog.Row> rows = List.of(
                    new PluginCatalog.Row("schedule", "定時工作", "", PluginCatalog.RowKind.ACTIVE, false, "",
                            null, "", plugin("schedule", "定時工作", "")),
                    new PluginCatalog.Row("pdf-tagger", "PDF 標籤", "", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0",
                            null, "", plugin("pdf-tagger", "PDF 標籤", "")));
            panel.setCatalog(rows, (id, on) -> { });
            assertEquals("", panel.versionTextFor("schedule"));
            assertEquals("官方 v1.0.0 · 已安裝", panel.versionTextFor("pdf-tagger"));
            assertEquals("", panel.noteText());

            panel.setLoadNotes(List.of("bad.jar：缺少外掛清單"));
            assertTrue(panel.noteText(), panel.noteText().contains("已略過 1 個外掛：bad.jar：缺少外掛清單"));
            panel.setLoadNotes(List.of());
            assertEquals("", panel.noteText());

            panel.setCatalog(List.of(rows.get(1)), (id, on) -> { });
            assertEquals("官方 v1.0.0 · 已安裝", panel.versionTextFor("pdf-tagger"));
        });
    }

    /** #1418：沒有官方清單時已移除官方外掛仍顯示「已移除」，同步待移除狀態不會變成「內建」。 */
    @Test
    public void removedOfficialStaysLabeledAfterPendingRemovalSync() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            PluginCatalog.Row removed = new PluginCatalog.Row("pdf-tagger", "PDF 標籤", "PDF", PluginCatalog.RowKind.OFFICIAL_REMOVED,
                    true, "v1.0.0", null, "syshelper-plugin-pdf-tagger.jar", null);
            panel.setCatalog(List.of(removed), (id, on) -> { });
            assertEquals("官方 · 已移除 · v1.0.0", panel.versionTextFor("pdf-tagger"));
            panel.setPendingRemoval(List.of());
            assertEquals("官方 · 已移除 · v1.0.0", panel.versionTextFor("pdf-tagger"));
            String text = String.join("|", allText(panel));
            assertTrue(text, text.contains("下載安裝"));
            assertFalse("不應出現內建標籤", text.contains("內建"));
        });
    }

    @Test
    public void customJarShowsHomemadeLabel() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            PluginCatalog.Row custom = new PluginCatalog.Row("custom-tool", "自製工具", "說明", PluginCatalog.RowKind.ACTIVE,
                    false, "v2.0.0", 12_000L, "custom-tool.jar", null);
            panel.setCatalog(List.of(custom), (id, on) -> { });
            assertTrue(panel.versionTextFor("custom-tool").startsWith("自製 v2.0.0"));
        });
    }

    @Test
    public void userToggleFiresCallbackButProgrammaticSyncDoesNot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> calls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("a", "A", ""), plugin("b", "B", "")),
                    (id, on) -> calls.add(id + "=" + on));

            panel.setPluginEnabled("b", false);
            assertFalse(panel.switchFor("b").isSelected());
            assertTrue("程式同步不算使用者操作", calls.isEmpty());

            panel.switchFor("a").doClick();
            panel.switchFor("a").doClick();
            panel.switchFor("b").doClick();
            assertEquals(Arrays.asList("a=false", "a=true", "b=true"), calls);

            panel.setPluginEnabled("missing", false); // 找不到就不動作
            assertNotNull(panel.switchFor("a"));
        });
    }

    @Test
    public void rebuildReplacesRowsAndEmptyListShowsPlaceholder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            assertTrue(panel.pluginIds().isEmpty());
            assertTrue(String.join("|", allText(panel)).contains("目前沒有已安裝的外掛"));
            panel.setPlugins(Arrays.asList(plugin("a", "A", "")), null);
            panel.setPlugins(Arrays.asList(plugin("x", "X", ""), plugin("y", "Y", "")), null);
            assertEquals(Arrays.asList("x", "y"), panel.pluginIds());
            assertFalse(String.join("|", allText(panel)).contains("目前沒有已安裝的外掛"));
            panel.setPlugins(List.of(), null);
            assertTrue(panel.pluginIds().isEmpty());
        });
    }

    @Test
    public void settingsHasPluginsTabBetweenAppearanceAndVersion() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PanelFactory.ServerConfigRefs refs = new PanelFactory.ServerConfigRefs();
            JTabbedPane tabs = PanelFactory.createServerConfigBody(
                    refs, UiFonts.chinesePlain(13), UiFonts.chineseBold(13), UiFonts.latinPlain(13));
            assertEquals(5, tabs.getTabCount());
            assertEquals("進階連線", tabs.getTitleAt(PanelFactory.SETTINGS_CONNECTION_TAB));
            assertEquals("外觀", tabs.getTitleAt(PanelFactory.SETTINGS_APPEARANCE_TAB));
            assertEquals("外掛", tabs.getTitleAt(PanelFactory.SETTINGS_PLUGINS_TAB));
            assertEquals("版本", tabs.getTitleAt(PanelFactory.SETTINGS_VERSION_TAB));
            assertEquals("關於", tabs.getTitleAt(PanelFactory.SETTINGS_ABOUT_TAB));
            assertNotNull(refs.pluginSettingsPanel);
            assertNotNull(refs.aboutPanel);
        });
    }

    private static PluginCatalog.Row availableRow(String id, String name) {
        return new PluginCatalog.Row(id, name, name, PluginCatalog.RowKind.OFFICIAL_AVAILABLE, true, "v1.0.0", null,
                "syshelper-plugin-" + id + ".jar", null);
    }

    /** 精簡版第一次打開：沒有任何已安裝外掛時，列出可安裝的官方外掛、有說明文字，並提供「全部安裝」。 */
    @Test
    public void emptyFolderListsAvailablePluginsWithHintAndInstallAll() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> downloaded = new ArrayList<>();
            int[] installAll = {0};
            panel.setDownloadHandler(downloaded::add);
            panel.setInstallAllHandler(() -> installAll[0]++);
            panel.setCatalog(List.of(availableRow("a", "甲"), availableRow("b", "乙")), (id, on) -> { });
            panel.setSize(700, 400);
            panel.doLayout();

            String text = String.join("|", allText(panel));
            assertTrue(text, text.contains("目前沒有已安裝的外掛"));
            assertTrue(text, text.contains("官方 · 尚未安裝 · v1.0.0"));
            assertEquals(Arrays.asList("a", "b"), panel.availableIds());
            assertTrue(panel.installAllButton().isVisible());
            javax.swing.AbstractButton install = buttonIn(panel, "pluginActions-a", "下載安裝");
            assertNotNull(install);
            install.doClick();
            assertEquals(List.of("a"), downloaded);
            panel.installAllButton().doClick();
            assertEquals(1, installAll[0]);
            for (String line : allText(panel)) {
                assertFalse(line, line.contains("打卡") || line.contains("新光") || line.contains("小寶貝"));
            }
        });
    }

    @Test
    public void installAllHiddenWithOneAvailableAndNoHintWhenSomethingInstalled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(List.of(availableRow("a", "甲")), (id, on) -> { });
            assertFalse(panel.installAllButton().isVisible());

            PluginCatalog.Row active = new PluginCatalog.Row("x", "X", "", PluginCatalog.RowKind.ACTIVE, true, "v1", 10L,
                    "syshelper-plugin-x.jar", null);
            panel.setCatalog(List.of(active, availableRow("a", "甲"), availableRow("b", "乙")), (id, on) -> { });
            assertFalse(String.join("|", allText(panel)).contains("目前沒有已安裝的外掛"));
            assertTrue(panel.installAllButton().isVisible());
        });
    }

    private static PluginCatalog.Row removedRow(String id, String name) {
        return new PluginCatalog.Row(id, name, name, PluginCatalog.RowKind.OFFICIAL_REMOVED, true, "v1.0.0", null,
                "syshelper-plugin-" + id + ".jar", null);
    }

    private static javax.swing.AbstractButton buttonIn(Container root, String cellName, String label) {
        Component cell = find(root, cellName);
        if (cell instanceof Container) {
            for (Component c : ((Container) cell).getComponents()) {
                if (c instanceof javax.swing.AbstractButton && label.equals(((javax.swing.AbstractButton) c).getText())) {
                    return (javax.swing.AbstractButton) c;
                }
            }
        }
        return null;
    }

    private static Component find(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component deeper = find((Container) c, name);
                if (deeper != null) {
                    return deeper;
                }
            }
        }
        return null;
    }

    /** #1430：每一列的「下載安裝」只會下載那一列自己的外掛 id。 */
    @Test
    public void eachRowDownloadButtonReportsItsOwnId() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> ids = Arrays.asList("demo-widget", "json-sql-formatter", "git-tools", "pdf-tagger",
                    "peer-transfer", "schedule", "taiwan-id");
            List<PluginCatalog.Row> rows = new ArrayList<>();
            for (String id : ids) {
                rows.add(removedRow(id, "外掛 " + id));
            }
            panel.setCatalog(rows, (id, on) -> { });
            List<String> clicked = new ArrayList<>();
            panel.setDownloadHandler(clicked::add);
            for (String id : ids) {
                clicked.clear();
                javax.swing.AbstractButton button = buttonIn(panel, "pluginActions-" + id, "下載安裝");
                assertNotNull(id, button);
                button.doClick();
                assertEquals(Arrays.asList(id), clicked);
            }
        });
    }

    /** #1430：官方外掛移除後標示「官方 · 已移除」。 */
    @Test
    public void removedOfficialRowSaysOfficialAndRemoved() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(Arrays.asList(removedRow("peer-transfer", "好友與傳檔")), (id, on) -> { });
            assertEquals("官方 · 已移除 · v1.0.0", panel.versionTextFor("peer-transfer"));
        });
    }

    /** #1430：需要重啟時「立即重啟」和「檢查更新」、狀態文字在同一列（頁面最上方），不是藏在頁尾。 */
    @Test
    public void relaunchButtonSitsBesideCheckUpdateAndStatusAtTop() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCheckUpdateHandler(() -> { });
            assertFalse(panel.noteRelaunchButton().isVisible());
            panel.setCatalogStatus("已就緒，重新啟動後載入");
            panel.setNoteRelaunchVisible(true);
            assertTrue(panel.noteRelaunchButton().isVisible());
            assertEquals(panel.checkUpdateButton().getParent(), panel.noteRelaunchButton().getParent());
            List<String> order = new ArrayList<>();
            for (Component c : panel.noteRelaunchButton().getParent().getComponents()) {
                if (c == panel.checkUpdateButton()) {
                    order.add("checkUpdate");
                } else if (c instanceof JLabel && ((JLabel) c).getText().contains("重新啟動後載入")) {
                    order.add("status");
                } else if (c == panel.noteRelaunchButton()) {
                    order.add("relaunch");
                }
            }
            assertEquals(Arrays.asList("checkUpdate", "status", "relaunch"), order);
        });
    }

    /** #1430：有勾選框的列和沒有勾選框的列，名稱起點在同一個 x。 */
    @Test
    public void nameColumnStartsAtSameXWithAndWithoutCheckbox() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(Arrays.asList(
                    new PluginCatalog.Row("a", "有勾選框", "說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                            "a.jar", plugin("a", "有勾選框", "說明")),
                    removedRow("b", "沒有勾選框")), (id, on) -> { });
            panel.setSize(700, 400);
            layoutDeep(panel);
            layoutDeep(panel);
            Component withBox = find(panel, "pluginNameLabel-a");
            Component without = find(panel, "pluginNameLabel-b");
            assertNotNull(withBox);
            assertNotNull(without);
            int xa = SwingUtilities.convertPoint(withBox.getParent(), withBox.getX(), 0, panel).x;
            int xb = SwingUtilities.convertPoint(without.getParent(), without.getX(), 0, panel).x;
            assertEquals("名稱 x 要對齊", xa, xb);
        });
    }

    private static PluginSettingsPanel panelWithTwoInstalled() {
        PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        panel.setCatalog(Arrays.asList(
                new PluginCatalog.Row("a", "外掛甲", "說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                        "a.jar", plugin("a", "外掛甲", "說明")),
                new PluginCatalog.Row("b", "外掛乙", "說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                        "b.jar", plugin("b", "外掛乙", "說明"))), (id, on) -> { });
        return panel;
    }

    /** #1512：檢查後有新版的列標「有新版 vX.Y.Z」並出現「更新」，其他列不受影響。 */
    @Test
    public void rowWithNewerVersionShowsLabelAndUpdateButton() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithTwoInstalled();
            assertFalse(panel.updateButtonFor("a").isVisible());
            java.util.Map<String, String> updates = new java.util.LinkedHashMap<>();
            updates.put("a", "1.2.0");
            panel.setPluginUpdates(updates);
            assertTrue(panel.versionTextFor("a").contains("有新版 v1.2.0"));
            assertTrue(panel.updateButtonFor("a").isVisible());
            assertEquals("更新", panel.updateButtonFor("a").getText());
            assertFalse(panel.versionTextFor("b").contains("有新版"));
            assertFalse(panel.updateButtonFor("b").isVisible());
            assertFalse("只有 1 個時不出現全部更新", panel.updateAllButton().isVisible());
        });
    }

    /** #1512：2 個以上有新版才出現「全部更新」；按鈕各自觸發對應的回呼；更新後標示消失。 */
    @Test
    public void updateAllAppearsFromTwoAndHandlersFire() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithTwoInstalled();
            List<String> fired = new ArrayList<>();
            panel.setUpdateHandler(id -> fired.add("one:" + id));
            panel.setUpdateAllHandler(() -> fired.add("all"));
            java.util.Map<String, String> updates = new java.util.LinkedHashMap<>();
            updates.put("a", "1.2.0");
            updates.put("b", "v2.0.0");
            panel.setPluginUpdates(updates);
            assertTrue(panel.updateAllButton().isVisible());
            assertEquals("全部更新", panel.updateAllButton().getText());
            assertTrue(panel.versionTextFor("b").contains("有新版 v2.0.0"));
            panel.updateButtonFor("b").doClick();
            panel.updateAllButton().doClick();
            assertEquals(Arrays.asList("one:b", "all"), fired);
            panel.clearPluginUpdates(Arrays.asList("a", "b"));
            assertFalse(panel.updateAllButton().isVisible());
            assertFalse(panel.updateButtonFor("a").isVisible());
            assertFalse(panel.versionTextFor("a").contains("有新版"));
        });
    }

    /** #1512：重建清單（例如熱載入後）不會漏掉還沒處理的新版標示；進行中按鈕暫停。 */
    @Test
    public void updateMarksSurviveCatalogRebuildAndBusyDisablesButtons() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithTwoInstalled();
            panel.setCheckUpdateHandler(() -> { });
            panel.setPluginUpdates(java.util.Map.of("a", "1.2.0"));
            PluginSettingsPanel rebuilt = panel;
            rebuilt.setCatalog(Arrays.asList(
                    new PluginCatalog.Row("a", "外掛甲", "說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                            "a.jar", plugin("a", "外掛甲", "說明"))), (id, on) -> { });
            assertTrue(rebuilt.updateButtonFor("a").isVisible());
            assertTrue(rebuilt.versionTextFor("a").contains("有新版 v1.2.0"));
            rebuilt.setUpdatesBusy(true);
            assertFalse(rebuilt.updateButtonFor("a").isEnabled());
            assertFalse(rebuilt.checkUpdateButton().isEnabled());
            rebuilt.setUpdatesBusy(false);
            assertTrue(rebuilt.updateButtonFor("a").isEnabled());
            assertEquals("檢查更新", rebuilt.checkUpdateButton().getText());
        });
    }

    private static PluginCatalog.Row installedRow(String id, String name, com.example.plugin.PluginCategory category) {
        return new PluginCatalog.Row(id, name, name + " 說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                "syshelper-plugin-" + id + ".jar", plugin(id, name, name + " 說明"), category);
    }

    private static java.awt.Rectangle boundsIn(Component c, Container root) {
        return SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), root);
    }

    /** #1804 表格表頭「啟用｜外掛｜操作」，且每一列的勾選欄／操作欄跟表頭同 x、同寬（欄線連成直線）。 */
    @Test
    public void tableHeaderLabelsAndColumnsAlignWithRows() throws Exception {
        for (int width : new int[] {300, 420, 700}) {
            SwingUtilities.invokeAndWait(() -> {
                PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
                panel.setCatalog(Arrays.asList(
                        installedRow("a", "外掛甲", com.example.plugin.PluginCategory.TOOLS),
                        installedRow("b", "外掛乙", com.example.plugin.PluginCategory.TOOLS),
                        availableRow("c", "尚未安裝的外掛丙")), (id, on) -> { });
                panel.setPluginUpdates(java.util.Map.of("a", "1.2.0"));
                panel.setSize(width, 600);
                layoutDeep(panel);
                layoutDeep(panel);
                assertEquals("啟用", ((JLabel) find(panel, "pluginHeader-enable")).getText());
                assertEquals("外掛", ((JLabel) find(panel, "pluginHeader-plugin")).getText());
                assertEquals("操作", ((JLabel) find(panel, "pluginHeader-actions")).getText());
                assertTrue(find(panel, "pluginTableHeader").isVisible());
                java.awt.Rectangle enable = boundsIn(find(panel, "pluginHeader-enable"), panel);
                java.awt.Rectangle actions = boundsIn(find(panel, "pluginHeader-actions"), panel);
                java.awt.Rectangle plugin = boundsIn(find(panel, "pluginHeader-plugin"), panel);
                assertTrue("三欄由左到右 w=" + width, enable.x + enable.width <= plugin.x
                        && plugin.x + plugin.width <= actions.x);
                for (String id : Arrays.asList("a", "b", "c")) {
                    java.awt.Rectangle check = boundsIn(panel.checkCellFor(id), panel);
                    java.awt.Rectangle buttons = boundsIn(panel.buttonCellFor(id), panel);
                    assertEquals(id + " 勾選欄 x 跟表頭對齊 w=" + width, enable.x, check.x);
                    assertEquals(id + " 勾選欄寬跟表頭一致 w=" + width, enable.width, check.width);
                    assertEquals(id + " 操作欄 x 跟表頭對齊 w=" + width, actions.x, buttons.x);
                    assertEquals(id + " 操作欄寬跟表頭一致 w=" + width, actions.width, buttons.width);
                    assertTrue("勾選框置中於啟用欄", id.equals("c") || panel.switchFor(id).getParent() == check0(panel, id));
                }
                // 勾選框水平置中於「啟用」欄
                java.awt.Rectangle box = boundsIn(panel.switchFor("a"), panel);
                int boxCenter = box.x + box.width / 2;
                int colCenter = enable.x + enable.width / 2;
                assertTrue("勾選框要在欄中央 w=" + width + " box=" + boxCenter + " col=" + colCenter,
                        Math.abs(boxCenter - colCenter) <= 2);
                // 尚未安裝的列沒有勾選框
                assertEquals(0, panel.checkCellFor("c").getComponentCount());
                // 中間欄不會被擠到負寬
                assertTrue(plugin.width > 40);
            });
        }
    }

    private static Container check0(PluginSettingsPanel panel, String id) {
        return panel.checkCellFor(id);
    }

    /** #1804 取消勾選：狀態行標「已停用」、名稱淡化，跟「重啟後移除」分開；重新勾選就還原。 */
    @Test
    public void uncheckedPluginShowsDisabledStateDistinctFromPendingRemoval() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(Arrays.asList(
                    installedRow("a", "外掛甲", com.example.plugin.PluginCategory.TOOLS),
                    new PluginCatalog.Row("builtin", "內建外掛", "", PluginCatalog.RowKind.ACTIVE, false, "", null, "",
                            plugin("builtin", "內建外掛", "")),
                    availableRow("c", "尚未安裝的外掛丙")), (id, on) -> { });
            java.awt.Color enabledColor = panel.nameLabelFor("a").getForeground();
            assertEquals("官方 v1.0.0 · 100 B · 已安裝", panel.versionTextFor("a"));

            panel.switchFor("a").doClick(); // 使用者取消勾選
            assertEquals("官方 v1.0.0 · 100 B · 已停用", panel.versionTextFor("a"));
            assertFalse(panel.versionTextFor("a").contains("重啟後移除"));
            assertTrue("名稱淡化", !enabledColor.equals(panel.nameLabelFor("a").getForeground()));

            // 內建（沒有 jar 版本）的外掛也要有標示，狀態行跟著出現
            panel.setPluginEnabled("builtin", false);
            assertEquals("已停用", panel.versionTextFor("builtin"));
            assertTrue(panel.statusCellFor("builtin").isVisible());
            panel.setPluginEnabled("builtin", true);
            assertEquals("", panel.versionTextFor("builtin"));
            assertFalse(panel.statusCellFor("builtin").isVisible());

            // 排定移除優先於已停用，兩種標籤不會混在一起
            panel.setRemoveHandler((id, remove) -> true);
            panel.setPendingRemoval(List.of("a"));
            assertTrue(panel.versionTextFor("a").endsWith("重啟後移除"));
            assertFalse(panel.versionTextFor("a").contains("已停用"));
            panel.setPendingRemoval(List.of());

            panel.switchFor("a").doClick(); // 重新勾選
            assertEquals("官方 v1.0.0 · 100 B · 已安裝", panel.versionTextFor("a"));
            assertEquals(enabledColor, panel.nameLabelFor("a").getForeground());
            // 尚未安裝的列沒有勾選框，不會有「已停用」
            assertFalse(panel.versionTextFor("c").contains("已停用"));
        });
    }

    /** #1804 沒有任何外掛（已安裝＋可下載）的分類按鈕自動隱藏；有外掛了就出現；停在空分類時切回「全部」。 */
    @Test
    public void emptyCategoryButtonsAreHiddenAndActiveEmptyCategoryFallsBackToAll() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            com.example.plugin.PluginCategory tools = com.example.plugin.PluginCategory.TOOLS;
            com.example.plugin.PluginCategory social = com.example.plugin.PluginCategory.SOCIAL;
            com.example.plugin.PluginCategory games = com.example.plugin.PluginCategory.GAMES;
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(List.of(installedRow("a", "甲", tools), installedRow("b", "乙", social)), (id, on) -> { });
            assertTrue(panel.isFilterButtonVisible(null));
            assertTrue(panel.isFilterButtonVisible(tools));
            assertTrue(panel.isFilterButtonVisible(social));
            assertFalse("沒有遊戲外掛就不顯示「遊戲」", panel.isFilterButtonVisible(games));

            // 只有「可下載」的官方外掛也算有外掛
            PluginCatalog.Row availableGame = new PluginCatalog.Row("g", "遊戲甲", "遊戲甲", PluginCatalog.RowKind.OFFICIAL_AVAILABLE,
                    true, "v1.0.0", null, "syshelper-plugin-g.jar", null, games);
            panel.setCatalog(List.of(installedRow("a", "甲", tools), availableGame), (id, on) -> { });
            assertTrue(panel.isFilterButtonVisible(games));
            assertFalse("社群已空，隱藏", panel.isFilterButtonVisible(social));

            // 選到遊戲後，遊戲外掛消失 → 自動回到「全部」
            panel.setCategoryFilter(games);
            assertEquals(games, panel.categoryFilter());
            panel.setCatalog(List.of(installedRow("a", "甲", tools), installedRow("b", "乙", social)), (id, on) -> { });
            assertNull(panel.categoryFilter());
            assertTrue(panel.filterButtonFor(null).isSunken());
            assertFalse(panel.isFilterButtonVisible(games));
            assertEquals(List.of("a", "b"), panel.visibleCatalogIds());

            // 仍有外掛的分類維持篩選
            panel.setCategoryFilter(social);
            panel.setCatalog(List.of(installedRow("a", "甲", tools), installedRow("b", "乙", social)), (id, on) -> { });
            assertEquals(social, panel.categoryFilter());
            assertEquals(List.of("b"), panel.visibleCatalogIds());
        });
    }

    private static void layoutDeep(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container) {
                layoutDeep((Container) child);
            }
        }
    }

    /** #1750 統一狀態標籤、「移除」收進「更多」選單；列上改顯示「重啟生效」（B 版）。 */
    @Test
    public void unifiedStatusTagsAndOverflowMenu() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", ""), plugin("quote", "行情", "")),
                    (id, on) -> { });
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0", "quote", "v1.2.0"));
            panel.setRemoveHandler((id, remove) -> true);
            assertTrue(panel.versionTextFor("pdf-tagger").endsWith("已安裝"));
            assertTrue("「更多」可見", panel.moreButtonFor("pdf-tagger").isVisible());
            assertEquals("移除", panel.moreMenuFor("pdf-tagger").getComponent(0) instanceof javax.swing.JMenuItem
                    ? ((javax.swing.JMenuItem) panel.moreMenuFor("pdf-tagger").getComponent(0)).getText() : "");
            ((javax.swing.JMenuItem) panel.moreMenuFor("pdf-tagger").getComponent(0)).doClick();
            assertTrue(panel.isRemovalPending("pdf-tagger"));
            assertTrue(panel.versionTextFor("pdf-tagger").endsWith("重啟後移除"));
            assertEquals("復原", ((javax.swing.JMenuItem) panel.moreMenuFor("pdf-tagger").getComponent(0)).getText());
            java.util.Map<String, String> staged = new java.util.LinkedHashMap<>();
            staged.put("quote", "v1.2.0 → v1.3.0，重啟後套用");
            panel.setPendingRestart(staged, "1 個外掛更新已下載");
            assertTrue(panel.versionTextFor("quote").endsWith("已下載，重啟後生效"));
            // 外掛頁重啟操作 B 版：待重啟的列就地出現「重啟生效」（不再是 #1750 的全部隱藏）
            assertTrue("待移除列顯示重啟生效", panel.rowRelaunchButtonFor("pdf-tagger").isVisible());
            assertTrue("已下載更新列顯示重啟生效", panel.rowRelaunchButtonFor("quote").isVisible());
            assertEquals("重啟生效", panel.rowRelaunchButtonFor("quote").getText());
            for (String id : Arrays.asList("pdf-tagger", "quote")) {
                for (java.awt.Component c : panel.buttonCellFor(id).getComponents()) {
                    assertFalse("列上不放「立即重啟」（那是上方總入口）", c.isVisible() && c instanceof CandyButton
                            && "立即重啟".equals(((CandyButton) c).getText()));
                }
            }
        });
    }

    private static boolean shown(CandyButton b) {
        return b != null && b.isVisible();
    }

    /** B 版：單一外掛下載完更新 → 該列「重啟生效」，上方總「立即重啟」也顯示；按列上按鈕呼叫 onRelaunch。 */
    @Test
    public void singleDownloadedUpdateShowsRowRelaunchAndTopRelaunch() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            List<String> calls = new ArrayList<>();
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", ""), plugin("quote", "行情", "")),
                    (id, on) -> { });
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0", "quote", "v1.2.0"));
            panel.setRelaunchHandler(() -> calls.add("go"));
            panel.setPluginUpdates(java.util.Map.of("pdf-tagger", "1.1.0"));
            assertTrue("有新版時列上是「更新」", shown(panel.updateButtonFor("pdf-tagger")));
            assertFalse(shown(panel.rowRelaunchButtonFor("pdf-tagger")));
            assertFalse(panel.noteRelaunchButton().isVisible());

            // 下載完成：清掉新版標示、標成已下載待重啟（同 controller 的順序）
            panel.clearPluginUpdates(java.util.List.of("pdf-tagger"));
            panel.setPendingRestart(java.util.Map.of("pdf-tagger", "v1.0.0 → v1.1.0，重啟後套用"),
                    "已下載 1 個外掛更新，重新啟動後套用");
            panel.setNoteRelaunchVisible(true);
            assertTrue(shown(panel.rowRelaunchButtonFor("pdf-tagger")));
            assertEquals("重啟生效", panel.rowRelaunchButtonFor("pdf-tagger").getText());
            assertFalse("待重啟時同一列不再顯示「更新」", shown(panel.updateButtonFor("pdf-tagger")));
            assertTrue(panel.versionTextFor("pdf-tagger").endsWith("已下載，重啟後生效"));
            assertFalse("沒動到的列不顯示", shown(panel.rowRelaunchButtonFor("quote")));
            assertTrue("上方總「立即重啟」保留", panel.noteRelaunchButton().isVisible());
            assertEquals("立即重啟", panel.noteRelaunchButton().getText());
            assertTrue("列上按鈕在該列操作欄", panel.buttonCellFor("pdf-tagger").isAncestorOf(
                    panel.rowRelaunchButtonFor("pdf-tagger")));

            panel.rowRelaunchButtonFor("pdf-tagger").doClick();
            assertEquals(java.util.List.of("go"), calls);
            panel.noteRelaunchButton().doClick();
            assertEquals(java.util.List.of("go", "go"), calls);
        });
    }

    /** B 版：「全部更新」下載完 → 每個受影響的列都有「重啟生效」，上方總「立即重啟」顯示。 */
    @Test
    public void updateAllShowsRowRelaunchOnEachAffectedRow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", ""), plugin("quote", "行情", ""),
                    plugin("git-tools", "Git 快捷", "")), (id, on) -> { });
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0", "quote", "v1.2.0", "git-tools", "v2.0.0"));
            panel.setPluginUpdates(java.util.Map.of("pdf-tagger", "1.1.0", "quote", "1.3.0"));
            panel.clearPluginUpdates(java.util.List.of("pdf-tagger", "quote"));
            java.util.Map<String, String> staged = new java.util.LinkedHashMap<>();
            staged.put("pdf-tagger", "v1.0.0 → v1.1.0，重啟後套用");
            staged.put("quote", "v1.2.0 → v1.3.0，重啟後套用");
            panel.setPendingRestart(staged, "已下載 2 個外掛更新，重新啟動後套用");
            panel.setNoteRelaunchVisible(true);
            assertTrue(shown(panel.rowRelaunchButtonFor("pdf-tagger")));
            assertTrue(shown(panel.rowRelaunchButtonFor("quote")));
            assertFalse(shown(panel.rowRelaunchButtonFor("git-tools")));
            assertTrue(panel.noteRelaunchButton().isVisible());
        });
    }

    /** B 版：排定移除 → 該列「重啟生效」；復原後若沒有其他待重啟項目就收起；同列仍有已下載更新則保留。 */
    @Test
    public void pendingRemovalRowRelaunchAndUndo() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setPlugins(Arrays.asList(plugin("pdf-tagger", "PDF 標籤", ""), plugin("quote", "行情", "")),
                    (id, on) -> { });
            panel.setExternalVersions(java.util.Map.of("pdf-tagger", "v1.0.0", "quote", "v1.2.0"));
            panel.setRemoveHandler((id, remove) -> true);
            assertFalse(shown(panel.rowRelaunchButtonFor("pdf-tagger")));

            panel.removeButtonFor("pdf-tagger").doClick();
            assertTrue(panel.isRemovalPending("pdf-tagger"));
            assertTrue(panel.versionTextFor("pdf-tagger").endsWith("重啟後移除"));
            assertTrue(shown(panel.rowRelaunchButtonFor("pdf-tagger")));
            assertFalse(shown(panel.rowRelaunchButtonFor("quote")));

            panel.removeButtonFor("pdf-tagger").doClick();
            assertFalse(panel.isRemovalPending("pdf-tagger"));
            assertFalse("復原後該列沒有待重啟 → 收起", shown(panel.rowRelaunchButtonFor("pdf-tagger")));

            // 同列已下載更新又排定移除：復原移除後仍保留「重啟生效」
            panel.setPendingRestart(java.util.Map.of("quote", "v1.2.0 → v1.3.0，重啟後套用"), "已下載 1 個外掛更新");
            panel.removeButtonFor("quote").doClick();
            assertTrue(shown(panel.rowRelaunchButtonFor("quote")));
            panel.removeButtonFor("quote").doClick();
            assertFalse(panel.isRemovalPending("quote"));
            assertTrue("同列仍有已下載更新 → 保留重啟生效", shown(panel.rowRelaunchButtonFor("quote")));

            // 待重啟的列後來又檢查到新版：只顯示「重啟生效」，不和「更新」並排
            panel.setPluginUpdates(java.util.Map.of("quote", "1.4.0"));
            assertTrue(shown(panel.rowRelaunchButtonFor("quote")));
            assertFalse(shown(panel.updateButtonFor("quote")));
        });
    }
}
