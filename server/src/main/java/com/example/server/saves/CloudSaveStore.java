package com.example.server.saves;

import com.example.server.store.StorageLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 遊戲雲端存檔（#1661）：每個帳號一個資料夾，每個槽位一個 ZIP，存在 {@code /var/data/saves}（Render 永久磁碟）。
 * 本機用 {@code -Dpunchclock.saves.dir} 或環境變數 {@code CLOUD_SAVES_DIR} 指定，沒有就放家目錄。
 *
 * <p>槽位與帳號名稱都是嚴格白名單 {@code [A-Za-z0-9._-]{1,64}}（不能是 {@code .}／{@code ..}），不可能跳出資料夾。
 * 上傳前驗證是合法 ZIP、條目路徑不跳出資料夾、單槽與帳號總容量上限；寫入先寫同資料夾暫存檔再原子改名。
 */
public final class CloudSaveStore {

    private static final Logger LOG = Logger.getLogger(CloudSaveStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    static final String SUFFIX = ".zip";

    public static final long DEFAULT_MAX_SLOT_BYTES = 5L * 1024 * 1024;
    public static final long DEFAULT_MAX_ACCOUNT_BYTES = 50L * 1024 * 1024;
    /** ZIP 條目上限與解壓後總大小上限（防壓縮炸彈）。 */
    static final int MAX_ENTRIES = 5000;
    static final long MAX_UNCOMPRESSED_BYTES = 256L * 1024 * 1024;
    /** 每個帳號每分鐘最多幾次寫入（上傳、刪除）與讀取。 */
    public static final int DEFAULT_WRITES_PER_MINUTE = 30;
    public static final int DEFAULT_READS_PER_MINUTE = 120;
    static final long WINDOW_MS = 60_000L;

    /** 槽位摘要。 */
    public static final class Info {
        public final String slot;
        public final long sizeBytes;
        public final long updatedAt;
        public final String sha256;

        Info(String slot, long sizeBytes, long updatedAt, String sha256) {
            this.slot = slot;
            this.sizeBytes = sizeBytes;
            this.updatedAt = updatedAt;
            this.sha256 = sha256;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("slot", slot);
            m.put("sizeBytes", sizeBytes);
            m.put("updatedAt", updatedAt);
            m.put("sha256", sha256);
            return m;
        }
    }

    /** 下載內容。 */
    public static final class Blob {
        public final Info info;
        public final byte[] bytes;

        Blob(Info info, byte[] bytes) {
            this.info = info;
            this.bytes = bytes;
        }
    }

    /** 拒絕的原因（對應 HTTP 狀態碼）。 */
    public static final class Rejected extends Exception {
        private static final long serialVersionUID = 1L;
        public final int status;

        Rejected(int status, String message) {
            super(message, null, false, false);
            this.status = status;
        }
    }

    private final Path root;
    private final long maxSlotBytes;
    private final long maxAccountBytes;
    private final int writesPerMinute;
    private final int readsPerMinute;
    private final LongSupplier clock;
    private final Object lock = new Object();
    private final Map<String, Deque<Long>> writeLog = new HashMap<>();
    private final Map<String, Deque<Long>> readLog = new HashMap<>();
    private final Map<Path, String[]> shaCache = new ConcurrentHashMap<>();

    public CloudSaveStore() {
        this(defaultDirectory(), DEFAULT_MAX_SLOT_BYTES, DEFAULT_MAX_ACCOUNT_BYTES,
                DEFAULT_WRITES_PER_MINUTE, DEFAULT_READS_PER_MINUTE, System::currentTimeMillis);
    }

    public CloudSaveStore(Path root, long maxSlotBytes, long maxAccountBytes,
                          int writesPerMinute, int readsPerMinute, LongSupplier clock) {
        this.root = root;
        this.maxSlotBytes = maxSlotBytes;
        this.maxAccountBytes = maxAccountBytes;
        this.writesPerMinute = writesPerMinute;
        this.readsPerMinute = readsPerMinute;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        Path dir = StorageLocation.resolve(
                System.getProperty("punchclock.saves.dir"),
                System.getenv("CLOUD_SAVES_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("saves"),
                Paths.get(home, ".punchclock", "saves"));
        LOG.info("雲端存檔目錄：" + dir);
        return dir;
    }

    public Path root() {
        return root;
    }

    public long maxSlotBytes() {
        return maxSlotBytes;
    }

    public static boolean isValidName(String name) {
        return name != null && NAME.matcher(name).matches() && !".".equals(name) && !"..".equals(name);
    }

    public List<Info> list(String account) throws Rejected, IOException {
        Path dir = accountDir(account);
        rate(readLog, account, readsPerMinute);
        List<Info> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + SUFFIX)) {
            for (Path p : ds) {
                String file = p.getFileName().toString();
                String slot = file.substring(0, file.length() - SUFFIX.length());
                if (isValidName(slot) && Files.isRegularFile(p)) {
                    try {
                        out.add(info(slot, p));
                    } catch (NoSuchFileException ignored) {
                        // 剛好被刪掉
                    }
                }
            }
        }
        out.sort(Comparator.comparing(i -> i.slot));
        return out;
    }

