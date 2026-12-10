package com.example.server.games;

import com.example.server.store.StorageLocation;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 私人雲端遊戲庫（#1665）：DOS 與 GB／GBC 共用。每個平台一個資料夾，每款遊戲一個檔案加一份中繼資料 JSON，
 * 存在 {@code /var/data/cloud-games/<platform>/}（Render 永久磁碟）。本機用 {@code -Dpunchclock.cloudgames.dir}
 * 或環境變數 {@code CLOUD_GAMES_DIR} 指定，沒有就放家目錄。
 *
 * <p>平台只接受 {@link #PLATFORMS}；遊戲代號是嚴格白名單 {@code [A-Za-z0-9._-]{1,64}}（不能是 {@code .}／{@code ..}），
 * 不可能跳出資料夾。上傳一律串流寫進同資料夾暫存檔（邊寫邊算 sha256、超過單款上限立即中止），
 * 驗證格式（DOS 必須是合法 ZIP；GB 必須是 .gb／.gbc ROM 或內含 ROM 的合法 ZIP，ZIP 條目都不能跳出資料夾），
 * 再檢查所有平台加總的容量上限，最後原子改名。
 */
public final class CloudGameStore {

    private static final Logger LOG = Logger.getLogger(CloudGameStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Gson GSON = new Gson();

    /** 允許的平台。 */
    public static final Set<String> PLATFORMS = Set.of("dos", "gb");

    static final String DATA_SUFFIX = ".game";
    static final String META_SUFFIX = ".json";

    public static final long DEFAULT_MAX_GAME_BYTES = 50L * 1024 * 1024;
    public static final long DEFAULT_MAX_TOTAL_BYTES = 500L * 1024 * 1024;
    /** ZIP 條目上限與解壓後總大小上限（防壓縮炸彈）。 */
    static final int MAX_ENTRIES = 20_000;
    static final long MAX_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024;
    /** GB／GBC ROM 大小範圍（標頭到 0x150；最大 8 MB）。 */
    static final int MIN_ROM_BYTES = 0x150;
    static final long MAX_ROM_BYTES = 8L * 1024 * 1024;
    static final int MAX_NAME_CHARS = 100;

    /** 遊戲摘要。 */
    public static final class Info {
        public final String id;
        public final String name;
        public final String ext;
        public final long sizeBytes;
        public final String sha256;
        public final long updatedAt;

        Info(String id, String name, String ext, long sizeBytes, String sha256, long updatedAt) {
            this.id = id;
            this.name = name;
            this.ext = ext;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.updatedAt = updatedAt;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("ext", ext);
            m.put("sizeBytes", sizeBytes);
            m.put("sha256", sha256);
            m.put("updatedAt", updatedAt);
            return m;
        }
    }

    /** 下載用：摘要與實際檔案（呼叫端串流送出）。 */
    public static final class Blob {
        public final Info info;
        public final Path file;

        Blob(Info info, Path file) {
            this.info = info;
            this.file = file;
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
    private final long maxGameBytes;
    private final long maxTotalBytes;
    private final LongSupplier clock;
    private final Object lock = new Object();

    public CloudGameStore() {
        this(defaultDirectory(), DEFAULT_MAX_GAME_BYTES, DEFAULT_MAX_TOTAL_BYTES, System::currentTimeMillis);
    }

    public CloudGameStore(Path root, long maxGameBytes, long maxTotalBytes, LongSupplier clock) {
        this.root = root;
        this.maxGameBytes = maxGameBytes;
        this.maxTotalBytes = maxTotalBytes;
        this.clock = clock == null ? System::currentTimeMillis : clock;
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        Path dir = StorageLocation.resolve(
                System.getProperty("punchclock.cloudgames.dir"),
                System.getenv("CLOUD_GAMES_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("cloud-games"),
                Paths.get(home, ".punchclock", "cloud-games"));
        LOG.info("雲端遊戲庫目錄：" + dir);
        return dir;
    }

    public Path root() {
        return root;
    }

    public long maxGameBytes() {
        return maxGameBytes;
    }

    public long maxTotalBytes() {
        return maxTotalBytes;
    }

    public static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches() && !".".equals(id) && !"..".equals(id);
    }

    public static boolean isValidPlatform(String platform) {
        return platform != null && PLATFORMS.contains(platform);
    }

    /** 列出某個平台的遊戲（依名稱排序）。 */
    public List<Info> list(String platform) throws Rejected, IOException {
        Path dir = platformDir(platform);
        List<Info> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + DATA_SUFFIX)) {
            for (Path p : ds) {
                String file = p.getFileName().toString();
                String id = file.substring(0, file.length() - DATA_SUFFIX.length());
                if (isValidId(id) && Files.isRegularFile(p)) {
                    try {
                        out.add(info(dir, id, p));
                    } catch (NoSuchFileException ignored) {
                        // 剛好被刪掉
                    }
                }
            }
        }
        out.sort(Comparator.comparing((Info i) -> i.name.toLowerCase(Locale.ROOT)).thenComparing(i -> i.id));
        return out;
    }

    /** 所有平台加總使用量。 */
    public long usedBytes() throws IOException {
        return totalBytes(null);
    }

    /** 下載；沒有這款遊戲回傳 {@code null}。 */
    public Blob get(String platform, String id) throws Rejected, IOException {
        Path dir = platformDir(platform);
        Path file = dataFile(dir, id);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return new Blob(info(dir, id, file), file);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    /**
     * 串流上傳（覆蓋同代號）。{@code declaredLength} 為 {@code Content-Length}（不知道時傳 -1），
     * 超過單款上限或總容量上限時在讀 body 之前就拒絕。
     *
     * @param name    顯示名稱（可中文）；空白時用代號
     * @param extHint 原始副檔名提示（例如檔名的 {@code gbc}），用來區分 .gb／.gbc；可為 null
     */
    public Info put(String platform, String id, String name, String extHint, InputStream body, long declaredLength)
            throws Rejected, IOException {
        Path dir = platformDir(platform);
        Path file = dataFile(dir, id);
        if (declaredLength > maxGameBytes) {
            throw new Rejected(413, "遊戲檔超過單款上限 " + mb(maxGameBytes));
        }
        if (declaredLength > 0 && totalBytes(file) + declaredLength > maxTotalBytes) {
            throw new Rejected(413, "雲端遊戲庫總容量超過上限 " + mb(maxTotalBytes));
        }
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".upload-", ".tmp");
        try {
            long size;
            String sha;
            MessageDigest md = sha256();
            try (OutputStream os = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = body.read(buf)) > 0) {
                    total += n;
                    if (total > maxGameBytes) {
                        throw new Rejected(413, "遊戲檔超過單款上限 " + mb(maxGameBytes));
                    }
                    md.update(buf, 0, n);
                    os.write(buf, 0, n);
                }
                size = total;
            }
            if (size == 0) {
                throw new Rejected(400, "遊戲檔是空的");
            }
            sha = hex(md.digest());
            String ext = validate(platform, tmp, extHint);
            String display = cleanName(name, id);
            synchronized (lock) {
                if (totalBytes(file) + size > maxTotalBytes) {
                    throw new Rejected(413, "雲端遊戲庫總容量超過上限 " + mb(maxTotalBytes));
                }
                long now = clock.getAsLong();
                Info info = new Info(id, display, ext, size, sha, now);
                move(tmp, file);
                writeMeta(metaFile(dir, id), info);
                return info;
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public boolean delete(String platform, String id) throws Rejected, IOException {
        Path dir = platformDir(platform);
        Path file = dataFile(dir, id);
        synchronized (lock) {
            boolean removed = Files.deleteIfExists(file);
            Files.deleteIfExists(metaFile(dir, id));
            return removed;
        }
    }

    // ---- 內部 ----

    private Path platformDir(String platform) throws Rejected {
        if (!isValidPlatform(platform)) {
            throw new Rejected(400, "不支援的平台（只接受 " + String.join("、", new java.util.TreeSet<>(PLATFORMS)) + "）");
        }
        Path base = root.toAbsolutePath().normalize();
        Path dir = base.resolve(platform).normalize();
        if (!base.equals(dir.getParent())) {
            throw new Rejected(400, "不支援的平台");
        }
        return dir;
    }

    private static Path dataFile(Path dir, String id) throws Rejected {
        if (!isValidId(id)) {
            throw new Rejected(400, "遊戲代號只能用英數與 . _ -（1～64 字）");
        }
        Path file = dir.resolve(id + DATA_SUFFIX).normalize();
        if (!dir.equals(file.getParent())) {
            throw new Rejected(400, "遊戲代號不合法");
        }
        return file;
    }

    private static Path metaFile(Path dir, String id) {
        return dir.resolve(id + META_SUFFIX);
    }

    private Info info(Path dir, String id, Path file) throws IOException {
        long size = Files.size(file);
        Path meta = metaFile(dir, id);
        if (Files.isRegularFile(meta)) {
            try {
                JsonObject o = JsonParser.parseString(Files.readString(meta, StandardCharsets.UTF_8)).getAsJsonObject();
                long metaSize = o.has("sizeBytes") ? o.get("sizeBytes").getAsLong() : -1;
                if (metaSize == size && o.has("sha256")) {
                    return new Info(id,
                            o.has("name") ? cleanName(o.get("name").getAsString(), id) : id,
                            o.has("ext") ? o.get("ext").getAsString() : "",
                            size, o.get("sha256").getAsString(),
                            o.has("updatedAt") ? o.get("updatedAt").getAsLong() : Files.getLastModifiedTime(file).toMillis());
                }
            } catch (RuntimeException e) {
                LOG.warning("雲端遊戲中繼資料壞掉，重新計算：" + meta);
            }
        }
        // 中繼資料不見或對不上：重新計算並補寫
        MessageDigest md = sha256();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        Info i = new Info(id, id, "", size, hex(md.digest()), Files.getLastModifiedTime(file).toMillis());
        try {
            writeMeta(meta, i);
        } catch (IOException ignored) {
            // 只是快取
        }
        return i;
    }

    private void writeMeta(Path meta, Info info) throws IOException {
        Path tmp = Files.createTempFile(meta.getParent(), ".meta-", ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(info.toMap()), StandardCharsets.UTF_8);
            move(tmp, meta);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 所有平台的遊戲檔總大小（不含 {@code except}，覆蓋上傳時用）。 */
    private long totalBytes(Path except) throws IOException {
        long total = 0;
        Path base = root.toAbsolutePath().normalize();
        for (String p : PLATFORMS) {
            Path dir = base.resolve(p);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + DATA_SUFFIX)) {
                for (Path f : ds) {
                    if (!f.equals(except) && Files.isRegularFile(f)) {
                        try {
                            total += Files.size(f);
                        } catch (NoSuchFileException ignored) {
                            // 剛好被刪掉
                        }
                    }
                }
            }
        }
        return total;
    }

    /** 驗證格式並回傳副檔名（{@code zip}／{@code gb}／{@code gbc}）。 */
    static String validate(String platform, Path file, String extHint) throws Rejected, IOException {
        boolean zip = isZipHeader(file);
        if ("dos".equals(platform)) {
            if (!zip) {
                throw new Rejected(400, "DOS 遊戲請上傳 ZIP 檔");
            }
            validateZip(file, null);
            return "zip";
        }
        // gb
        if (zip) {
            validateZip(file, new String[] {".gb", ".gbc"});
            return "zip";
        }
        long size = Files.size(file);
        if (size < MIN_ROM_BYTES || size > MAX_ROM_BYTES) {
            throw new Rejected(400, "不是有效的 GB／GBC ROM（.gb／.gbc）");
        }
        byte[] header = new byte[MIN_ROM_BYTES];
        try (InputStream in = Files.newInputStream(file)) {
            if (in.readNBytes(header, 0, header.length) != header.length) {
                throw new Rejected(400, "不是有效的 GB／GBC ROM（.gb／.gbc）");
            }
        }
        if (!hasNintendoLogo(header)) {
            throw new Rejected(400, "不是有效的 GB／GBC ROM（.gb／.gbc）");
        }
        String hint = extHint == null ? "" : extHint.trim().toLowerCase(Locale.ROOT);
        if (hint.startsWith(".")) {
            hint = hint.substring(1);
        }
        if ("gb".equals(hint) || "gbc".equals(hint)) {
            return hint;
        }
        int cgb = header[0x143] & 0xFF;
        return cgb == 0x80 || cgb == 0xC0 ? "gbc" : "gb";
    }

    /** GB 開機 ROM 會檢查的任天堂標誌（卡匣標頭 0x104–0x133），用來確認真的是 GB／GBC ROM。 */
    static final byte[] NINTENDO_LOGO = {
        (byte) 0xCE, (byte) 0xED, 0x66, 0x66, (byte) 0xCC, 0x0D, 0x00, 0x0B, 0x03, 0x73, 0x00, (byte) 0x83,
        0x00, 0x0C, 0x00, 0x0D, 0x00, 0x08, 0x11, 0x1F, (byte) 0x88, (byte) 0x89, 0x00, 0x0E,
        (byte) 0xDC, (byte) 0xCC, 0x6E, (byte) 0xE6, (byte) 0xDD, (byte) 0xDD, (byte) 0xD9, (byte) 0x99,
        (byte) 0xBB, (byte) 0xBB, 0x67, 0x63, 0x6E, 0x0E, (byte) 0xEC, (byte) 0xCC, (byte) 0xDD, (byte) 0xDC,
        (byte) 0x99, (byte) 0x9F, (byte) 0xBB, (byte) 0xB9, 0x33, 0x3E
    };

    static boolean hasNintendoLogo(byte[] header) {
        if (header.length < 0x104 + NINTENDO_LOGO.length) {
            return false;
        }
        for (int i = 0; i < NINTENDO_LOGO.length; i++) {
            if (header[0x104 + i] != NINTENDO_LOGO[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean isZipHeader(Path file) throws IOException {
        byte[] h = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            if (in.readNBytes(h, 0, 4) != 4) {
                return false;
            }
        }
        return h[0] == 'P' && h[1] == 'K' && h[2] == 3 && h[3] == 4;
    }

    /**
     * 合法 ZIP：至少一個條目、條目路徑都安全（zip-slip）、數量與解壓大小在上限內；
     * {@code requiredExts} 不為 null 時至少要有一個條目是這些副檔名。
     */
    static void validateZip(Path file, String[] requiredExts) throws Rejected {
        int count = 0;
        long total = 0;
        boolean found = requiredExts == null;
        byte[] buf = new byte[64 * 1024];
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                if (++count > MAX_ENTRIES) {
                    throw new Rejected(400, "ZIP 檔案數量太多");
                }
                if (!isSafeEntryName(e.getName())) {
                    throw new Rejected(400, "ZIP 內有不安全的路徑：" + e.getName());
                }
                if (!found && !e.isDirectory()) {
                    String lower = e.getName().toLowerCase(Locale.ROOT);
                    for (String ext : requiredExts) {
                        if (lower.endsWith(ext)) {
                            found = true;
                            break;
                        }
                    }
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
        if (!found) {
            throw new Rejected(400, "ZIP 裡找不到 .gb／.gbc ROM");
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

    /** 顯示名稱：去掉控制字元、最多 {@value #MAX_NAME_CHARS} 字；空白時用代號。 */
    static String cleanName(String name, String id) {
        if (name == null) {
            return id;
        }
        StringBuilder sb = new StringBuilder();
        name.codePoints().filter(cp -> !Character.isISOControl(cp)).limit(MAX_NAME_CHARS).forEach(sb::appendCodePoint);
        String s = sb.toString().trim();
        return s.isEmpty() ? id : s;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] h) {
        StringBuilder sb = new StringBuilder(64);
        for (byte b : h) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String mb(long bytes) {
        return (bytes % (1024 * 1024) == 0 ? (bytes / (1024 * 1024)) + " MB" : bytes + " bytes");
    }
}
