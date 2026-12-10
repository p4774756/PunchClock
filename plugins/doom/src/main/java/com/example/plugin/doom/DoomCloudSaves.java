package com.example.plugin.doom;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Doom 雲端存檔的打包與還原（#1661）。引擎的存檔 {@code doomsav0.dsg}～ 與按鍵設定
 * （Windows 是 {@code default.cfg}、macOS／Linux 是 {@code .doomrc}）都在 {@link WadFiles#engineDir} 裡，
 * 一共只有幾十 KB，整包打成一個 ZIP 放到槽位 {@code doom-<WAD 主檔名>}。
 *
 * <p>還原時只接受這幾種檔名、沒有資料夾，ZIP 內任何其他路徑（含 {@code ../}）一律拒絕；
 * 要覆蓋的本機檔案先複製到 {@code cloud-backup/<時間>/}。
 */
final class DoomCloudSaves {

    static final Pattern SAVE_FILE = Pattern.compile("doomsav[0-9]{1,2}\\.dsg");
    static final List<String> CONFIG_FILES = List.of("default.cfg", ".doomrc");
    static final long MAX_BYTES = 5L * 1024 * 1024;
    static final String BACKUP_DIR = "cloud-backup";
    /** 備份最多留幾份。 */
    static final int BACKUP_KEEP = 5;

    private DoomCloudSaves() {
    }

    /** 槽位名稱：{@code doom-} 加上 WAD 主檔名（只留英數 . _ -、小寫）。 */
    static String slotFor(Path wad) {
        if (wad == null || wad.getFileName() == null) {
            return null;
        }
        String file = wad.getFileName().toString();
        int dot = file.lastIndexOf('.');
        String stem = (dot > 0 ? file.substring(0, dot) : file).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9._-]", "_").replaceAll("^[.]+", "");
        if (stem.isEmpty()) {
            stem = "wad";
        }
        if (stem.length() > 59) {
            stem = stem.substring(0, 59);
        }
        return "doom-" + stem;
    }

    static boolean isSyncedName(String name) {
        return name != null && (SAVE_FILE.matcher(name).matches() || CONFIG_FILES.contains(name));
    }

    /** 要同步的本機檔案（依檔名排序）。 */
    static List<Path> localFiles(Path engineDir) throws IOException {
        List<Path> out = new ArrayList<>();
        if (engineDir == null || !Files.isDirectory(engineDir)) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(engineDir)) {
            for (Path p : ds) {
                if (isSyncedName(p.getFileName().toString()) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
                    out.add(p);
                }
            }
        }
        out.sort(Comparator.comparing(p -> p.getFileName().toString()));
        return out;
    }

    /** 本機有沒有任何遊戲存檔（只有設定檔不算）。 */
    static boolean hasLocalSaves(Path engineDir) throws IOException {
        for (Path p : localFiles(engineDir)) {
            if (SAVE_FILE.matcher(p.getFileName().toString()).matches()) {
                return true;
            }
        }
        return false;
    }

    /** 打包成 ZIP；沒有任何存檔時回傳 null（只有設定檔不上傳）。 */
    static byte[] bundle(Path engineDir) throws IOException {
        if (!hasLocalSaves(engineDir)) {
            return null;
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (Path p : localFiles(engineDir)) {
                ZipEntry e = new ZipEntry(p.getFileName().toString());
                e.setTime(Files.getLastModifiedTime(p).toMillis());
                zos.putNextEntry(e);
                Files.copy(p, zos);
                zos.closeEntry();
            }
        }
        byte[] zip = bos.toByteArray();
        if (zip.length > MAX_BYTES) {
            throw new IOException("存檔超過 5 MB，未上傳");
        }
        return zip;
    }

    /**
     * 把雲端 ZIP 還原到 {@code engineDir}，回傳寫入的檔名。先完整驗證（檔名白名單、大小），
     * 全部沒問題才備份並寫入，所以壞掉的 ZIP 不會動到本機任何檔案。
     */
    static List<String> restore(byte[] zip, Path engineDir, Path backupRoot) throws IOException {
        List<String> names = new ArrayList<>();
        List<byte[]> contents = new ArrayList<>();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                String name = e.getName();
                if (e.isDirectory() || !isSyncedName(name)) {
                    throw new IOException("雲端存檔內有不認得的檔案：" + name);
                }
                if (names.contains(name)) {
                    throw new IOException("雲端存檔內有重複的檔案：" + name);
                }
                byte[] data = readLimited(in, MAX_BYTES - total);
                total += data.length;
                names.add(name);
                contents.add(data);
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("雲端存檔格式不正確", ex);
        }
        if (names.isEmpty()) {
            throw new IOException("雲端存檔是空的");
        }
        Files.createDirectories(engineDir);
        backup(engineDir, names, backupRoot);
        for (int i = 0; i < names.size(); i++) {
            Path target = engineDir.resolve(names.get(i));
            Path tmp = Files.createTempFile(engineDir, ".cloud-", ".tmp");
            try {
                Files.write(tmp, contents.get(i));
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        return names;
    }

    private static byte[] readLimited(ZipInputStream in, long remaining) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (bos.size() + n > remaining) {
                throw new IOException("雲端存檔解開後太大");
            }
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /** 把會被覆蓋的本機檔案（含所有現有存檔）複製一份到備份資料夾，只留最近幾份。 */
    static Path backup(Path engineDir, List<String> incoming, Path backupRoot) throws IOException {
        List<Path> existing = new ArrayList<>();
        for (Path p : localFiles(engineDir)) {
            existing.add(p);
        }
        if (existing.isEmpty() || backupRoot == null) {
            return null;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        Path dir = backupRoot.resolve(stamp);
        Files.createDirectories(dir);
        for (Path p : existing) {
            Files.copy(p, dir.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.COPY_ATTRIBUTES);
        }
        prune(backupRoot);
        return dir;
    }

    private static void prune(Path backupRoot) throws IOException {
        List<Path> dirs = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(backupRoot)) {
            for (Path p : ds) {
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    dirs.add(p);
                }
            }
        }
        dirs.sort(Comparator.comparing(p -> p.getFileName().toString()));
        while (dirs.size() > BACKUP_KEEP) {
            Path old = dirs.remove(0);
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(old)) {
                for (Path f : ds) {
                    Files.deleteIfExists(f);
                }
            }
            Files.deleteIfExists(old);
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
}
