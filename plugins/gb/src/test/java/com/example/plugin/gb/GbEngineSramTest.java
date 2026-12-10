package com.example.plugin.gb;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Rectangle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1668 模擬器核心跑自製 ROM：SRAM 寫進 dataDir 的 .sav、重開讀得回來、暫停真的停、整數倍放大。 */
public class GbEngineSramTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void waitFor(java.util.function.BooleanSupplier cond, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!cond.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
    }

    @Test
    public void gameWritesSramAndItSurvivesRestart() throws Exception {
        Path sav = GbCloudSaves.savFile(tmp.getRoot().toPath(), "sram_test");
        byte[] rom = TestRoms.sramWriter("SRAMTEST", false, 0x42);
        SramBattery battery = new SramBattery(sav);
        GbScreen screen = new GbScreen();
        GbSound sound = new GbSound();
        GbEngine engine = new GbEngine(rom, battery, screen, new GbKeys(), sound);
        assertTrue(engine.cartridge().hasBattery());
        assertFalse(engine.cartridge().isGbc());
        engine.setThrottle(false);
        AtomicReference<Throwable> err = new AtomicReference<>();
        engine.start(err::set);
        waitFor(() -> battery.isDirty() && engine.frames() > 3, 10_000);
        engine.stop(3000);
        assertFalse(engine.isAlive());
        assertNull(err.get());
        assertTrue(engine.frames() > 3);
        assertTrue("LCD 有畫出畫面", screen.frames() > 0);
        assertTrue(battery.flushNow());
        assertFalse(battery.flushNow());
        byte[] data = Files.readAllBytes(sav);
        assertEquals(0x2000, data.length);
        assertEquals(0x42, data[0] & 0xff);
        // 靜音預設：沒開聲音就不會開音訊裝置
        assertFalse(sound.enabled());
        assertFalse(sound.lineOpen());

        // 重開：電池讀回 0x42，寫同樣的值不算變更
        SramBattery again = new SramBattery(sav);
        int[] ram = new int[0x2000];
        again.loadRam(ram);
        assertEquals(0x42, ram[0]);
        again.saveRam(ram);
        assertFalse(again.isDirty());
        ram[1] = 7;
        again.saveRam(ram);
        assertTrue(again.isDirty());
    }

    @Test
    public void pauseStopsFramesAndColorFlagIsDetected() throws Exception {
        GbScreen screen = new GbScreen();
        GbEngine engine = new GbEngine(TestRoms.romOnly("PAUSE", true),
                new SramBattery(tmp.getRoot().toPath().resolve("x.sav")), screen, new GbKeys(), new GbSound());
        assertTrue(engine.cartridge().isGbc());
        assertFalse(engine.cartridge().hasBattery());
        engine.setThrottle(false);
        engine.setPaused(true);
        engine.start(null);
        Thread.sleep(150);
        assertEquals(0, engine.frames());
        engine.setPaused(false);
        waitFor(() -> engine.frames() > 2, 10_000);
        engine.setPaused(true);
        Thread.sleep(100);
        long f = engine.frames();
        Thread.sleep(150);
        assertEquals(f, engine.frames());
        engine.stop(3000);
        assertFalse(engine.isAlive());
    }

    @Test
    public void throttledEngineRunsNearSixtyFps() throws Exception {
        GbEngine engine = new GbEngine(TestRoms.romOnly("SPEED", false),
                new SramBattery(tmp.getRoot().toPath().resolve("y.sav")), new GbScreen(), new GbKeys(), new GbSound());
        engine.start(null);
        Thread.sleep(1000);
        long f = engine.frames();
        engine.stop(3000);
        assertTrue("一秒約 60 格，不能狂跑：" + f, f <= 75);
    }

    @Test
    public void integerScalingKeepsAspect() {
        assertEquals(new Rectangle(0, 0, 160, 144), GbScreen.fit(160, 144));
        Rectangle r = GbScreen.fit(800, 600);
        assertEquals(640, r.width);   // 4 倍
        assertEquals(576, r.height);
        assertEquals((800 - 640) / 2, r.x);
        assertEquals((600 - 576) / 2, r.y);
        Rectangle small = GbScreen.fit(100, 100);
        assertTrue(small.width <= 100 && small.height <= 100 && small.width > 0);
        assertEquals(160.0 / 144.0, (double) small.width / small.height, 0.02);
    }
}
