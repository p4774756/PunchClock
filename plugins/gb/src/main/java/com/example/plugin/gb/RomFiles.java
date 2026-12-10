package com.example.plugin.gb;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 讀 GB／GBC ROM（#1668）：直接選 .gb／.gbc，或從 .zip 裡挑第一個 .gb／.gbc（只在記憶體裡讀，不解壓到硬碟）。
 * ZIP 條目路徑不安全（zip-slip：絕對路徑、磁碟代號、{@code ..}）就整包拒絕；ROM 太小、太大或標頭不對也拒絕。
 */
final class RomFiles {

    /** GB／GBC 卡匣最大 8 MB。 */
    static final int MAX_ROM_BYTES = 8 * 1024 * 1024;
    static final int MIN_ROM_BYTES = 0x150;
    static final int MAX_ZIP_ENTRIES = 2000;

    /** 讀到的 ROM。 */
    static final class Rom {
        final byte[] bytes;
        /** ROM 在 ZIP 裡的檔名（直接選檔時就是檔名）。 */
        final String entryName;

        Rom(byte[] bytes, String entryName) {
            this.bytes = bytes;
            this.entryName = entryName;
        }

        /** 卡匣標頭裡的標題（0x134–0x143）。 */
        String title() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0x134; i < 0x144 && i < bytes.length; i++) {
                int c = bytes[i] & 0xff;
                if (c == 0 || (i == 0x143 && (c == 0x80 || c == 0xc0))) {
                    break;
                }
                if (c >= 0x20 && c < 0x7f) {
                    sb.append((char) c);
                }
            }
            return sb.toString().trim();
        }

        /** 標頭標示支援 GBC。 */
        boolean isColor() {
            int f = bytes[0x143] & 0xff;
            return f == 0x80 || f == 0xc0;
        }
    }

    private RomFiles() {
    }

    static boolean isRomName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".gb") || n.endsWith(".gbc");
    }

    static boolean isSupported(Path p) {
        if (p == null || p.getFileName() == null) {
            return false;
        }
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return isRomName(n) || n.endsWith(".zip");
    }

    /** 讀 ROM；不支援、不安全或壞掉的檔案丟 {@link IOException}（訊息為中文，可直接顯示）。 */
    static Rom load(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            throw new IOException("找不到 ROM 檔");
        }
        String name = file.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            return fromZip(file);
        }
        if (!isRomName(name)) {
            throw new IOException("請選擇 .gb、.gbc 或內含 ROM 的 .zip");
        }
        if (Files.size(file) > MAX_ROM_BYTES) {
            throw new IOException("ROM 太大（GB／GBC 最大 8 MB）");
        }
        byte[] b = Files.readAllBytes(file);
        check(b);
        return new Rom(b, name);
    }

    private static Rom fromZip(Path zip) throws IOException {
        Rom found = null;
        int count = 0;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (++count > MAX_ZIP_ENTRIES) {
                    throw new IOException("ZIP 檔案數量太多");
                }
                String entry = e.getName();
                if (!isSafeEntryName(entry)) {
                    throw new IOException("ZIP 內有不安全的路徑：" + entry);
                }
                if (found == null && !e.isDirectory() && isRomName(entry)) {
                    byte[] b = readLimited(in, MAX_ROM_BYTES);
                    check(b);
                    String base = entry.replace('\\', '/');
                    found = new Rom(b, base.substring(base.lastIndexOf('/') + 1));
                }
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("不是有效的 ZIP 檔", ex);
        }
        if (found == null) {
            throw new IOException("ZIP 裡找不到 .gb／.gbc ROM");
        }
        return found;
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        byte[] b = in.readNBytes(max + 1);
        if (b.length > max) {
            throw new IOException("ROM 太大（GB／GBC 最大 8 MB）");
        }
        return b;
    }

    private static void check(byte[] b) throws IOException {
        if (b.length < MIN_ROM_BYTES) {
            throw new IOException("不是有效的 GB／GBC ROM（檔案太小）");
        }
    }

    /** ZIP 條目是否安全：不能是絕對路徑、磁碟代號或含 {@code ..}。 */
    static boolean isSafeEntryName(String name) {
        if (name == null || name.isEmpty() || name.indexOf('\0') >= 0) {
            return false;
        }
        String n = name.replace('\\', '/');
        if (n.startsWith("/") || n.matches("^[A-Za-z]:.*")) {
            return false;
        }
        for (String part : n.split("/")) {
            if ("..".equals(part)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 這片遊戲的代號（存檔檔名與雲端存檔槽用）：跟雲端遊戲庫代號同一套規則，
     * 所以本機的「Pokemon Crystal.gbc」與從雲端下載的 {@code pokemon_crystal.gbc} 共用同一份存檔。
     */
    static String romKey(Path source) {
        return GameRemote.suggestId(source == null || source.getFileName() == null ? "game"
                : source.getFileName().toString());
    }
}
