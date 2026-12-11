package com.example.plugin.classicgames;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 雲端存檔打包與還原（#1701）：只收存檔資料夾裡遊戲認得的存檔檔（例如《重裝武力》SaveGame 裡的 {@code .sav}），
 * 不碰遊戲資料。同樣內容打出來的 ZIP 位元組相同（固定排序與時間），用 sha256 判斷有沒有變。
 */
final class SaveBundle {

    /** 與伺服器單一槽位上限相同。 */
    static final long MAX_BYTES = 5L * 1024 * 1024;
    static final int BACKUP_KEEP = 5;
    private static final long FIXED_TIME = 946684800000L; // 2000-01-01

    /** 存檔太大，伺服器不會收。 */
    static final class TooLarge extends IOException {
        TooLarge(long size) {
            super("存檔共 " + (size / 1024) + " KB，超過雲端單一存檔槽上限 5 MB");
        }
    }

    private SaveBundle() {
    }

    /** 存檔資料夾裡要同步的檔案：相對路徑（{@code /} 分隔）→ 檔案；不跟隨捷徑、最多 4 層。 */
    static Map<String, Path> files(Path saveDir, Predicate<String> isSave) throws IOException {
        Map<String, Path> out = new TreeMap<>();
        if (saveDir == null || !Files.isDirectory(saveDir)) {
            return out;
        }
        Path base = saveDir.toAbsolutePath().normalize();
        Files.walkFileTree(base, java.util.EnumSet.noneOf(java.nio.file.FileVisitOption.class), 4,
                new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (attrs.isRegularFile()) {
                            String rel = base.relativize(file).toString().replace('\\', '/');
                            if (isSave.test(rel)) {
                                out.put(rel, file);
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
        return out;
    }

    /** 打包；沒有任何存檔回傳 null。 */
    static byte[] bundle(Path saveDir, Predicate<String> isSave) throws IOException {
        Map<String, Path> files = files(saveDir, isSave);
        if (files.isEmpty()) {
            return null;
        }
        long total = 0;
        for (Path p : files.values()) {
            total += Files.size(p);
        }
        if (total > MAX_BYTES * 4) {
            throw new TooLarge(total);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (Map.Entry<String, Path> e : files.entrySet()) {
                ZipEntry z = new ZipEntry(e.getKey());
                z.setTime(FIXED_TIME);
                zos.putNextEntry(z);
                Files.copy(e.getValue(), zos);
                zos.closeEntry();
            }
        }
        byte[] zip = bos.toByteArray();
        if (zip.length > MAX_BYTES) {
            throw new TooLarge(zip.length);
        }
        return zip;
    }

    /**
     * 還原到存檔資料夾：只解出遊戲認得的存檔（其他項目略過），會被覆蓋的檔案先備份到 {@code backupRoot/<時間>/}（保留最近 5 份）。
     * 回傳解出的檔名。
     */
    static List<String> restore(byte[] zip, Path saveDir, Predicate<String> isSave, Path backupRoot) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();
        long total = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                String name = e.getName().replace('\\', '/');
                Archives.safeResolve(saveDir, name); // 擋掉 ../
                if (!isSave.test(name)) {
                    continue;
                }
                byte[] data = readAll(zis);
                total += data.length;
                if (total > MAX_BYTES * 8) {
                    throw new IOException("雲端存檔解開後太大，已停止");
                }
                entries.put(name, data);
            }
        }
        Files.createDirectories(saveDir);
        if (backupRoot != null) {
            backup(saveDir, entries.keySet(), backupRoot);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, byte[]> en : entries.entrySet()) {
            Path target = Archives.safeResolve(saveDir, en.getKey());
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            Files.write(tmp, en.getValue());
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            out.add(en.getKey());
        }
        return out;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_BYTES * 8) {
                throw new IOException("雲端存檔解開後太大，已停止");
            }
            b.write(buf, 0, n);
        }
        return b.toByteArray();
    }

    private static void backup(Path saveDir, Iterable<String> names, Path backupRoot) throws IOException {
        Path dir = backupRoot.resolve(new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date()));
        boolean any = false;
        for (String n : names) {
            Path src = Archives.safeResolve(saveDir, n);
            if (Files.isRegularFile(src)) {
                Path copy = Archives.safeResolve(dir, n);
                Files.createDirectories(copy.getParent());
                Files.copy(src, copy, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                any = true;
            }
        }
        if (any) {
            List<Path> dirs = new ArrayList<>();
            try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(backupRoot)) {
                for (Path p : ds) {
                    if (Files.isDirectory(p)) {
                        dirs.add(p);
                    }
                }
            }
            dirs.sort(null);
            while (dirs.size() > BACKUP_KEEP) {
                Archives.deleteTree(dirs.remove(0));
            }
        }
    }

    static String sha256(byte[] data) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(64);
            for (byte x : h) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            StringBuilder sb = new StringBuilder(64);
            for (byte x : md.digest()) {
                sb.append(String.format("%02x", x));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
