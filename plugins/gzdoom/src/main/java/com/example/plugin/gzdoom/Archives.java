package com.example.plugin.gzdoom;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 解壓與檔案小工具：只解到指定資料夾內（擋掉 ../ 與絕對路徑），不跟隨捷徑。只用 JDK，不打包額外函式庫。 */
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

    /** macOS 打包時夾帶的資源分支檔（{@code __MACOSX/}、{@code ._檔名}），解壓時略過。 */
    static boolean isMacJunk(String entryName) {
        String n = entryName.replace('\\', '/');
        if (n.startsWith("__MACOSX/") || n.contains("/__MACOSX/")) {
            return true;
        }
        int slash = n.lastIndexOf('/', n.endsWith("/") ? n.length() - 2 : n.length() - 1);
        String base = n.substring(slash + 1);
        return base.startsWith("._") || base.equals(".DS_Store");
    }

    /** 解開 ZIP 到 {@code dest}，保留原本的資料夾結構（例如 {@code GZDoom.app/…}）。 */
    static void unzip(Path zip, Path dest) throws IOException {
        unzip(zip, dest, null);
    }

    /** 同上；{@code only} 不為 null 時只解出檔名（不分大小寫、不含路徑）在清單裡的檔案，並直接放在 dest 底下。 */
    static void unzip(Path zip, Path dest, Set<String> only) throws IOException {
        Files.createDirectories(dest);
        long total = 0;
        byte[] buf = new byte[64 * 1024];
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                if (isMacJunk(name)) {
                    continue;
                }
                Path out;
                if (only != null) {
                    if (e.isDirectory()) {
                        continue;
                    }
                    String base = name.replace('\\', '/');
                    base = base.substring(base.lastIndexOf('/') + 1);
                    if (!only.contains(base.toLowerCase(java.util.Locale.ROOT))) {
                        continue;
                    }
                    out = safeResolve(dest, base.toLowerCase(java.util.Locale.ROOT));
                } else {
                    out = safeResolve(dest, name);
                }
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zf.getInputStream(e); OutputStream os = Files.newOutputStream(out)) {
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
