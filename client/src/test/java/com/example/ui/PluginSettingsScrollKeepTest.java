package com.example.ui;

import com.example.plugin.PluginCatalog;
import org.junit.Test;

import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 下載安裝／更新／移除外掛後重整清單，外層捲動位置要留在原地，不能跳回最上面。 */
public class PluginSettingsScrollKeepTest {

    private static List<PluginCatalog.Row> rows(int n, boolean installedFirst) {
        List<PluginCatalog.Row> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String id = "p" + i;
            rows.add(new PluginCatalog.Row(id, "外掛 " + i, "說明 " + i, PluginCatalog.RowKind.OFFICIAL_AVAILABLE,
                    true, "v1.0.0", null, "syshelper-plugin-" + id + ".jar", null));
        }
        return rows;
    }

    private static void flushEdt() throws Exception {
        // 連續排幾輪 invokeLater，等重建後多輪還原都跑完
        for (int i = 0; i < 6; i++) {
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private JScrollPane[] holder = new JScrollPane[1];
    private PluginSettingsPanel[] panelHolder = new PluginSettingsPanel[1];

    private void build(int w, int h) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
            panel.setCatalog(rows(14, false), (id, on) -> { });
            JScrollPane scroll = CompactShellPanels.wrap(panel, true);
            scroll.setSize(w, h);
            scroll.addNotify();
            settle(scroll);
            holder[0] = scroll;
            panelHolder[0] = panel;
        });
    }

    private static void settle(java.awt.Container c) {
        for (int i = 0; i < 3; i++) {
            c.doLayout();
            for (java.awt.Component k : c.getComponents()) {
                if (k instanceof java.awt.Container) {
                    settle((java.awt.Container) k);
                }
            }
            c.validate();
        }
    }

    @Test
    public void catalogRebuildKeepsScrollPosition() throws Exception {
        build(380, 300);
        int[] before = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            JScrollPane scroll = holder[0];
            int max = scroll.getVerticalScrollBar().getMaximum() - scroll.getVerticalScrollBar().getVisibleAmount();
            assertTrue("max=" + max, max > 200);
            scroll.getVerticalScrollBar().setValue(max / 2);
            before[0] = scroll.getVerticalScrollBar().getValue();
            assertTrue(before[0] > 100);
            panelHolder[0].setCatalog(rows(14, true), (id, on) -> { });
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() ->
                assertEquals("重整清單後捲動位置要保留", before[0], holder[0].getVerticalScrollBar().getValue()));
    }

    @Test
    public void backToBackRebuildsDoNotLoseTheScrollPosition() throws Exception {
        build(380, 300);
        int[] before = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            JScrollPane scroll = holder[0];
            int max = scroll.getVerticalScrollBar().getMaximum() - scroll.getVerticalScrollBar().getVisibleAmount();
            scroll.getVerticalScrollBar().setValue(max / 2);
            before[0] = scroll.getVerticalScrollBar().getValue();
            panelHolder[0].setCatalog(rows(14, true), (id, on) -> { });
            // 版面還沒排好、捲軸被暫時夾回最上面時又重建一次（安裝中 → 載入完成 → 背景重掃）
            scroll.getVerticalScrollBar().setValue(0);
            panelHolder[0].setCatalog(rows(14, true), (id, on) -> { });
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() ->
                assertEquals("連續重建後捲動位置要保留", before[0], holder[0].getVerticalScrollBar().getValue()));
    }

    @Test
    public void listAtTopStaysAtTop() throws Exception {
        build(380, 300);
        SwingUtilities.invokeAndWait(() -> panelHolder[0].setCatalog(rows(14, true), (id, on) -> { }));
        flushEdt();
        SwingUtilities.invokeAndWait(() -> assertEquals(0, holder[0].getVerticalScrollBar().getValue()));
    }
}
