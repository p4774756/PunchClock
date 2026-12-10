package com.example.plugin.gb;

import eu.rekawek.coffeegb.memory.cart.battery.Battery;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * 電池存檔（#1668）：卡匣 SRAM 存成外掛資料夾裡的 {@code <代號>.sav}（有時鐘的 MBC3 卡匣後面接 44 bytes 時鐘資料）。
 * 模擬器執行緒呼叫 {@code saveRam*} 只更新記憶體並標記有變更，{@link #flush()} 才寫檔（先寫暫存檔再原子改名），
 * 由外掛在暫停、結束或切換遊戲時呼叫。所有方法都同步，可跨執行緒。
 */
final class SramBattery implements Battery {

    static final int CLOCK_BYTES = 11 * 4;

    private final Path file;
    private byte[] ram = new byte[0];
    private byte[] clock;
    private boolean dirty;

    SramBattery(Path file) {
        this.file = file;
    }

    Path file() {
        return file;
    }

    @Override
    public synchronized void loadRam(int[] target) {
        loadRamWithClock(target, null);
    }

    @Override
    public synchronized void saveRam(int[] source) {
        saveRamWithClock(source, null);
    }

    @Override
    public synchronized void loadRamWithClock(int[] target, long[] clockData) {
        byte[] data;
        try {
            data = Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            data = null;
        }
        if (data == null) {
            return;
        }
        int ramLen = Math.min(target.length, data.length);
        for (int i = 0; i < ramLen; i++) {
            target[i] = data[i] & 0xff;
        }
        ram = Arrays.copyOf(data, target.length);
        if (clockData != null && data.length >= target.length + CLOCK_BYTES) {
            ByteBuffer buf = ByteBuffer.wrap(data, target.length, CLOCK_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < clockData.length && buf.remaining() >= 4; i++) {
                clockData[i] = buf.getInt() & 0xffffffffL;
            }
            clock = Arrays.copyOfRange(data, target.length, target.length + CLOCK_BYTES);
        }
    }

    @Override
    public synchronized void saveRamWithClock(int[] source, long[] clockData) {
        byte[] next = new byte[source.length];
        for (int i = 0; i < source.length; i++) {
            next[i] = (byte) source[i];
        }
        byte[] nextClock = null;
        if (clockData != null) {
            ByteBuffer buf = ByteBuffer.allocate(CLOCK_BYTES).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 11; i++) {
                buf.putInt(i < clockData.length ? (int) clockData[i] : 0);
            }
            nextClock = buf.array();
        }
        if (!Arrays.equals(next, ram) || (nextClock != null && !Arrays.equals(nextClock, clock))) {
            ram = next;
            if (nextClock != null) {
                clock = nextClock;
            }
            dirty = true;
        }
    }

    /** 有變更才寫檔；寫失敗丟 {@link IOException}（呼叫端只記日誌，不跳窗）。 */
    synchronized boolean flushNow() throws IOException {
        if (!dirty) {
            return false;
        }
        byte[] out = clock == null ? ram : concat(ram, clock);
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), ".sav-", ".tmp");
        try {
            Files.write(tmp, out);
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        dirty = false;
        return true;
    }

    @Override
    public void flush() {
        try {
            flushNow();
        } catch (IOException ignored) {
            // 由外掛的 flushNow 呼叫端回報
        }
    }

    synchronized boolean isDirty() {
        return dirty;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }
}
