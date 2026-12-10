package com.example.plugin.dosbox;

import org.junit.Test;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class DosConfigTest {

    private static final Path DIR = Paths.get("games dir").toAbsolutePath();

    @Test
    public void mutedByDefaultAndMountsC() {
        String conf = DosConfig.build(DIR, null, false);
        assertTrue(conf, conf.contains("[mixer]\nnosound=true\n"));
        assertTrue(conf, conf.contains("pcspeaker=false"));
        assertTrue(conf, conf.contains("mpu401=none"));
        assertTrue("靜音時不開 MIDI 合成器", conf.contains("mididevice=none"));
        assertTrue(conf, conf.contains("fullscreen=false"));
        assertTrue(conf, conf.contains("autolock=false"));
        assertTrue(conf, conf.contains("mount c \"" + DIR.normalize() + "\"\nc:\n"));
        assertFalse(conf, conf.contains("cd \\"));
    }

    @Test
    public void runsProgramInItsFolder() {
        String conf = DosConfig.build(DIR, "pal\\pal.exe", true);
        assertTrue(conf, conf.contains("nosound=false"));
        assertTrue(conf, conf.contains("c:\ncd \\PAL\nPAL.EXE\n"));
        String top = DosConfig.build(DIR, "GO.BAT", false);
        assertTrue(top, top.contains("c:\nGO.BAT\n"));
    }

    @Test
    public void rejectsQuoteInPath() {
        try {
            DosConfig.build(Paths.get("/tmp/a\"b"), null, false);
            fail();
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
