package com.example.ui;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JFileChooser;
import javax.swing.JTable;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.metal.MetalLookAndFeel;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 選檔面板「詳細資料」表頭：外觀（macOS Aqua）沒有 FileChooser.* 字串時，
 * 換資料夾後表頭會重新讀 UIManager，不能變回 FileChooser.fileNameHeaderText 這類原始 key。
 */
public class FileChooserHeaderAfterNavigationTest {

    private LookAndFeel savedLaf;
    private Path dirA;
    private Path dirB;

    @Before
    public void setUp() throws Exception {
        savedLaf = UIManager.getLookAndFeel();
        dirA = Files.createTempDirectory("fc-header-a");
        dirB = Files.createDirectory(dirA.resolve("sub"));
        Files.writeString(dirA.resolve("a.txt"), "a");
        Files.writeString(dirB.resolve("b.txt"), "b");
    }

    @After
    public void tearDown() throws Exception {
        if (savedLaf != null) {
            UIManager.setLookAndFeel(savedLaf);
        }
        Files.deleteIfExists(dirB.resolve("b.txt"));
        Files.deleteIfExists(dirA.resolve("a.txt"));
        Files.deleteIfExists(dirB);
        Files.deleteIfExists(dirA);
    }

    /** 拿掉 Swing 的翻譯資源，模擬 macOS Aqua 缺少 FileChooser.* 字串。 */
    static void dropSwingResourceBundles() {
        UIDefaults laf = UIManager.getLookAndFeelDefaults();
        laf.removeResourceBundle("com.sun.swing.internal.plaf.basic.resources.basic");
        laf.removeResourceBundle("com.sun.swing.internal.plaf.metal.resources.metal");
        for (String[] pair : UiFonts.fileChooserTexts()) {
            laf.remove(pair[0]);
            UIManager.getDefaults().remove(pair[0]);
        }
    }

    @Test
    public void metalKeepsItsOwnLocalizedHeadersAndIsNotOverwritten() throws Exception {
        UIManager.setLookAndFeel(new MetalLookAndFeel());
        Object before = UIManager.get("FileChooser.fileNameHeaderText");
        assertNotNull(before);
        UiFonts.installMissingFileChooserTexts();
        assertEquals(before, UIManager.get("FileChooser.fileNameHeaderText"));
        JFileChooser chooser = createAndNavigate();
        List<String> headers = headers(chooser);
        assertFalse(headers.toString(), headers.isEmpty());
        for (String h : headers) {
            assertFalse("表頭不應是原始 key：" + h, h.startsWith("FileChooser."));
        }
    }

    @Test
    public void missingLookAndFeelTextsStayChineseAfterChangingDirectory() throws Exception {
        UIManager.setLookAndFeel(new MetalLookAndFeel());
        dropSwingResourceBundles();
        assertEquals("模擬失敗：應該缺字串", null, UIManager.get("FileChooser.fileNameHeaderText"));
        JFileChooser chooser = createAndNavigate();
        List<String> headers = headers(chooser);
        assertFalse("應該有詳細資料表頭", headers.isEmpty());
        for (String h : headers) {
            assertFalse("表頭不應是原始 key：" + h, h.startsWith("FileChooser."));
        }
        assertTrue(headers.toString(), headers.contains("名稱"));
        assertTrue(headers.toString(), headers.contains("大小"));
        assertTrue(headers.toString(), headers.contains("修改日期"));
        // 外掛若直接 new JFileChooser，也靠永久補上的字串。
        assertEquals("名稱", UIManager.get("FileChooser.fileNameHeaderText"));
        assertEquals("檢視", UIManager.get("FileChooser.viewMenuLabelText"));
    }

    private JFileChooser createAndNavigate() throws Exception {
        JFileChooser[] holder = new JFileChooser[1];
        SwingUtilities.invokeAndWait(() -> {
            JFileChooser chooser = UiFonts.fileChooser();
            chooser.setCurrentDirectory(dirA.toFile());
            holder[0] = chooser;
        });
        JFileChooser chooser = holder[0];
        waitForListing();
        SwingUtilities.invokeAndWait(() -> {
            Action list = chooser.getActionMap().get("viewTypeList");
            if (list != null) {
                list.actionPerformed(new ActionEvent(chooser, ActionEvent.ACTION_PERFORMED, "viewTypeList"));
            }
            Action details = chooser.getActionMap().get("viewTypeDetails");
            assertNotNull(details);
            details.actionPerformed(new ActionEvent(chooser, ActionEvent.ACTION_PERFORMED, "viewTypeDetails"));
            chooser.setCurrentDirectory(dirB.toFile());
        });
        waitForListing();
        SwingUtilities.invokeAndWait(() -> chooser.setCurrentDirectory(dirA.toFile()));
        waitForListing();
        return chooser;
    }

    private static void waitForListing() throws Exception {
        for (int i = 0; i < 20; i++) {
            Thread.sleep(100);
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private static List<String> headers(JFileChooser chooser) throws Exception {
        List<String> headers = new ArrayList<>();
        SwingUtilities.invokeAndWait(() -> {
            for (Component c : flatten(chooser)) {
                if (c instanceof JTable) {
                    JTable table = (JTable) c;
                    for (int i = 0; i < table.getColumnCount(); i++) {
                        headers.add(String.valueOf(table.getColumnModel().getColumn(i).getHeaderValue()));
                    }
                }
            }
        });
        return headers;
    }

    private static List<Component> flatten(Component root) {
        List<Component> list = new ArrayList<>();
        list.add(root);
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                list.addAll(flatten(child));
            }
        }
        return list;
    }
}
