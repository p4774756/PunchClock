package com.example.server.bbs;

import com.example.server.store.StorageLocation;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 迷你 BBS（#1656）的看板、文章與推文。存在 {@code /var/data/bbs}（Render 永久磁碟），
 * 本機用 {@code -Dpunchclock.bbs.dir} 或環境變數 {@code BBS_STORAGE_DIR} 指定，沒有就放家目錄。
 *
 * <p>{@code boards.json} 記看板清單，{@code board-<看板>.json} 記該板文章與推文，每次變更都先寫暫存檔再原子改名。
 * 發文、推文有冷卻時間與每日上限（以連線來源為單位），防機器人洗版。
 */
public final class BbsStore {

    private static final Logger LOG = Logger.getLogger(BbsStore.class.getName());
    private static final Path PERSISTENT_ROOT = Paths.get("/var/data");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    private static final Pattern ACCOUNT_ID = Pattern.compile("[A-Za-z][A-Za-z0-9_]{1,11}");
    private static final Pattern BOARD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{1,11}");

    public static final int TITLE_MAX_WIDTH = 44;
    public static final int SIGNATURE_MAX_LINES = 4;
    public static final int SIGNATURE_MAX_WIDTH = 78;
    public static final int SIGNATURE_MAX_CHARS = 400;
    public static final int NICKNAME_MAX_WIDTH = 12;
    public static final int BODY_MAX_CHARS = 4000;
    public static final int BODY_MAX_LINES = 200;
    public static final int PUSH_MAX_WIDTH = 48;
    public static final int BOARD_TITLE_MAX_WIDTH = 30;
    public static final int POSTS_PER_BOARD_MAX = 1000;
    public static final int BOARDS_MAX = 40;
    public static final int ACCOUNTS_MAX = 5000;
    public static final int REGISTER_DAILY_MAX = 10;
    /** 帳號密碼長度（註冊時要設定密碼、再輸入一次確認）。 */
    public static final int PASSWORD_MIN = 8;
    public static final int PASSWORD_MAX = 64;
    /** 密碼登入失敗：同一連線來源在 {@link #LOGIN_FAIL_WINDOW_MS} 內失敗 {@link #LOGIN_FAIL_MAX} 次就暫時鎖定。 */
    public static final int LOGIN_FAIL_MAX = 5;
    public static final long LOGIN_FAIL_WINDOW_MS = 10L * 60L * 1000L;
    static final int PBKDF2_ITERATIONS = 120_000;
    static final String STATUS_PENDING = "pending";
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String[] RESERVED_IDS = {"new", "guest", "admin", "sysop", "站長"};
    public static final long POST_GAP_MS = 30_000L;
    public static final long PUSH_GAP_MS = 5_000L;
    public static final int POST_DAILY_MAX = 30;
    public static final int PUSH_DAILY_MAX = 200;
    static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /** 預設站名（#1771，站長可在「進站設定」修改）。 */
    public static final String DEFAULT_SITE_NAME = "茶水間 BBS";
    public static final int SITE_NAME_MAX_WIDTH = 20;
    public static final int ANNOUNCEMENT_MAX_WIDTH = 60;

    public static final String READONLY_HINT = "本看板為唯讀板，只有站長可以發文";
    public static final String LOCKED_HINT = "本文已被站長鎖定，無法推文";

    public static final String PUSH_UP = "推";
    public static final String PUSH_DOWN = "噓";
    public static final String PUSH_NOTE = "→";

    /** 預設看板：英文板名＋中文敘述。 */
    static final String[][] DEFAULT_BOARDS = {
            {"Talk", "閒聊", "隨意聊天、心情分享"},
            {"Dev", "工程師", "程式、工具與技術討論"},
            {"Body", "運動推拿", "重訓、伸展與放鬆保養"},
            {"Test", "測試", "測試發文與推文"},
    };

    /** 看板。 */
    public static final class Board {
        public String name;
        public String title;
        public String description;
        public long createdAt;
        public int nextId = 1;
        /** 唯讀板：只有站長能發文（#1771）。 */
        public boolean readonly;
        /** 隱藏板：只有站長看得到、進得去（#1771）。 */
        public boolean hidden;

        Board copy() {
            Board b = new Board();
            b.name = name;
            b.title = title;
            b.description = description;
            b.createdAt = createdAt;
            b.nextId = nextId;
            b.readonly = readonly;
            b.hidden = hidden;
            return b;
        }
    }

    /** BBS 帳號（#1721；新帳號要設密碼並等站長核准）。 */
    public static final class Account {
        public String id;
        public String canonicalId;
        public String nickname;
        public long createdAt;
        public long lastLoginAt;
        public int loginCount;
        /** 站長停權（#1771）：不能登入、發文、推文。舊資料沒有這欄時為 false。 */
        public boolean banned;
        /** 簽名檔（#1776），最多 {@link #SIGNATURE_MAX_LINES} 行；舊資料沒有這欄時為 null。 */
        public String signature;
        /** 密碼雜湊（PBKDF2，格式 {@code pbkdf2-sha256$次數$salt$hash}）；舊的免密碼帳號為 null，無法登入。 */
        public String passwordHash;
        /** 審核狀態：{@code "pending"} 待站長核准、不能登入；null 表示已核准（站長與舊資料都視為已核准）。 */
        public String status;

        /** 還在等站長核准。 */
        public boolean isPending() {
            return STATUS_PENDING.equals(status);
        }

        Account copy() {
            Account a = new Account();
            a.id = id;
            a.canonicalId = canonicalId;
            a.nickname = nickname;
            a.createdAt = createdAt;
            a.lastLoginAt = lastLoginAt;
            a.loginCount = loginCount;
            a.banned = banned;
            a.signature = signature;
            a.passwordHash = passwordHash;
            a.status = status;
            return a;
        }
    }

