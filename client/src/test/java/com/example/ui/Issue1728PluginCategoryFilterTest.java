package com.example.ui;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginCategory;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1728 「設定 → 外掛」分類篩選列：全部｜工具｜社群｜遊戲。 */
public class Issue1728PluginCategoryFilterTest {

    private static PluginCatalog.Row row(String id, String name, PluginCategory category) {
        SysHelperPlugin plugin = Issue1368SettingsShotsTest.plugin(id, name, name + " 說明");
        return new PluginCatalog.Row(id, name, name + " 說明", PluginCatalog.RowKind.ACTIVE, true, "v1.0.0", 100L,
                "syshelper-plugin-" + id + ".jar", plugin, category);
    }

    private static PluginSettingsPanel panel() throws Exception {
        PluginSettingsPanel[] holder = new PluginSettingsPanel[1];
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel p = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            p.setCatalog(List.of(
                    row("quote", "行情", PluginCategory.TOOLS),
                    row("bbs", "BBS 終端機", PluginCategory.SOCIAL),
                    row("pdf-tagger", "PDF 標籤", PluginCategory.TOOLS),
                    row("demo-game", "示範遊戲", PluginCategory.GAMES)), (id, on) -> { });
            p.setSize(640, 700);
            layoutAll(p);
            holder[0] = p;
        });
        return holder[0];
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component k : c.getComponents()) {
            if (k instanceof Container) {
                layoutAll((Container) k);
            }
        }
    }

    private static void labelsOf(Component c, List<String> out) {
        if (c instanceof javax.swing.AbstractButton) {
            out.add(((javax.swing.AbstractButton) c).getText());
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                labelsOf(k, out);
            }
        }
    }

    @Test
    public void filterBarHasAllToolsSocialGamesAndStartsOnAll() throws Exception {
        PluginSettingsPanel p = panel();
        assertNull(p.categoryFilter());
        assertEquals("全部", p.filterButtonFor(null).getText());
        assertEquals("工具", p.filterButtonFor(PluginCategory.TOOLS).getText());
        assertEquals("社群", p.filterButtonFor(PluginCategory.SOCIAL).getText());
        assertEquals("遊戲", p.filterButtonFor(PluginCategory.GAMES).getText());
        assertTrue("預設選中「全部」", p.filterButtonFor(null).isSunken());
        assertFalse(p.filterButtonFor(PluginCategory.GAMES).isSunken());
        assertEquals(List.of("quote", "bbs", "pdf-tagger", "demo-game"), p.visibleCatalogIds());
    }

    @Test
    public void clickingFilterShowsOnlyThatCategoryAndAllRestoresEverything() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            p.filterButtonFor(PluginCategory.TOOLS).doClick();
            assertEquals(PluginCategory.TOOLS, p.categoryFilter());
            assertEquals(List.of("quote", "pdf-tagger"), p.visibleCatalogIds());
            assertTrue(p.filterButtonFor(PluginCategory.TOOLS).isSunken());
            assertFalse(p.filterButtonFor(null).isSunken());

            p.filterButtonFor(PluginCategory.SOCIAL).doClick();
            assertEquals(List.of("bbs"), p.visibleCatalogIds());
            p.filterButtonFor(PluginCategory.GAMES).doClick();
            assertEquals(List.of("demo-game"), p.visibleCatalogIds());

            p.filterButtonFor(null).doClick();
            assertNull(p.categoryFilter());
            assertEquals(List.of("quote", "bbs", "pdf-tagger", "demo-game"), p.visibleCatalogIds());
        });
    }

    @Test
    public void filteringKeepsRowControlsAndStateIntact() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            p.filterButtonFor(PluginCategory.GAMES).doClick();
            // 被收合的外掛仍可查到開關，狀態不受影響
            assertNotNull(p.switchFor("quote"));
            assertNotNull(p.switchFor("bbs"));
            p.setPluginEnabled("quote", false);
            assertFalse(p.switchFor("quote").isSelected());
            p.filterButtonFor(null).doClick();
            assertFalse("切回全部後狀態還在", p.switchFor("quote").isSelected());
            assertEquals(PluginCategory.TOOLS, p.categoryOf("quote"));
            assertEquals(PluginCategory.SOCIAL, p.categoryOf("bbs"));
        });
    }

    @Test
    public void filterSurvivesRebuildAndEmptyCategoryShowsNote() throws Exception {
        PluginSettingsPanel p = panel();
        SwingUtilities.invokeAndWait(() -> {
            p.setCategoryFilter(PluginCategory.SOCIAL);
            // 背景重掃後重建清單：沿用目前的篩選
            p.setCatalog(List.of(row("quote", "行情", PluginCategory.TOOLS),
                    row("bbs", "BBS 終端機", PluginCategory.SOCIAL)), (id, on) -> { });
            assertEquals(PluginCategory.SOCIAL, p.categoryFilter());
            assertEquals(List.of("bbs"), p.visibleCatalogIds());

            p.setCategoryFilter(PluginCategory.GAMES);
            assertEquals(List.of(), p.visibleCatalogIds());
            assertTrue(findByName(p, "pluginFilterEmpty").isVisible());
            p.setCategoryFilter(null);
            assertFalse(findByName(p, "pluginFilterEmpty").isVisible());
        });
    }

    @Test
    public void rowsWithoutExplicitCategoryUseIdDefaultAndFilterBarHiddenWhenNothingListed() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel p = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            assertFalse("沒有任何外掛時不顯示篩選列", findByName(p, "pluginCategoryFilter").isVisible());
            // 舊程式碼用 9 參數建構 Row（沒有分類）：依已知外掛 id 預設
            SysHelperPlugin friend = Issue1368SettingsShotsTest.plugin("peer-transfer", "好友與傳檔", "x");
            SysHelperPlugin other = Issue1368SettingsShotsTest.plugin("custom-widget", "自製", "x");
            p.setCatalog(List.of(
                    new PluginCatalog.Row("peer-transfer", "好友與傳檔", "x", PluginCatalog.RowKind.ACTIVE, true, "", null,
                            "", friend),
                    new PluginCatalog.Row("custom-widget", "自製", "x", PluginCatalog.RowKind.ACTIVE, false, "", null,
                            "", other)), (id, on) -> { });
            assertTrue(findByName(p, "pluginCategoryFilter").isVisible());
            p.setCategoryFilter(PluginCategory.SOCIAL);
            assertEquals(List.of("peer-transfer"), p.visibleCatalogIds());
            p.setCategoryFilter(PluginCategory.TOOLS);
            assertEquals(List.of("custom-widget"), p.visibleCatalogIds());
            List<String> buttons = new ArrayList<>();
            labelsOf(findByName(p, "pluginCategoryFilter"), buttons);
            buttons.removeIf(String::isEmpty); // 狀態下拉的箭頭鈕沒有文字
            assertEquals(List.of("全部", "工具", "社群", "遊戲"), buttons);
        });
    }

    private static Component findByName(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component deep = findByName((Container) c, name);
                if (deep != null) {
                    return deep;
                }
            }
        }
        return null;
    }
}
