package com.example.plugin.dosbox;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GameFilesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    public void extractsZipIntoCacheAndReusesIt() throws Exception {
        Path zip = tmp.getRoot().toPath().resolve("Pal Game.zip");
        TestSupport.zip(zip, new String[] {"PAL/", "PAL/PAL.EXE", "PAL/SAVE/1.RPG", "README.TXT"},
                new byte[][] {null, b("MZ"), b("save"), b("hi")});
        Path cache = tmp.newFolder("cache").toPath();

        Path dir = GameFiles.extractZip(zip, cache);
        assertTrue(dir.startsWith(cache));
        assertTrue(dir.getFileName().toString().startsWith("Pal_Game-"));
        assertArrayEquals(b("MZ"), Files.readAllBytes(dir.resolve("PAL/PAL.EXE")));
        assertArrayEquals(b("save"), Files.readAllBytes(dir.resolve("PAL/SAVE/1.RPG")));
        assertTrue(Files.isRegularFile(dir.resolve(GameFiles.DONE_MARKER)));

        // 遊戲寫的存檔要留著：同一個 ZIP 再開一次不重新解壓
        Files.write(dir.resolve("PAL/SAVE/1.RPG"), b("progress"));
        assertEquals(dir, GameFiles.extractZip(zip, cache));
        assertArrayEquals(b("progress"), Files.readAllBytes(dir.resolve("PAL/SAVE/1.RPG")));
        try (java.util.stream.Stream<Path> s = Files.list(cache)) {
            assertEquals("暫存資料夾要清掉", 1, s.count());
        }
    }

    @Test
    public void rejectsPathTraversalAndLeavesNothingBehind() throws Exception {
        Path cache = tmp.newFolder("cache").toPath();
        String[] evil = {"../evil.txt", "GAME/../../evil.txt", "/abs/evil.txt", "C:/evil.txt", "..\\evil.txt"};
        for (String name : evil) {
            Path zip = tmp.getRoot().toPath().resolve("evil" + Math.abs(name.hashCode()) + ".zip");
            TestSupport.zip(zip, new String[] {"OK.COM", name}, new byte[][] {b("x"), b("pwned")});
            try {
                GameFiles.extractZip(zip, cache);
                fail("應該拒絕：" + name);
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("不安全"));
            }
        }
        assertFalse(Files.exists(tmp.getRoot().toPath().resolve("evil.txt")));
        assertFalse(Files.exists(cache.getParent().resolve("evil.txt")));
        try (java.util.stream.Stream<Path> s = Files.list(cache)) {
            assertEquals("失敗不能留下解到一半的資料夾", 0, s.count());
        }
    }

    @Test
    public void safeResolveKeepsEntriesInsideBase() throws Exception {
        Path base = tmp.newFolder("b").toPath().toAbsolutePath().normalize();
        assertEquals(base.resolve("A/B.EXE"), GameFiles.safeResolve(base, "A/B.EXE"));
        assertEquals(base.resolve("A/B.EXE"), GameFiles.safeResolve(base, "A\\B.EXE"));
        assertEquals(base, GameFiles.safeResolve(base, "./"));
        for (String bad : new String[] {"../x", "a/../../x", "/x", "\\x", "D:x", "a\0b"}) {
            try {
                GameFiles.safeResolve(base, bad);
                fail(bad);
            } catch (IOException expected) {
                // ok
            }
        }
    }

    @Test
    public void scansExeComBatWithDosPaths() throws Exception {
        Path root = tmp.newFolder("games").toPath();
        Files.write(root.resolve("go.bat"), b("@echo"));
        Files.write(root.resolve("README.TXT"), b("x"));
        Files.write(root.resolve("Long File Name.exe"), b("MZ"));
        Files.createDirectories(root.resolve("PAL/SAVE"));
        Files.write(root.resolve("PAL/PAL.EXE"), b("MZ"));
        Files.write(root.resolve("PAL/SETUP.Com"), b("x"));
        Files.write(root.resolve("PAL/SAVE/DATA.DAT"), b("x"));
        Files.createDirectories(root.resolve(".hidden"));
        Files.write(root.resolve(".hidden/X.EXE"), b("MZ"));
        Files.createDirectories(root.resolve("Program Files"));
        Files.write(root.resolve("Program Files/Y.EXE"), b("MZ"));
        Files.createDirectories(root.resolve("A/B/C/D/E/F"));
        Files.write(root.resolve("A/B/C/D/E/F/DEEP.EXE"), b("MZ"));

        List<String> found = GameFiles.scanExecutables(root);
        assertEquals(Arrays.asList("GO.BAT", "PAL\\PAL.EXE", "PAL\\SETUP.COM"), found);
    }

    @Test
    public void dos83Names() {
        assertTrue(GameFiles.isDos83("PAL.EXE"));
        assertTrue(GameFiles.isDos83("setup.com"));
        assertTrue(GameFiles.isDos83("GAMES"));
        assertTrue(GameFiles.isDos83("A_B-C~1.BAT"));
        assertFalse(GameFiles.isDos83("TOOLONGNAME.EXE"));
        assertFalse(GameFiles.isDos83("A.EXEC"));
        assertFalse(GameFiles.isDos83("My Game.exe"));
        assertFalse(GameFiles.isDos83("仙劍.EXE"));
        assertFalse(GameFiles.isDos83(""));
        assertTrue(GameFiles.isExecutable("x.EXE") && GameFiles.isExecutable("x.com") && GameFiles.isExecutable("x.Bat"));
        assertFalse(GameFiles.isExecutable("x.txt"));
    }
}
