package com.example.plugin.dosbox;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 下載並安裝內建免費試玩遊戲：下載 ZIP → 驗證 SHA-256 → 安全解壓到暫存資料夾 → 原子搬移到 dosbox-demos/&lt;id&gt;/。
 */
public final class DosDemoInstaller {

    public interface ProgressListener {
        /** percent 0–100；total 未知時 percent 為 -1。 */
        void onDownloadProgress(int percent, long downloaded, long total);

        void onExtracting();
    }

    /** 下載來源，方便測試替換。 */
    public interface Downloader {
        void download(String url, Path target, ProgressListener listener) throws IOException;
    }

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int MAX_REDIRECTS = 8;
    private static final long MAX_ZIP_BYTES = 512L * 1024 * 1024;
    private static final long MAX_EXTRACTED_BYTES = 1024L * 1024 * 1024;

    private final Path dataDir;
    private final Downloader downloader;
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();

    public DosDemoInstaller(Path dataDir) {
        this(dataDir, new HttpDownloader());
    }

    public DosDemoInstaller(Path dataDir, Downloader downloader) {
        this.dataDir = dataDir;
        this.downloader = downloader;
    }

    public boolean isDownloading(DosDemoCatalog.Demo demo) {
        return inProgress.contains(demo.id());
    }

    public boolean isDownloaded(DosDemoCatalog.Demo demo) {
        return DosDemoCatalog.isDownloaded(dataDir, demo);
    }

    public Path cacheDir(DosDemoCatalog.Demo demo) {
        return DosDemoCatalog.cacheDir(dataDir, demo);
    }

