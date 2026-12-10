package com.example.plugin.gb;

import eu.rekawek.coffeegb.Gameboy;
import eu.rekawek.coffeegb.memory.cart.Cartridge;
import eu.rekawek.coffeegb.serial.SerialEndpoint;

import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * 跑一片卡匣的模擬器執行緒（#1668）：自己控制節奏——每個畫面（70224 個時脈）跑完就睡到下一格（約 59.7 fps），
 * 不忙等；暫停時執行緒等著不吃 CPU。按鍵佇列在每個畫面開始前套用。
 */
final class GbEngine {

    static final int TICKS_PER_FRAME = 70224;
    static final long FRAME_NANOS = 1_000_000_000L * TICKS_PER_FRAME / Gameboy.TICKS_PER_SEC;

    private final Gameboy gameboy;
    private final Cartridge cartridge;
    private final GbKeys keys;
    private final GbSound sound;
    private final Object lock = new Object();
    private volatile boolean paused;
    private volatile boolean stopped;
    private volatile boolean throttle = true;
    private volatile long frames;
    private Thread thread;

    GbEngine(byte[] rom, SramBattery battery, GbScreen screen, GbKeys keys, GbSound sound) {
        this.cartridge = new Cartridge(rom, battery);
        this.keys = keys;
        this.sound = sound;
        this.gameboy = new Gameboy(cartridge, screen, keys, sound, SerialEndpoint.NULL_ENDPOINT);
    }

    Cartridge cartridge() {
        return cartridge;
    }

    /** 開始執行；{@code onEnded} 在模擬器執行緒結束時呼叫（錯誤時帶例外，正常結束為 null）。 */
    void start(Consumer<Throwable> onEnded) {
        thread = new Thread(() -> {
            Throwable error = null;
            try {
                loop();
            } catch (Throwable t) {
                error = t;
            } finally {
                sound.close();
            }
            if (onEnded != null) {
                onEnded.accept(error);
            }
        }, "syshelper-gb");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    private void loop() throws InterruptedException {
        long next = System.nanoTime();
        while (!stopped) {
            if (paused) {
                synchronized (lock) {
                    while (paused && !stopped) {
                        lock.wait(500);
                    }
                }
                next = System.nanoTime();
                continue;
            }
            keys.drain();
            for (int i = 0; i < TICKS_PER_FRAME; i++) {
                gameboy.tick();
            }
            frames++;
            if (throttle) {
                next += FRAME_NANOS;
                long wait = next - System.nanoTime();
                if (wait > 0) {
                    LockSupport.parkNanos(wait);
                } else if (wait < -FRAME_NANOS * 5) {
                    next = System.nanoTime(); // 落後太多就不追（例如剛從睡眠喚醒）
                }
            }
        }
    }

    void setPaused(boolean p) {
        paused = p;
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    boolean isPaused() {
        return paused;
    }

    /** 測試用：不限速跑。 */
    void setThrottle(boolean on) {
        throttle = on;
    }

    long frames() {
        return frames;
    }

    /** 停止並等執行緒結束（最多 {@code waitMs} 毫秒）。 */
    void stop(long waitMs) {
        stopped = true;
        setPaused(false);
        Thread t = thread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    boolean isAlive() {
        Thread t = thread;
        return t != null && t.isAlive();
    }
}
