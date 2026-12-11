package com.example.plugin.dosbox;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 掛載用的檔案工具（#1649）：安全解壓 ZIP、列出 DOS 可執行檔、8.3 檔名判斷。 */
final class GameFiles {

    /** 一包 ZIP 最多幾個檔案、解壓後最多多大（防惡意壓縮檔塞爆磁碟）。 */
    static final int MAX_ENTRIES = 20_000;
    static final long MAX_TOTAL_BYTES = 1L << 30;
    /** 掃描可執行檔：最多往下幾層、最多列幾個。 */
    static final int SCAN_DEPTH = 4;
    static final int SCAN_LIMIT = 500;
    static final String DONE_MARKER = ".syshelper-extracted";
    /** 上傳雲端遊戲庫的單款上限（#1665、#1697）。 */
    static final long MAX_UPLOAD_BYTES = 50L * 1024 * 1024;

    private static final Pattern DOS_NAME = Pattern.compile("[A-Z0-9_\\-!#$%&'(){}@^~]{1,8}(\\.[A-Z0-9_\\-!#$%&'(){}@^~]{1,3})?");

    private GameFiles() {
    }

    /** 檔名是否符合 DOS 8.3（不分大小寫）。 */
    static boolean isDos83(String name) {
        return name != null && DOS_NAME.matcher(name.toUpperCase(Locale.ROOT)).matches();
    }

