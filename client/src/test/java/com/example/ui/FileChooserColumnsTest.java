package com.example.ui;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.Action;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 選檔面板「詳細資料」欄寬填滿與記住欄寬／視窗大小。headless 執行。
 */
public class FileChooserColumnsTest {

    static final class MemoryStore implements FileChooserColumns.Store {
        final Map<String, String> map = new HashMap<>();

        @Override
        public String get(String key) {
            return map.get(key);
        }

        @Override
        public void put(String key, String value) {
            map.put(key, value);
        }
    }

    private MemoryStore store;
    private Path dirA;
    private Path dirB;

    @Before
    public void setUp() throws Exception {
        store = new MemoryStore();
        FileChooserColumns.setStoreForTest(store);
        dirA = Files.createTempDirectory("fc-cols-a");
        dirB = Files.createDirectory(dirA.resolve("sub"));
        Files.writeString(dirA.resolve("a-long-file-name.txt"), "a");
        Files.writeString(dirB.resolve("b.txt"), "b");
    }

    @After
    public void tearDown() throws Exception {
        FileChooserColumns.setStoreForTest(null);
        try (Stream<Path> walk = Files.walk(dirA)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static void flushEdt() throws Exception {
        for (int i = 0; i < 4; i++) {
            SwingUtilities.invokeAndWait(() -> { });
        }
    }

    private static void layoutTree(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container) {
                layoutTree((Container) child);
            }
        }
    }

    private static JTable detailsTable(JFileChooser chooser) {
        List<JTable> tables = FileChooserColumns.findTables(chooser);
        return tables.isEmpty() ? null : tables.get(0);
    }

    private static int[] widths(JTable table) {
        int[] out = new int[table.getColumnCount()];
        for (int i = 0; i < out.length; i++) {
            out[i] = table.getColumnModel().getColumn(i).getWidth();
        }
        return out;
    }

    private static int sum(int[] a) {
        int s = 0;
        for (int v : a) {
            s += v;
        }
        return s;
    }

