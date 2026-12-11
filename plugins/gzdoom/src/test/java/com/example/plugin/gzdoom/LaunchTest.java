package com.example.plugin.gzdoom;

import org.junit.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1727 啟動參數：-iwad、-savedir、-config、視窗化、靜音，且不跳出選遊戲視窗。 */
public class LaunchTest {

    private final Path home = Path.of("/tmp/gz-home").toAbsolutePath();
    private final Path exe = home.resolve("engine/GZDoom.app/Contents/MacOS/gzdoom");
    private final Path iwad = home.resolve("iwads/doom2.wad");

    @Test
    public void windowedAndMuted() {
        List<String> cmd = Launch.command(exe, iwad, Launch.saveDir(home, iwad), Launch.config(home), true, true);
        assertEquals(exe.toString(), cmd.get(0));
        assertEquals(List.of("-iwad", iwad.toString(), "-savedir", home.resolve("saves/doom2").toString(),
                "-config", home.resolve("gzdoom-syshelper.ini").toString(), "+vid_fullscreen", "0",
                "-nosound", "-nomusic", "-nostartup", "+showendoom", "0", "+queryiwad", "0"), cmd.subList(1, cmd.size()));
    }

    @Test
    public void fullscreenWithSound() {
        List<String> cmd = Launch.command(exe, iwad, Launch.saveDir(home, iwad), Launch.config(home), false, false);
        assertEquals("1", cmd.get(cmd.indexOf("+vid_fullscreen") + 1));
        assertFalse(cmd.contains("-nosound"));
        assertFalse(cmd.contains("-nomusic"));
        assertTrue(cmd.contains("-iwad"));
    }

    @Test
    public void writesConfigOnceWithWindowedDefault() throws Exception {
        Path dir = java.nio.file.Files.createTempDirectory("gzcfg");
        Path cfg = dir.resolve("gzdoom-syshelper.ini");
        Launch.prepareConfig(cfg, true);
        String ini = java.nio.file.Files.readString(cfg);
        assertTrue(ini.startsWith("[GlobalSettings]"));
        assertTrue(ini.contains("vid_fullscreen=false"));
        assertTrue(ini.contains("showendoom=0"));
        java.nio.file.Files.writeString(cfg, "[GlobalSettings]\nvid_fullscreen=true\n");
        Launch.prepareConfig(cfg, true);
        assertTrue("玩家自己的設定不覆蓋", java.nio.file.Files.readString(cfg).contains("vid_fullscreen=true"));
        Archives.deleteTree(dir);
    }

    @Test
    public void savesAndCloudSlotsArePerIwad() {
        assertEquals("gzdoom-doom2", Launch.cloudSlot(iwad));
        assertEquals("gzdoom-freedoom1", Launch.cloudSlot(Path.of("freedoom1.wad")));
        assertTrue(Launch.cloudSlot(Path.of("Some Very Long Name With Spaces And More Characters Ok.wad"))
                .matches("[A-Za-z0-9._-]{1,64}"));
        assertTrue(Launch.isSaveFile("save00.zds"));
        assertTrue(Launch.isSaveFile("AUTO0.ZDS"));
        assertFalse("不打包遊戲資料", Launch.isSaveFile("doom2.wad"));
        assertFalse(Launch.isSaveFile("sub/save00.zds"));
    }
}
