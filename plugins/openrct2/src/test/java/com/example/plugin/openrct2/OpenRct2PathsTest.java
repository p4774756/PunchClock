package com.example.plugin.openrct2;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OpenRct2PathsTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void defaultUserDataDirsByOs() {
        Path home = Paths.get("/home/tester");
        assertEquals(home.resolve("Library/Application Support/OpenRCT2"),
                OpenRct2Paths.defaultUserDataDir(OpenRct2Paths.OsKind.MAC, home));
        assertEquals(home.resolve(".config/OpenRCT2"),
                OpenRct2Paths.defaultUserDataDir(OpenRct2Paths.OsKind.LINUX, home));
        assertEquals(home.resolve("Documents/OpenRCT2"),
                OpenRct2Paths.defaultUserDataDir(OpenRct2Paths.OsKind.WINDOWS, home));
    }

    @Test
    public void detectsExecutableFromExtraCandidateAndPathEnv() throws Exception {
        OpenRct2Paths.OsKind hostOs = OpenRct2Paths.currentOs();
        String binName = hostOs == OpenRct2Paths.OsKind.WINDOWS ? "openrct2.exe" : "openrct2";
        Path binDir = temp.newFolder("bin").toPath();
        Path fakeBin = binDir.resolve(binName);
        Files.writeString(fakeBin, "#!/bin/sh\n", StandardCharsets.UTF_8);

        Optional<Path> viaExtra = OpenRct2Paths.detectExecutable(
                hostOs, temp.getRoot().toPath(), Map.of(), fakeBin);
        assertTrue(viaExtra.isPresent());
        assertEquals(fakeBin, viaExtra.get());

        Optional<Path> viaPath = OpenRct2Paths.detectExecutable(
                hostOs, temp.getRoot().toPath(), Map.of("PATH", binDir.toString()));
        assertTrue(viaPath.isPresent());
        assertEquals(fakeBin, viaPath.get());
    }

    @Test
    public void detectsInnoextractFromPathEnv() throws Exception {
        OpenRct2Paths.OsKind hostOs = OpenRct2Paths.currentOs();
        String binName = hostOs == OpenRct2Paths.OsKind.WINDOWS ? "innoextract.exe" : "innoextract";
        Path binDir = temp.newFolder("tools").toPath();
        Path fakeInno = binDir.resolve(binName);
        Files.writeString(fakeInno, "#!/bin/sh\n", StandardCharsets.UTF_8);

        Optional<Path> found = OpenRct2Paths.detectInnoextract(
                hostOs, Map.of("PATH", binDir.toString()));
        assertTrue(found.isPresent());
        assertEquals(fakeInno, found.get());
    }

    @Test
    public void buildLaunchCommandIncludesOptionalArgsAndSaveFile() {
        Path exec = Paths.get("/opt/homebrew/bin/openrct2");
        Path userData = Paths.get("/tmp/openrct2-data");
        Path rct2Data = Paths.get("/tmp/rct2-assets");
        Path save = Paths.get("/tmp/openrct2-data/save/MyPark.park");

        List<String> withSave = OpenRct2Paths.buildLaunchCommand(exec, userData, rct2Data, save);
        assertEquals(List.of(
                exec.toString(),
                "--user-data-path=" + userData,
                "--rct2-data-path=" + rct2Data,
                save.toString()), withSave);

        List<String> mainMenu = OpenRct2Paths.buildLaunchCommand(exec, null, null, null);
        assertEquals(List.of(exec.toString()), mainMenu);
    }

    @Test
    public void applyRct2DataPathUpdatesExistingOrCreatesConfigIni() throws Exception {
        Path ini = temp.getRoot().toPath().resolve("sub/config.ini");
        Path assets1 = temp.newFolder("rct2-v1").toPath();
        OpenRct2Paths.applyRct2DataPathToConfigIni(ini, assets1);

        String expected1 = assets1.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
        String content1 = Files.readString(ini, StandardCharsets.UTF_8);
        assertTrue(content1.contains("[general]"));
        assertTrue(content1.contains("game_path = \"" + expected1 + "\""));

        // 保留其他區段與設定並只更新 game_path
        Files.writeString(ini, "[general]\nlanguage = zh-TW\ngame_path = \"/old\"\n[sound]\nmaster_volume = 50\n",
                StandardCharsets.UTF_8);
        Path assets2 = temp.newFolder("rct2-v2").toPath();
        OpenRct2Paths.applyRct2DataPathToConfigIni(ini, assets2);

        String expected2 = assets2.toAbsolutePath().normalize().toString().replace("\\", "\\\\");
        String content2 = Files.readString(ini, StandardCharsets.UTF_8);
        assertTrue(content2.contains("language = zh-TW"));
        assertTrue(content2.contains("master_volume = 50"));
        assertTrue(content2.contains("game_path = \"" + expected2 + "\""));
        assertFalse(content2.contains("/old"));
    }
}
