package com.example.plugin.pdftagger;

import com.example.plugin.pdftagger.PdfTaggerPlugin;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PdfTaggerPanelTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void openNeedsFolderAndStartsLoopbackServer() throws Exception {
        List<URI> opened = new ArrayList<>();
        AtomicReference<String> remembered = new AtomicReference<>("");
        PdfTaggerPanel panel = new PdfTaggerPanel(opened::add, s -> { }, remembered::get, remembered::set);
        assertEquals(PdfTaggerPanel.NO_FOLDER, panel.folderText());
        assertFalse(panel.openEnabled());
        assertFalse(panel.stopEnabled());

        Path folder = tmp.newFolder("pdfs").toPath();
        panel.setFolder(folder, true);
        assertEquals(folder.toAbsolutePath().normalize().toString(), remembered.get());
        assertTrue(panel.openEnabled());

        panel.openEditor();
        assertEquals(1, opened.size());
        assertTrue(opened.get(0).toString().startsWith("http://127.0.0.1:"));
        assertTrue(panel.statusText().contains("只限這台電腦"));
        assertTrue(panel.stopEnabled());

        panel.openEditor();
        assertEquals("reuses the same server", opened.get(0).getPort(), opened.get(1).getPort());

        panel.stopServer();
        assertNull(panel.server());
        assertEquals(PdfTaggerPanel.IDLE, panel.statusText());
    }

    @Test
    public void restoresRememberedFolderAndStopsWhenFolderChanges() throws Exception {
        Path a = tmp.newFolder("a").toPath();
        Path b = tmp.newFolder("b").toPath();
        PdfTaggerPanel panel = new PdfTaggerPanel(u -> { }, s -> { }, () -> a.toString(), s -> { });
        assertEquals(a.toAbsolutePath().normalize().toString(), panel.folderText());
        panel.openEditor();
        assertTrue(panel.server() != null);
        panel.setFolder(b, false);
        assertNull(panel.server());
    }

    @Test
    public void pluginMetadata() {
        PdfTaggerPlugin plugin = new PdfTaggerPlugin();
        assertEquals("pdf-tagger", plugin.id());
        assertEquals("PDF 標籤", plugin.displayName());
        assertFalse(plugin.essential());
        plugin.onStop();
    }
}