    /**
     * 確保試玩遊戲已下載並解壓，回傳遊戲資料夾。已下載時直接回傳。
     * 同一個遊戲同時只能有一個下載；重複呼叫會丟出 IOException。
     */
    public Path ensureInstalled(DosDemoCatalog.Demo demo, ProgressListener listener) throws IOException {
        Path target = cacheDir(demo);
        if (isDownloaded(demo)) {
            return target;
        }
        if (!inProgress.add(demo.id())) {
            throw new IOException("「" + demo.title() + "」正在下載中，請稍候");
        }
        Path root = DosDemoCatalog.cacheRoot(dataDir);
        Path zip = null;
        Path tempDir = null;
        try {
            Files.createDirectories(root);
            zip = Files.createTempFile(root, ".download-" + demo.id() + "-", ".zip");
            downloader.download(demo.downloadUrl(), zip, listener);
            String actual = sha256(zip);
            if (!actual.equalsIgnoreCase(demo.sha256())) {
                throw new IOException("下載的檔案驗證失敗（內容不符），請稍後再試");
            }
            if (listener != null) {
                listener.onExtracting();
            }
            tempDir = Files.createTempDirectory(root, ".extract-" + demo.id() + "-");
            extractZipSafely(zip, tempDir);
            Path contentRoot = locateContentRoot(tempDir, demo);
            if (DosDemoCatalog.findMainExecutable(contentRoot, demo) == null) {
                throw new IOException("下載的遊戲檔缺少主程式 " + demo.mainExecutable());
            }
            if (Files.exists(target)) {
                deleteRecursively(target);
            }
            try {
                Files.move(contentRoot, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(contentRoot, target);
            }
            return target;
        } finally {
            inProgress.remove(demo.id());
            if (zip != null) {
                try { Files.deleteIfExists(zip); } catch (IOException ignored) { }
            }
            if (tempDir != null) {
                try { deleteRecursively(tempDir); } catch (IOException ignored) { }
            }
        }
    }

    /** 刪除已下載的快取資料夾（回到未下載狀態）。 */
    public boolean deleteDownloaded(DosDemoCatalog.Demo demo) throws IOException {
        if (isDownloading(demo)) {
            throw new IOException("「" + demo.title() + "」正在下載中，請稍候再移除");
        }
        Path target = cacheDir(demo);
        if (!Files.exists(target)) {
            return false;
        }
        deleteRecursively(target);
        return true;
    }

    /** ZIP 若只有一層外層資料夾且主程式在裡面，回傳該資料夾。 */
    static Path locateContentRoot(Path extracted, DosDemoCatalog.Demo demo) throws IOException {
        if (DosDemoCatalog.findMainExecutable(extracted, demo) != null) {
            return extracted;
        }
        try (Stream<Path> s = Files.list(extracted)) {
            Path[] children = s.toArray(Path[]::new);
            if (children.length == 1 && Files.isDirectory(children[0])) {
                return children[0];
            }
        }
        return extracted;
    }

    /** 解壓 ZIP，拒絕絕對路徑、磁碟代號與跳出目標資料夾的項目（Zip Slip）。 */
    public static void extractZipSafely(Path zip, Path targetDir) throws IOException {
        Path root = targetDir.toAbsolutePath().normalize();
        Files.createDirectories(root);
        long total = 0;
        try (ZipInputStream zin = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zip)))) {
            ZipEntry entry;
            byte[] buf = new byte[64 * 1024];
            while ((entry = zin.getNextEntry()) != null) {
                String name = entry.getName();
                if (name == null || name.isEmpty()) {
                    continue;
                }
                String normalizedName = name.replace('\\', '/');
                if (normalizedName.startsWith("/") || normalizedName.matches("^[A-Za-z]:.*")) {
                    throw new IOException("壓縮檔含有不安全的路徑：" + name);
                }
                Path out = root.resolve(normalizedName).normalize();
                if (!out.startsWith(root)) {
                    throw new IOException("壓縮檔含有不安全的路徑：" + name);
                }
                if (entry.isDirectory() || normalizedName.endsWith("/")) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (OutputStream os = Files.newOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_EXTRACTED_BYTES) {
                            throw new IOException("壓縮檔解壓後過大，已停止");
                        }
                        os.write(buf, 0, n);
                    }
                }
                zin.closeEntry();
            }
        }
    }

    static String sha256(Path file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            Path[] all = walk.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path p : all) {
                Files.deleteIfExists(p);
            }
        }
    }

    /** 以 HttpURLConnection 下載，手動跟隨轉址（GitHub Release 會轉到 objects.githubusercontent.com）。 */
    public static final class HttpDownloader implements Downloader {
        @Override
        public void download(String url, Path target, ProgressListener listener) throws IOException {
            String current = url;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                URL u = new URL(current);
                if (!"https".equalsIgnoreCase(u.getProtocol())) {
                    throw new IOException("只允許 https 下載：" + current);
                }
                HttpURLConnection conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", "SysHelper-dosbox-plugin");
                int code;
                try {
                    code = conn.getResponseCode();
                } catch (IOException ex) {
                    conn.disconnect();
                    throw new IOException("無法連線下載，請確認網路連線", ex);
                }
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null) {
                        throw new IOException("下載轉址缺少目的地");
                    }
                    current = new URL(u, loc).toString();
                    continue;
                }
                if (code != 200) {
                    conn.disconnect();
                    throw new IOException("下載失敗（HTTP " + code + "）");
                }
                long total = conn.getContentLengthLong();
                long done = 0;
                int lastPercent = -2;
                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     OutputStream out = Files.newOutputStream(target)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        done += n;
                        if (done > MAX_ZIP_BYTES) {
                            throw new IOException("下載檔案過大，已停止");
                        }
                        out.write(buf, 0, n);
                        if (listener != null) {
                            int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : -1;
                            if (pct != lastPercent) {
                                lastPercent = pct;
                                listener.onDownloadProgress(pct, done, total);
                            }
                        }
                    }
                } finally {
                    conn.disconnect();
                }
                if (total > 0 && done != total) {
                    throw new IOException("下載中斷（收到 " + done + " / " + total + " 位元組）");
                }
                return;
            }
            throw new IOException("下載轉址次數過多");
        }
    }
}