    /** 下載；沒有這個槽位回傳 {@code null}。 */
    public Blob get(String account, String slot) throws Rejected, IOException {
        Path file = slotFile(account, slot);
        rate(readLog, account, readsPerMinute);
        try {
            byte[] bytes = Files.readAllBytes(file);
            long updated = Files.getLastModifiedTime(file).toMillis();
            return new Blob(new Info(slot, bytes.length, updated, sha256(bytes)), bytes);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    public Info put(String account, String slot, byte[] zip) throws Rejected, IOException {
        Path file = slotFile(account, slot);
        if (zip == null || zip.length == 0) {
            throw new Rejected(400, "存檔內容是空的");
        }
        if (zip.length > maxSlotBytes) {
            throw new Rejected(413, "存檔超過單一槽位上限 " + mb(maxSlotBytes));
        }
        validateZip(zip);
        rate(writeLog, account, writesPerMinute);
        synchronized (lock) {
            long others = accountBytes(file.getParent(), file);
            if (others + zip.length > maxAccountBytes) {
                throw new Rejected(413, "雲端存檔總容量超過上限 " + mb(maxAccountBytes));
            }
            Files.createDirectories(file.getParent());
            Path tmp = Files.createTempFile(file.getParent(), ".upload-", ".tmp");
            try {
                Files.write(tmp, zip);
                Files.setLastModifiedTime(tmp, FileTime.fromMillis(clock.getAsLong()));
                try {
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            String sha = sha256(zip);
            long updated = Files.getLastModifiedTime(file).toMillis();
            shaCache.put(file, new String[] {Long.toString(updated), Long.toString(zip.length), sha});
            return new Info(slot, zip.length, updated, sha);
        }
    }

    public boolean delete(String account, String slot) throws Rejected, IOException {
        Path file = slotFile(account, slot);
        rate(writeLog, account, writesPerMinute);
        synchronized (lock) {
            shaCache.remove(file);
            return Files.deleteIfExists(file);
        }
    }

    // ---- 內部 ----

    private Path accountDir(String account) throws Rejected {
        if (!isValidName(account)) {
            throw new Rejected(400, "帳號名稱不合法");
        }
        Path base = root.toAbsolutePath().normalize();
        Path dir = base.resolve(account).normalize();
        if (!dir.getParent().equals(base)) {
            throw new Rejected(400, "帳號名稱不合法");
        }
        return dir;
    }

    private Path slotFile(String account, String slot) throws Rejected {
        Path dir = accountDir(account);
        if (!isValidName(slot)) {
            throw new Rejected(400, "槽位名稱只能用英數與 . _ -（1～64 字）");
        }
        Path file = dir.resolve(slot + SUFFIX).normalize();
        if (!dir.equals(file.getParent())) {
            throw new Rejected(400, "槽位名稱不合法");
        }
        return file;
    }

    private long accountBytes(Path dir, Path except) throws IOException {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        long total = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + SUFFIX)) {
            for (Path p : ds) {
                if (!p.equals(except) && Files.isRegularFile(p)) {
                    total += Files.size(p);
                }
            }
        }
        return total;
    }

    private Info info(String slot, Path p) throws IOException {
        long size = Files.size(p);
        long updated = Files.getLastModifiedTime(p).toMillis();
        String[] cached = shaCache.get(p);
        if (cached != null && cached[0].equals(Long.toString(updated)) && cached[1].equals(Long.toString(size))) {
            return new Info(slot, size, updated, cached[2]);
        }
        String sha = sha256(Files.readAllBytes(p));
        shaCache.put(p, new String[] {Long.toString(updated), Long.toString(size), sha});
        return new Info(slot, size, updated, sha);
    }

    private void rate(Map<String, Deque<Long>> logs, String account, int perMinute) throws Rejected {
        long now = clock.getAsLong();
        synchronized (logs) {
            Deque<Long> q = logs.computeIfAbsent(account, k -> new ArrayDeque<>());
            while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= perMinute) {
                throw new Rejected(429, "操作太頻繁，請稍後再試");
            }
            q.addLast(now);
        }
    }

    /** 合法 ZIP：檔頭是 PK、至少一個條目、條目路徑安全、數量與解壓大小在上限內。 */
    static void validateZip(byte[] zip) throws Rejected {
        if (zip.length < 4 || zip[0] != 'P' || zip[1] != 'K' || zip[2] != 3 || zip[3] != 4) {
            throw new Rejected(400, "不是有效的 ZIP 檔");
        }
        int count = 0;
        long total = 0;
        byte[] buf = new byte[16 * 1024];
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (++count > MAX_ENTRIES) {
                    throw new Rejected(400, "ZIP 檔案數量太多");
                }
                if (!isSafeEntryName(e.getName())) {
                    throw new Rejected(400, "ZIP 內有不安全的路徑：" + e.getName());
                }
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_UNCOMPRESSED_BYTES) {
                        throw new Rejected(400, "ZIP 解壓後太大");
                    }
                }
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new Rejected(400, "不是有效的 ZIP 檔");
        }
        if (count == 0) {
            throw new Rejected(400, "ZIP 裡沒有檔案");
        }
    }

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

    static String sha256(byte[] bytes) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : h) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String mb(long bytes) {
        return (bytes % (1024 * 1024) == 0 ? (bytes / (1024 * 1024)) + " MB" : bytes + " bytes");
    }
}
