package com.example.plugin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PluginSettingsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void readsAndWritesStringIntBooleanAcrossInstances() throws Exception {
        Path dir = tmp.getRoot().toPath().resolve("plugins-data").resolve("demo");
        PluginSettings s = PluginSettings.inDir(dir);
        assertEquals("x", s.getString("missing", "x"));
        assertEquals(7, s.getInt("missing", 7));
        assertTrue(s.getBoolean("missing", true));

        s.putString("folder", "C:\\資料\\PDF");
        s.putInt("count", 42);
        s.putBoolean("on", true);

        PluginSettings again = PluginSettings.inDir(dir);
        assertEquals("C:\\資料\\PDF", again.getString("folder", ""));
        assertEquals(42, again.getInt("count", 0));
        assertTrue(again.getBoolean("on", false));
        assertEquals(java.util.Set.of("count", "folder", "on"), again.keys());

        again.remove("count");
        assertFalse(PluginSettings.inDir(dir).contains("count"));
    }

    @Test
    public void badValuesFallBackAndBrokenFileReadsAsEmpty() throws Exception {
        Path dir = tmp.newFolder("d").toPath();
        Files.write(dir.resolve(PluginSettings.FILE_NAME), "n=abc\nb=maybe\n".getBytes(StandardCharsets.UTF_8));
        PluginSettings s = PluginSettings.inDir(dir);
        assertEquals(3, s.getInt("n", 3));
        assertTrue(s.getBoolean("b", true));
        assertEquals("abc", s.getString("n", ""));
    }

    @Test
    public void writeIsAtomicAndLeavesNoTempFiles() throws Exception {
        Path dir = tmp.newFolder("atomic").toPath();
        PluginSettings s = PluginSettings.inDir(dir);
        for (int i = 0; i < 20; i++) {
            s.putInt("i", i);
        }
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(java.util.List.of(PluginSettings.FILE_NAME),
                    files.map(p -> p.getFileName().toString()).collect(Collectors.toList()));
        }
        String text = new String(Files.readAllBytes(dir.resolve(PluginSettings.FILE_NAME)), StandardCharsets.UTF_8);
        assertTrue(text, text.contains("i=19"));
    }

    @Test
    public void failedWriteKeepsOldFileAndOldValue() throws Exception {
        Path dir = tmp.newFolder("ro").toPath();
        PluginSettings s = PluginSettings.inDir(dir);
        s.putString("k", "old");
        // 把設定檔換成資料夾：改名蓋過去一定失敗
        Path file = dir.resolve(PluginSettings.FILE_NAME);
        Files.delete(file);
        Files.createDirectories(file.resolve("block"));
        try {
            s.putString("k", "new");
            fail("寫入應該失敗");
        } catch (IOException expected) {
            // ok
        }
        assertEquals("old", s.getString("k", ""));
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals("暫存檔要清掉", 1, files.count());
        }
    }

    @Test
    public void putAllWritesOnce() throws Exception {
        Path dir = tmp.newFolder("all").toPath();
        PluginSettings s = PluginSettings.inDir(dir);
        s.putAll(Map.of("a", "1", "b", "2"));
        assertEquals("1", PluginSettings.inDir(dir).getString("a", ""));
        assertEquals("2", PluginSettings.inDir(dir).getString("b", ""));
    }

    @Test
    public void adoptLegacyCopiesOnceAndKeepsOriginal() throws Exception {
        Path legacy = tmp.newFile("old.tsv").toPath();
        Files.write(legacy, "舊資料".getBytes(StandardCharsets.UTF_8));
        Path target = tmp.getRoot().toPath().resolve("new/dir/names.tsv");

        assertTrue(PluginFiles.adoptLegacy(legacy, target));
        assertEquals("舊資料", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        assertTrue("舊檔保留", Files.exists(legacy));

        Files.write(target, "新資料".getBytes(StandardCharsets.UTF_8));
        assertFalse("新位置已有檔案就不再覆蓋", PluginFiles.adoptLegacy(legacy, target));
        assertEquals("新資料", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        assertFalse(PluginFiles.adoptLegacy(tmp.getRoot().toPath().resolve("nope"),
                tmp.getRoot().toPath().resolve("x")));
    }

    @Test
    public void adoptLegacyCopiesDirectories() throws Exception {
        Path legacy = tmp.newFolder("olddir").toPath();
        Files.createDirectories(legacy.resolve("sub"));
        Files.write(legacy.resolve("sub/a.txt"), new byte[] {1, 2});
        Path target = tmp.getRoot().toPath().resolve("newdir");
        assertTrue(PluginFiles.adoptLegacy(legacy, target));
        assertEquals(2, Files.size(target.resolve("sub/a.txt")));
        assertTrue(Files.exists(legacy.resolve("sub/a.txt")));
    }

    @Test
    public void adoptOnceCopiesLegacyValuesWithoutOverwritingAndOnlyOnce() throws Exception {
        Path dir = tmp.newFolder("adopt").toPath();
        PluginSettings s = PluginSettings.inDir(dir);
        s.putString("keep", "new");
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        assertTrue(s.adoptOnce("prefs", () -> {
            reads.incrementAndGet();
            return Map.of("keep", "old", "folder", "D:/pdf");
        }));
        assertEquals("new", s.getString("keep", ""));
        assertEquals("D:/pdf", PluginSettings.inDir(dir).getString("folder", ""));
        assertFalse(PluginSettings.inDir(dir).adoptOnce("prefs", () -> {
            reads.incrementAndGet();
            return Map.of("folder", "X");
        }));
        assertEquals(1, reads.get());
        assertEquals("D:/pdf", PluginSettings.inDir(dir).getString("folder", ""));
    }

    @Test
    public void adoptOnceRetriesWhenLegacyReadFails() throws Exception {
        PluginSettings s = PluginSettings.inDir(tmp.newFolder("retry").toPath());
        assertFalse(s.adoptOnce("prefs", () -> {
            throw new IllegalStateException("backing store");
        }));
        assertTrue(s.adoptOnce("prefs", () -> Map.of("a", "1")));
        assertEquals("1", s.getString("a", ""));
    }
}
