package com.example.plugin.gb;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 測試用的自製 ROM（不含任何商業遊戲）。 */
final class TestRoms {

    static final int[] LOGO = {
            0xCE, 0xED, 0x66, 0x66, 0xCC, 0x0D, 0x00, 0x0B, 0x03, 0x73, 0x00, 0x83, 0x00, 0x0C, 0x00, 0x0D,
            0x00, 0x08, 0x11, 0x1F, 0x88, 0x89, 0x00, 0x0E, 0xDC, 0xCC, 0x6E, 0xE6, 0xDD, 0xDD, 0xD9, 0x99,
            0xBB, 0xBB, 0x67, 0x63, 0x6E, 0x0E, 0xEC, 0xCC, 0xDD, 0xDC, 0x99, 0x9F, 0xBB, 0xB9, 0x33, 0x3E};

    /** 同步執行背景工作（在呼叫端執行緒上）；回呼可為 null，跟核心的 runInBackground 一樣。 */
    static final GbPanel.Background SYNC = new GbPanel.Background() {
        @Override
        public <T> void run(Callable<T> work, Consumer<? super T> onDone, Consumer<? super Throwable> onError) {
            T r;
            try {
                r = work.call();
            } catch (Throwable t) {
                if (onError != null) {
                    onError.accept(t);
                }
                return;
            }
            if (onDone != null) {
                onDone.accept(r);
            }
        }
    };

    private TestRoms() {
    }

    /**
     * 32 KB 的 MBC1＋RAM＋電池卡匣：開機後打開 RAM、把 {@code value} 寫到 0xA000、關掉 RAM（觸發存檔），然後原地打轉。
     */
    static byte[] sramWriter(String title, boolean color, int value) {
        byte[] rom = header(title, color, 0x03, 0x02);
        int[] code = {
                0x3E, 0x0A, 0xEA, 0x00, 0x00,          // LD A,0x0A ; LD (0x0000),A → 開 RAM
                0x3E, value & 0xff, 0xEA, 0x00, 0xA0,  // LD A,v ; LD (0xA000),A
                0xAF, 0xEA, 0x00, 0x00,                // XOR A ; LD (0x0000),A → 關 RAM（寫回電池）
                0x18, 0xFE};                           // JR -2
        put(rom, 0x150, code);
        return rom;
    }

    /** 沒電池的 ROM-only 卡匣，只是原地打轉。 */
    static byte[] romOnly(String title, boolean color) {
        byte[] rom = header(title, color, 0x00, 0x00);
        put(rom, 0x150, new int[] {0x18, 0xFE});
        return rom;
    }

    private static byte[] header(String title, boolean color, int type, int ramSize) {
        byte[] rom = new byte[0x8000];
        put(rom, 0x100, new int[] {0x00, 0xC3, 0x50, 0x01}); // NOP ; JP 0x0150
        put(rom, 0x104, LOGO);
        byte[] t = title.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(t, 0, rom, 0x134, Math.min(t.length, 11));
        rom[0x143] = (byte) (color ? 0x80 : 0x00);
        rom[0x147] = (byte) type;
        rom[0x148] = 0x00;
        rom[0x149] = (byte) ramSize;
        int sum = 0;
        for (int i = 0x134; i <= 0x14C; i++) {
            sum = sum - (rom[i] & 0xff) - 1;
        }
        rom[0x14D] = (byte) sum;
        return rom;
    }

    private static void put(byte[] rom, int at, int[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            rom[at + i] = (byte) bytes[i];
        }
    }

    static Path write(Path file, byte[] data) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, data);
        return file;
    }

    static Path zip(Path file, String[] names, byte[][] data) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream z = new ZipOutputStream(out)) {
            for (int i = 0; i < names.length; i++) {
                z.putNextEntry(new ZipEntry(names[i]));
                if (data[i] != null) {
                    z.write(data[i]);
                }
                z.closeEntry();
            }
        }
        return file;
    }

    static String sha(byte[] b) {
        return GbCloudSaves.sha256(b);
    }
}