    /** 一則推文（推／噓／→）。 */
    public static final class Push {
        public String type;
        public String author;
        public String text;
        public long at;
    }

    /** 文章。 */
    public static final class Post {
        public int id;
        public String board;
        public String author;
        public String title;
        public String body;
        public long createdAt;
        public boolean pinned;
        /** 站長鎖定推文（#1771）：一般使用者不能再推文。 */
        public boolean locked;
        public List<Push> pushes = new ArrayList<>();
        /** 最後編輯時間與編輯者（#1774），沒編輯過為 0／null。 */
        public long editedAt;
        public String editedBy;

        /** 推減噓（→ 不算）。 */
        public int score() {
            int s = 0;
            for (Push p : pushes) {
                if (PUSH_UP.equals(p.type)) {
                    s++;
                } else if (PUSH_DOWN.equals(p.type)) {
                    s--;
                }
            }
            return s;
        }

        Post copy() {
            Post p = new Post();
            p.id = id;
            p.board = board;
            p.author = author;
            p.title = title;
            p.body = body;
            p.createdAt = createdAt;
            p.pinned = pinned;
            p.locked = locked;
            p.editedAt = editedAt;
            p.editedBy = editedBy;
            p.pushes = new ArrayList<>(pushes);
            return p;
        }
    }

    /** 站台設定（#1771）：站名與進站公告，存在 {@code site.json}。 */
    public static final class Site {
        public String name;
        public String announcement;
    }

    /** 寫入失敗或不允許時丟出，訊息直接顯示給使用者。 */
    public static final class BbsException extends Exception {
        private static final long serialVersionUID = 1L;

        public BbsException(String message) {
            super(message);
        }
    }

    private final Path directory;
    private final LongSupplier clock;
    private final List<Board> boards = new ArrayList<>();
    private final Map<String, List<Post>> posts = new HashMap<>();
    private final Map<String, Deque<Long>> postLog = new HashMap<>();
    private final Map<String, Deque<Long>> pushLog = new HashMap<>();
    private final Map<String, Deque<Long>> registerLog = new HashMap<>();
    private final Map<String, Deque<Long>> loginFailLog = new HashMap<>();
    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Site site = new Site();
    /** 已讀紀錄（#1775）：讀者（帳號 canonical 代號，站長為 {@code @sysop}）→ 看板 → 已讀文章編號。 */
    private final Map<String, Map<String, List<Integer>>> reads = new HashMap<>();

    public BbsStore() {
        this(defaultDirectory(), System::currentTimeMillis);
    }

    public BbsStore(Path directory, LongSupplier clock) {
        this.directory = directory;
        this.clock = clock == null ? System::currentTimeMillis : clock;
        load();
    }

    public static Path defaultDirectory() {
        String home = System.getProperty("user.home", ".");
        Path dir = StorageLocation.resolve(
                System.getProperty("punchclock.bbs.dir"),
                System.getenv("BBS_STORAGE_DIR"),
                Files.isDirectory(PERSISTENT_ROOT),
                PERSISTENT_ROOT.resolve("bbs"),
                Paths.get(home, ".punchclock", "bbs"));
        LOG.info("BBS 資料目錄：" + dir);
        return dir;
    }

    public Path directory() {
        return directory;
    }

    // ---- 讀取 ----

    public synchronized List<Board> boards() {
        List<Board> out = new ArrayList<>();
        for (Board b : boards) {
            out.add(b.copy());
        }
        return out;
    }

    /** 看板清單；{@code includeHidden} 為 false 時排除隱藏板（一般使用者看到的清單）。 */
    public synchronized List<Board> boards(boolean includeHidden) {
        List<Board> out = new ArrayList<>();
        for (Board b : boards) {
            if (includeHidden || !b.hidden) {
                out.add(b.copy());
            }
        }
        return out;
    }

    public synchronized Board board(String name) {
        Board b = find(name);
        return b == null ? null : b.copy();
    }

    /** 一般文章依編號由舊到新（跟 BBS 一樣新文在下面），置底文章固定排在最下面（#1776）。 */
    public synchronized List<Post> posts(String board) {
        List<Post> list = posts.get(key(board));
        List<Post> out = new ArrayList<>();
        if (list == null) {
            return out;
        }
        for (Post p : list) {
            if (!p.pinned) {
                out.add(p.copy());
            }
        }
        for (Post p : list) {
            if (p.pinned) {
                out.add(p.copy());
            }
        }
        return out;
    }

    public synchronized Post post(String board, int id) {
        Post p = findPost(board, id);
        return p == null ? null : p.copy();
    }

    public synchronized int postCount(String board) {
        List<Post> list = posts.get(key(board));
        return list == null ? 0 : list.size();
    }

    public synchronized int totalPosts() {
        int n = 0;
        for (List<Post> l : posts.values()) {
            n += l.size();
        }
        return n;
    }

    /** 文章總數；{@code includeHidden} 為 false 時不算隱藏板的文章。 */
    public synchronized int totalPosts(boolean includeHidden) {
        int n = 0;
        for (Board b : boards) {
            if (includeHidden || !b.hidden) {
                n += postCount(b.name);
            }
        }
        return n;
    }

    // ---- 站台設定（#1771） ----

    public synchronized String siteName() {
        return site.name == null || site.name.isBlank() ? DEFAULT_SITE_NAME : site.name;
    }

    public synchronized String announcement() {
        return site.announcement == null ? "" : site.announcement;
    }

