package com.example.ui;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import org.junit.Test;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 外掛管理：有新版的外掛，「vX.Y.Z 更新內容」預設收合，點切換列才展開／再點收合。 */
public class PluginUpdateNotesCollapseTest {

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

    private static Component find(Container root, String name) {
        for (Component c : root.getComponents()) {
            if (name.equals(c.getName())) {
                return c;
            }
            if (c instanceof Container) {
                Component hit = find((Container) c, name);
                if (hit != null) {
                    return hit;
                }
            }
        }
        return null;
    }

    private static PluginSettingsPanel panelWithUpdates() {
        PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        panel.setPlugins(Arrays.asList(
                plugin("git-tools", "Git 快捷與 Patch", "Git 常用操作"),
                plugin("pdf-tagger", "PDF 標籤", "PDF 表單欄位標籤"),
                plugin("quote", "行情", "股票行情")), (id, on) -> { });
        panel.setSize(520, 700);
        panel.setPluginUpdates(Map.of("git-tools", "1.1.2", "pdf-tagger", "1.3.0"),
                Map.of("git-tools", "- 遊戲進行中新增快捷鍵\n- 鍵盤焦點在遊戲畫面時快捷鍵一樣有效\n- 按鈕加上快捷鍵提示"));
        panel.doLayout();
        return panel;
    }

    @Test
    public void notesAreCollapsedByDefaultAndToggleOnClick() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithUpdates();
            assertEquals("v1.1.2 更新內容", panel.updateNotesToggleTextFor("git-tools"));
            assertFalse("預設收合", panel.updateNotesExpandedFor("git-tools"));
            assertEquals("", panel.updateNoteTextFor("git-tools"));
            Component row = find(panel, "pluginRow-git-tools");
            int collapsed = row.getPreferredSize().height;

            panel.clickUpdateNotesToggle("git-tools");
            panel.doLayout();
            assertTrue("點一下展開", panel.updateNotesExpandedFor("git-tools"));
            assertTrue(panel.updateNoteTextFor("git-tools").contains("新增快捷鍵"));
            assertEquals("v1.1.2 更新內容", panel.updateNotesToggleTextFor("git-tools"));
            int expanded = row.getPreferredSize().height;
            Container tx0 = find(panel, "pluginUpdateNotesBlock-git-tools").getParent();
            tx0.invalidate(); tx0.getParent().invalidate();
            assertTrue("展開後列變高 " + collapsed + " -> " + expanded, expanded > collapsed);

            panel.clickUpdateNotesToggle("git-tools");
            panel.doLayout();
            assertFalse("再點一下收合", panel.updateNotesExpandedFor("git-tools"));
            assertEquals("", panel.updateNoteTextFor("git-tools"));
            assertEquals(collapsed, row.getPreferredSize().height);
        });
    }

    @Test
    public void rowsWithoutNotesHaveNoToggle() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithUpdates();
            // 有新版但沒有說明
            assertEquals("", panel.updateNotesToggleTextFor("pdf-tagger"));
            assertFalse(find(panel, "pluginUpdateNotesToggle-pdf-tagger").isVisible());
            // 沒有新版
            assertEquals("", panel.updateNotesToggleTextFor("quote"));
            assertFalse(find(panel, "pluginUpdateNotesToggle-quote").isVisible());
        });
    }

    @Test
    public void expandedStateSurvivesRebuildAndResetsWhenUpdated() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panelWithUpdates();
            panel.clickUpdateNotesToggle("git-tools");
            assertTrue(panel.updateNotesExpandedFor("git-tools"));
            List<SysHelperPlugin> plugins = Arrays.asList(
                    plugin("git-tools", "Git 快捷與 Patch", "Git 常用操作"),
                    plugin("pdf-tagger", "PDF 標籤", "PDF 表單欄位標籤"));
            panel.setPlugins(plugins, (id, on) -> { });
            assertTrue("清單重建後保留展開", panel.updateNotesExpandedFor("git-tools"));

            panel.clearPluginUpdates(List.of("git-tools"));
            assertEquals("", panel.updateNotesToggleTextFor("git-tools"));
            panel.setPluginUpdates(Map.of("git-tools", "1.1.3"), Map.of("git-tools", "- 下一個新版"));
            assertFalse("更新完成後再有新版，回到預設收合", panel.updateNotesExpandedFor("git-tools"));
            assertEquals("v1.1.3 更新內容", panel.updateNotesToggleTextFor("git-tools"));
        });
    }
}
