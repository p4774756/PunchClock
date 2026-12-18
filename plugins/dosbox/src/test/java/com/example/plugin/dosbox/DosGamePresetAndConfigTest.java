package com.example.plugin.dosbox;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Rectangle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DosGamePresetAndConfigTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void detectsBuiltInPresetsByFolderContents() throws Exception {
        Path duke = tmp.newFolder("duke").toPath();
        Files.write(duke.resolve("DUKE3D.EXE"), new byte[0]);
        Files.write(duke.resolve("SETUP.EXE"), new byte[0]);
        assertEquals(DosGamePreset.DUKE3D, DosGamePreset.detect(duke));

        Path sc2k = tmp.newFolder("sc2k").toPath();
        Files.write(sc2k.resolve("sc2000.exe"), new byte[0]);
        assertEquals(DosGamePreset.SIMCITY2000, DosGamePreset.detect(sc2k));

        Path h2 = tmp.newFolder("heroes2").toPath();
        Files.write(h2.resolve("HEROES2.EXE"), new byte[0]);
        assertEquals(DosGamePreset.HEROES2, DosGamePreset.detect(h2));

        Path ttdx = tmp.newFolder("ttdx").toPath();
        Files.write(ttdx.resolve("TTDX.EXE"), new byte[0]);
        assertEquals(DosGamePreset.TTDX, DosGamePreset.detect(ttdx));

        Path hosp = tmp.newFolder("hospital").toPath();
        Files.write(hosp.resolve("HOSPITAL.EXE"), new byte[0]);
        assertEquals(DosGamePreset.THEME_HOSPITAL, DosGamePreset.detect(hosp));

        Path moo = tmp.newFolder("moo2").toPath();
        Files.write(moo.resolve("ORION2.EXE"), new byte[0]);
        assertEquals(DosGamePreset.MASTER_OF_ORION, DosGamePreset.detect(moo));

        Path xcom = tmp.newFolder("xcom").toPath();
        Files.write(xcom.resolve("UFO.EXE"), new byte[0]);
        assertEquals(DosGamePreset.XCOM, DosGamePreset.detect(xcom));

        Path generic = tmp.newFolder("mygame").toPath();
        Files.write(generic.resolve("PLAY.EXE"), new byte[0]);
        assertEquals(DosGamePreset.GENERIC, DosGamePreset.detect(generic));
    }

    @Test
    public void ensuresDuke3dAutoConfigOnlyWhenMissingOrInvalid() throws Exception {
        Path duke = tmp.newFolder("duke-cfg").toPath();
        assertTrue(DosboxConfigHelper.ensureDuke3dConfig(duke));
        Path cfg = duke.resolve("DUKE3D.CFG");
        assertTrue(Files.isRegularFile(cfg));
        String content = new String(Files.readAllBytes(cfg), StandardCharsets.US_ASCII);
        assertTrue(content.contains("ScreenWidth = 320"));
        assertTrue(content.contains("ScreenHeight = 200"));
        assertTrue(content.contains("FXDevice = 13"));
        assertTrue(content.contains("MusicDevice = 13"));

        // 已有有效設定檔時不應覆寫
        assertFalse(DosboxConfigHelper.ensureDuke3dConfig(duke));
    }

    @Test
    public void parsesGogDosboxConfAutoexecAndPrioritizesLaunchOptions() throws Exception {
        Path gogDir = tmp.newFolder("gog-duke").toPath();
        Files.write(gogDir.resolve("SETUP.EXE"), new byte[0]);
        Files.write(gogDir.resolve("DUKE3D.EXE"), new byte[0]);
        String confText = "[dosbox]\n"
                + "machine=svga_s3\n"
                + "[autoexec]\n"
                + "@echo off\n"
                + "mount c \".\"\n"
                + "c:\n"
                + "cls\n"
                + "duke3d.exe\n"
                + "exit\n";
        Files.write(gogDir.resolve("dosbox_duke_single.conf"), confText.getBytes(StandardCharsets.UTF_8));

        List<String> cmds = DosboxConfigHelper.parseAutoexecCommands(gogDir.resolve("dosbox_duke_single.conf"));
        assertEquals(Collections.singletonList("duke3d.exe"), cmds);

        List<DosboxConfigHelper.LaunchOption> options = DosboxConfigHelper.discoverLaunchOptions(gogDir, DosGamePreset.DUKE3D);
        assertEquals(3, options.size());
        assertTrue(options.get(0).isFromGogConf());
        assertEquals("DUKE3D.EXE", options.get(1).primaryCommand());
        assertEquals("SETUP.EXE", options.get(2).primaryCommand());
    }

    @Test
    public void scansRootsAndPreserves4x3AspectRatio() throws Exception {
        Path root = tmp.newFolder("gog-root").toPath();
        Path sub = root.resolve("SimCity 2000");
        Files.createDirectories(sub);
        Files.write(sub.resolve("SC2000.EXE"), new byte[0]);

        List<DosGameEntry> scanned = DosGameScanner.scanRoots(Collections.singletonList(root));
        assertEquals(1, scanned.size());
        assertEquals(DosGamePreset.SIMCITY2000, scanned.get(0).preset());

        Rectangle wide = DosboxCanvasPanel.compute4x3Rect(1200, 600);
        assertEquals(new Rectangle(200, 0, 800, 600), wide);

        Rectangle tall = DosboxCanvasPanel.compute4x3Rect(600, 800);
        assertEquals(new Rectangle(0, 175, 600, 450), tall);
    }
}
