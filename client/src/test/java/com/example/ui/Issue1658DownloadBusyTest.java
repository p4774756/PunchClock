package com.example.ui;

import com.example.plugin.PluginCatalog;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1658 「下載安裝」按下去要立刻停用並顯示「下載中…」，失敗還原、成功後不殘留，重建清單時保留忙碌狀態。 */
public class Issue1658DownloadBusyTest {

    private static PluginCatalog.Row availableRow(String id) {
        return new PluginCatalog.Row(id, id, id, PluginCatalog.RowKind.OFFICIAL_AVAILABLE, true, "v1.0.0", null,
                "syshelper-plugin-" + id + ".jar", null);
    }

    private static PluginSettingsPanel panel(List<String> clicked, String... ids) {
        PluginSettingsPanel panel = new PluginSettingsPanel(UiFonts.chinesePlain(13), UiFonts.chineseBold(13));
        panel.setDownloadHandler(clicked::add);
        List<PluginCatalog.Row> rows = new ArrayList<>();
        for (String id : ids) {
            rows.add(availableRow(id));
        }
        panel.setCatalog(rows, (id, on) -> { });
        return panel;
    }

    @Test
    public void clickImmediatelyDisablesAndShowsDownloading() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<String> clicked = new ArrayList<>();
            PluginSettingsPanel panel = panel(clicked, "a", "b");
            CandyButton a = panel.downloadButtonFor("a");
            CandyButton b = panel.downloadButtonFor("b");
            assertNotNull(a);
            assertEquals("下載安裝", a.getText());
            assertTrue(a.isEnabled());

            a.doClick();
            assertEquals("按下當下就要改成下載中", "下載中…", a.getText());
            assertFalse("下載中要停用，防連點", a.isEnabled());
            assertTrue(panel.isDownloadBusy("a"));
            assertEquals(List.of("a"), clicked);
            // 其他列不受影響
            assertEquals("下載安裝", b.getText());
            assertTrue(b.isEnabled());

            // 停用的按鈕連按不會再送一次
            a.doClick();
            assertEquals(List.of("a"), clicked);
        });
    }

    @Test
    public void failureRestoresButtonSoItCanBePressedAgain() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<String> clicked = new ArrayList<>();
            PluginSettingsPanel panel = panel(clicked, "a", "b");
            CandyButton a = panel.downloadButtonFor("a");
            a.doClick();
            panel.setDownloadBusy("a", null);
            assertEquals("下載安裝", a.getText());
            assertTrue(a.isEnabled());
            assertFalse(panel.isDownloadBusy("a"));
            a.doClick();
            assertEquals(List.of("a", "a"), clicked);
        });
    }

    @Test
    public void installingLabelAndBusyStateSurviveCatalogRebuild() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            List<String> clicked = new ArrayList<>();
            PluginSettingsPanel panel = panel(clicked, "a", "b");
            panel.downloadButtonFor("a").doClick();
            panel.setDownloadBusy("a", PluginSettingsPanel.INSTALLING_LABEL);
            assertEquals("安裝中…", panel.downloadButtonFor("a").getText());

            // 背景重掃後重建清單：新的按鈕仍然是停用的「安裝中…」
            panel.setCatalog(List.of(availableRow("a"), availableRow("b")), (id, on) -> { });
            CandyButton rebuilt = panel.downloadButtonFor("a");
            assertEquals("安裝中…", rebuilt.getText());
            assertFalse(rebuilt.isEnabled());
            assertTrue(panel.downloadButtonFor("b").isEnabled());
        });
    }

    @Test
    public void busyClearsWhenRowIsNoLongerADownloadRow() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(new ArrayList<>(), "a", "b");
            panel.downloadButtonFor("a").doClick();
            // 裝好了：清單裡沒有 a 的下載列
            panel.setCatalog(List.of(availableRow("b")), (id, on) -> { });
            assertFalse(panel.isDownloadBusy("a"));
            assertNull(panel.downloadButtonFor("a"));
            assertEquals("下載安裝", panel.downloadButtonFor("b").getText());
        });
    }

    @Test
    public void installAllIsDisabledOnlyWhenEveryAvailablePluginIsAlreadyDownloading() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            PluginSettingsPanel panel = panel(new ArrayList<>(), "a", "b");
            assertTrue(panel.installAllButton().isEnabled());
            panel.downloadButtonFor("a").doClick();
            assertTrue("還有 b 沒下載，仍可按全部安裝", panel.installAllButton().isEnabled());
            panel.downloadButtonFor("b").doClick();
            assertFalse("全部都在下載中就停用", panel.installAllButton().isEnabled());
            panel.setDownloadBusy("a", null);
            assertTrue(panel.installAllButton().isEnabled());
        });
    }
}
