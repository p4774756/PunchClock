package com.example.ui.hud;

import com.example.plugin.PluginTabs;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 外掛熱載入後重排主分頁（applyPluginTabLayout）會把分頁重新包進新的捲動窗格，捲動位置不能被重置到最上面。 */
public class PluginTabLayoutScrollKeepTest {

    private static JPanel tall(String text) {
        JPanel p = new JPanel(new java.awt.GridLayout(0, 1));
        for (int i = 0; i < 40; i++) {
            p.add(new JLabel(text + i));
        }
        p.setPreferredSize(new Dimension(300, 1200));
        return p;
    }

    private static PluginTabs tabs(JPanel settings, JPanel log) {
        return PluginTabs.of(List.of(
                new PluginTabs.Entry(PluginTabs.SETTINGS_ID, "設定", "", 10, false, settings),
                new PluginTabs.Entry(PluginTabs.LOG_ID, "日誌", "", 20, false, log)));
    }

    @Test
    public void relayoutKeepsSettingsScrollPosition() throws Exception {
        JPanel settings = tall("設定項目 ");
        JPanel log = tall("日誌 ");
        PluginTabs layout = tabs(settings, log);
        JTabbedPane tabs = new JTabbedPane();
        layout.installInto(tabs);
        int[] before = new int[1];
        SwingUtilities.invokeAndWait(() -> {
            AnimeShell shell = new AnimeShell(null, tabs);
            shell.setSize(ShellDimensions.DEFAULT_WIDTH, ShellDimensions.DEFAULT_HEIGHT);
            shell.doLayout();
            int index = layout.indexOf(PluginTabs.SETTINGS_ID);
            tabs.setSelectedIndex(index);
            JScrollPane scroll = (JScrollPane) tabs.getComponentAt(index);
            scroll.setSize(380, 300);
            scroll.doLayout();
            scroll.getViewport().doLayout();
            scroll.getVerticalScrollBar().setValue(420);
            before[0] = scroll.getVerticalScrollBar().getValue();
            assertTrue("before=" + before[0], before[0] > 100);
            // 熱載入外掛後 App 會用同一份分頁清單（或多一個外掛分頁）整個重排
            shell.applyPluginTabLayout(tabs(settings, log), null, Set.of(), PluginTabs.SETTINGS_ID);
        });
        for (int i = 0; i < 6; i++) {
            SwingUtilities.invokeAndWait(() -> { });
        }
        SwingUtilities.invokeAndWait(() -> {
            int index = layout.indexOf(PluginTabs.SETTINGS_ID);
            JScrollPane scroll = (JScrollPane) tabs.getComponentAt(index);
            assertEquals("重排分頁後捲動位置要保留", before[0], scroll.getVerticalScrollBar().getValue());
        });
    }
}