    static boolean isExecutable(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".exe") || n.endsWith(".com") || n.endsWith(".bat");
    }

    /**
     * 列出 {@code root} 底下的 .exe／.com／.bat，回傳 DOS 路徑（例如 {@code GAMES\PAL.EXE}），依路徑排序。
     * 只列整條路徑都是 8.3 名稱的檔案（DOS 才找得到），隱藏資料夾與解壓記號略過。
     */
    static List<String> scanExecutables(Path root) throws IOException {
        List<String> out = new ArrayList<>();
        scan(root, "", 0, out);
        out.sort(Comparator.comparing((String s) -> s.chars().filter(c -> c == '\\').count())
                .thenComparing(String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static void scan(Path dir, String prefix, int depth, List<String> out) throws IOException {
        if (depth > SCAN_DEPTH || out.size() >= SCAN_LIMIT) {
            return;
        }
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                children.add(p);
            }
        }
        children.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)));
        for (Path p : children) {
            String name = p.getFileName().toString();
            if (name.startsWith(".") || !isDos83(name)) {
                continue;
            }
            if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
                scan(p, prefix + name.toUpperCase(Locale.ROOT) + "\\", depth + 1, out);
            } else if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) && isExecutable(name)) {
                out.add(prefix + name.toUpperCase(Locale.ROOT));
                if (out.size() >= SCAN_LIMIT) {
                    return;
                }
            }
        }
    }

    /**
     * 把 ZIP 解到 {@code cacheRoot} 底下自己的資料夾並回傳該資料夾。同一個 ZIP（路徑、大小、修改時間一樣）
     * 解過就直接沿用，遊戲存檔留在那個資料夾。條目路徑跳出目標資料夾（{@code ../}、絕對路徑、磁碟代號）一律拒絕。
     */
    static Path extractZip(Path zip, Path cacheRoot) throws IOException {
        Path target = cacheRoot.resolve(cacheName(zip));
        if (Files.isRegularFile(target.resolve(DONE_MARKER))) {
            return target;
        }
        Files.createDirectories(cacheRoot);
        Path tmp = Files.createTempDirectory(cacheRoot, ".unzip-");
        try {
            try {
                extractInto(zip, tmp, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException | ZipException e) {
                // 老 DOS 遊戲的 ZIP 常是 CP437 檔名，UTF-8 讀不出來就換編碼重來
                deleteTree(tmp);
                Files.createDirectories(tmp);
                extractInto(zip, tmp, Charset.forName("IBM437"));
            }
            Files.write(tmp.resolve(DONE_MARKER), zip.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8));
            if (Files.exists(target)) {
                deleteTree(target);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (FileAlreadyExistsException e) {
                deleteTree(tmp);
            } catch (IOException e) {
                Files.move(tmp, target);
            }
            return target;
        } finally {
            if (Files.exists(tmp)) {
                deleteTree(tmp);
            }
        }
    }

    private static void extractInto(Path zip, Path dest, Charset charset) throws IOException {
        Path base = dest.toAbsolutePath().normalize();
        long total = 0;
        int count = 0;
        byte[] buf = new byte[64 * 1024];
        try (ZipFile zf = new ZipFile(zip.toFile(), charset)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (++count > MAX_ENTRIES) {
                    throw new IOException("ZIP 檔案數量太多（超過 " + MAX_ENTRIES + "）");
                }
                Path out = safeResolve(base, e.getName());
                if (out.equals(base)) {
                    continue;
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
                        if (total > MAX_TOTAL_BYTES) {
                            throw new IOException("ZIP 解壓後太大（超過 1 GB）");
                        }
                        os.write(buf, 0, n);
                    }
                }
            }
        }
    }

    /** 條目名稱轉成目標資料夾裡的路徑；跳出資料夾就丟例外。 */
    static Path safeResolve(Path base, String entryName) throws IOException {
        String name = entryName.replace('\\', '/');
        if (name.startsWith("/") || name.matches("^[A-Za-z]:.*") || name.contains("\0")) {
            throw new IOException("ZIP 內有不安全的路徑：" + entryName);
        }
        for (String part : name.split("/")) {
            if (part.equals("..")) {
                throw new IOException("ZIP 內有不安全的路徑：" + entryName);
            }
        }
        Path out = base.resolve(name).normalize();
        if (!out.startsWith(base)) {
            throw new IOException("ZIP 內有不安全的路徑：" + entryName);
        }
        return out;
    }

    /** 快取資料夾名：ZIP 主檔名（只留安全字元）＋路徑／大小／時間的雜湊。 */
    static String cacheName(Path zip) throws IOException {
        String file = zip.getFileName().toString();
        int dot = file.lastIndexOf('.');
        String stem = (dot > 0 ? file.substring(0, dot) : file).replaceAll("[^A-Za-z0-9_\\-]", "_");
        if (stem.length() > 32) {
            stem = stem.substring(0, 32);
        }
        if (stem.isEmpty()) {
            stem = "zip";
        }
        String key = zip.toAbsolutePath().normalize() + "|" + Files.size(zip) + "|" + Files.getLastModifiedTime(zip).toMillis();
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(stem).append('-');
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** 打包資料夾時要略過的系統雜檔（不分大小寫）。 */
    static boolean isJunk(String name) {
        if (name == null) {
            return true;
        }
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals(".ds_store") || n.equals("thumbs.db") || n.equals("ehthumbs.db") || n.equals("desktop.ini")
                || n.equals("__macosx") || n.startsWith("._") || n.equals(".spotlight-v100") || n.equals(".trashes")
                || n.equals(".fseventsd") || n.equals(".temporaryitems") || n.equals(".git")
                || n.equals(DONE_MARKER);
    }

    /**
     * 把資料夾打包成 ZIP（#1697）：略過系統雜檔與符號連結，順序固定；壓縮後超過 {@code maxBytes}、
     * 檔案太多或解壓後太大就中止並刪掉半成品。回傳打進去的檔案數。會讀寫磁碟，不要在事件緒呼叫。
     */
    static int zipFolder(Path dir, Path zip, long maxBytes) throws IOException {
        if (dir == null || !Files.isDirectory(dir)) {
            throw new IOException("找不到資料夾");
        }
        Path out = zip.toAbsolutePath().normalize();
        int[] count = {0};
        long[] raw = {0};
        try {
            try (OutputStream fos = Files.newOutputStream(zip);
                    CountingOutputStream cos = new CountingOutputStream(fos, maxBytes);
                    ZipOutputStream zos = new ZipOutputStream(cos)) {
                packDir(dir, "", out, zos, count, raw);
            }
            if (count[0] == 0) {
                throw new IOException("資料夾裡沒有可上傳的檔案");
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(zip);
            throw e;
        }
        return count[0];
    }

    private static void packDir(Path dir, String prefix, Path out, ZipOutputStream zos, int[] count, long[] raw)
            throws IOException {
        List<Path> kids = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path k : ds) {
                kids.add(k);
            }
        }
        kids.sort(Comparator.comparing(k -> k.getFileName().toString()));
        for (Path k : kids) {
            String name = k.getFileName().toString();
            if (isJunk(name) || Files.isSymbolicLink(k) || k.toAbsolutePath().normalize().equals(out)) {
                continue;
            }
            if (Files.isDirectory(k)) {
                packDir(k, prefix + name + "/", out, zos, count, raw);
            } else if (Files.isRegularFile(k)) {
                if (++count[0] > MAX_ENTRIES) {
                    throw new IOException("資料夾檔案數量太多（超過 " + MAX_ENTRIES + "）");
                }
                raw[0] += Files.size(k);
                if (raw[0] > MAX_TOTAL_BYTES) {
                    throw new IOException("資料夾內容太大");
                }
                ZipEntry e = new ZipEntry(prefix + name);
                e.setTime(Files.getLastModifiedTime(k).toMillis());
                zos.putNextEntry(e);
                Files.copy(k, zos);
                zos.closeEntry();
            }
        }
    }

    /** 寫出的位元組超過上限就丟例外，不用等整包壓完才發現太大。 */
    private static final class CountingOutputStream extends FilterOutputStream {
        private final long max;
        private long written;

        CountingOutputStream(OutputStream out, long max) {
            super(out);
            this.max = max;
        }

        @Override
        public void write(int b) throws IOException {
            check(1);
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            check(len);
            out.write(b, off, len);
        }

        private void check(int n) throws IOException {
            written += n;
            if (written > max) {
                throw new IOException("打包後超過單款上限 " + (max / (1024 * 1024)) + " MB");
            }
        }
    }

    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> s = Files.walk(root)) {
            List<Path> all = new ArrayList<>();
            s.forEach(all::add);
            all.sort(Comparator.reverseOrder());
            for (Path p : all) {
                Files.deleteIfExists(p);
            }
        }
    }
}