    /** 站長修改站名與進站公告；公告可留空。 */
    public synchronized void setSite(String name, String announcement) throws BbsException {
        String n = BbsText.clean(name == null ? "" : name, false).trim();
        if (n.isEmpty()) {
            throw new BbsException("站名不可空白");
        }
        if (BbsText.width(n) > SITE_NAME_MAX_WIDTH) {
            throw new BbsException("站名最多 " + SITE_NAME_MAX_WIDTH + " 格（" + SITE_NAME_MAX_WIDTH / 2 + " 個中文字）");
        }
        String a = BbsText.truncate(BbsText.clean(announcement == null ? "" : announcement, false).trim(),
                ANNOUNCEMENT_MAX_WIDTH);
        String oldName = site.name;
        String oldAnn = site.announcement;
        site.name = n;
        site.announcement = a;
        try {
            write(directory.resolve("site.json"), GSON.toJson(site));
        } catch (BbsException e) {
            site.name = oldName;
            site.announcement = oldAnn;
            throw e;
        }
    }

    // ---- 帳號（#1721） ----

    static String canonical(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    /** 檢查想註冊的帳號代號；可用回傳 null，否則回傳要顯示的錯誤訊息。 */
    public synchronized String checkAccountId(String id) {
        String t = id == null ? "" : id.trim();
        if (t.isEmpty()) {
            return "請輸入帳號代號";
        }
        String c = canonical(t);
        for (String r : RESERVED_IDS) {
            if (c.equals(r)) {
                return "「" + t + "」是保留字，請換一個代號";
            }
        }
        if (!ACCOUNT_ID.matcher(t).matches()) {
            return "代號須為 2–12 字元，以英文字母開頭，只能用英文字母、數字與 _";
        }
        if (accounts.containsKey(c)) {
            return "代號 " + t + " 已被使用，請換一個";
        }
        return null;
    }

    /** 不分大小寫找帳號，找不到回傳 null。 */
    public synchronized Account account(String id) {
        Account a = accounts.get(canonical(id));
        return a == null ? null : a.copy();
    }

    public synchronized int accountCount() {
        return accounts.size();
    }

    /** 檢查密碼與確認欄；可用回傳 null，否則回傳要顯示的錯誤訊息。 */
    public static String checkPassword(String id, String password, String confirm) {
        String pw = password == null ? "" : password;
        if (pw.length() < PASSWORD_MIN) {
            return "密碼至少 " + PASSWORD_MIN + " 個字元";
        }
        if (pw.length() > PASSWORD_MAX) {
            return "密碼最多 " + PASSWORD_MAX + " 個字元";
        }
        if (pw.trim().isEmpty()) {
            return "密碼不可全是空白";
        }
        if (id != null && pw.equalsIgnoreCase(id.trim())) {
            return "密碼不可與帳號代號相同";
        }
        if (confirm != null && !pw.equals(confirm)) {
            return "兩次輸入的密碼不一致";
        }
        return null;
    }

    /**
     * 註冊新帳號：密碼以 PBKDF2 雜湊存檔，帳號為「待審核」狀態，站長核准前不能登入、發文或推文。
     * 暱稱空白時同帳號代號。
     */
    public synchronized Account registerAccount(String id, String nickname, String password, String source)
            throws BbsException {
        String bad = checkAccountId(id);
        if (bad != null) {
            throw new BbsException(bad);
        }
        String badPw = checkPassword(id, password, null);
        if (badPw != null) {
            throw new BbsException(badPw);
        }
        if (accounts.size() >= ACCOUNTS_MAX) {
            throw new BbsException("帳號數已達上限，暫時無法註冊");
        }
        long now = clock.getAsLong();
        checkRate(registerLog, source, now, 0L, REGISTER_DAILY_MAX, "註冊");
        String t = id.trim();
        String nick = BbsText.clean(nickname == null ? "" : nickname, false).trim();
        Account a = new Account();
        a.id = t;
        a.canonicalId = canonical(t);
        a.nickname = nick.isEmpty() ? t : nick;
        a.createdAt = now;
        a.lastLoginAt = 0L;
        a.loginCount = 0;
        a.passwordHash = hashPassword(password);
        a.status = STATUS_PENDING;
        accounts.put(a.canonicalId, a);
        try {
            saveAccounts();
        } catch (BbsException e) {
            accounts.remove(a.canonicalId);
            throw e;
        }
        record(registerLog, source, now);
        return a.copy();
    }

    /** 站長核准待審核帳號。 */
    public synchronized Account approveAccount(String id) throws BbsException {
        Account a = accounts.get(canonical(id));
        if (a == null) {
            throw new BbsException("帳號不存在");
        }
        if (!a.isPending()) {
            throw new BbsException("此帳號不是待審核狀態");
        }
        a.status = null;
        try {
            saveAccounts();
        } catch (BbsException e) {
            a.status = STATUS_PENDING;
            throw e;
        }
        return a.copy();
    }

    /** 站長拒絕待審核帳號：直接刪除該帳號（代號之後可重新註冊）。 */
    public synchronized void rejectAccount(String id) throws BbsException {
        Account a = accounts.get(canonical(id));
        if (a == null) {
            throw new BbsException("帳號不存在");
        }
        if (!a.isPending()) {
            throw new BbsException("此帳號不是待審核狀態");
        }
        deleteAccount(id);
    }

    /** 待審核帳號數。 */
    public synchronized int pendingCount() {
        int n = 0;
        for (Account a : accounts.values()) {
            if (a.isPending()) {
                n++;
            }
        }
        return n;
    }

    /** 密碼登入的結果。 */
    public enum LoginStatus { OK, BAD_CREDENTIALS, NO_PASSWORD, PENDING, BANNED, LOCKED }

    /** 密碼登入結果；{@code OK} 時帶最新帳號資料，{@code LOCKED} 時帶還要等幾秒。 */
    public static final class LoginResult {
        public final LoginStatus status;
        public final Account account;
        public final int lockedSeconds;

        LoginResult(LoginStatus status, Account account, int lockedSeconds) {
            this.status = status;
            this.account = account;
            this.lockedSeconds = lockedSeconds;
        }
    }

    /** 同一連線來源因密碼失敗被鎖定時，還要等幾秒；沒鎖定回傳 0。 */
    public synchronized int loginLockedSeconds(String source) {
        Deque<Long> log = loginFailLog.get(source == null ? "" : source);
        if (log == null) {
            return 0;
        }
        long now = clock.getAsLong();
        while (!log.isEmpty() && now - log.peekFirst() >= LOGIN_FAIL_WINDOW_MS) {
            log.pollFirst();
        }
        if (log.size() < LOGIN_FAIL_MAX) {
            return 0;
        }
        long waitMs = LOGIN_FAIL_WINDOW_MS - (now - log.peekFirst());
        return (int) Math.max(1L, (waitMs + 999L) / 1000L);
    }

    /**
     * 帳號＋密碼登入。密碼正確才會揭露「審核中」「停權」狀態；密碼錯誤累計失敗次數，太多次暫時鎖定。
     * 只有核准、未停權的帳號才累計上站次數。舊的免密碼帳號（沒有密碼雜湊）一律不能登入。
     */
    public synchronized LoginResult login(String id, String password, String source) {
        int wait = loginLockedSeconds(source);
        if (wait > 0) {
            return new LoginResult(LoginStatus.LOCKED, null, wait);
        }
        Account a = accounts.get(canonical(id));
        if (a == null) {
            recordLoginFailure(source);
            return new LoginResult(LoginStatus.BAD_CREDENTIALS, null, 0);
        }
        if (a.passwordHash == null || a.passwordHash.isEmpty()) {
            return new LoginResult(LoginStatus.NO_PASSWORD, null, 0);
        }
        if (!verifyPassword(password, a.passwordHash)) {
            recordLoginFailure(source);
            return new LoginResult(LoginStatus.BAD_CREDENTIALS, null, loginLockedSeconds(source));
        }
        clearLoginFailures(source);
        if (a.isPending()) {
            return new LoginResult(LoginStatus.PENDING, a.copy(), 0);
        }
        if (a.banned) {
            return new LoginResult(LoginStatus.BANNED, a.copy(), 0);
        }
        return new LoginResult(LoginStatus.OK, recordLogin(id), 0);
    }

    private void recordLoginFailure(String source) {
        loginFailLog.computeIfAbsent(source == null ? "" : source, k -> new ArrayDeque<>()).addLast(clock.getAsLong());
    }

    private void clearLoginFailures(String source) {
        loginFailLog.remove(source == null ? "" : source);
    }

    static String hashPassword(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        byte[] hash = pbkdf2(password, salt, PBKDF2_ITERATIONS);
        return "pbkdf2-sha256$" + PBKDF2_ITERATIONS + "$" + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    static boolean verifyPassword(String password, String stored) {
        if (password == null || stored == null) {
            return false;
        }
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !"pbkdf2-sha256".equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            return MessageDigest.isEqual(expected, pbkdf2(password, salt, iterations));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 不可用", e);
        } finally {
            spec.clearPassword();
        }
    }

    /** 累計上站次數並回傳最新資料（密碼驗證由 {@link #login} 負責），不存在回傳 null；被停權的帳號不記錄、原樣回傳。 */
    public synchronized Account recordLogin(String id) {
        Account a = accounts.get(canonical(id));
        if (a == null) {
            return null;
        }
        if (a.banned) {
            return a.copy();
        }
        a.loginCount++;
        a.lastLoginAt = clock.getAsLong();
        try {
            saveAccounts();
        } catch (BbsException e) {
            LOG.warning("BBS 帳號上站紀錄儲存失敗：" + e.getMessage());
        }
        return a.copy();
    }

    /** 全部帳號（依註冊順序）。 */
    public synchronized List<Account> accounts() {
        List<Account> out = new ArrayList<>();
        for (Account a : accounts.values()) {
            out.add(a.copy());
        }
        return out;
    }

    /** 各帳號（canonical 代號）在所有看板的發文數。 */
    public synchronized Map<String, Integer> postCountsByAuthor() {
        Map<String, Integer> m = new HashMap<>();
        for (List<Post> list : posts.values()) {
            for (Post p : list) {
                if (p.author != null) {
                    m.merge(canonical(p.author), 1, Integer::sum);
                }
            }
        }
        return m;
    }

    /** 修改自己的暱稱與簽名檔（#1776）；簽名檔可留空，最多 4 行，色碼只留安全 SGR。 */
    public synchronized Account updateProfile(String id, String nickname, String signature) throws BbsException {
        Account a = accounts.get(canonical(id));
        if (a == null) {
            throw new BbsException("帳號不存在");
        }
        if (a.banned) {
            throw new BbsException("此帳號已被站長停權");
        }
        String nick = BbsText.clean(nickname == null ? "" : nickname, false).trim();
        if (nick.isEmpty()) {
            throw new BbsException("請輸入暱稱");
        }
        if (BbsText.width(nick) > NICKNAME_MAX_WIDTH) {
            throw new BbsException("暱稱最多 12 格（6 個中文字）");
        }
        String sig = normalizeBody(signature);
        String[] lines = sig.split("\n", -1);
        if (lines.length > SIGNATURE_MAX_LINES) {
            throw new BbsException("簽名檔最多 " + SIGNATURE_MAX_LINES + " 行");
        }
        for (String l : lines) {
            if (BbsText.visibleWidth(l) > SIGNATURE_MAX_WIDTH) {
                throw new BbsException("簽名檔每行最多 " + SIGNATURE_MAX_WIDTH + " 格");
            }
        }
        if (sig.length() > SIGNATURE_MAX_CHARS) {
            throw new BbsException("簽名檔太長");
        }
        String oldN = a.nickname;
        String oldS = a.signature;
        a.nickname = nick;
        a.signature = BbsText.stripAnsi(sig).trim().isEmpty() ? null : sig;
        try {
            saveAccounts();
        } catch (BbsException e) {
            a.nickname = oldN;
            a.signature = oldS;
            throw e;
        }
        return a.copy();
    }

    /** 站長停權／解封（#1771）。 */
    public synchronized void setBanned(String id, boolean banned) throws BbsException {
        Account a = accounts.get(canonical(id));
        if (a == null) {
            throw new BbsException("帳號不存在");
        }
        boolean old = a.banned;
        a.banned = banned;
        try {
            saveAccounts();
        } catch (BbsException e) {
            a.banned = old;
            throw e;
        }
    }

    /** 站長刪除帳號（#1771）：文章與推文保留，代號之後可重新註冊。 */
    public synchronized void deleteAccount(String id) throws BbsException {
        String c = canonical(id);
        Account a = accounts.get(c);
        if (a == null) {
            throw new BbsException("帳號不存在");
        }
        Map<String, Account> backup = new LinkedHashMap<>(accounts);
        accounts.remove(c);
        try {
            saveAccounts();
        } catch (BbsException e) {
            accounts.clear();
            accounts.putAll(backup);
            throw e;
        }
        if (reads.remove(c) != null) {
            saveReads();
        }
    }

    // ---- 寫入 ----

    public synchronized Post addPost(String board, String author, String title, String body, String source)
            throws BbsException {
        return addPost(board, author, title, body, source, false);
    }

    /** {@code admin} 為 true 時可在唯讀板發文（#1771）。 */
    public synchronized Post addPost(String board, String author, String title, String body, String source,
                                     boolean admin) throws BbsException {
        Board b = find(board);
        if (b == null || (b.hidden && !admin)) {
            throw new BbsException("看板不存在");
        }
        if (b.readonly && !admin) {
            throw new BbsException(READONLY_HINT);
        }
        String t = BbsText.clean(title, false).trim();
        String text = normalizeBody(body);
        if (t.isEmpty()) {
            throw new BbsException("標題不可空白");
        }
        if (BbsText.width(t) > TITLE_MAX_WIDTH) {
            throw new BbsException("標題太長（最多 " + TITLE_MAX_WIDTH / 2 + " 個中文字）");
        }
        if (text.trim().isEmpty()) {
            throw new BbsException("內文不可空白");
        }
        if (text.length() > BODY_MAX_CHARS || text.split("\n", -1).length > BODY_MAX_LINES) {
            throw new BbsException("內文太長（最多 " + BODY_MAX_CHARS + " 字、" + BODY_MAX_LINES + " 行）");
        }
        long now = clock.getAsLong();
        checkRate(postLog, source, now, POST_GAP_MS, POST_DAILY_MAX, "發文");
        Post p = new Post();
        p.id = b.nextId++;
        p.board = b.name;
        p.author = author;
        p.title = t;
        p.body = text;
        p.createdAt = now;
        List<Post> list = posts.computeIfAbsent(key(b.name), k -> new ArrayList<>());
        list.add(p);
        trim(list);
        saveBoard(b.name);
        saveBoards();
        record(postLog, source, now);
        return p.copy();
    }

    /** 去掉開頭的 {@code Re:}（可重複、不分大小寫），同串比對與回文標題用（#1774）。 */
    public static String baseTitle(String title) {
        String t = title == null ? "" : title.trim();
        while (t.regionMatches(true, 0, "Re:", 0, 3)) {
            t = t.substring(3).trim();
        }
        return t;
    }

    /** 回文標題：{@code Re: <原標題>}，不重複疊加（#1774）。 */
    public static String replyTitle(String title) {
        return BbsText.truncate("Re: " + baseTitle(title), TITLE_MAX_WIDTH);
    }

    /**
     * 修改文章（#1774）：作者本人或站長（{@code admin}）可改標題與內文，記錄最後編輯時間與編輯者。
     */
    public synchronized Post editPost(String board, int id, String editor, String title, String body, boolean admin)
            throws BbsException {
        Board b = find(board);
        if (b == null || (b.hidden && !admin)) {
            throw new BbsException("看板不存在");
        }
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章已被刪除");
        }
        if (!admin && (editor == null || p.author == null || !canonical(editor).equals(canonical(p.author)))) {
            throw new BbsException("只能修改自己的文章");
        }
        String t = BbsText.clean(title, false).trim();
        String text = normalizeBody(body);
        if (t.isEmpty()) {
            throw new BbsException("標題不可空白");
        }
        if (BbsText.width(t) > TITLE_MAX_WIDTH) {
            throw new BbsException("標題太長（最多 " + TITLE_MAX_WIDTH / 2 + " 個中文字）");
        }
        if (text.trim().isEmpty()) {
            throw new BbsException("內文不可空白");
        }
        if (text.length() > BODY_MAX_CHARS || text.split("\n", -1).length > BODY_MAX_LINES) {
            throw new BbsException("內文太長（最多 " + BODY_MAX_CHARS + " 字、" + BODY_MAX_LINES + " 行）");
        }
        String oldT = p.title;
        String oldB = p.body;
        long oldAt = p.editedAt;
        String oldBy = p.editedBy;
        p.title = t;
        p.body = text;
        p.editedAt = clock.getAsLong();
        p.editedBy = editor;
        try {
            saveBoard(p.board);
        } catch (BbsException e) {
            p.title = oldT;
            p.body = oldB;
            p.editedAt = oldAt;
            p.editedBy = oldBy;
            throw e;
        }
        return p.copy();
    }

