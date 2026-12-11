package com.example.plugin.classicgames;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 解壓與檔案小工具：只解到指定資料夾內（擋掉 ../ 與絕對路徑），不跟隨捷徑。 */
final class Archives {

    /** 壓縮檔解開後的總大小上限（防止壓縮炸彈）。 */
    static final long MAX_UNPACKED = 1024L * 1024 * 1024;

    private Archives() {
    }

    /** {@code rel}（{@code /} 或 {@code \} 分隔）接在 {@code root} 底下；跑出 root 外就丟例外。 */
    static Path safeResolve(Path root, String rel) throws IOException {
        String clean = rel.replace('\\', '/');
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        if (clean.isEmpty() || clean.matches("^[A-Za-z]:.*")) {
            throw new IOException("壓縮檔路徑不合法：" + rel);
        }
        Path base = root.toAbsolutePath().normalize();
        Path out = base.resolve(clean).normalize();
        if (!out.startsWith(base) || out.equals(base)) {
            throw new IOException("壓縮檔路徑不合法：" + rel);
        }
        return out;
    }

    /**
     * 解開 ZIP 到 {@code dest}。所有項目都在同一個最上層資料夾裡時，拿掉那一層（例如 {@code devilutionx/…}）。
     */
    static void unzip(Path zip, Path dest) throws IOException {
        Files.createDirectories(dest);
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            List<ZipEntry> entries = new ArrayList<>();
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                entries.add(en.nextElement());
            }
            String strip = commonRoot(entries);
            long total = 0;
            byte[] buf = new byte[64 * 1024];
            for (ZipEntry e : entries) {
                String name = e.getName().replace('\\', '/');
                if (strip != null) {
                    name = name.substring(strip.length());
                }
                if (name.isEmpty() || name.equals("/")) {
                    continue;
                }
                Path out = safeResolve(dest, name);
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zf.getInputStream(e); java.io.OutputStream os = Files.newOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_UNPACKED) {
                            throw new IOException("壓縮檔解開後太大，已停止");
                        }
                        os.write(buf, 0, n);
                    }
                }
            }
        }
    }

    /**
     * 解開 ZIP 到 {@code dest}，<b>保留</b>最上層資料夾（例如 {@code openlf2.app/}），並把 Unix 符號連結還原成連結
     * （#1713：macOS .app 裡 {@code libSDL3_ttf.0.dylib → libSDL3_ttf.0.2.2.dylib} 這類連結，寫成一般檔案的話
     * 引擎會找不到函式庫）。連結目標只能指向解壓資料夾內，執行權限依 ZIP 記錄補上。
     */
    static void unzipKeepLinks(Path zip, Path dest) throws IOException {
        Files.createDirectories(dest);
        Path base = dest.toAbsolutePath().normalize();
        long total = 0;
        byte[] buf = new byte[64 * 1024];
        try (org.apache.commons.compress.archivers.zip.ZipFile zf =
                     org.apache.commons.compress.archivers.zip.ZipFile.builder().setPath(zip).get()) {
            List<org.apache.commons.compress.archivers.zip.ZipArchiveEntry> links = new ArrayList<>();
            Enumeration<org.apache.commons.compress.archivers.zip.ZipArchiveEntry> en = zf.getEntries();
            while (en.hasMoreElements()) {
                org.apache.commons.compress.archivers.zip.ZipArchiveEntry e = en.nextElement();
                Path out = safeResolve(dest, e.getName());
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                if (e.isUnixSymlink()) {
                    links.add(e);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zf.getInputStream(e); java.io.OutputStream os = Files.newOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_UNPACKED) {
                            throw new IOException("壓縮檔解開後太大，已停止");
                        }
                        os.write(buf, 0, n);
                    }
                }
                if ((e.getUnixMode() & 0100) != 0) {
                    makeExecutable(out);
                }
            }
            for (org.apache.commons.compress.archivers.zip.ZipArchiveEntry e : links) {
                Path out = safeResolve(dest, e.getName());
                String target = zf.getUnixSymlink(e);
                if (target == null || target.isEmpty() || target.startsWith("/") || target.contains("\\")) {
                    throw new IOException("壓縮檔裡的連結不合法：" + e.getName());
                }
                Path resolved = out.getParent().resolve(target).normalize();
                if (!resolved.startsWith(base)) {
                    throw new IOException("壓縮檔裡的連結不合法：" + e.getName());
                }
                Files.createDirectories(out.getParent());
                Files.deleteIfExists(out);
                try {
                    Files.createSymbolicLink(out, out.getParent().relativize(resolved));
                } catch (UnsupportedOperationException | IOException ex) {
                    // 不支援連結的檔案系統：複製一份（目標是一般檔案時）
                    if (Files.isRegularFile(resolved)) {
                        Files.copy(resolved, out);
                    } else {
                        throw ex instanceof IOException ? (IOException) ex : new IOException(ex);
                    }
                }
            }
        }
    }

    /**
     * 解開 7z 到 {@code dest}（#1700，《重裝武力》Windows 版引擎只提供 7z）。用打包進外掛的 Commons Compress＋XZ for Java，
     * 不需要使用者另外裝 7-Zip；保留原本的資料夾結構，一樣擋掉 ../ 與超大檔。
     */
    static void un7z(Path archive, Path dest) throws IOException {
        Files.createDirectories(dest);
        try (org.apache.commons.compress.archivers.sevenz.SevenZFile f =
                     org.apache.commons.compress.archivers.sevenz.SevenZFile.builder().setPath(archive).get()) {
            org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry e;
            long total = 0;
            byte[] buf = new byte[64 * 1024];
            while ((e = f.getNextEntry()) != null) {
                String name = e.getName() == null ? "" : e.getName().replace('\\', '/');
                if (name.isEmpty() || name.equals("/") || e.isAntiItem()) {
                    continue;
                }
                Path out = safeResolve(dest, name);
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = f.getInputStream(e); java.io.OutputStream os = Files.newOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_UNPACKED) {
                            throw new IOException("壓縮檔解開後太大，已停止");
                        }
                        os.write(buf, 0, n);
                    }
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("7z 檔案損毀或格式不支援：" + e.getMessage(), e);
        }
    }

    /**
     * 用外掛內建的 Commons Compress 解開 tar／tar.xz／tar.gz（系統 tar 不能用時的備援，#1700）。保留執行權限，
     * 不建立捷徑（捷徑與硬連結一律略過），一樣擋掉 ../ 與超大檔。
     */
    static void untar(Path archive, Path dest) throws IOException {
        Files.createDirectories(dest);
        String n = archive.getFileName().toString().toLowerCase(Locale.ROOT);
        try (InputStream raw = new java.io.BufferedInputStream(Files.newInputStream(archive));
             InputStream in = n.endsWith(".xz") || n.endsWith(".txz")
                     ? new org.apache.commons.compress.compressors.xz.XZCompressorInputStream(raw)
                     : n.endsWith(".gz") || n.endsWith(".tgz")
                     ? new java.util.zip.GZIPInputStream(raw) : raw;
             org.apache.commons.compress.archivers.tar.TarArchiveInputStream tar =
                     new org.apache.commons.compress.archivers.tar.TarArchiveInputStream(in)) {
            org.apache.commons.compress.archivers.tar.TarArchiveEntry e;
            long total = 0;
            byte[] buf = new byte[64 * 1024];
            while ((e = tar.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                if (name.isEmpty() || name.equals("./") || name.equals("/")) {
                    continue;
                }
                if (e.isSymbolicLink() || e.isLink() || !(e.isDirectory() || e.isFile())) {
                    continue;
                }
                Path out = safeResolve(dest, name);
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (java.io.OutputStream os = Files.newOutputStream(out)) {
                    int k;
                    while ((k = tar.read(buf)) > 0) {
                        total += k;
                        if (total > MAX_UNPACKED) {
                            throw new IOException("壓縮檔解開後太大，已停止");
                        }
                        os.write(buf, 0, k);
                    }
                }
                if ((e.getMode() & 0100) != 0) {
                    makeExecutable(out);
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("壓縮檔損毀或格式不支援：" + e.getMessage(), e);
        }
    }

    /** 所有項目共用的最上層資料夾（含結尾 /）；沒有或只有一個項目時回傳 null。 */
    static String commonRoot(List<ZipEntry> entries) {
        String root = null;
        int files = 0;
        for (ZipEntry e : entries) {
            String n = e.getName().replace('\\', '/');
            int slash = n.indexOf('/');
            if (slash <= 0) {
                return null;
            }
            String first = n.substring(0, slash + 1);
            if (root == null) {
                root = first;
            } else if (!root.equals(first)) {
                return null;
            }
            if (!e.isDirectory()) {
                files++;
            }
        }
        return files > 1 ? root : null;
    }

    /** 在 {@code root} 底下（最多 {@code depth} 層）找檔名符合（不分大小寫）的一般檔案；找不到回傳 null。 */
    static Path findFile(Path root, int depth, String... names) throws IOException {
        if (root == null || !Files.isDirectory(root)) {
            return null;
        }
        List<Path> hits = new ArrayList<>();
        Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), depth, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) {
                    String n = file.getFileName().toString();
                    for (String want : names) {
                        if (n.equalsIgnoreCase(want)) {
                            hits.add(file);
                        }
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        hits.sort((a, b) -> Integer.compare(a.getNameCount(), b.getNameCount()));
        return hits.isEmpty() ? null : hits.get(0);
    }

    /** {@code root} 底下（最多 2 層）第一個 {@code *.app} 資料夾；沒有回傳 null。 */
    static Path findAppBundle(Path root) throws IOException {
        if (root == null || !Files.isDirectory(root)) {
            return null;
        }
        List<Path> apps = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
            for (Path p : ds) {
                if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                        && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".app")) {
                    apps.add(p);
                }
            }
        }
        apps.sort(null);
        return apps.isEmpty() ? null : apps.get(0);
    }

    /** macOS .app 的主執行檔：Contents/MacOS 裡優先選指定名稱，否則第一個一般檔案。 */
    static Path appExecutable(Path app, String preferred) throws IOException {
        if (app == null) {
            return null;
        }
        Path macos = app.resolve("Contents").resolve("MacOS");
        if (!Files.isDirectory(macos)) {
            return null;
        }
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(macos)) {
            for (Path p : ds) {
                if (Files.isRegularFile(p)) {
                    if (preferred != null && p.getFileName().toString().equalsIgnoreCase(preferred)) {
                        return p;
                    }
                    files.add(p);
                }
            }
        }
        files.sort(null);
        return files.isEmpty() ? null : files.get(0);
    }

    /** 加上執行權限（支援 POSIX 的檔案系統才有作用；Windows 直接略過）。 */
    static void makeExecutable(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            Set<PosixFilePermission> perms = EnumSet.copyOf(Files.getPosixFilePermissions(file));
            perms.add(PosixFilePermission.OWNER_EXECUTE);
            perms.add(PosixFilePermission.GROUP_EXECUTE);
            perms.add(PosixFilePermission.OTHERS_EXECUTE);
            perms.add(PosixFilePermission.OWNER_READ);
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException ignored) {
            // Windows：不需要
        }
    }

    /** 刪掉整個資料夾（不跟隨捷徑）。 */
    static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** 搬移資料夾（同一顆磁碟直接改名，不行就複製再刪）。 */
    static void moveTree(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(from, to);
        }
    }
}
