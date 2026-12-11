package com.example.plugin.classicgames;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 雲端存檔打包／還原：只收 .sv、內容一樣 sha 就一樣、還原前備份、擋 ../、太大不收。 */
public class SaveBundleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final Predicate<String> sv = new TestSupport.TestGame()::isSaveFile;

    @Test
    public void bundlesOnlySaveFilesDeterministically() throws Exception {
        Path saves = tmp.newFolder("saves").toPath();
        assertNull("沒存檔不打包", SaveBundle.bundle(saves, sv));
        Files.write(saves.resolve("single_0.sv"), "hero".getBytes());
        Files.write(saves.resolve("single_1.sv"), "mage".getBytes());
        Files.write(saves.resolve("diablo.ini"), "x".getBytes());
        Files.write(saves.resolve("DIABDAT.MPQ"), new byte[1000]);
        byte[] a = SaveBundle.bundle(saves, sv);
        assertEquals(List.of("single_0.sv", "single_1.sv"), List.copyOf(SaveBundle.files(saves, sv).keySet()));
        Files.setLastModifiedTime(saves.resolve("single_0.sv"), java.nio.file.attribute.FileTime.fromMillis(1));
        byte[] b = SaveBundle.bundle(saves, sv);
        assertEquals("時間變了內容沒變，sha 一樣", SaveBundle.sha256(a), SaveBundle.sha256(b));
        Files.write(saves.resolve("single_0.sv"), "hero2".getBytes());
        assertFalse(SaveBundle.sha256(a).equals(SaveBundle.sha256(SaveBundle.bundle(saves, sv))));
    }

    @Test
    public void restoreBacksUpOverwrittenFilesAndSkipsNonSaves() throws Exception {
        Path saves = tmp.newFolder("saves").toPath();
        Files.write(saves.resolve("single_0.sv"), "old".getBytes());
        Files.write(saves.resolve("single_5.sv"), "keep".getBytes());
        byte[] zip = TestSupport.zip(new String[] {"single_0.sv", "multi_0.sv", "evil.exe", "sub/x.sv"},
                new byte[][] {"new".getBytes(), "m".getBytes(), "x".getBytes(), "s".getBytes()});
        Path backups = tmp.newFolder("backups").toPath();
        List<String> names = SaveBundle.restore(zip, saves, sv, backups);
        assertEquals(List.of("multi_0.sv", "single_0.sv"), names);
        assertArrayEquals("new".getBytes(), Files.readAllBytes(saves.resolve("single_0.sv")));
        assertArrayEquals("沒在雲端的本機存檔保留", "keep".getBytes(), Files.readAllBytes(saves.resolve("single_5.sv")));
        assertFalse(Files.exists(saves.resolve("evil.exe")));
        assertFalse(Files.exists(saves.resolve("sub/x.sv")));
        try (java.util.stream.Stream<Path> s = Files.list(backups)) {
            Path dir = s.findFirst().orElseThrow();
            assertArrayEquals("old".getBytes(), Files.readAllBytes(dir.resolve("single_0.sv")));
        }
    }

    @Test
    public void backupsArePruned() throws Exception {
        Path saves = tmp.newFolder("saves").toPath();
        Path backups = tmp.newFolder("backups").toPath();
        for (int i = 0; i < 8; i++) {
            Files.createDirectories(backups.resolve("2026010" + i + "-000000-000"));
        }
        Files.write(saves.resolve("single_0.sv"), "old".getBytes());
        SaveBundle.restore(TestSupport.zip(new String[] {"single_0.sv"}, new byte[][] {"n".getBytes()}), saves, sv, backups);
        try (java.util.stream.Stream<Path> s = Files.list(backups)) {
            assertEquals(SaveBundle.BACKUP_KEEP, s.count());
        }
    }

    @Test
    public void zipSlipInCloudSaveIsRejected() throws Exception {
        Path saves = tmp.newFolder("saves").toPath();
        try {
            SaveBundle.restore(TestSupport.zip(new String[] {"../single_0.sv"}, new byte[][] {"x".getBytes()}),
                    saves, s -> true, null);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("不合法"));
        }
    }

    @Test(expected = SaveBundle.TooLarge.class)
    public void tooLargeIsRefused() throws Exception {
        Path saves = tmp.newFolder("saves").toPath();
        byte[] big = new byte[6 * 1024 * 1024];
        new java.util.Random(1).nextBytes(big);
        Files.write(saves.resolve("single_0.sv"), big);
        SaveBundle.bundle(saves, sv);
    }
}
