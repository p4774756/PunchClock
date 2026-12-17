package com.example.plugin.pdftagger;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JFileChooser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1934 「開資料夾」選擇視窗要走共用的 UiFonts.fileChooser()／showOpenDialog()，避免深色主題下白底白字。 */
public class PdfTaggerFolderChooserTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Path mainSources() {
        Path p = Paths.get("src/main/java/com/example/plugin/pdftagger");
        if (!Files.isDirectory(p)) {
            p = Paths.get("plugins/pdf-tagger").resolve(p);
        }
        assertTrue("找不到外掛原始碼：" + p.toAbsolutePath(), Files.isDirectory(p));
        return p;
    }

    @Test
    public void chooserUsesSharedUiFontsHelpers() throws IOException {
        String src = Files.readString(mainSources().resolve("PdfTaggerPanel.java"), StandardCharsets.UTF_8);
        assertTrue(src.contains("UiFonts.fileChooser()"));
        assertTrue(src.contains("UiFonts.showOpenDialog(chooser, this)"));
        assertFalse("不應直接 new JFileChooser", src.contains("new JFileChooser"));
        assertFalse("不應直接呼叫 chooser.showOpenDialog", src.contains("chooser.showOpenDialog"));
    }

    @Test
    public void pluginHasNoDirectFileChooserOrOptionPane() throws IOException {
        try (Stream<Path> files = Files.walk(mainSources())) {
            for (Path f : (Iterable<Path>) files.filter(x -> x.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(f, StandardCharsets.UTF_8);
                assertFalse(f + " 直接 new JFileChooser", src.contains("new JFileChooser"));
                assertFalse(f + " 直接使用 JOptionPane", src.contains("JOptionPane"));
            }
        }
    }

    @Test
    public void chooserKeepsDirectoriesOnlyAndTitle() {
        PdfTaggerPanel panel = new PdfTaggerPanel(u -> { }, s -> { }, () -> "", s -> { });
        JFileChooser chooser = panel.createFolderChooser();
        assertEquals(JFileChooser.DIRECTORIES_ONLY, chooser.getFileSelectionMode());
        assertEquals("選擇放 PDF 的資料夾", chooser.getDialogTitle());
    }

    @Test
    public void chooserStartsInPreviouslyChosenFolder() throws Exception {
        Path folder = tmp.newFolder("pdfs").toPath().toAbsolutePath().normalize();
        PdfTaggerPanel panel = new PdfTaggerPanel(u -> { }, s -> { }, () -> "", s -> { });
        panel.setFolder(folder, false);
        JFileChooser chooser = panel.createFolderChooser();
        assertEquals(folder.toFile().getCanonicalFile(), chooser.getCurrentDirectory().getCanonicalFile());
        assertEquals(JFileChooser.DIRECTORIES_ONLY, chooser.getFileSelectionMode());
    }
}