    public synchronized Post addPush(String board, int id, String type, String author, String text, String source)
            throws BbsException {
        return addPush(board, id, type, author, text, source, false);
    }

    /** {@code admin} 為 true 時可在已鎖定的文章推文（#1771）。 */
    public synchronized Post addPush(String board, int id, String type, String author, String text, String source,
                                     boolean admin) throws BbsException {
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章已被刪除");
        }
        if (p.locked && !admin) {
            throw new BbsException(LOCKED_HINT);
        }
        if (!PUSH_UP.equals(type) && !PUSH_DOWN.equals(type) && !PUSH_NOTE.equals(type)) {
            throw new BbsException("推文類型錯誤");
        }
        String t = BbsText.clean(text, false).trim();
        if (t.isEmpty()) {
            throw new BbsException("推文內容不可空白");
        }
        if (BbsText.width(t) > PUSH_MAX_WIDTH) {
            throw new BbsException("推文太長");
        }
        long now = clock.getAsLong();
        checkRate(pushLog, source, now, PUSH_GAP_MS, PUSH_DAILY_MAX, "推文");
        Push push = new Push();
        push.type = type;
        push.author = author;
        push.text = t;
        push.at = now;
        p.pushes.add(push);
        saveBoard(p.board);
        record(pushLog, source, now);
        return p.copy();
    }

    public synchronized void deletePost(String board, int id) throws BbsException {
        List<Post> list = posts.get(key(board));
        Post p = findPost(board, id);
        if (list == null || p == null) {
            throw new BbsException("文章不存在");
        }
        list.remove(p);
        saveBoard(p.board);
    }

    public synchronized boolean togglePin(String board, int id) throws BbsException {
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章不存在");
        }
        p.pinned = !p.pinned;
        saveBoard(p.board);
        return p.pinned;
    }

    /** 站長鎖定／解鎖推文（#1771），回傳鎖定後狀態。 */
    public synchronized boolean toggleLock(String board, int id) throws BbsException {
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章不存在");
        }
        p.locked = !p.locked;
        try {
            saveBoard(p.board);
        } catch (BbsException e) {
            p.locked = !p.locked;
            throw e;
        }
        return p.locked;
    }

    /**
     * 站長刪除單則推文（#1771）。{@code expectedAt} 是畫面上選到那則推文的時間，
     * 用來確認期間沒有別人改動推文順序；對不上就丟出例外請站長重選。
     */
    public synchronized Post deletePush(String board, int id, int index, long expectedAt) throws BbsException {
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章已被刪除");
        }
        if (index < 0 || index >= p.pushes.size() || p.pushes.get(index).at != expectedAt) {
            throw new BbsException("推文已變動，請重新選擇");
        }
        Push removed = p.pushes.remove(index);
        try {
            saveBoard(p.board);
        } catch (BbsException e) {
            p.pushes.add(index, removed);
            throw e;
        }
        return p.copy();
    }

    /** 站長把文章（連同推文）搬到別的看板（#1771），在新看板重新編號，回傳搬移後的文章。 */
    public synchronized Post movePost(String board, int id, String target) throws BbsException {
        Post p = findPost(board, id);
        if (p == null) {
            throw new BbsException("文章不存在");
        }
        Board to = find(target);
        if (to == null) {
            throw new BbsException("目標看板不存在");
        }
        if (to.name.equalsIgnoreCase(p.board)) {
            throw new BbsException("文章已經在 " + to.name + " 看板");
        }
        String from = p.board;
        posts.get(key(from)).remove(p);
        p.id = to.nextId++;
        p.board = to.name;
        p.pinned = false;
        List<Post> list = posts.computeIfAbsent(key(to.name), k -> new ArrayList<>());
        list.add(p);
        trim(list);
        saveBoard(to.name);
        saveBoard(from);
        saveBoards();
        return p.copy();
    }

    /** 站長切換唯讀板（#1771），回傳切換後狀態。 */
    public synchronized boolean toggleReadonly(String name) throws BbsException {
        Board b = find(name);
        if (b == null) {
            throw new BbsException("看板不存在");
        }
        b.readonly = !b.readonly;
        try {
            saveBoards();
        } catch (BbsException e) {
            b.readonly = !b.readonly;
            throw e;
        }
        return b.readonly;
    }

    /** 站長切換隱藏板（#1771），回傳切換後狀態。 */
    public synchronized boolean toggleHidden(String name) throws BbsException {
        Board b = find(name);
        if (b == null) {
            throw new BbsException("看板不存在");
        }
        b.hidden = !b.hidden;
        try {
            saveBoards();
        } catch (BbsException e) {
            b.hidden = !b.hidden;
            throw e;
        }
        return b.hidden;
    }

    public synchronized Board addBoard(String name, String title, String description) throws BbsException {
        String n = name == null ? "" : name.trim();
        if (!BOARD_NAME.matcher(n).matches()) {
            throw new BbsException("板名限英文開頭、2～12 個英數字");
        }
        if (find(n) != null) {
            throw new BbsException("已有同名看板");
        }
        if (boards.size() >= BOARDS_MAX) {
            throw new BbsException("看板數量已達上限");
        }
        String t = BbsText.clean(title, false).trim();
        if (t.isEmpty() || BbsText.width(t) > 12) {
            throw new BbsException("中文名稱 1～6 個中文字");
        }
        Board b = new Board();
        b.name = n;
        b.title = t;
        b.description = BbsText.truncate(BbsText.clean(description, false).trim(), BOARD_TITLE_MAX_WIDTH);
        b.createdAt = clock.getAsLong();
        boards.add(b);
        posts.put(key(n), new ArrayList<>());
        saveBoards();
        saveBoard(n);
        return b.copy();
    }

    public synchronized void editBoard(String name, String title, String description) throws BbsException {
        Board b = find(name);
        if (b == null) {
            throw new BbsException("看板不存在");
        }
        String t = BbsText.clean(title, false).trim();
        if (!t.isEmpty()) {
            if (BbsText.width(t) > 12) {
                throw new BbsException("中文名稱 1～6 個中文字");
            }
            b.title = t;
        }
        if (description != null) {
            b.description = BbsText.truncate(BbsText.clean(description, false).trim(), BOARD_TITLE_MAX_WIDTH);
        }
        saveBoards();
    }

    /**
     * 站長刪除看板（#1683）：從 {@code boards.json} 移除並刪掉該看板的文章檔。
     * 至少要保留一個看板（否則重啟時會被當成全新站台而補回預設看板）。
     */
    public synchronized void deleteBoard(String name) throws BbsException {
        Board b = find(name);
        if (b == null) {
            throw new BbsException("看板不存在");
        }
        if (boards.size() <= 1) {
            throw new BbsException("至少要保留一個看板");
        }
        int idx = boards.indexOf(b);
        boards.remove(idx);
        try {
            saveBoards();
        } catch (BbsException e) {
            boards.add(idx, b);
            throw e;
        }
        posts.remove(key(b.name));
        boolean changed = false;
        for (Map<String, List<Integer>> m : reads.values()) {
            changed |= m.remove(key(b.name)) != null;
        }
        if (changed) {
            saveReads();
        }
        try {
            Files.deleteIfExists(boardFile(b.name));
        } catch (IOException e) {
            LOG.warning("BBS 看板檔刪除失敗 " + b.name + "：" + e);
        }
    }

    /**
     * 站長調整看板順序（#1683）：delta 為 -1 上移、+1 下移（其他值照位移量處理並夾在邊界內）。
     *
     * @return 移動後該看板的位置（0 起算）；已在邊界無法再移時回傳原位置
     */
    public synchronized int moveBoard(String name, int delta) throws BbsException {
        Board b = find(name);
        if (b == null) {
            throw new BbsException("看板不存在");
        }
        int from = boards.indexOf(b);
        int to = Math.max(0, Math.min(boards.size() - 1, from + delta));
        if (to == from) {
            return from;
        }
        boards.remove(from);
        boards.add(to, b);
        try {
            saveBoards();
        } catch (BbsException e) {
            boards.remove(to);
            boards.add(from, b);
            throw e;
        }
        return to;
    }

    // ---- 頻率限制 ----

    private void checkRate(Map<String, Deque<Long>> log, String source, long now, long gap, int daily, String what)
            throws BbsException {
        Deque<Long> q = log.get(sourceKey(source));
        if (q == null) {
            return;
        }
        while (!q.isEmpty() && now - q.peekFirst() >= DAY_MS) {
            q.pollFirst();
        }
        if (!q.isEmpty() && now - q.peekLast() < gap) {
            long wait = (gap - (now - q.peekLast()) + 999) / 1000;
            throw new BbsException(what + "太頻繁，請 " + wait + " 秒後再試");
        }
        if (q.size() >= daily) {
            throw new BbsException("今天" + what + "次數已達上限");
        }
    }

    private static void record(Map<String, Deque<Long>> log, String source, long now) {
        log.computeIfAbsent(sourceKey(source), k -> new ArrayDeque<>()).addLast(now);
        if (log.size() > 5000) {
            log.clear();
        }
    }

    private static String sourceKey(String source) {
        return source == null || source.isBlank() ? "?" : source;
    }

    // ---- 內部 ----

    static String normalizeBody(String body) {
        String b = body == null ? "" : body.replace("\r\n", "\n").replace('\r', '\n');
        b = BbsText.sanitizeAnsi(b, true);
        // 去掉結尾多餘空行
        int end = b.length();
        while (end > 0 && (b.charAt(end - 1) == '\n' || b.charAt(end - 1) == ' ')) {
            end--;
        }
        return b.substring(0, end);
    }

    private void trim(List<Post> list) {
        while (list.size() > POSTS_PER_BOARD_MAX) {
            int idx = -1;
            for (int i = 0; i < list.size(); i++) {
                if (!list.get(i).pinned) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                return;
            }
            list.remove(idx);
        }
    }

    private Board find(String name) {
        if (name == null) {
            return null;
        }
        for (Board b : boards) {
            if (b.name.equalsIgnoreCase(name)) {
                return b;
            }
        }
        return null;
    }

    private Post findPost(String board, int id) {
        List<Post> list = posts.get(key(board));
        if (list == null) {
            return null;
        }
        for (Post p : list) {
            if (p.id == id) {
                return p;
            }
        }
        return null;
    }

    private static String key(String board) {
        return board == null ? "" : board.toLowerCase(Locale.ROOT);
    }

    private void load() {
        boards.clear();
        posts.clear();
        Path file = directory.resolve("boards.json");
        List<Board> loaded = null;
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                loaded = GSON.fromJson(r, new TypeToken<List<Board>>() { }.getType());
            } catch (IOException | RuntimeException e) {
                LOG.warning("BBS 看板清單讀取失敗：" + e);
            }
        }
        if (loaded == null || loaded.isEmpty()) {
            long now = clock.getAsLong();
            for (String[] d : DEFAULT_BOARDS) {
                Board b = new Board();
                b.name = d[0];
                b.title = d[1];
                b.description = d[2];
                b.createdAt = now;
                boards.add(b);
            }
            try {
                saveBoards();
            } catch (BbsException e) {
                LOG.warning(e.getMessage());
            }
        } else {
            for (Board b : loaded) {
                if (b != null && b.name != null && BOARD_NAME.matcher(b.name).matches() && find(b.name) == null) {
                    boards.add(b);
                }
            }
        }
        loadAccounts();
        loadSite();
        loadReads();
        for (Board b : boards) {
            List<Post> list = new ArrayList<>();
            Path pf = boardFile(b.name);
            if (Files.isRegularFile(pf)) {
                try (Reader r = Files.newBufferedReader(pf, StandardCharsets.UTF_8)) {
                    List<Post> l = GSON.fromJson(r, new TypeToken<List<Post>>() { }.getType());
                    if (l != null) {
                        for (Post p : l) {
                            if (p != null) {
                                if (p.pushes == null) {
                                    p.pushes = new ArrayList<>();
                                }
                                p.board = b.name;
                                list.add(p);
                                b.nextId = Math.max(b.nextId, p.id + 1);
                            }
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    LOG.warning("BBS 看板 " + b.name + " 讀取失敗：" + e);
                }
            }
            posts.put(key(b.name), list);
        }
    }

    /** 沒有 accounts.json（舊版資料）就是空清單。 */
    private void loadAccounts() {
        accounts.clear();
        Path file = directory.resolve("accounts.json");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            List<Account> list = GSON.fromJson(r, new TypeToken<List<Account>>() { }.getType());
            if (list == null) {
                return;
            }
            for (Account a : list) {
                if (a == null || a.id == null || !ACCOUNT_ID.matcher(a.id).matches()) {
                    continue;
                }
                a.canonicalId = canonical(a.id);
                if (a.nickname == null || a.nickname.isEmpty()) {
                    a.nickname = a.id;
                }
                accounts.putIfAbsent(a.canonicalId, a);
            }
        } catch (IOException | RuntimeException e) {
            LOG.warning("BBS 帳號清單讀取失敗：" + e);
        }
    }

    /** 沒有 read.json（舊版資料）就當全部未讀。 */
    private void loadReads() {
        reads.clear();
        Path file = directory.resolve("read.json");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<String, Map<String, List<Integer>>> m = GSON.fromJson(r,
                    new TypeToken<Map<String, Map<String, List<Integer>>>>() { }.getType());
            if (m != null) {
                for (Map.Entry<String, Map<String, List<Integer>>> e : m.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        Map<String, List<Integer>> boardsRead = new HashMap<>();
                        for (Map.Entry<String, List<Integer>> b : e.getValue().entrySet()) {
                            if (b.getKey() != null && b.getValue() != null) {
                                List<Integer> ids = new ArrayList<>();
                                for (Integer i : b.getValue()) {
                                    if (i != null) {
                                        ids.add(i);
                                    }
                                }
                                boardsRead.put(key(b.getKey()), ids);
                            }
                        }
                        reads.put(canonical(e.getKey()), boardsRead);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warning("BBS 已讀紀錄讀取失敗：" + e);
        }
    }

    private void saveReads() {
        try {
            write(directory.resolve("read.json"), GSON.toJson(reads));
        } catch (BbsException e) {
            LOG.warning("BBS 已讀紀錄儲存失敗：" + e.getMessage());
        }
    }

    // ---- 已讀紀錄（#1775） ----

    /** 把文章標成已讀；{@code reader} 為 null 時不記錄。只保留還存在的文章編號。 */
    public synchronized void markRead(String reader, String board, int id) {
        if (reader == null || reader.isBlank() || findPost(board, id) == null) {
            return;
        }
        Map<String, List<Integer>> m = reads.computeIfAbsent(canonical(reader), k -> new HashMap<>());
        List<Integer> ids = m.computeIfAbsent(key(board), k -> new ArrayList<>());
        if (ids.contains(id)) {
            return;
        }
        ids.add(id);
        List<Post> list = posts.get(key(board));
        if (list != null && ids.size() > list.size()) {
            java.util.Set<Integer> alive = new java.util.HashSet<>();
            for (Post p : list) {
                alive.add(p.id);
            }
            ids.retainAll(alive);
        }
        Collections.sort(ids);
        saveReads();
    }

    public synchronized boolean isRead(String reader, String board, int id) {
        if (reader == null) {
            return false;
        }
        Map<String, List<Integer>> m = reads.get(canonical(reader));
        List<Integer> ids = m == null ? null : m.get(key(board));
        return ids != null && ids.contains(id);
    }

    /** 看板裡有沒有這位讀者還沒讀過的文章。 */
    public synchronized boolean hasUnread(String reader, String board) {
        List<Post> list = posts.get(key(board));
        if (list == null || list.isEmpty()) {
            return false;
        }
        Map<String, List<Integer>> m = reader == null ? null : reads.get(canonical(reader));
        List<Integer> ids = m == null ? null : m.get(key(board));
        for (Post p : list) {
            if (ids == null || !ids.contains(p.id)) {
                return true;
            }
        }
        return false;
    }

    /** 沒有 site.json（舊版資料）就用預設站名、無公告。 */
    private void loadSite() {
        site.name = null;
        site.announcement = null;
        Path file = directory.resolve("site.json");
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Site s = GSON.fromJson(r, Site.class);
            if (s != null) {
                site.name = s.name;
                site.announcement = s.announcement;
            }
        } catch (IOException | RuntimeException e) {
            LOG.warning("BBS 站台設定讀取失敗：" + e);
        }
    }

    private Path boardFile(String name) {
        return directory.resolve("board-" + name.toLowerCase(Locale.ROOT) + ".json");
    }

    private void saveAccounts() throws BbsException {
        write(directory.resolve("accounts.json"), GSON.toJson(new ArrayList<>(accounts.values())));
    }

    private void saveBoards() throws BbsException {
        write(directory.resolve("boards.json"), GSON.toJson(boards));
    }

    private void saveBoard(String name) throws BbsException {
        List<Post> list = posts.get(key(name));
        write(boardFile(name), GSON.toJson(list == null ? Collections.emptyList() : list));
    }

    private void write(Path dest, String json) throws BbsException {
        try {
            Files.createDirectories(directory);
            Path tmp = Files.createTempFile(directory, "." + dest.getFileName() + "-", ".tmp");
            try {
                try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    w.write(json);
                }
                try {
                    Files.move(tmp, dest, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
                }
                tmp = null;
            } finally {
                if (tmp != null) {
                    Files.deleteIfExists(tmp);
                }
            }
        } catch (IOException e) {
            LOG.warning("BBS 寫入失敗：" + e);
            throw new BbsException("儲存失敗，請稍後再試");
        }
    }

    /** 測試用：目前記錄中的看板名稱。 */
    synchronized Map<String, Integer> postCounts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Board b : boards) {
            m.put(b.name, postCount(b.name));
        }
        return m;
    }
}
