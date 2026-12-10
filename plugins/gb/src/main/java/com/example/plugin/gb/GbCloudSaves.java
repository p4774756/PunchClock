package com.example.plugin.gb;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * GB 的雲端存檔（#1668，接 {@code /api/cloud-saves}）：槽位 {@code gb-<代號>}，內容是一包只有 {@code <代號>.sav} 的 ZIP。
 * 還原時擋下不安全的 ZIP 路徑（zip-slip）、只接受 .sav，覆蓋前先把舊檔備份到外掛資料夾。
 */
final class GbCloudSaves {

    static final String SAVES_DIR = "saves";
    static final String BACKUP_DIR = "save-backups";
    static final long MAX_SAV_BYTES = 1024 * 1024;

    private GbCloudSaves() {
    }

    static String slotFor(String romKey) {
        String k = romKey == null || romKey.isEmpty() ? "game" : romKey;
        if (k.length() > 61) {
            k = k.substring(0, 61);
        }
        return "gb-" + k;
    }

    static Path savFile(Path dataDir, String romKey) {
        return dataDir.resolve(SAVES_DIR).resolve(romKey + ".sav");
    }

    /** 打包 .sav；沒有存檔時回傳 null。 */
    static byte[] bundle(Path sav, String romKey) throws IOException {
        if (!Files.isRegularFile(sav)) {
            return null;
        }
        byte[] data = Files.readAllBytes(sav);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            ZipEntry e = new ZipEntry(romKey + ".sav");
            e.setTime(0);
            z.putNextEntry(e);
            z.write(data);
            z.closeEntry();
        }
        return bos.toByteArray();
    }

    /** 從雲端 ZIP 取出 .sav 內容（只接受安全路徑的 .sav，取第一個）。 */
    static byte[] extract(byte[] zip) throws IOException {
        byte[] found = null;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (!RomFiles.isSafeEntryName(e.getName())) {
                    throw new IOException("雲端存檔內有不安全的路徑：" + e.getName());
                }
                if (found == null && !e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).endsWith(".sav")) {
                    byte[] b = in.readNBytes((int) MAX_SAV_BYTES + 1);
                    if (b.length > MAX_SAV_BYTES) {
                        throw new IOException("雲端存檔太大");
                    }
                    found = b;
                }
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("雲端存檔格式不正確", ex);
        }
        if (found == null) {
            throw new IOException("雲端存檔裡沒有 .sav");
        }
        return found;
    }

    /** 寫入 .sav（舊檔先備份到 {@code backupDir}），原子改名。 */
    static void restore(byte[] sav, Path target, Path backupDir) throws IOException {
        Files.createDirectories(target.getParent());
        if (Files.isRegularFile(target)) {
            Files.createDirectories(backupDir);
            Files.copy(target, backupDir.resolve(target.getFileName() + "." + System.currentTimeMillis() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        Path tmp = Files.createTempFile(target.getParent(), ".sav-", ".tmp");
        try {
            Files.write(tmp, sav);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String sha256(byte[] data) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : h) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String fileSha(Path f) throws IOException {
        return Files.isRegularFile(f) ? sha256(Files.readAllBytes(f)) : "";
    }
}
