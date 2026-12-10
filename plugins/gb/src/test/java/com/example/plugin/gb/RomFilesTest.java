package com.example.plugin.gb;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1668 讀 .gb／.gbc 與 ZIP 裡的 ROM，擋 zip-slip。 */
public class RomFilesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void loadsGbAndGbcAndReadsHeader() throws Exception {
        Path root = tmp.getRoot().toPath();
        byte[] dmg = TestRoms.romOnly("HELLO", false);
        byte[] cgb = TestRoms.romOnly("COLOR", true);
        RomFiles.Rom a = RomFiles.load(TestRoms.write(root.resolve("Hello.gb"), dmg));
        RomFiles.Rom b = RomFiles.load(TestRoms.write(root.resolve("color.GBC"), cgb));
        assertArrayEquals(dmg, a.bytes);
        assertEquals("HELLO", a.title());
        assertFalse(a.isColor());
        assertEquals("Hello.gb", a.entryName);
        assertEquals("COLOR", b.title());
        assertTrue(b.isColor());
    }

    @Test
    public void loadsFirstRomInsideZipAndSkipsOtherFiles() throws Exception {
        Path root = tmp.getRoot().toPath();
        byte[] rom = TestRoms.romOnly("ZIPPED", true);
        Path zip = TestRoms.zip(root.resolve("game.zip"), new String[] {"readme.txt", "dir/", "dir/Game.gbc"},
                new byte[][] {"hi".getBytes(), null, rom});
        RomFiles.Rom r = RomFiles.load(zip);
        assertArrayEquals(rom, r.bytes);
        assertEquals("Game.gbc", r.entryName);
        assertTrue(r.isColor());
    }

    @Test
    public void rejectsZipSlipEntries() throws Exception {
        Path root = tmp.getRoot().toPath();
        for (String bad : new String[] {"../evil.gb", "/abs.gb", "C:/win.gb", "a/../../b.gb", "..\\x.gb"}) {
            Path zip = TestRoms.zip(root.resolve("bad-" + System.nanoTime() + ".zip"), new String[] {bad},
                    new byte[][] {TestRoms.romOnly("X", false)});
            try {
                RomFiles.load(zip);
                fail(bad);
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("不安全"));
            }
            assertFalse(RomFiles.isSafeEntryName(bad));
        }
        assertTrue(RomFiles.isSafeEntryName("roms/ok.gb"));
        assertFalse(Files.exists(root.getParent().resolve("evil.gb")));
    }

    @Test
    public void rejectsBadFiles() throws Exception {
        Path root = tmp.getRoot().toPath();
        expectError(TestRoms.zip(root.resolve("empty.zip"), new String[] {"a.txt"}, new byte[][] {"x".getBytes()}),
                "找不到");
        expectError(TestRoms.write(root.resolve("tiny.gb"), new byte[16]), "太小");
        expectError(TestRoms.write(root.resolve("game.nes"), new byte[0x8000]), ".gb");
        expectError(TestRoms.write(root.resolve("junk.zip"), "not a zip".getBytes()), "");
        expectError(root.resolve("missing.gb"), "找不到");
    }

    private static void expectError(Path p, String text) {
        try {
            RomFiles.load(p);
            fail(p.toString());
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(text));
        }
    }

    @Test
    public void romKeyMatchesCloudIdRules() {
        assertEquals("pokemon_crystal", RomFiles.romKey(Path.of("Pokemon Crystal.gbc")));
        assertEquals("pokemon_crystal", RomFiles.romKey(Path.of("cloud-games", "pokemon_crystal.gbc")));
        assertEquals(RomFiles.romKey(Path.of("tetris.zip")), RomFiles.romKey(Path.of("TETRIS.GB")));
        assertTrue(RomFiles.romKey(Path.of("寶可夢.gb")).startsWith("g-"));
        assertTrue(GbCloudGames.isValidId(RomFiles.romKey(Path.of("../../x.gb"))));
        assertTrue(RomFiles.isSupported(Path.of("a.GBC")));
        assertTrue(RomFiles.isSupported(Path.of("a.zip")));
        assertFalse(RomFiles.isSupported(Path.of("a.sav")));
    }
}