    private JFileChooser laidOutChooser() throws Exception {
        JFileChooser[] holder = new JFileChooser[1];
        SwingUtilities.invokeAndWait(() -> {
            JFileChooser chooser = UiFonts.fileChooser();
            chooser.setCurrentDirectory(dirA.toFile());
            chooser.setSize(new Dimension(760, 480));
            layoutTree(chooser);
            holder[0] = chooser;
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(holder[0]));
        flushEdt();
        return holder[0];
    }

    private static int indexOfRole(JTable table, FileChooserColumns.Role role) {
        for (int i = 0; i < table.getColumnCount(); i++) {
            if (FileChooserColumns.roleOf(table.getColumnModel().getColumn(i).getHeaderValue(), i) == role) {
                return i;
            }
        }
        return -1;
    }

    // ---- 比例計算 ----

    @Test
    public void threeColumnsFillViewportWithGenerousNameAndDate() {
        int[] w = FileChooserColumns.defaultWidths(new Object[] {"名稱", "大小", "修改日期"}, 800);
        assertEquals(800, sum(w));
        double name = w[0] / 800.0;
        double size = w[1] / 800.0;
        double date = w[2] / 800.0;
        assertTrue("name " + name, name >= 0.48 && name <= 0.60);
        assertTrue("date " + date, date >= 0.22 && date <= 0.30);
        assertTrue("size " + size, size >= 0.12 && size <= 0.16);
        assertTrue(w[0] > w[2] && w[2] > w[1]);
    }

    @Test
    public void fourColumnsMatchRequestedProportions() {
        int[] w = FileChooserColumns.defaultWidths(new Object[] {"Name", "Size", "Type", "Date Modified"}, 1000);
        assertEquals(1000, sum(w));
        assertTrue(w[0] >= 480 && w[0] <= 520);
        assertTrue(w[1] >= 120 && w[1] <= 140);
        assertTrue(w[2] >= 120 && w[2] <= 140);
        assertTrue(w[3] >= 220 && w[3] <= 260);
    }

    @Test
    public void fiveOrMoreColumnsStillFillViewportExactly() {
        for (int extra = 1; extra <= 3; extra++) {
            Object[] headers = new Object[4 + extra];
            headers[0] = "名稱";
            headers[1] = "大小";
            headers[2] = "類型";
            headers[3] = "修改日期";
            for (int i = 4; i < headers.length; i++) {
                headers[i] = "其他" + i;
            }
            for (int vp : new int[] {333, 641, 977, 1501}) {
                int[] w = FileChooserColumns.defaultWidths(headers, vp);
                assertEquals(headers.length, w.length);
                assertEquals("vp " + vp, vp, sum(w));
                for (int v : w) {
                    assertTrue(v > 0);
                }
                assertEquals(FileChooserColumns.Role.NAME,
                        FileChooserColumns.roleOf(headers[0], 0));
                for (int i = 1; i < w.length; i++) {
                    assertTrue(w[0] > w[i]);
                }
            }
        }
    }

    @Test
    public void twoColumnsAndUnknownHeadersAreHandled() {
        int[] w = FileChooserColumns.defaultWidths(new Object[] {"名稱", "大小"}, 500);
        assertEquals(500, sum(w));
        assertTrue(w[0] > w[1]);
        int[] unknown = FileChooserColumns.defaultWidths(new Object[] {null, "x", "y"}, 600);
        assertEquals(600, sum(unknown));
        assertTrue(unknown[0] > unknown[1]);
        assertEquals(0, FileChooserColumns.defaultWidths(new Object[0], 600).length);
    }

    @Test
    public void savedWidthsAreScaledUpOnlyWhenNarrowerThanViewport() {
        Object[] headers = {"名稱", "大小", "修改日期"};
        int[] saved = {300, 100, 200};
        int[] wider = FileChooserColumns.restoreWidths(saved, headers, 900);
        assertEquals(900, sum(wider));
        assertEquals(450, wider[0]);
        assertEquals(150, wider[1]);
        assertEquals(300, wider[2]);
        assertArrayEquals(saved, FileChooserColumns.restoreWidths(saved, headers, 600));
        assertArrayEquals(saved, FileChooserColumns.restoreWidths(saved, headers, 500));
    }

    // ---- 儲存 ----

    @Test
    public void columnWidthsAreStoredPerColumnCount() {
        FileChooserColumns.saveColumns(new int[] {300, 100, 200});
        FileChooserColumns.saveColumns(new int[] {400, 90, 120, 210});
        assertArrayEquals(new int[] {300, 100, 200}, FileChooserColumns.loadColumns(3));
        assertArrayEquals(new int[] {400, 90, 120, 210}, FileChooserColumns.loadColumns(4));
        assertNull(FileChooserColumns.loadColumns(5));
        store.map.put("columns.3", "bad,data,here");
        assertNull(FileChooserColumns.loadColumns(3));
        store.map.put("columns.3", "300,100");
        assertNull(FileChooserColumns.loadColumns(3));
    }

    @Test
    public void dialogSizeIsSavedRestoredAndClampedToScreen() {
        assertNull(FileChooserColumns.loadDialogSize());
        FileChooserColumns.saveDialogSize(880, 560);
        assertEquals(new Dimension(880, 560), FileChooserColumns.loadDialogSize());
        FileChooserColumns.saveDialogSize(100, 100);
        assertEquals("too small sizes are ignored", new Dimension(880, 560), FileChooserColumns.loadDialogSize());
        Dimension clamped = FileChooserColumns.clampToScreen(new Dimension(5000, 4000),
                new Rectangle(0, 0, 1920, 1040));
        assertEquals(new Dimension(1920, 1040), clamped);
        assertEquals(new Dimension(900, 600),
                FileChooserColumns.clampToScreen(new Dimension(900, 600), new Rectangle(0, 0, 1920, 1040)));
    }

    // ---- 實際選檔面板 ----

    @Test
    public void coreChooserDetailsTableFillsViewport() throws Exception {
        JFileChooser chooser = laidOutChooser();
        assertTrue(FileChooserColumns.isEnhanced(chooser));
        JTable table = detailsTable(chooser);
        assertNotNull("details table exists", table);
        int vp = FileChooserColumns.viewportWidth(table);
        assertTrue("viewport laid out: " + vp, vp > 0);
        int[] w = widths(table);
        assertEquals("columns fill viewport " + vp, vp, sum(w));
        int name = indexOfRole(table, FileChooserColumns.Role.NAME);
        int date = indexOfRole(table, FileChooserColumns.Role.DATE);
        assertTrue(name >= 0 && date >= 0);
        assertTrue("name wider than default 150", w[name] > 150);
        assertTrue("date wider than default 130", w[date] > 130);
        assertTrue(w[name] > w[date]);
    }

    private static void drag(javax.swing.table.JTableHeader h, int x, int dx) {
        long t = System.currentTimeMillis();
        int m = java.awt.event.InputEvent.BUTTON1_DOWN_MASK;
        int b1 = java.awt.event.MouseEvent.BUTTON1;
        h.dispatchEvent(new java.awt.event.MouseEvent(h, java.awt.event.MouseEvent.MOUSE_PRESSED, t, m, x, 5, 1, false, b1));
        h.dispatchEvent(new java.awt.event.MouseEvent(h, java.awt.event.MouseEvent.MOUSE_DRAGGED, t + 10, m, x + dx / 2, 5, 0, false, b1));
        h.dispatchEvent(new java.awt.event.MouseEvent(h, java.awt.event.MouseEvent.MOUSE_DRAGGED, t + 20, m, x + dx, 5, 0, false, b1));
        h.dispatchEvent(new java.awt.event.MouseEvent(h, java.awt.event.MouseEvent.MOUSE_RELEASED, t + 30, 0, x + dx, 5, 1, false, b1));
    }

    @Test
    public void userDraggedWidthsSurviveDirectoryChangeAndNewChooserInstances() throws Exception {
        org.junit.Assume.assumeFalse("needs a display", GraphicsEnvironmentHeadless.yes());
        JFileChooser[] fc = new JFileChooser[1];
        JDialog[] d = new JDialog[1];
        SwingUtilities.invokeAndWait(() -> {
            fc[0] = UiFonts.fileChooser();
            fc[0].setCurrentDirectory(dirA.toFile());
            d[0] = new JDialog((java.awt.Frame) null, "t");
            d[0].setContentPane(fc[0]);
            d[0].setSize(760, 480);
            d[0].setVisible(true);
        });
        flushEdt();
        Thread.sleep(150);
        flushEdt();
        JTable table = detailsTable(fc[0]);
        assertNotNull(table);
        int n = table.getColumnCount();
        int[] before = widths(table);
        int name = indexOfRole(table, FileChooserColumns.Role.NAME);
        SwingUtilities.invokeAndWait(() -> drag(table.getTableHeader(), before[name], -60));
        flushEdt();
        Thread.sleep(100);
        flushEdt();
        int[] dragged = widths(table);
        assertEquals("drag shrinks name column", before[name] - 60, dragged[name]);
        assertArrayEquals("drag is remembered", dragged, FileChooserColumns.loadColumns(n));

        SwingUtilities.invokeAndWait(() -> fc[0].setCurrentDirectory(dirB.toFile()));
        flushEdt();
        Thread.sleep(100);
        flushEdt();
        assertArrayEquals("directory change keeps dragged widths", dragged, widths(detailsTable(fc[0])));

        SwingUtilities.invokeAndWait(() -> d[0].dispose());
        flushEdt();

        SwingUtilities.invokeAndWait(() -> {
            fc[0] = UiFonts.fileChooser();
            fc[0].setCurrentDirectory(dirA.toFile());
            d[0] = new JDialog((java.awt.Frame) null, "t");
            d[0].setContentPane(fc[0]);
            d[0].setSize(760, 480);
            d[0].setVisible(true);
        });
        flushEdt();
        Thread.sleep(150);
        flushEdt();
        JTable t2 = detailsTable(fc[0]);
        int vp2 = FileChooserColumns.viewportWidth(t2);
        int[] restored = widths(t2);
        assertArrayEquals(FileChooserColumns.restoreWidths(dragged, FileChooserColumns.headers(t2), vp2), restored);
        assertEquals("no blank gap on reopen", vp2, sum(restored));
        // 相對比例維持：名稱欄仍比拖曳前的比例窄。
        assertTrue(restored[name] / (double) sum(restored) < before[name] / (double) sum(before));
        SwingUtilities.invokeAndWait(() -> d[0].dispose());
        flushEdt();
    }

    @Test
    public void dialogSizeIsRestoredOnNextOpen() throws Exception {
        org.junit.Assume.assumeFalse("needs a display", GraphicsEnvironmentHeadless.yes());
        JDialog[] d = new JDialog[1];
        SwingUtilities.invokeAndWait(() -> {
            JFileChooser fc = UiFonts.fileChooser();
            d[0] = new JDialog((java.awt.Frame) null, "t");
            d[0].setContentPane(fc);
            d[0].pack();
            d[0].setVisible(true);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> d[0].setSize(880, 560));
        flushEdt();
        SwingUtilities.invokeAndWait(() -> d[0].dispose());
        flushEdt();
        assertEquals("880", store.map.get("dialog.width"));
        assertEquals("560", store.map.get("dialog.height"));

        SwingUtilities.invokeAndWait(() -> {
            JFileChooser fc = UiFonts.fileChooser();
            d[0] = new JDialog((java.awt.Frame) null, "t");
            d[0].setContentPane(fc);
            d[0].pack();
            d[0].setVisible(true);
        });
        flushEdt();
        Thread.sleep(100);
        Dimension size = d[0].getSize();
        SwingUtilities.invokeAndWait(() -> d[0].dispose());
        assertEquals(new Dimension(880, 560), size);
    }

    static final class GraphicsEnvironmentHeadless {
        static boolean yes() {
            return java.awt.GraphicsEnvironment.isHeadless();
        }
    }

    @Test
    public void directoryChangeReappliesSavedOrDefaultWidths() throws Exception {
        FileChooserColumns.saveColumns(null);
        JFileChooser chooser = laidOutChooser();
        JTable table = detailsTable(chooser);
        int n = table.getColumnCount();
        int[] saved = new int[n];
        for (int i = 0; i < n; i++) {
            saved[i] = 100 + 50 * i;
        }
        FileChooserColumns.saveColumns(saved);
        SwingUtilities.invokeAndWait(() -> {
            chooser.setCurrentDirectory(dirB.toFile());
            layoutTree(chooser);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(chooser));
        flushEdt();
        JTable after = detailsTable(chooser);
        assertNotNull(after);
        int vp = FileChooserColumns.viewportWidth(after);
        int[] expected = FileChooserColumns.restoreWidths(saved, FileChooserColumns.headers(after), vp);
        assertArrayEquals("after directory change", expected, widths(after));
        // 記住的總寬小於可視寬度時要放大填滿；大於時保持原樣（可橫向捲動）。
        assertEquals(Math.max(vp, sum(saved)), sum(widths(after)));
    }

    @Test
    public void switchingFromListToDetailsAttachesTableAndFillsViewport() throws Exception {
        JFileChooser[] holder = new JFileChooser[1];
        SwingUtilities.invokeAndWait(() -> {
            JFileChooser chooser = UiFonts.fileChooser();
            chooser.setCurrentDirectory(dirA.toFile());
            Action list = chooser.getActionMap().get("viewTypeList");
            list.actionPerformed(new ActionEvent(chooser, ActionEvent.ACTION_PERFORMED, "viewTypeList"));
            holder[0] = chooser;
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> {
            holder[0].setSize(new Dimension(760, 480));
            layoutTree(holder[0]);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> {
            Action details = holder[0].getActionMap().get("viewTypeDetails");
            details.actionPerformed(new ActionEvent(holder[0], ActionEvent.ACTION_PERFORMED, "viewTypeDetails"));
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(holder[0]));
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(holder[0]));
        flushEdt();
        JTable table = detailsTable(holder[0]);
        assertNotNull(table);
        int vp = FileChooserColumns.viewportWidth(table);
        assertTrue(vp > 0);
        assertEquals(vp, sum(widths(table)));
    }

    @Test
    public void directlyConstructedChooserIsEnhancedByGlobalScan() throws Exception {
        JFileChooser[] holder = new JFileChooser[1];
        SwingUtilities.invokeAndWait(() -> {
            FileChooserColumns.install();
            JFileChooser chooser = new JFileChooser(dirA.toFile());
            Action details = chooser.getActionMap().get("viewTypeDetails");
            if (details != null) {
                details.actionPerformed(new ActionEvent(chooser, ActionEvent.ACTION_PERFORMED, "viewTypeDetails"));
            }
            holder[0] = chooser;
            // 模擬 AWT 事件監看到新出現的元件。
            FileChooserColumns.scan(chooser);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> {
            holder[0].setSize(new Dimension(760, 480));
            layoutTree(holder[0]);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(holder[0]));
        flushEdt();
        assertTrue(FileChooserColumns.isEnhanced(holder[0]));
        JTable table = detailsTable(holder[0]);
        assertNotNull(table);
        int vp = FileChooserColumns.viewportWidth(table);
        assertTrue(vp > 0);
        assertEquals(vp, sum(widths(table)));
    }

    @Test
    public void viewportResizeReflowsColumnsToNewWidth() throws Exception {
        JFileChooser chooser = laidOutChooser();
        JTable table = detailsTable(chooser);
        SwingUtilities.invokeAndWait(() -> {
            chooser.setSize(new Dimension(1000, 520));
            layoutTree(chooser);
        });
        flushEdt();
        SwingUtilities.invokeAndWait(() -> layoutTree(chooser));
        flushEdt();
        int vp = FileChooserColumns.viewportWidth(table);
        assertTrue(vp > 600);
        assertEquals(vp, sum(widths(table)));
    }
}
