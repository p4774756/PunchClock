package com.example.plugin.dosbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * 把資料夾轉成 jDOSBox 的 {@code MOUNT C} 能吃的純 ASCII 路徑（#1664）。
 *
 * <p>路徑含中文等非 ASCII 字元時，jDOSBox 會把那些字元吃掉；這時在純 ASCII 的資料夾下建一個
 * 指向原資料夾的符號連結（Windows 不行就改用 directory junction），改掛連結。連結只是別名，
 * 讀寫都直接落在原資料夾；清理時只刪連結本身，絕不碰原資料夾內容。
 */
final class MountPathBridge {

    /** 連結資料夾的名稱（放在外掛資料夾或純 ASCII 暫存目錄下）。 */
    static final String LINK_DIR = "mnt";

    private MountPathBridge() {
    }

    /** 掛載用的路徑與清理方式。 */
    static final class Link implements AutoCloseable {
        private final Path mountPath;
        private final Path created;
        private final boolean junction;

        Link(Path mountPath, Path created, boolean junction) {
            this.mountPath = mountPath;
            this.created = created;
            this.junction = junction;
        }

        /** 要傳給 {@code MOUNT C} 的路徑。 */
        Path mountPath() {
            return mountPath;
        }

        /** 是否真的建了連結（純 ASCII 路徑直接沿用時為 false）。 */
        boolean isBridged() {
            return created != null;
        }

        /** 只刪連結本身；原資料夾與內容不受影響。可重複呼叫。 */
        @Override
        public void close() {
            if (created == null) {
                return;
            }
            try {
                if (Files.isSymbolicLink(created)) {
                    Files.deleteIfExists(created);
                } else if (junction && Files.isDirectory(created)) {
                    // Windows junction 不是 Java 認得的 symlink；Files.delete 對它只會移除連結本身
                    // （原資料夾有內容時 RemoveDirectory 也不會遞迴刪除）。
                    Files.deleteIfExists(created);
                }
            } catch (IOException ignored) {
                // 清不掉也無妨：下次同一個資料夾會沿用，暫存目錄也會被系統清掉
            }
        }
    }

    /** 路徑是否純 ASCII 且不含 DOSBox 命令列會誤判的字元。 */
    static boolean isSafe(String path) {
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x20 || c > 0x7E || "\";%<>|&^".indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * @param dataDir 外掛資料夾（可能含中文）
     * @param dir     使用者選的資料夾
     * @return 純 ASCII 可掛載的路徑；無法建立連結時丟 {@link IOException}（訊息為繁體中文）
     */
    static Link prepare(Path dataDir, Path dir) throws IOException {
        Path real = dir.toAbsolutePath().normalize();
        String s = real.toString();
        if (isSafe(s)) {
            return new Link(real, null, false);
        }
        boolean ascii = true;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < 0x20 || s.charAt(i) > 0x7E) {
                ascii = false;
                break;
            }
        }
        if (s.indexOf('"') >= 0) {
            throw new IOException("資料夾路徑不能含有雙引號");
        }
        try {
            return createLink(dataDir, real);
        } catch (IOException e) {
            if (ascii) {
                // 只是含特殊符號、本身仍是 ASCII：連結建不起來就維持原本的做法
                return new Link(real, null, false);
            }
            throw e;
        }
    }

    private static Link createLink(Path dataDir, Path real) throws IOException {
        String name = shortHash(real.toString());
        IOException last = null;
        for (Path base : candidateBases(dataDir)) {
            if (!isSafe(base.toString())) {
                continue;
            }
            Path link = base.resolve(name);
            try {
                Files.createDirectories(base);
                if (Files.isSymbolicLink(link)) {
                    if (Files.isSameFile(link, real)) {
                        return new Link(link, link, false);
                    }
                    Files.delete(link);
                } else if (Files.exists(link)) {
                    continue; // 不是我們建的東西，別動
                }
                try {
                    Files.createSymbolicLink(link, real);
                    return new Link(link, link, false);
                } catch (IOException | UnsupportedOperationException | SecurityException e) {
                    if (!isWindows()) {
                        last = e instanceof IOException ? (IOException) e : new IOException(e);
                        continue;
                    }
                }
                makeJunction(link, real);
                return new Link(link, link, true);
            } catch (IOException e) {
                last = e;
            }
        }
        throw new IOException("資料夾路徑含有中文或特殊字元，且無法建立英文捷徑"
                + (last == null ? "" : "（" + last.getMessage() + "）") + "，請改放到純英文路徑再試", last);
    }

    private static List<Path> candidateBases(Path dataDir) {
        List<Path> bases = new ArrayList<>();
        if (dataDir != null) {
            bases.add(dataDir.toAbsolutePath().normalize().resolve(LINK_DIR));
        }
        String tmp = System.getProperty("java.io.tmpdir");
        if (tmp != null && !tmp.isEmpty()) {
            bases.add(Paths.get(tmp).toAbsolutePath().normalize().resolve("syshelper-dosbox-mnt"));
        }
        if (isWindows()) {
            String drive = System.getenv("SystemDrive");
            bases.add(Paths.get((drive == null || drive.isEmpty() ? "C:" : drive) + "\\syshelper-dosbox-mnt"));
        } else {
            bases.add(Paths.get("/tmp/syshelper-dosbox-mnt"));
        }
        return bases;
    }

    private static void makeJunction(Path link, Path target) throws IOException {
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
                .redirectErrorStream(true).start();
        try {
            p.getInputStream().readAllBytes();
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("mklink 逾時");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
            throw new IOException("mklink 被中斷", e);
        }
        if (p.exitValue() != 0 || !Files.isDirectory(link)) {
            throw new IOException("mklink /J 失敗");
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 同一個資料夾永遠得到同一個 8 碼英數名稱。 */
    static String shortHash(String path) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(path.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("g");
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", d[i] & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
