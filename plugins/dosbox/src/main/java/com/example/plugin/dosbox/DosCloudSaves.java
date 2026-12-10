package com.example.plugin.dosbox;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * DOS 模擬器雲端存檔（#1661）：<b>差異打包</b>，只上傳跟原始遊戲比起來新增或改過的檔案，不會把整包遊戲傳上伺服器。
 *
 * <ul>
 *   <li>掛載 ZIP：基準就是原始 ZIP 的條目（路徑、大小、CRC32）。解壓後沒被動過的檔案（修改時間不晚於解壓完成）
 *   直接當作沒變；比解壓晚的才算 CRC 比對。</li>
 *   <li>掛載資料夾：第一次掛載時記下每個檔案的大小與修改時間（存在外掛資料夾），之後只有跟這份基準不同的檔案才上傳。</li>
 * </ul>
 * 打包後超過 {@link #MAX_BYTES} 就不上傳、在狀態列說明。還原時每個條目都過 {@link GameFiles#safeResolve}（zip-slip 防護），
 * 要覆蓋的本機檔案先備份到 {@code cloud-backup/<槽位>/<時間>/}。
 */
final class DosCloudSaves {

    static final long MAX_BYTES = 5L * 1024 * 1024;
    /** 還原時解開後最多多大、最多幾個檔案。 */
    static final long MAX_RESTORE_BYTES = 64L * 1024 * 1024;
    static final int MAX_FILES = 20_000;
    /** 解壓完成後這麼久內的修改時間都視為「解壓時寫的」。 */
    static final long MTIME_SLACK_MS = 2_000L;
    static final String BACKUP_DIR = "cloud-backup";
    static final String BASELINE_DIR = "cloud-baseline";
    static final int BACKUP_KEEP = 5;

    /** 打包後超過上限。 */
    static final class TooLarge extends IOException {
        private static final long serialVersionUID = 1L;
        final long bytes;

        TooLarge(long bytes) {
            super("變更的檔案打包後約 " + String.format(Locale.ROOT, "%.1f", bytes / 1048576.0)
                    + " MB，超過雲端上限 5 MB，未上傳");
            this.bytes = bytes;
        }
    }

    /** 比對基準：相對路徑（小寫、{@code /} 分隔）→ {大小, CRC32 或 -1, 修改時間或 -1}。 */
    static final class Baseline {
        final Map<String, long[]> entries;
        /** ZIP 解壓完成的時間；資料夾基準為 -1。 */
        final long extractedAt;

        Baseline(Map<String, long[]> entries, long extractedAt) {
            this.entries = entries;
            this.extractedAt = extractedAt;
        }

        boolean zipBased() {
            return extractedAt >= 0;
        }
    }

    private DosCloudSaves() {
    }

    /** 槽位名稱：{@code dos-} 加上 ZIP 主檔名或資料夾名（小寫，只留英數 . _ -）。 */
    static String slotFor(Path source) {
        if (source == null || source.getFileName() == null) {
            return null;
        }
        String name = source.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            name = name.substring(0, name.length() - 4);
        }
        String key = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_").replaceAll("^[.]+", "");
        if (key.isEmpty()) {
            key = "game";
        }
        if (key.length() > 60) {
            key = key.substring(0, 60);
        }
        return "dos-" + key;
    }

    static String key(String relative) {
        return relative.replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    // ---- 基準 ----

    /** 原始 ZIP 的條目當基準；{@code workDir} 是解壓後的資料夾（用解壓記號的時間）。 */
    static Baseline fromZip(Path zip, Path workDir) throws IOException {
        Map<String, long[]> map;
        try {
            map = zipEntries(zip, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException | ZipException e) {
            map = zipEntries(zip, Charset.forName("IBM437"));
        }
        Path marker = workDir.resolve(GameFiles.DONE_MARKER);
        long at = Files.isRegularFile(marker) ? Files.getLastModifiedTime(marker).toMillis() : 0L;
        return new Baseline(map, at);
    }

    private static Map<String, long[]> zipEntries(Path zip, Charset cs) throws IOException {
        Map<String, long[]> map = new HashMap<>();
        try (ZipFile zf = new ZipFile(zip.toFile(), cs)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.isDirectory()) {
                    map.put(key(e.getName()), new long[] {e.getSize(), e.getCrc(), -1});
                }
            }
        }
        return map;
    }

    /** 資料夾目前的大小與修改時間當基準。 */
    static Baseline snapshot(Path root) throws IOException {
        Map<String, long[]> map = new HashMap<>();
        for (Map.Entry<String, Path> f : files(root).entrySet()) {
            BasicFileAttributes a = Files.readAttributes(f.getValue(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            map.put(key(f.getKey()), new long[] {a.size(), -1, a.lastModifiedTime().toMillis()});
        }
        return new Baseline(map, -1);
    }

    static void save(Baseline b, Path file) throws IOException {
        Properties p = new Properties();
        for (Map.Entry<String, long[]> e : b.entries.entrySet()) {
            long[] v = e.getValue();
            p.setProperty(e.getKey(), v[0] + "," + v[1] + "," + v[2]);
        }
        Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), ".baseline-", ".tmp");
        try {
            try (OutputStream os = Files.newOutputStream(tmp)) {
                p.store(os, "SysHelper DOS baseline");
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static Baseline load(Path file) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
        }
        Map<String, long[]> map = new HashMap<>();
        for (String k : p.stringPropertyNames()) {
            String[] parts = p.getProperty(k).split(",");
            if (parts.length == 3) {
                try {
                    map.put(k, new long[] {Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2])});
                } catch (NumberFormatException ignored) {
                    // 壞掉的一行略過
                }
            }
        }
        return new Baseline(map, -1);
    }

    /** 資料夾基準檔：第一次掛載時建立，之後沿用（重開 App 也不會把之前的存檔當成原始檔）。 */
    static Baseline folderBaseline(Path folder, Path baselineFile) throws IOException {
        if (Files.isRegularFile(baselineFile)) {
            return load(baselineFile);
        }
        Baseline b = snapshot(folder);
        save(b, baselineFile);
        return b;
    }

    static Path baselineFile(Path dataDir, Path folder) {
        String slot = slotFor(folder);
        String abs = folder.toAbsolutePath().normalize().toString();
        return dataDir.resolve(BASELINE_DIR).resolve(slot + "-" + sha256(abs.getBytes(StandardCharsets.UTF_8))
                .substring(0, 12) + ".properties");
    }

    // ---- 差異 ----

    /** 相對路徑（原本大小寫、{@code /} 分隔）→ 檔案。不跟隨捷徑，略過解壓記號與暫存檔。 */
    static Map<String, Path> files(Path root) throws IOException {
        Map<String, Path> out = new TreeMap<>();
        Path base = root.toAbsolutePath().normalize();
        Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!attrs.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                String name = file.getFileName().toString();
                if (name.equals(GameFiles.DONE_MARKER) || name.startsWith(".cloud-")) {
                    return FileVisitResult.CONTINUE;
                }
                if (out.size() >= MAX_FILES) {
                    throw new IOException("資料夾裡的檔案太多（超過 " + MAX_FILES + "）");
                }
                out.put(base.relativize(file).toString().replace('\\', '/'), file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                return FileVisitResult.CONTINUE;
            }
        });
        return out;
    }

    /** 跟基準比起來新增或改過的檔案（相對路徑，依路徑排序）。 */
    static List<String> changedFiles(Path root, Baseline b) throws IOException {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Path> f : files(root).entrySet()) {
            long[] base = b.entries.get(key(f.getKey()));
            BasicFileAttributes a = Files.readAttributes(f.getValue(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (base == null || base[0] != a.size()) {
                out.add(f.getKey());
            } else if (b.zipBased()) {
                if (a.lastModifiedTime().toMillis() > b.extractedAt + MTIME_SLACK_MS
                        && (base[1] < 0 || crc32(f.getValue()) != base[1])) {
                    out.add(f.getKey());
                }
            } else if (base[2] != a.lastModifiedTime().toMillis()) {
                out.add(f.getKey());
            }
        }
        return out;
    }

    /** 只打包變更的檔案；沒有變更回傳 null；打包後超過上限丟 {@link TooLarge}。 */
    static byte[] bundle(Path root, Baseline b) throws IOException {
        List<String> changed = changedFiles(root, b);
        if (changed.isEmpty()) {
            return null;
        }
        long raw = 0;
        Path base = root.toAbsolutePath().normalize();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (String rel : changed) {
                Path p = base.resolve(rel);
                raw += Files.size(p);
                if (raw > MAX_RESTORE_BYTES) {
                    throw new TooLarge(raw);
                }
                ZipEntry e = new ZipEntry(rel);
                e.setTime(Files.getLastModifiedTime(p).toMillis());
                zos.putNextEntry(e);
                Files.copy(p, zos);
                zos.closeEntry();
                if (bos.size() > MAX_BYTES) {
                    throw new TooLarge(bos.size());
                }
            }
        }
        byte[] zip = bos.toByteArray();
        if (zip.length > MAX_BYTES) {
            throw new TooLarge(zip.length);
        }
        return zip;
    }

    // ---- 還原 ----

    /**
     * 把雲端 ZIP 解到 {@code root}。先完整讀過並驗證每個條目路徑（不能跳出資料夾）與大小，
     * 全部沒問題才備份要覆蓋的檔案並寫入；回傳寫入的相對路徑。
     */
    static List<String> restore(byte[] zip, Path root, Path backupRoot) throws IOException {
        Path base = root.toAbsolutePath().normalize();
        Map<String, byte[]> files = new LinkedHashMap<>();
        Map<String, Path> targets = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                Path out = GameFiles.safeResolve(base, e.getName());
                if (e.isDirectory() || out.equals(base)) {
                    continue;
                }
                String name = out.getFileName().toString();
                if (name.equals(GameFiles.DONE_MARKER)) {
                    continue;
                }
                if (files.size() >= MAX_FILES) {
                    throw new IOException("雲端進度的檔案太多");
                }
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_RESTORE_BYTES) {
                        throw new IOException("雲端進度解開後太大");
                    }
                    bos.write(buf, 0, n);
                }
                String rel = base.relativize(out).toString().replace('\\', '/');
                files.put(rel, bos.toByteArray());
                targets.put(rel, out);
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("雲端進度格式不正確", ex);
        }
        if (files.isEmpty()) {
            throw new IOException("雲端進度是空的");
        }
        backup(base, targets, backupRoot);
        for (Map.Entry<String, byte[]> f : files.entrySet()) {
            Path target = targets.get(f.getKey());
            Files.createDirectories(target.getParent());
            if (Files.isSymbolicLink(target)) {
                throw new IOException("不能覆蓋捷徑：" + f.getKey());
            }
            Path tmp = Files.createTempFile(target.getParent(), ".cloud-", ".tmp");
            try {
                Files.write(tmp, f.getValue());
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        }
        return new ArrayList<>(files.keySet());
    }

    private static void backup(Path base, Map<String, Path> targets, Path backupRoot) throws IOException {
        if (backupRoot == null) {
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        Path dir = backupRoot.resolve(stamp);
        boolean any = false;
        for (Map.Entry<String, Path> t : targets.entrySet()) {
            if (Files.isRegularFile(t.getValue(), LinkOption.NOFOLLOW_LINKS)) {
                Path copy = GameFiles.safeResolve(dir.toAbsolutePath().normalize(), t.getKey());
                Files.createDirectories(copy.getParent());
                Files.copy(t.getValue(), copy, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                any = true;
            }
        }
        if (any) {
            prune(backupRoot);
        }
    }

    private static void prune(Path backupRoot) throws IOException {
        List<Path> dirs = new ArrayList<>();
        try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(backupRoot)) {
            for (Path p : ds) {
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                    dirs.add(p);
                }
            }
        }
        dirs.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
        while (dirs.size() > BACKUP_KEEP) {
            GameFiles.deleteTree(dirs.remove(0));
        }
    }

    // ---- 小工具 ----

    static long crc32(Path file) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                crc.update(buf, 0, n);
            }
        }
        return crc.getValue();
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
}
