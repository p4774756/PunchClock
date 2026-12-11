package com.example.plugin.classicgames;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 《暗黑破壞神 1》：資料檔檢查、啟動參數、diablo.ini 視窗化／靜音、存檔過濾、找執行檔。 */
public class DevilutionXGameTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final DevilutionXGame g = new DevilutionXGame();

    @Test
    public void validatesDataFile() throws Exception {
        assertFalse(g.checkData(null).ok);
        assertFalse(g.checkData(tmp.getRoot().toPath().resolve("missing/DIABDAT.MPQ")).ok);
        Path wrong = TestSupport.mpq(tmp.newFolder("w").toPath().resolve("hellfire.mpq"), 2 * 1024 * 1024);
        DataCheck c = g.checkData(wrong);
        assertFalse(c.ok);
        assertTrue(c.message, c.message.contains("DIABDAT.MPQ"));
        Path small = TestSupport.mpq(tmp.newFolder("s").toPath().resolve("DIABDAT.MPQ"), 1000);
        assertTrue(g.checkData(small).message.contains("太小"));
        Path notMpq = tmp.newFolder("n").toPath().resolve("DIABDAT.MPQ");
        Files.write(notMpq, new byte[2 * 1024 * 1024]);
        assertTrue(g.checkData(notMpq).message.contains("不是有效的 MPQ"));

        DataCheck full = g.checkData(TestSupport.mpq(tmp.newFolder("f").toPath().resolve("DIABDAT.MPQ"), 2 * 1024 * 1024));
        assertTrue(full.ok);
        assertEquals(DevilutionXGame.VARIANT_FULL, full.variant);
        DataCheck lower = g.checkData(TestSupport.mpq(tmp.newFolder("l").toPath().resolve("diabdat.mpq"), 2 * 1024 * 1024));
        assertTrue("檔名不分大小寫", lower.ok);
        DataCheck spawn = g.checkData(TestSupport.mpq(tmp.newFolder("p").toPath().resolve("spawn.mpq"), 2 * 1024 * 1024));
        assertTrue(spawn.ok);
        assertEquals(DevilutionXGame.VARIANT_SPAWN, spawn.variant);
    }

    @Test
    public void mpqHeaderMayBeAtSectorOffset() throws Exception {
        Path f = tmp.newFile("DIABDAT.MPQ").toPath();
        byte[] b = new byte[2 * 1024 * 1024];
        b[1024] = 'M';
        b[1025] = 'P';
        b[1026] = 'Q';
        b[1027] = 0x1A;
        Files.write(f, b);
        assertTrue(DevilutionXGame.isMpq(f));
    }

    private LaunchContext ctx(Path data, boolean windowed, boolean muted) {
        Path home = tmp.getRoot().toPath().resolve("classic-games/devilutionx");
        return new LaunchContext(Platform.MAC_X64, home.resolve("engine/devilutionx.app/Contents/MacOS/devilutionx"),
                home, data, g.checkData(data), windowed, muted);
    }

    @Test
    public void buildsCommandForFullAndSpawn() throws Exception {
        Path full = TestSupport.mpq(tmp.newFolder("games", "diablo").toPath().resolve("DIABDAT.MPQ"), 2 * 1024 * 1024);
        LaunchContext c = ctx(full, true, true);
        List<String> cmd = g.command(c);
        assertEquals(c.executable.toString(), cmd.get(0));
        assertEquals(List.of("--data-dir", full.getParent().toString(),
                "--save-dir", c.gameHome.resolve("saves").toString(),
                "--config-dir", c.gameHome.resolve("config").toString(), "--diablo"), cmd.subList(1, cmd.size()));

        Path spawn = TestSupport.mpq(tmp.newFolder("spawn").toPath().resolve("spawn.mpq"), 2 * 1024 * 1024);
        List<String> s = g.command(ctx(spawn, true, true));
        assertEquals("--spawn", s.get(s.size() - 1));
    }

    @Test
    public void prepareWritesWindowedAndMuteToIniKeepingOtherSettings() throws Exception {
        Path full = TestSupport.mpq(tmp.newFolder("d").toPath().resolve("DIABDAT.MPQ"), 2 * 1024 * 1024);
        LaunchContext c = ctx(full, true, true);
        Path ini = c.gameHome.resolve("config/diablo.ini");
        Files.createDirectories(ini.getParent());
        Files.write(ini, "[Graphics]\nFullscreen=1\nWidth=640\n\n[Game]\nRun in Town = 1\n".getBytes());
        g.prepare(c);
        IniFile f = IniFile.load(ini);
        assertEquals("0", f.get("Graphics", "Fullscreen"));
        assertEquals("640", f.get("Graphics", "Width"));
        assertEquals("1", f.get("Game", "Run in Town"));
        assertEquals("-1600", f.get("Audio", "Sound Volume"));
        assertEquals("-1600", f.get("Audio", "Music Volume"));
        assertTrue(Files.isDirectory(c.gameHome.resolve("saves")));

        g.prepare(ctx(full, false, false));
        f = IniFile.load(ini);
        assertEquals("1", f.get("Graphics", "Fullscreen"));
        assertEquals("取消靜音時恢復音量", "0", f.get("Audio", "Sound Volume"));

        f.set("Audio", "Music Volume", "-400");
        f.save(ini);
        g.prepare(ctx(full, true, false));
        assertEquals("使用者自己調的音量不動", "-400", IniFile.load(ini).get("Audio", "Music Volume"));
    }

    @Test
    public void onlySvFilesAreSaves() {
        assertTrue(g.isSaveFile("single_0.sv"));
        assertTrue(g.isSaveFile("SPAWN_1.SV"));
        assertTrue(g.isSaveFile("single_0.hsv"));
        assertTrue(g.isSaveFile("stash.sv"));
        assertFalse(g.isSaveFile("diablo.ini"));
        assertFalse(g.isSaveFile("DIABDAT.MPQ"));
        assertFalse(g.isSaveFile("backup/single_0.sv"));
        assertFalse(g.isSaveFile(".single_0.sv"));
        assertEquals("native-devilutionx", g.cloudSlot());
        assertTrue(g.cloudSlot().matches("[A-Za-z0-9._-]{1,64}"));
    }

    @Test
    public void findsExecutableInMacBundleAndWindowsFolder() throws Exception {
        Path mac = tmp.newFolder("mac").toPath();
        assertNull(g.findExecutable(mac, Platform.MAC_X64));
        Path bin = mac.resolve("devilutionx.app/Contents/MacOS/devilutionx");
        Files.createDirectories(bin.getParent());
        Files.write(bin, new byte[] {1});
        assertEquals(bin, g.findExecutable(mac, Platform.MAC_X64));

        Path win = tmp.newFolder("win").toPath();
        Path exe = win.resolve("devilutionx/devilutionx.exe");
        Files.createDirectories(exe.getParent());
        Files.write(exe, new byte[] {1});
        assertNotNull(g.findExecutable(win, Platform.WINDOWS_X64));
        assertNull("Linux 不支援", g.findExecutable(win, Platform.LINUX_X64));
    }
}
