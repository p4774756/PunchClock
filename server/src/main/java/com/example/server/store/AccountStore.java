package com.example.server.store;

import com.example.PeerFileRules;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * #1926 裝置主控台的一般帳號與裝置歸屬。
 *
 * <p>{@code admin} 不存在這裡：密碼沿用環境變數 {@code ADMIN_PASSWORD}、心跳沿用全域 {@code HEARTBEAT_SECRET}。
 * 一般帳號的密碼存 bcrypt 雜湊，專屬心跳 Token 只存 SHA-256（明文只在建立／重設時回給 admin 一次）。
 * 裝置歸屬（裝置 ID → 帳號）也存在同一個檔，重新部署後同一個裝置 ID 仍然不能被別的帳號搶走。
 *
 * <p>存放在永久磁碟 {@code /var/data/accounts/accounts.json}（本機是 {@code ~/.punchclock/accounts}），
 * 原子寫入；所有方法都 synchronized，資料量小（帳號數十個），不需要更細的鎖。
 */
public final class AccountStore {

    private static final Logger LOG = Logger.getLogger(AccountStore.class.getName());
    public static final String ADMIN = "admin";
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final String FILE_NAME = "accounts.json";
    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9_.-]{1,31}$");
    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 128;
    private static final int BCRYPT_ROUNDS = 10;
    /** 帳號不存在時也跑一次 bcrypt，避免用回應時間猜帳號。 */
    private static final String DUMMY_HASH = BCrypt.hashpw("punchclock-dummy-password", BCrypt.gensalt(BCRYPT_ROUNDS));
    private static final java.util.Set<String> RESERVED = java.util.Set.of(
            ADMIN, "root", "administrator", "system", "guest", "new", "sysop");

    private final Path dir;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Account> accounts = new TreeMap<>();
    /** 心跳 Token 雜湊 → 帳號。 */
    private final Map<String, String> tokenIndex = new LinkedHashMap<>();
    /** 正規化裝置 ID → 帳號。 */
    private final Map<String, String> owners = new TreeMap<>();

    public AccountStore(Path dir) {
        this.dir = dir;
        load();
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        Path dir = StorageLocation.resolve(
                System.getProperty("punchclock.accounts.dir"),
                System.getenv("ACCOUNTS_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("accounts"),
                Paths.get(home, ".punchclock", "accounts"));
        LOG.info("帳號資料目錄：" + dir);
        return dir;
    }

    public Path directory() {
        return dir;
    }

    // ---------- 帳號 ----------

    public static String normalizeUsername(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public synchronized List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Account a : accounts.values()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("username", a.username);
            row.put("enabled", a.enabled);
            row.put("createdAt", a.createdAt);
            row.put("devices", devicesOfLocked(a.username));
            out.add(row);
        }
        return out;
    }

    public synchronized boolean exists(String username) {
        return accounts.containsKey(normalizeUsername(username));
    }

    /** 帳號存在且啟用中。{@code admin} 永遠視為啟用。 */
    public synchronized boolean isActive(String username) {
        String u = normalizeUsername(username);
        if (ADMIN.equals(u)) {
            return true;
        }
        Account a = accounts.get(u);
        return a != null && a.enabled;
    }

    /** 建立帳號，成功時 {@link Result#token} 是專屬心跳 Token 明文（只回這一次）。 */
    public synchronized Result create(String rawUsername, String password) {
        String u = normalizeUsername(rawUsername);
        if (!USERNAME.matcher(u).matches()) {
            return Result.fail(400, "帳號只能用 2～32 個英文小寫、數字、底線、點或減號，且要英數字開頭");
        }
        if (RESERVED.contains(u)) {
            return Result.fail(400, "這個帳號名稱保留給系統使用");
        }
        if (accounts.containsKey(u)) {
            return Result.fail(409, "帳號已存在");
        }
        String pwdError = validatePassword(password);
        if (pwdError != null) {
            return Result.fail(400, pwdError);
        }
        Account a = new Account();
        a.username = u;
        a.passwordHash = BCrypt.hashpw(password, BCrypt.gensalt(BCRYPT_ROUNDS));
        a.enabled = true;
        a.createdAt = System.currentTimeMillis();
        String token = newToken();
        a.tokenHash = sha256Hex(token);
        accounts.put(u, a);
        rebuildTokenIndex();
        Result saved = saveOr("已建立帳號 " + u);
        if (!saved.ok) {
            accounts.remove(u);
            rebuildTokenIndex();
            return saved;
        }
        saved.token = token;
        return saved;
    }

    public synchronized Result resetPassword(String username, String password) {
        Account a = accounts.get(normalizeUsername(username));
        if (a == null) {
            return Result.fail(404, "找不到這個帳號");
        }
        String pwdError = validatePassword(password);
        if (pwdError != null) {
            return Result.fail(400, pwdError);
        }
        a.passwordHash = BCrypt.hashpw(password, BCrypt.gensalt(BCRYPT_ROUNDS));
        return saveOr("已重設 " + a.username + " 的密碼");
    }

    /**
     * 一般帳號自己改密碼：先用 {@link #checkPassword} 驗證目前密碼，再套用和建立／重設相同的密碼規則。
     * 只換密碼雜湊，不動心跳 Token 與裝置歸屬；呼叫端不撤銷登入，使用者目前的登入維持不變。
     */
    public Result changeOwnPassword(String username, String currentPassword, String newPassword) {
        String u = normalizeUsername(username);
        if (ADMIN.equals(u)) {
            return Result.fail(403, "管理員密碼由伺服器設定管理，不能在這裡修改");
        }
        if (!exists(u)) {
            return Result.fail(404, "找不到這個帳號");
        }
        if (currentPassword == null || currentPassword.isEmpty() || !checkPassword(u, currentPassword)) {
            return Result.fail(400, "目前密碼不正確");
        }
        String pwdError = validatePassword(newPassword);
        if (pwdError != null) {
            return Result.fail(400, "新" + pwdError);
        }
        if (currentPassword.equals(newPassword)) {
            return Result.fail(400, "新密碼不能和目前密碼相同");
        }
        synchronized (this) {
            Account a = accounts.get(u);
            if (a == null) {
                return Result.fail(404, "找不到這個帳號");
            }
            String previous = a.passwordHash;
            a.passwordHash = BCrypt.hashpw(newPassword, BCrypt.gensalt(BCRYPT_ROUNDS));
            Result saved = saveOr("密碼已更新");
            if (!saved.ok) {
                a.passwordHash = previous;
            }
            return saved;
        }
    }

    public synchronized Result resetToken(String username) {
        Account a = accounts.get(normalizeUsername(username));
        if (a == null) {
            return Result.fail(404, "找不到這個帳號");
        }
        String token = newToken();
        a.tokenHash = sha256Hex(token);
        rebuildTokenIndex();
        Result r = saveOr("已重設 " + a.username + " 的心跳 Token，舊的已失效");
        if (r.ok) {
            r.token = token;
        }
        return r;
    }

    public synchronized Result setEnabled(String username, boolean enabled) {
        Account a = accounts.get(normalizeUsername(username));
        if (a == null) {
            return Result.fail(404, "找不到這個帳號");
        }
        a.enabled = enabled;
        return saveOr(enabled ? "已啟用 " + a.username : "已停用 " + a.username);
    }

    /** 刪除帳號並放掉它名下的裝置歸屬；{@link Result#devices} 是原本名下的裝置 ID。 */
    public synchronized Result delete(String username) {
        String u = normalizeUsername(username);
        Account a = accounts.remove(u);
        if (a == null) {
            return Result.fail(404, "找不到這個帳號");
        }
        List<String> released = devicesOfLocked(u);
        owners.values().removeIf(u::equals);
        rebuildTokenIndex();
        Result r = saveOr("已刪除帳號 " + u);
        r.devices = released;
        return r;
    }

    /** 比對一般帳號的密碼；帳號不存在或停用一律 false（仍跑 bcrypt）。 */
    public boolean checkPassword(String username, String password) {
        String hash;
        boolean enabled;
        synchronized (this) {
            Account a = accounts.get(normalizeUsername(username));
            hash = a != null ? a.passwordHash : null;
            enabled = a != null && a.enabled;
        }
        if (password == null) {
            return false;
        }
        try {
            if (hash == null) {
                BCrypt.checkpw(password, DUMMY_HASH);
                return false;
            }
            return BCrypt.checkpw(password, hash) && enabled;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /** 專屬心跳 Token → 啟用中的帳號；找不到或已停用回 null。 */
    public synchronized String ownerForToken(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        String u = tokenIndex.get(sha256Hex(token));
        if (u == null) {
            return null;
        }
        Account a = accounts.get(u);
        return a != null && a.enabled ? u : null;
    }

    // ---------- 裝置歸屬 ----------

    /** 裝置歸屬的帳號；沒登記過回 null（舊裝置視為 admin）。 */
    public synchronized String ownerOf(String deviceId) {
        return owners.get(PeerFileRules.normalizeClientId(deviceId));
    }

    /** 同上，但沒登記過回 {@code admin}。 */
    public synchronized String effectiveOwnerOf(String deviceId) {
        String owner = owners.get(PeerFileRules.normalizeClientId(deviceId));
        return owner != null ? owner : ADMIN;
    }

    /**
     * 心跳時認領裝置：沒歸屬就登記給 {@code owner}；已經屬於同一個帳號沒事；
     * 屬於別的帳號回 false（不能用同一個裝置 ID 蓋掉別人的裝置）。
     */
    public synchronized boolean claim(String deviceId, String owner) {
        String id = PeerFileRules.normalizeClientId(deviceId);
        String u = normalizeUsername(owner);
        if (id.isEmpty() || u.isEmpty()) {
            return false;
        }
        String current = owners.get(id);
        if (current != null) {
            return current.equals(u);
        }
        owners.put(id, u);
        Result saved = saveOr("");
        if (!saved.ok) {
            // 寫不進磁碟也先記在記憶體，至少這次執行期間擋得住
            LOG.warning("裝置歸屬存檔失敗：" + saved.message);
        }
        return true;
    }

    /**
     * 網頁移除裝置時放掉它的帳號歸屬，同一個裝置 ID 之後可以改由別的帳號連上。
     * 沒登記過的裝置 ID 是安全的 no-op。
     *
     * @return 原本有歸屬、而且已移除並存檔時 true；沒登記過或存檔失敗回 false
     */
    public synchronized boolean releaseDevice(String deviceId) {
        String id = PeerFileRules.normalizeClientId(deviceId);
        if (id.isEmpty()) {
            return false;
        }
        String previous = owners.remove(id);
        if (previous == null) {
            return false;
        }
        Result saved = saveOr("");
        if (!saved.ok) {
            // 存不進磁碟就恢復原本歸屬，避免重啟後又變回舊帳號、行為前後不一致
            owners.put(id, previous);
            LOG.warning("裝置歸屬釋放存檔失敗（" + id + "）：" + saved.message);
            return false;
        }
        LOG.info("已釋放裝置歸屬：" + id + "（原屬 " + previous + "）");
        return true;
    }

    /** 沒登記或屬於同一個帳號時可以用這個裝置 ID（聊天、傳檔、SSE 等的寄件裝置）。 */
    public synchronized boolean canUseDevice(String deviceId, String owner) {
        String current = owners.get(PeerFileRules.normalizeClientId(deviceId));
        return current == null || current.equals(normalizeUsername(owner));
    }

    /** 裝置屬於已停用的帳號（訊息、傳檔不再送給它）。 */
    public synchronized boolean isDeviceSuspended(String deviceId) {
        String current = owners.get(PeerFileRules.normalizeClientId(deviceId));
        if (current == null || ADMIN.equals(current)) {
            return false;
        }
        Account a = accounts.get(current);
        return a == null || !a.enabled;
    }

    public synchronized List<String> devicesOf(String username) {
        return devicesOfLocked(normalizeUsername(username));
    }

    private List<String> devicesOfLocked(String u) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, String> e : owners.entrySet()) {
            if (e.getValue().equals(u)) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    // ---------- 存檔 ----------

    private static String validatePassword(String password) {
        if (password == null || password.length() < PASSWORD_MIN) {
            return "密碼至少 " + PASSWORD_MIN + " 個字";
        }
        if (password.length() > PASSWORD_MAX) {
            return "密碼太長，上限 " + PASSWORD_MAX + " 個字";
        }
        return null;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return "pc_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void rebuildTokenIndex() {
        tokenIndex.clear();
        for (Account a : accounts.values()) {
            if (a.tokenHash != null && !a.tokenHash.isEmpty()) {
                tokenIndex.put(a.tokenHash, a.username);
            }
        }
    }

    private Result saveOr(String okMessage) {
        try {
            save();
            return Result.ok(okMessage);
        } catch (IOException e) {
            LOG.warning("帳號資料存檔失敗：" + e.getMessage());
            return Result.fail(500, "存檔失敗：" + e.getMessage());
        }
    }

    private Path file() {
        return dir.resolve(FILE_NAME);
    }

    private void save() throws IOException {
        Data data = new Data();
        data.accounts = new ArrayList<>(accounts.values());
        data.owners = new TreeMap<>(owners);
        Files.createDirectories(dir);
        Path target = file();
        Path tmp = dir.resolve(FILE_NAME + ".tmp");
        Files.write(tmp, gson.toJson(data).getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailed) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void load() {
        Path f = file();
        if (!Files.isRegularFile(f)) {
            return;
        }
        try {
            String json = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            Type type = new TypeToken<Data>() { }.getType();
            Data data = gson.fromJson(json, type);
            if (data == null) {
                return;
            }
            if (data.accounts != null) {
                for (Account a : data.accounts) {
                    if (a != null && a.username != null && a.passwordHash != null) {
                        a.username = normalizeUsername(a.username);
                        accounts.put(a.username, a);
                    }
                }
            }
            if (data.owners != null) {
                for (Map.Entry<String, String> e : data.owners.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        owners.put(PeerFileRules.normalizeClientId(e.getKey()), normalizeUsername(e.getValue()));
                    }
                }
            }
            rebuildTokenIndex();
        } catch (Exception e) {
            LOG.warning("帳號資料讀取失敗（" + f + "）：" + e.getMessage());
        }
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static final class Account {
        String username;
        String passwordHash;
        String tokenHash;
        boolean enabled;
        long createdAt;
    }

    private static final class Data {
        List<Account> accounts;
        Map<String, String> owners;
    }

    public static final class Result {
        public final boolean ok;
        public final int status;
        public final String message;
        /** 建立／重設 Token 時的明文（只回這一次）。 */
        public String token;
        /** 刪除帳號時原本名下的裝置。 */
        public List<String> devices = List.of();

        private Result(boolean ok, int status, String message) {
            this.ok = ok;
            this.status = status;
            this.message = message;
        }

        static Result ok(String message) {
            return new Result(true, 200, message);
        }

        static Result fail(int status, String message) {
            return new Result(false, status, message);
        }
    }
}
