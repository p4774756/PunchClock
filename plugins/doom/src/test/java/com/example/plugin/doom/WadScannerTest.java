package com.example.plugin.doom;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WadScannerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Path writeFakeWad(Path file, String magic, int extraBytes) throws IOException {
        Files.createDirectories(file.getParent());
        byte[] data = new byte[magic.length() + extraBytes];
        byte[] hdr = magic.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(hdr, 0, data, 0, hdr.length);
        Files.write(file, data);
        return file;
    }

    @Test
    public void classifiesIwadPwadAndRejectsInvalidHeader() throws IOException {
        Path root = tmp.getRoot().toPath();
        Path iwad = writeFakeWad(root.resolve("DOOM.WAD"), "IWAD", 128);
        Path pwad = writeFakeWad(root.resolve("sigil.wad"), "PWAD", 64);
        Path bogus = writeFakeWad(root.resolve("corrupt.wad"), "NOPE", 64);
        Path txt = writeFakeWad(root.resolve("readme.txt"), "IWAD", 64);

        assertEquals(WadEntry.WadType.IWAD, WadScanner.readWadHeader(iwad));
        assertEquals(WadEntry.WadType.PWAD, WadScanner.readWadHeader(pwad));
        assertNull(WadScanner.readWadHeader(bogus));
        assertNull(WadScanner.inspectFile(txt));

        WadEntry e = WadScanner.inspectFile(iwad);
        assertEquals("DOOM (毀滅戰士 1)", e.displayName());
        assertEquals(WadEntry.WadType.IWAD, e.type());
    }

    @Test
    public void scansGogSubfoldersCaseInsensitivelyAndSortsByPriority() throws IOException {
        Path gog = tmp.getRoot().toPath().resolve("GOG");
        writeFakeWad(gog.resolve("Freedoom/freedoom1.wad"), "IWAD", 512);
        writeFakeWad(gog.resolve("DOOM II/doom2/doom2.WAD"), "IWAD", 1024);
        writeFakeWad(gog.resolve("Ultimate Doom/base/DOOMU.WAD"), "IWAD", 2048);
        writeFakeWad(gog.resolve("DOOM 1993/DOOM.wad"), "IWAD", 4096);
        writeFakeWad(gog.resolve("Mods/my_levels.WAD"), "PWAD", 256);

        WadScanner.ScanResult res = WadScanner.scan(gog);
        assertEquals(4, res.iwads().size());
        assertEquals(1, res.pwads().size());

        assertEquals("DOOM (毀滅戰士 1)", res.iwads().get(0).displayName());
        assertEquals("The Ultimate DOOM (終極毀滅戰士)", res.iwads().get(1).displayName());
        assertEquals("DOOM II (毀滅戰士 2)", res.iwads().get(2).displayName());
        assertEquals("Freedoom: Phase 1", res.iwads().get(3).displayName());
        assertEquals("my_levels.WAD", res.pwads().get(0).fileName());
    }

    @Test
    public void scansSingleWadFileDirectly() throws IOException {
        Path file = writeFakeWad(tmp.getRoot().toPath().resolve("PLUTONIA.WAD"), "IWAD", 2048);
        WadScanner.ScanResult res = WadScanner.scan(file);
        assertEquals(1, res.iwads().size());
        assertTrue(res.pwads().isEmpty());
        assertEquals("Final DOOM: Plutonia Experiment", res.iwads().get(0).displayName());
    }
}
