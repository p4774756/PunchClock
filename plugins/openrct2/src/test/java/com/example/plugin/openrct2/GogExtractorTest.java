package com.example.plugin.openrct2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GogExtractorTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void buildsInnoextractCommand() {
        Path bin = Paths.get("/usr/bin/innoextract");
        Path installer = Paths.get("/tmp/setup_rct2.exe");
        Path outDir = Paths.get("/tmp/out");
        List<String> cmd = GogExtractor.buildCommand(bin, installer, outDir);
        assertEquals(List.of(bin.toString(), "--silent", "--output-dir", outDir.toString(), installer.toString()), cmd);
    }

    @Test
    public void resolvesAppSubdirWhenDataExistsInsideApp() throws Exception {
        Path out = temp.newFolder("gog-out").toPath();
        Path appData = out.resolve("app/Data");
        Files.createDirectories(appData);
        assertEquals(out.resolve("app"), GogExtractor.resolveExtractedRct2DataDir(out));
    }

    @Test
    public void installHintsAreFriendlyTraditionalChinese() {
        assertTrue(GogExtractor.installHint(OpenRct2Paths.OsKind.MAC).contains("brew install innoextract"));
        assertTrue(GogExtractor.installHint(OpenRct2Paths.OsKind.LINUX).contains("apt install innoextract"));
        assertTrue(GogExtractor.installHint(OpenRct2Paths.OsKind.WINDOWS).contains("innoextract"));
    }
}
