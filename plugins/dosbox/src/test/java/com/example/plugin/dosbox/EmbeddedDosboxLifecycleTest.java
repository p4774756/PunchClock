package com.example.plugin.dosbox;

import jdos.gui.EmbeddedDosboxHost;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EmbeddedDosboxLifecycleTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void startsRunsStopsAndRelaunchesCleanly() throws Exception {
        Path gameDir = tmp.newFolder("dos-batch").toPath();
        Files.write(gameDir.resolve("RUN1.BAT"), "@echo FIRST>OUT1.TXT\r\n".getBytes(StandardCharsets.US_ASCII));
        Files.write(gameDir.resolve("RUN2.BAT"), "@echo SECOND>OUT2.TXT\r\n".getBytes(StandardCharsets.US_ASCII));

        Path confDir = tmp.newFolder("conf").toPath();
        Path conf1 = confDir.resolve("run1.conf");
        DosboxConfigHelper.writeLaunchConf(conf1, gameDir, Collections.singletonList("RUN1.BAT"), DosGamePreset.GENERIC, true);

        CountDownLatch latch1 = new CountDownLatch(1);
        EmbeddedDosboxHost host1 = new EmbeddedDosboxHost();
        host1.start(conf1, true, () -> {}, t -> {}, reason -> latch1.countDown());
        assertTrue("第一次啟動應在 15 秒內正常結束", latch1.await(15, TimeUnit.SECONDS));
        assertFalse(host1.isRunning());
        assertTrue("DOS 批次檔應建立 OUT1.TXT", Files.isRegularFile(gameDir.resolve("OUT1.TXT")));

        // 第二次重啟並驗證 pause / resume / stop 後再次乾淨啟動
        Path conf2 = confDir.resolve("run2.conf");
        DosboxConfigHelper.writeLaunchConf(conf2, gameDir, Collections.singletonList("RUN2.BAT"), DosGamePreset.GENERIC, true);

        CountDownLatch latch2 = new CountDownLatch(1);
        EmbeddedDosboxHost host2 = new EmbeddedDosboxHost();
        host2.start(conf2, true, () -> {}, t -> {}, reason -> latch2.countDown());
        assertTrue("第二次重新啟動應在 15 秒內正常結束", latch2.await(15, TimeUnit.SECONDS));
        assertFalse(host2.isRunning());
        assertTrue("DOS 批次檔應建立 OUT2.TXT", Files.isRegularFile(gameDir.resolve("OUT2.TXT")));

        // 第三次：停在命令提示字元（無 exit），測試暫停、恢復與主動 stop()
        Path conf3 = confDir.resolve("stay.conf");
        String stayConf = "[sdl]\nfullscreen=false\n[dosbox]\nmachine=svga_s3\nmemsize=16\n"
                + "[mixer]\nnosound=true\n[autoexec]\n@echo off\n";
        Files.write(conf3, stayConf.getBytes(StandardCharsets.UTF_8));
        EmbeddedDosboxHost host3 = new EmbeddedDosboxHost();
        host3.start(conf3, true, () -> {}, t -> {}, reason -> {});
        Thread.sleep(600);
        assertTrue("模擬器應在執行中", host3.isRunning());
        host3.setPaused(true);
        assertTrue(host3.isPaused());
        Thread.sleep(150);
        host3.setPaused(false);
        assertFalse(host3.isPaused());
        host3.stop();
        assertFalse("主動 stop() 後模擬器應乾淨停止", host3.isRunning());
    }
}
