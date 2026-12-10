package com.example.plugin.gb;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

/**
 * GB／GBC 私人雲端遊戲庫的本機快取（#1665／#1668）：下載的遊戲放在 {@code <dataDir>/cloud-games/<id>.<gb|gbc|zip>}。
 * 開啟前先比對快取的 sha256 跟雲端清單，一樣就直接掛載不重抓；離線時清單改列已快取的遊戲。
 */
final class GbCloudGames {

    static final String DIR = "cloud-games";
    static final String[] EXTS = {"gb", "gbc", "zip"};
    static final String INDEX = "index.properties";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** {@link #ensureLocal} 的結果。 */
    static final class Local {
        final Path file;
        final boolean downloaded;

        Local(Path file, boolean downloaded) {
            this.file = file;
            this.downloaded = downloaded;
        }
    }

    private GbCloudGames() {
    }

    static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches() && !".".equals(id) && !"..".equals(id);
    }

    static Path cacheDir(Path dataDir) {
        return dataDir.resolve(DIR);
    }

    static String normExt(String ext) {
        String e = ext == null ? "" : ext.trim().toLowerCase(java.util.Locale.ROOT);
        for (String x : EXTS) {
            if (x.equals(e)) {
                return x;
            }
        }
        return "gb";
    }

    static Path cacheFile(Path dataDir, String id, String ext) throws IOException {
        if (!isValidId(id)) {
            throw new IOException("遊戲代號不合法：" + id);
        }
        Path dir = cacheDir(dataDir).toAbsolutePath().normalize();
        Path f = dir.resolve(id + "." + normExt(ext)).normalize();
        if (!dir.equals(f.getParent())) {
            throw new IOException("遊戲代號不合法：" + id);
        }
        return f;
    }

    /** 這個檔案是不是雲端遊戲庫的快取（回傳代號，不是就回傳 null）。 */
    static String cachedId(Path dataDir, Path file) {
        if (file == null || file.getFileName() == null) {
            return null;
        }
        Path dir = cacheDir(dataDir).toAbsolutePath().normalize();
        Path f = file.toAbsolutePath().normalize();
        String n = f.getFileName().toString();
        int dot = n.lastIndexOf('.');
        if (!dir.equals(f.getParent()) || dot <= 0 || !n.substring(dot + 1).equals(normExt(n.substring(dot + 1)))) {
            return null;
        }
        String id = n.substring(0, dot);
        return isValidId(id) ? id : null;
    }

    /** 快取已經是雲端那份（sha256 相同）就不用重抓。 */
    static boolean isCacheHit(Path cache, String sha256) {
        if (sha256 == null || sha256.isEmpty() || !Files.isRegularFile(cache)) {
            return false;
        }
        try {
            return sha256.equalsIgnoreCase(sha256(cache));
        } catch (IOException e) {
            return false;
        }
    }

    /** 確保本機有最新的遊戲檔：快取命中直接回傳，否則串流下載。會連網，不要在事件緒呼叫。 */
    static Local ensureLocal(GameRemote remote, GameRemote.Game game, Path dataDir, BiConsumer<Long, Long> progress)
            throws IOException {
        Path cache = cacheFile(dataDir, game.id, game.ext);
        if (isCacheHit(cache, game.sha256)) {
            remember(dataDir, game);
            return new Local(cache, false);
        }
        GameRemote.Game got = remote.download(game.id, cache, progress);
        if (got == null) {
            throw new IOException("雲端沒有這款遊戲了");
        }
        remember(dataDir, new GameRemote.Game(game.id, game.name, game.ext, got.sizeBytes, got.sha256, got.updatedAt));
        return new Local(cache, true);
    }

    /** 記下快取遊戲的名稱與 sha256（離線時列清單用）。 */
    static synchronized void remember(Path dataDir, GameRemote.Game game) {
        try {
            Properties p = loadIndex(dataDir);
            p.setProperty(game.id + ".name", game.name);
            p.setProperty(game.id + ".sha256", game.sha256);
            p.setProperty(game.id + ".ext", normExt(game.ext));
            saveIndex(dataDir, p);
        } catch (IOException ignored) {
            // 只影響離線清單
        }
    }

    static synchronized void forget(Path dataDir, String id) {
        try {
            Properties p = loadIndex(dataDir);
            p.remove(id + ".name");
            p.remove(id + ".sha256");
            p.remove(id + ".ext");
            saveIndex(dataDir, p);
        } catch (IOException ignored) {
            // 只影響離線清單
        }
    }

    /** 本機已快取的遊戲（離線時的清單）。 */
    static synchronized List<GameRemote.Game> cachedGames(Path dataDir) {
        List<GameRemote.Game> out = new ArrayList<>();
        Properties p;
        try {
            p = loadIndex(dataDir);
        } catch (IOException e) {
            return out;
        }
        TreeSet<String> ids = new TreeSet<>();
        for (String k : p.stringPropertyNames()) {
            if (k.endsWith(".name")) {
                ids.add(k.substring(0, k.length() - ".name".length()));
            }
        }
        for (String id : ids) {
            try {
                String ext = normExt(p.getProperty(id + ".ext", "gb"));
                Path f = cacheFile(dataDir, id, ext);
                if (Files.isRegularFile(f)) {
                    out.add(new GameRemote.Game(id, p.getProperty(id + ".name", id), ext, Files.size(f),
                            p.getProperty(id + ".sha256", ""), Files.getLastModifiedTime(f).toMillis()));
                }
            } catch (IOException ignored) {
                // 略過
            }
        }
        return out;
    }

    private static Properties loadIndex(Path dataDir) throws IOException {
        Properties p = new Properties();
        Path f = cacheDir(dataDir).resolve(INDEX);
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        return p;
    }

    private static void saveIndex(Path dataDir, Properties p) throws IOException {
        Path dir = cacheDir(dataDir);
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".index-", ".tmp");
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                p.store(w, null);
            }
            try {
                Files.move(tmp, dir.resolve(INDEX), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, dir.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String sha256(Path file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder(64);
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /** 顯示用大小。 */
    static String size(long bytes) {
        if (bytes >= 1024 * 1024) {
            return String.format("%.1f MB", bytes / (1024.0 * 1024));
        }
        return Math.max(1, bytes / 1024) + " KB";
    }
}
