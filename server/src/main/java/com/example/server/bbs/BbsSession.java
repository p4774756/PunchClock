package com.example.server.bbs;

import com.example.server.bbs.BbsKeys.Key;
import com.example.server.bbs.BbsKeys.Kind;
import com.example.server.bbs.BbsStore.Board;
import com.example.server.bbs.BbsStore.BbsException;
import com.example.server.bbs.BbsStore.Post;
import com.example.server.bbs.BbsStore.Push;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntSupplier;

/**
 * 一條 BBS 連線的畫面與操作（#1656）。跟傳輸層無關：收按鍵（文字或 UTF-8 位元組），
 * 每次畫面變動就把整個 80×24 畫面用 ANSI 色碼重畫一次送出。
 */
public final class BbsSession {

    public static final int COLS = 80;
    public static final int ROWS = 24;
    static final int LIST_TOP = 3;          // 列表第一列（0 起算）
    static final int LIST_ROWS = 20;        // 第 4～23 列
    static final int READ_TOP = 4;
    static final int READ_ROWS = 19;        // 第 5～23 列
    static final int BODY_TOP = 3;
    static final int BODY_ROWS = 19;        // 編輯區第 4～22 列
    static final int BODY_WIDTH = 78;
    static final int NICK_MAX_WIDTH = 12;
    static final String ADMIN_NAME = "站長";
    static final String ADMIN_LOGIN = "admin";
    static final String NEW_LOGIN = "new";
    static final String GUEST_LOGIN = "guest";
    static final String GUEST_READONLY_HINT = "guest 為唯讀參觀模式，請註冊帳號後再發文／推文";
    static final int MAX_INPUT_CHARS = 8192;
    static final String PENDING_HINT = "帳號審核中，請等候管理員核准";
    static final String NO_PASSWORD_HINT = "此帳號尚未設定密碼，無法登入；請洽站長";
    static final String BANNED_HINT = "此帳號已被站長停權，無法登入；如有疑問請洽站長";

    /** 輸出：送畫面、關連線。 */
    public interface Sink {
        void send(String ansi);

        void close();
    }

    /** 站長登入（包裝 {@code AuthService}：同一個管理密碼與鎖定規則）。 */
    public interface AdminAuth {
        /** 被鎖定時回傳還要等幾秒，沒鎖定回傳 0。 */
        int lockedSeconds(String source);

        boolean check(String password, String source);
    }

    enum State {
        NICK, REG_ID, REG_NICK, REG_PASSWORD, REG_PASSWORD2, REG_CONFIRM, LOGIN_PASSWORD, PASSWORD, BOARDS, POSTS, READ, TITLE, BODY, PUSH_TYPE, PUSH_TEXT,
        CONFIRM_DELETE, CONFIRM_BOARD_DELETE, CONFIRM_LEAVE, SEARCH_TITLE, SEARCH_AUTHOR, PROFILE_NICK, PROFILE_SIG, BOARD_NAME, BOARD_TITLE, BOARD_DESC,
        // 站長管理（#1771）
        ACCOUNTS, CONFIRM_BAN, CONFIRM_ACCOUNT_DELETE, CONFIRM_REJECT, ONLINE, CONFIRM_KICK, PUSH_SELECT, CONFIRM_PUSH_DELETE,
        MOVE_TARGET, SITE_NAME, SITE_ANNOUNCE,
        // 編輯器快選（#1773）
        PICK_SYMBOL, PICK_COLOR, BYE
    }

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM/dd", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter MDHM = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter FULL =
            DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy", Locale.ENGLISH).withZone(ZONE);

    /** 站名可由站長修改（#1771），預設見 {@link BbsStore#DEFAULT_SITE_NAME}。 */
    static final String[] LOGO = {
            "           ____  ____  ____  ",
            "          | __ )| __ )/ ___| ",
            "          |  _ \\|  _ \\\\___ \\ ",
            "          | |_) | |_) |___) |",
            "          |____/|____/|____/ ",
    };

    private final BbsStore store;
    private final IntSupplier online;
    private final AdminAuth auth;
    private final String source;
    private final Sink sink;
    private final java.util.function.LongSupplier clock;
    private final BbsKeys keys = new BbsKeys();
    private final CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
    private ByteBuffer pendingBytes = ByteBuffer.allocate(0);

    private volatile State state = State.NICK;
    private volatile String nickname;
    private volatile boolean admin;
    /** guest 唯讀參觀（#1721）：可瀏覽，不能發文、推文。 */
    private volatile boolean guest;
    /** 線上名單（#1771），可為 null（只有自己）。 */
    private final BbsOnline registry;
    private final long connectedAt;
    private volatile long lastActive;
    private volatile String place = "登入中";
    private volatile boolean placeHidden;
    private volatile String displayNick;
    private List<BbsStore.Account> accountList = new ArrayList<>();
    private int accountSel;
    private String accountTarget;
    private List<BbsSession> onlineList = new ArrayList<>();
    private int onlineSel;
    private BbsSession kickTarget;
    private int pushSel;
    private long pushSelAt;
    private State moveReturn = State.POSTS;
    private int moveId;
    private String siteNameDraft;
    private String regId;
    private String regNick;
    /** 註冊流程暫存的密碼（只在這條連線的記憶體，註冊完成或取消就清掉）。 */
    private String regPassword;
    /** 密碼登入中的帳號代號。 */
    private String loginId;
    private final StringBuilder input = new StringBuilder();
    private String message = "";
    private boolean messageError;

    private List<Board> boardList = new ArrayList<>();
    private int boardSel;
    private Board board;
    private List<Post> postList = new ArrayList<>();
    private int postSel;
    private Post reading;
    private int readTop;
    private State pushReturn = State.READ;
    private String pushType = BbsStore.PUSH_UP;

    private String draftTitle = "";
    private BbsEditor editor = newBodyEditor();
    /** 快選表關掉後回到哪個編輯狀態（#1773）。 */
    private State pickReturn = State.BODY;
    private int pickCat;
    private int pickSel;
    private State composeReturn = State.POSTS;
    /** 修改中的文章編號（#1774），0 表示新文章。 */
    private int editingId;
    /** 個人設定（#1776）：暱稱草稿與簽名檔編輯器。 */
    private String profileNick;
    private BbsEditor sigEditor = newSigEditor();
    /** 文章列表篩選（#1775）：標題關鍵字或作者代號，null 表示沒有篩選。 */
    private String filterTitle;
    private String filterAuthor;
    /** guest 不寫檔，已讀只記在這條連線（#1775）。 */
    private final java.util.Set<String> guestRead = new java.util.HashSet<>();
    private String newBoardName;
    private String newBoardTitle;
    private boolean editingBoard;
    /** 等待站長確認刪除的看板名（#1683）。 */
    private String boardToDelete;

    public BbsSession(BbsStore store, IntSupplier online, AdminAuth auth, String source, Sink sink) {
        this(store, online, auth, source, sink, System::currentTimeMillis, null);
    }

    public BbsSession(BbsStore store, BbsOnline registry, AdminAuth auth, String source, Sink sink) {
        this(store, registry::count, auth, source, sink, System::currentTimeMillis, registry);
    }

    BbsSession(BbsStore store, IntSupplier online, AdminAuth auth, String source, Sink sink,
               java.util.function.LongSupplier clock) {
        this(store, online, auth, source, sink, clock, null);
    }

    BbsSession(BbsStore store, IntSupplier online, AdminAuth auth, String source, Sink sink,
               java.util.function.LongSupplier clock, BbsOnline registry) {
        this.store = store;
        this.online = online;
        this.auth = auth;
        this.source = source;
        this.sink = sink;
        this.clock = clock;
        this.registry = registry;
        this.connectedAt = clock.getAsLong();
        this.lastActive = connectedAt;
    }

    public void start() {
        if (registry != null) {
            registry.add(this);
        }
        render();
    }

    /** 連線結束（傳輸層關閉時呼叫），從線上名單移除。 */
    public void closed() {
        if (registry != null) {
            registry.remove(this);
        }
    }

    /**
     * 被站長踢下線或帳號被停權／刪除（#1771）：送出告知畫面並關閉連線。
     * 可能由別條連線的執行緒呼叫，所以不拿這條連線的鎖（避免兩位站長互踢時死結）。
     */
    void kick(String reason) {
        if (state == State.BYE) {
            return;
        }
        state = State.BYE;
        closed();
        StringBuilder sb = new StringBuilder();
        sb.append("\u001b[?25l\u001b[m\u001b[H\u001b[2J");
        sb.append("\u001b[10;6H\u001b[1;31m").append(BbsText.truncate(reason, 70)).append("\u001b[m");
        sb.append("\u001b[12;6H\u001b[37m（連線已結束）\u001b[m");
        sink.send(sb.toString());
        sink.close();
    }

    // ---- 線上名單用的狀態（別條連線讀取，全部是 volatile） ----

    /** 線上名單顯示的代號；還沒登入回傳 null。 */
    String presenceId() {
        return nickname;
    }

    String presenceNick() {
        return displayNick == null ? "" : displayNick;
    }

    /** 目前動態；{@code viewerAdmin} 為 false 時隱藏板的位置不透露。 */
    String presencePlace(boolean viewerAdmin) {
        return placeHidden && !viewerAdmin ? "看板列表" : place;
    }

    long connectedAt() {
        return connectedAt;
    }

    long lastActive() {
        return lastActive;
    }

    State state() {
        return state;
    }

    String nickname() {
        return nickname;
    }

    boolean isAdmin() {
        return admin;
    }

    boolean isGuest() {
        return guest;
    }

    String message() {
        return message;
    }

    // ---- 輸入 ----

    public synchronized void onText(String text) {
        if (text == null || state == State.BYE) {
            return;
        }
        if (text.length() > MAX_INPUT_CHARS) {
            text = text.substring(0, MAX_INPUT_CHARS);
        }
        boolean changed = false;
        for (Key k : keys.feed(text)) {
            if (state == State.BYE) {
                return;
            }
            handle(k);
            changed = true;
        }
        if (changed && state != State.BYE) {
            render();
        }
    }

    /** 二進位 frame：當 UTF-8 解碼，跨 frame 斷掉的多位元組字元會接起來。 */
    public synchronized void onBytes(byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        ByteBuffer in = ByteBuffer.allocate(pendingBytes.remaining() + Math.min(data.length, MAX_INPUT_CHARS));
        in.put(pendingBytes).put(data, 0, Math.min(data.length, MAX_INPUT_CHARS)).flip();
        CharBuffer out = CharBuffer.allocate(in.remaining() + 1);
        CoderResult r = utf8.decode(in, out, false);
        if (r.isError()) {
            in.position(in.limit());
        }
        pendingBytes = in.slice();
        if (pendingBytes.remaining() > 4) {
            pendingBytes = ByteBuffer.allocate(0);
        }
        out.flip();
        onText(out.toString());
    }

    private void handle(Key k) {
        lastActive = clock.getAsLong();
        if (k.isCtrl('l')) {
            return; // 重畫
        }
        if (boardGone()) {
            return;
        }
        if (!(state == State.PUSH_TEXT || state == State.PUSH_TYPE)) {
            // 提示訊息顯示到下一個按鍵為止（推文流程自己管）
            if (!isConfirm(state)) {
                clearMessage();
            }
        }
        switch (state) {
            case NICK:
                nickKey(k);
                break;
            case REG_ID:
                regIdKey(k);
                break;
            case REG_NICK:
                regNickKey(k);
                break;
            case REG_PASSWORD:
            case REG_PASSWORD2:
                regPasswordKey(k);
                break;
            case REG_CONFIRM:
                regConfirmKey(k);
                break;
            case LOGIN_PASSWORD:
                loginPasswordKey(k);
                break;
            case PASSWORD:
                passwordKey(k);
                break;
            case BOARDS:
                boardsKey(k);
                break;
            case POSTS:
                postsKey(k);
                break;
            case SEARCH_TITLE:
            case SEARCH_AUTHOR:
                searchKey(k);
                break;
            case PROFILE_NICK:
            case PROFILE_SIG:
                profileKey(k);
                break;
            case READ:
                readKey(k);
                break;
            case TITLE:
                titleKey(k);
                break;
            case BODY:
                bodyKey(k);
                break;
            case PUSH_TYPE:
                pushTypeKey(k);
                break;
            case PUSH_TEXT:
                pushTextKey(k);
                break;
            case CONFIRM_DELETE:
                confirmDeleteKey(k);
                break;
            case CONFIRM_LEAVE:
                confirmLeaveKey(k);
                break;
            case CONFIRM_BOARD_DELETE:
                confirmBoardDeleteKey(k);
                break;
            case BOARD_NAME:
            case BOARD_TITLE:
            case BOARD_DESC:
                boardFormKey(k);
                break;
            case ACCOUNTS:
                accountsKey(k);
                break;
            case CONFIRM_BAN:
            case CONFIRM_ACCOUNT_DELETE:
            case CONFIRM_REJECT:
                confirmAccountKey(k);
                break;
            case ONLINE:
                onlineKey(k);
                break;
            case CONFIRM_KICK:
                confirmKickKey(k);
                break;
            case PUSH_SELECT:
                pushSelectKey(k);
                break;
            case CONFIRM_PUSH_DELETE:
                confirmPushDeleteKey(k);
                break;
            case MOVE_TARGET:
                moveTargetKey(k);
                break;
            case SITE_NAME:
            case SITE_ANNOUNCE:
                siteFormKey(k);
                break;
            case PICK_SYMBOL:
            case PICK_COLOR:
                pickKey(k);
                break;
            default:
                break;
        }
    }

    private static boolean isConfirm(State st) {
        switch (st) {
            case CONFIRM_DELETE:
            case CONFIRM_LEAVE:
            case CONFIRM_BOARD_DELETE:
            case CONFIRM_BAN:
            case CONFIRM_ACCOUNT_DELETE:
            case CONFIRM_REJECT:
            case CONFIRM_KICK:
            case CONFIRM_PUSH_DELETE:
                return true;
            default:
                return false;
        }
    }

    private String siteName() {
        return store.siteName();
    }

    // ---- 進站 ----

    private void nickKey(Key k) {
        if (k.kind == Kind.ENTER) {
            String id = BbsText.clean(input.toString(), false).trim();
            input.setLength(0);
            if (id.isEmpty()) {
                error("請輸入代號，或以 guest 參觀，或以 new 註冊");
                return;
            }
            if (id.equalsIgnoreCase(ADMIN_LOGIN)) {
                int wait = auth == null ? 0 : auth.lockedSeconds(source);
                if (wait > 0) {
                    error("登入失敗次數過多，請 " + wait + " 秒後再試");
                    return;
                }
                state = State.PASSWORD;
                return;
            }
            if (id.equalsIgnoreCase(NEW_LOGIN)) {
                regId = null;
                regNick = null;
                state = State.REG_ID;
                return;
            }
            if (id.equalsIgnoreCase(GUEST_LOGIN)) {
                guest = true;
                nickname = GUEST_LOGIN;
                displayNick = "參觀";
                enterBoards();
                info("guest 唯讀參觀模式：可瀏覽看板與文章；要發文／推文請先以 new 註冊帳號");
                return;
            }
            BbsStore.Account acc = store.account(id);
            if (acc == null) {
                error("查無此帳號，請輸入 new 註冊新帳號或以 guest 參觀");
                return;
            }
            int wait = store.loginLockedSeconds(source);
            if (wait > 0) {
                error("登入失敗次數過多，請 " + wait + " 秒後再試");
                return;
            }
            loginId = acc.id;
            state = State.LOGIN_PASSWORD;
            return;
        }
        lineEdit(k, NICK_MAX_WIDTH);
    }

    // ---- 註冊（new） ----

    private void cancelRegistration() {
        input.setLength(0);
        regId = null;
        regNick = null;
        regPassword = null;
        state = State.NICK;
    }

    private void regIdKey(Key k) {
        if (k.kind == Kind.ESC) {
            cancelRegistration();
            clearMessage();
            return;
        }
        if (k.kind == Kind.ENTER) {
            String id = BbsText.clean(input.toString(), false).trim();
            String bad = store.checkAccountId(id);
            if (bad != null) {
                input.setLength(0);
                error(bad);
                return;
            }
            regId = id;
            input.setLength(0);
            state = State.REG_NICK;
            return;
        }
        lineEdit(k, NICK_MAX_WIDTH);
    }

    private void regNickKey(Key k) {
        if (k.kind == Kind.ESC) {
            cancelRegistration();
            clearMessage();
            return;
        }
        if (k.kind == Kind.ENTER) {
            String nick = BbsText.clean(input.toString(), false).trim();
            if (!nick.isEmpty()) {
                String bad = checkNickname(nick);
                if (bad != null) {
                    input.setLength(0);
                    error(bad);
                    return;
                }
            }
            regNick = nick.isEmpty() ? regId : nick;
            input.setLength(0);
            state = State.REG_PASSWORD;
            return;
        }
        lineEdit(k, NICK_MAX_WIDTH);
    }

    /** 密碼類輸入共用：只吃退格與一般字元，畫面只顯示星號。 */
    private void secretEdit(Key k) {
        if (k.kind == Kind.BACKSPACE) {
            if (input.length() > 0) {
                input.setLength(input.length() - 1);
            }
        } else if (k.kind == Kind.CHAR && input.length() < BbsStore.PASSWORD_MAX) {
            input.appendCodePoint(k.cp);
        }
    }

    /** 註冊：設定密碼（REG_PASSWORD）與再輸入一次確認（REG_PASSWORD2）。 */
    private void regPasswordKey(Key k) {
        if (k.kind == Kind.ESC) {
            cancelRegistration();
            clearMessage();
            return;
        }
        if (k.kind != Kind.ENTER) {
            secretEdit(k);
            return;
        }
        String pw = input.toString();
        input.setLength(0);
        if (state == State.REG_PASSWORD) {
            String bad = BbsStore.checkPassword(regId, pw, null);
            if (bad != null) {
                error(bad);
                return;
            }
            regPassword = pw;
            state = State.REG_PASSWORD2;
            return;
        }
        if (!pw.equals(regPassword)) {
            regPassword = null;
            state = State.REG_PASSWORD;
            error("兩次輸入的密碼不一致，請重新設定密碼");
            return;
        }
        state = State.REG_CONFIRM;
    }

    /** 已註冊帳號的密碼登入；密碼正確後才會告知「審核中」或「停權」。 */
    private void loginPasswordKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            loginId = null;
            clearMessage();
            state = State.NICK;
            return;
        }
        if (k.kind != Kind.ENTER) {
            secretEdit(k);
            return;
        }
        String pw = input.toString();
        input.setLength(0);
        BbsStore.LoginResult res = store.login(loginId, pw, source);
        switch (res.status) {
            case OK:
                BbsStore.Account acc = res.account;
                loginId = null;
                displayNick = acc.nickname;
                nickname = acc.id;
                enterBoards();
                info("歡迎回來，" + acc.id + "（第 " + acc.loginCount + " 次上站）");
                return;
            case PENDING:
                loginId = null;
                state = State.NICK;
                info(PENDING_HINT);
                return;
            case BANNED:
                loginId = null;
                state = State.NICK;
                error(BANNED_HINT);
                return;
            case NO_PASSWORD:
                loginId = null;
                state = State.NICK;
                error(NO_PASSWORD_HINT);
                return;
            case LOCKED:
                error("登入失敗次數過多，請 " + res.lockedSeconds + " 秒後再試（Esc 返回）");
                return;
            default:
                if (res.lockedSeconds > 0) {
                    error("帳號或密碼錯誤，登入失敗次數過多，請 " + res.lockedSeconds + " 秒後再試（Esc 返回）");
                } else {
                    error("帳號或密碼錯誤，請重試（Esc 返回）");
                }
                return;
        }
    }

    private void regConfirmKey(Key k) {
        if (k.kind == Kind.ESC || k.isChar('n')) {
            cancelRegistration();
            clearMessage();
            return;
        }
        if (k.kind != Kind.ENTER && !k.isChar('y')) {
            return;
        }
        try {
            BbsStore.Account acc = store.registerAccount(regId, regNick, regPassword, source);
            regId = null;
            regNick = null;
            regPassword = null;
            input.setLength(0);
            state = State.NICK;
            info("註冊完成：帳號 " + acc.id + " 審核中，請等候管理員核准後再登入");
        } catch (BbsException e) {
            // 例如剛好被別人搶先註冊：回到步驟一重填
            input.setLength(0);
            regPassword = null;
            state = State.REG_ID;
            error(e.getMessage());
        }
    }

    static String checkNickname(String nick) {
        if (nick.isEmpty()) {
            return "請輸入暱稱";
        }
        if (BbsText.width(nick) > NICK_MAX_WIDTH) {
            return "暱稱最多 12 格（6 個中文字）";
        }
        String lower = nick.toLowerCase(Locale.ROOT);
        if (lower.contains("admin") || lower.contains("sysop") || nick.contains("站長") || nick.contains("板主")
                || nick.contains("版主")) {
            return "這個暱稱保留給站方，請換一個";
        }
        if (nick.contains(" ")) {
            return "暱稱不可有空白";
        }
        return null;
    }

    private void passwordKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            clearMessage();
            state = State.NICK;
            return;
        }
        if (k.kind == Kind.ENTER) {
            String pw = input.toString();
            input.setLength(0);
            int wait = auth == null ? 0 : auth.lockedSeconds(source);
            if (wait > 0) {
                // 鎖定中不再驗證（避免延長鎖定），也不離開密碼畫面，密碼絕不會被當成暱稱（#1682）
                error("登入失敗次數過多，請 " + wait + " 秒後再試（Esc 返回暱稱輸入）");
                return;
            }
            boolean ok = auth != null && auth.check(pw, source);
            if (ok) {
                admin = true;
                nickname = ADMIN_NAME;
                displayNick = ADMIN_NAME;
                enterBoards();
                int pending = store.pendingCount();
                info(pending > 0 ? "站長登入成功，有 " + pending + " 個帳號待審核（按 l 進入帳號名單處理）"
                        : "站長登入成功（站長功能見第 2 列；w 線上名單、l 帳號名單、s 進站設定）");
            } else {
                int locked = auth == null ? 0 : auth.lockedSeconds(source);
                state = State.PASSWORD;
                if (locked > 0) {
                    error("密碼錯誤，登入失敗次數過多，請 " + locked + " 秒後再試（Esc 返回暱稱輸入）");
                } else {
                    error("密碼錯誤，請重試（Esc 返回暱稱輸入）");
                }
            }
            return;
        }
        if (k.kind == Kind.BACKSPACE) {
            if (input.length() > 0) {
                input.setLength(input.length() - 1);
            }
        } else if (k.kind == Kind.CHAR && input.length() < 128) {
            input.appendCodePoint(k.cp);
        }
    }

    // ---- 看板列表 ----

    private void enterBoards() {
        state = State.BOARDS;
        boardList = store.boards(admin);
        boardSel = clamp(boardSel, boardList.size());
    }

    private void boardsKey(Key k) {
        refreshBoards();
        int n = boardList.size();
        if (k.kind == Kind.UP) {
            boardSel = n == 0 ? 0 : (boardSel - 1 + n) % n;
        } else if (k.kind == Kind.DOWN) {
            boardSel = n == 0 ? 0 : (boardSel + 1) % n;
        } else if (k.kind == Kind.HOME) {
            boardSel = 0;
        } else if (k.kind == Kind.END) {
            boardSel = Math.max(0, n - 1);
        } else if (k.kind == Kind.PGUP) {
            boardSel = Math.max(0, boardSel - LIST_ROWS);
        } else if (k.kind == Kind.PGDN) {
            boardSel = Math.max(0, Math.min(n - 1, boardSel + LIST_ROWS));
        } else if (k.kind == Kind.ENTER || k.kind == Kind.RIGHT) {
            if (n > 0) {
                openBoard(boardList.get(boardSel).name);
            }
        } else if (k.kind == Kind.LEFT || k.isChar('q')) {
            state = State.CONFIRM_LEAVE;
        } else if (admin && k.isChar('a')) {
            editingBoard = false;
            input.setLength(0);
            state = State.BOARD_NAME;
        } else if (admin && k.isChar('e') && n > 0) {
            editingBoard = true;
            newBoardName = boardList.get(boardSel).name;
            input.setLength(0);
            input.append(boardList.get(boardSel).title);
            state = State.BOARD_TITLE;
        } else if (admin && k.isChar('d') && n > 0) {
            boardToDelete = boardList.get(boardSel).name;
            state = State.CONFIRM_BOARD_DELETE;
        } else if (admin && (k.isChar('u') || k.isChar('j')) && n > 0) {
            moveSelectedBoard(k.isChar('u') ? -1 : 1);
        } else if (admin && (k.isChar('o') || k.isChar('h')) && n > 0) {
            toggleBoardFlag(k.isChar('o'));
        } else if (admin && k.isChar('l')) {
            enterAccounts();
        } else if (admin && k.isChar('s')) {
            input.setLength(0);
            input.append(store.siteName());
            state = State.SITE_NAME;
        } else if (k.isChar('w')) {
            enterOnline();
        } else if (!admin && k.isChar('u')) {
            startProfile();
        } else if (k.kind == Kind.CHAR && Character.isDigit(k.cp)) {
            int idx = k.cp - '1';
            if (idx >= 0 && idx < n) {
                boardSel = idx;
            }
        }
    }

    /** 站長切換選中看板的唯讀（o）或隱藏（h）旗標（#1771）。 */
    private void toggleBoardFlag(boolean readonlyFlag) {
        String name = boardList.get(boardSel).name;
        try {
            boolean on = readonlyFlag ? store.toggleReadonly(name) : store.toggleHidden(name);
            refreshBoards();
            if (readonlyFlag) {
                info(on ? name + " 已設為唯讀板（只有站長能發文）" : name + " 已取消唯讀");
            } else {
                info(on ? name + " 已設為隱藏板（只有站長看得到）" : name + " 已取消隱藏");
            }
        } catch (BbsException e) {
            refreshBoards();
            error(e.getMessage());
        }
    }

    /** 重新讀取看板清單（別的連線可能剛新增、刪除或調整順序），選取位置跟著看板名走。 */
    private void refreshBoards() {
        String keep = boardSel >= 0 && boardSel < boardList.size() ? boardList.get(boardSel).name : null;
        boardList = store.boards(admin);
        boardSel = clamp(boardSel, boardList.size());
        if (keep != null) {
            for (int i = 0; i < boardList.size(); i++) {
                if (boardList.get(i).name.equalsIgnoreCase(keep)) {
                    boardSel = i;
                }
            }
        }
    }

    /** 站長把選中的看板上移（-1）或下移（+1），游標跟著看板走（#1683）。 */
    private void moveSelectedBoard(int delta) {
        String name = boardList.get(boardSel).name;
        try {
            int before = boardSel;
            int pos = store.moveBoard(name, delta);
            boardList = store.boards(admin);
            boardSel = clamp(pos, boardList.size());
            for (int i = 0; i < boardList.size(); i++) {
                if (boardList.get(i).name.equalsIgnoreCase(name)) {
                    boardSel = i;
                }
            }
            boolean moved = pos != before;
            info(moved ? "已" + (delta < 0 ? "上移" : "下移") + "看板 " + name
                    : name + " 已在最" + (delta < 0 ? "上" : "下") + "面");
        } catch (BbsException e) {
            refreshBoards();
            error(e.getMessage());
        }
    }

    private void confirmBoardDeleteKey(Key k) {
        String name = boardToDelete;
        boardToDelete = null;
        state = State.BOARDS;
        if (!k.isChar('y') || name == null) {
            clearMessage();
            return;
        }
        try {
            store.deleteBoard(name);
            refreshBoards();
            info("已刪除看板 " + name);
        } catch (BbsException e) {
            refreshBoards();
            error(e.getMessage());
        }
    }

    /**
     * 目前停留的看板已被站長刪除（或刪掉又重建）時，安全退回看板列表並提示，這一個按鍵不再處理。
     */
    private boolean boardGone() {
        if (board == null || !boardScoped()) {
            return false;
        }
        Board now = store.board(board.name);
        boolean deleted = now == null || now.createdAt != board.createdAt;
        if (!deleted && (admin || !now.hidden)) {
            return false;
        }
        board = null;
        reading = null;
        postList = new ArrayList<>();
        editor = newBodyEditor();
        draftTitle = "";
        input.setLength(0);
        enterBoards();
        error(deleted ? "這個看板已被站長刪除，已回到看板列表" : "這個看板目前不開放，已回到看板列表");
        return true;
    }

    private boolean boardScoped() {
        if (state == State.PICK_SYMBOL || state == State.PICK_COLOR) {
            return pickReturn == State.BODY;
        }
        switch (state) {
            case POSTS:
            case SEARCH_TITLE:
            case SEARCH_AUTHOR:
            case READ:
            case TITLE:
            case BODY:
            case PUSH_TYPE:
            case PUSH_TEXT:
            case CONFIRM_DELETE:
            case PUSH_SELECT:
            case CONFIRM_PUSH_DELETE:
            case MOVE_TARGET:
                return true;
            default:
                return false;
        }
    }

    private void confirmLeaveKey(Key k) {
        if (k.isChar('y')) {
            bye();
        } else {
            state = State.BOARDS;
        }
    }

    private void bye() {
        state = State.BYE;
        closed();
        StringBuilder sb = new StringBuilder();
        sb.append("\u001b[?25l\u001b[m\u001b[H\u001b[2J");
        sb.append("\u001b[10;20H\u001b[1;33m").append(nickname == null ? "" : nickname)
                .append("\u001b[m，謝謝光臨 \u001b[1;36m").append(siteName()).append("\u001b[m，下次見！");
        sb.append("\u001b[12;20H\u001b[37m（連線已結束）\u001b[m");
        sink.send(sb.toString());
        sink.close();
    }

    private void boardFormKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            state = State.BOARDS;
            return;
        }
        if (k.kind != Kind.ENTER) {
            lineEdit(k, state == State.BOARD_NAME ? 12 : state == State.BOARD_TITLE ? 12
                    : BbsStore.BOARD_TITLE_MAX_WIDTH);
            return;
        }
        String v = input.toString().trim();
        input.setLength(0);
        try {
            if (state == State.BOARD_NAME) {
                if (v.isEmpty()) {
                    state = State.BOARDS;
                    return;
                }
                newBoardName = v;
                state = State.BOARD_TITLE;
            } else if (state == State.BOARD_TITLE) {
                newBoardTitle = v;
                if (editingBoard) {
                    Board b = store.board(newBoardName);
                    input.append(b == null || b.description == null ? "" : b.description);
                } else if (v.isEmpty()) {
                    error("中文名稱不可空白");
                    state = State.BOARDS;
                    return;
                }
                state = State.BOARD_DESC;
            } else {
                if (editingBoard) {
                    store.editBoard(newBoardName, newBoardTitle, v);
                    info("已更新看板 " + newBoardName);
                } else {
                    Board b = store.addBoard(newBoardName, newBoardTitle, v);
                    info("已新增看板 " + b.name);
                }
                String keep = newBoardName;
                enterBoards();
                for (int i = 0; i < boardList.size(); i++) {
                    if (boardList.get(i).name.equalsIgnoreCase(keep)) {
                        boardSel = i;
                    }
                }
            }
        } catch (BbsException e) {
            enterBoards();
            error(e.getMessage());
        }
    }

    // ---- 文章列表 ----

    private void openBoard(String name) {
        board = store.board(name);
        if (board != null && board.hidden && !admin) {
            board = null;
        }
        if (board == null) {
            enterBoards();
            error("看板不存在");
            return;
        }
        state = State.POSTS;
        filterTitle = null;
        filterAuthor = null;
        postList = store.posts(board.name);
        postSel = Math.max(0, postList.size() - 1);
        while (postSel > 0 && postList.get(postSel).pinned) {
            postSel--;
        }
    }

    /** 套用目前的標題／作者篩選（#1775）。 */
    private List<Post> filtered(List<Post> all) {
        if (filterTitle == null && filterAuthor == null) {
            return all;
        }
        List<Post> out = new ArrayList<>();
        for (Post p : all) {
            if (filterTitle != null && !p.title.toLowerCase(Locale.ROOT).contains(filterTitle.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (filterAuthor != null && !BbsStore.canonical(p.author).equals(BbsStore.canonical(filterAuthor))) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    private void searchKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            state = State.POSTS;
            return;
        }
        if (k.kind != Kind.ENTER) {
            lineEdit(k, state == State.SEARCH_TITLE ? 20 : NICK_MAX_WIDTH);
            return;
        }
        String v = BbsText.clean(input.toString(), false).trim();
        input.setLength(0);
        boolean byTitle = state == State.SEARCH_TITLE;
        state = State.POSTS;
        if (v.isEmpty()) {
            return;
        }
        String oldT = filterTitle;
        String oldA = filterAuthor;
        if (byTitle) {
            filterTitle = v;
        } else {
            filterAuthor = v;
        }
        List<Post> list = filtered(store.posts(board.name));
        if (list.isEmpty()) {
            filterTitle = oldT;
            filterAuthor = oldA;
            error(byTitle ? "找不到標題含「" + v + "」的文章" : "找不到作者 " + v + " 的文章");
            return;
        }
        postList = list;
        postSel = Math.max(0, list.size() - 1);
        info("篩選出 " + list.size() + " 篇，按 Esc 回到完整列表");
    }

    private void clearFilter() {
        filterTitle = null;
        filterAuthor = null;
        reloadPosts(postList.isEmpty() ? -1 : postList.get(postSel).id);
    }

    /** 已讀紀錄的讀者代號：一般帳號用代號、站長用 @sysop，guest 為 null（只記在連線裡）。 */
    private String readerKey() {
        if (guest) {
            return null;
        }
        return admin ? "@sysop" : nickname;
    }

    private void markRead(Post p) {
        if (guest) {
            guestRead.add(p.board.toLowerCase(Locale.ROOT) + "/" + p.id);
        } else {
            store.markRead(readerKey(), p.board, p.id);
        }
    }

    private boolean isUnread(Post p) {
        if (guest) {
            return !guestRead.contains(p.board.toLowerCase(Locale.ROOT) + "/" + p.id);
        }
        return !store.isRead(readerKey(), p.board, p.id);
    }

    private boolean boardUnread(Board b) {
        if (guest) {
            for (Post p : store.posts(b.name)) {
                if (isUnread(p)) {
                    return true;
                }
            }
            return false;
        }
        return store.hasUnread(readerKey(), b.name);
    }

    private void reloadPosts(int keepId) {
        postList = filtered(store.posts(board.name));
        postSel = clamp(postSel, postList.size());
        for (int i = 0; i < postList.size(); i++) {
            if (postList.get(i).id == keepId) {
                postSel = i;
            }
        }
    }

    private void postsKey(Key k) {
        int n = postList.size();
        if (k.kind == Kind.UP) {
            postSel = Math.max(0, postSel - 1);
        } else if (k.kind == Kind.DOWN) {
            postSel = Math.max(0, Math.min(n - 1, postSel + 1));
        } else if (k.kind == Kind.PGUP) {
            postSel = Math.max(0, postSel - LIST_ROWS);
        } else if (k.kind == Kind.PGDN || k.isChar(' ')) {
            postSel = Math.max(0, Math.min(n - 1, postSel + LIST_ROWS));
        } else if (k.kind == Kind.HOME) {
            postSel = 0;
        } else if (k.kind == Kind.END || k.isChar('$')) {
            postSel = Math.max(0, n - 1);
        } else if (k.kind == Kind.ENTER || k.kind == Kind.RIGHT) {
            if (n > 0) {
                openPost(postList.get(postSel).id);
            }
        } else if (k.kind == Kind.LEFT || k.isChar('q')) {
            enterBoards();
        } else if (k.kind == Kind.ESC) {
            if (filterTitle != null || filterAuthor != null) {
                clearFilter();
                info("已清除篩選");
            }
        } else if (k.isChar('/')) {
            input.setLength(0);
            state = State.SEARCH_TITLE;
        } else if (k.isChar('a')) {
            input.setLength(0);
            state = State.SEARCH_AUTHOR;
        } else if (k.isCtrl('p')) {
            startCompose(null);
        } else if ((k.isChar('r') || k.isChar('y')) && n > 0) {
            startCompose(postList.get(postSel));
        } else if (k.isChar('e') && n > 0) {
            startEdit(postList.get(postSel));
        } else if ((k.isChar('[') || k.isChar(']')) && n > 0) {
            threadJump(k.isChar(']') ? 1 : -1, false);
        } else if (k.isChar('x') && n > 0) {
            reading = postList.get(postSel);
            startPush(State.POSTS);
        } else if (admin && k.isChar('d') && n > 0) {
            state = State.CONFIRM_DELETE;
        } else if (admin && k.isChar('l') && n > 0) {
            toggleLock(postList.get(postSel).id);
        } else if (admin && k.isChar('m') && n > 0) {
            startMove(postList.get(postSel).id);
        } else if (admin && k.isChar('t') && n > 0) {
            togglePin(postList.get(postSel).id);
        }
    }

    private void confirmDeleteKey(Key k) {
        state = State.POSTS;
        if (!k.isChar('y') || postList.isEmpty()) {
            clearMessage();
            return;
        }
        Post p = postList.get(postSel);
        try {
            store.deletePost(board.name, p.id);
            reloadPosts(-1);
            info("已刪除文章");
        } catch (BbsException e) {
            error(e.getMessage());
        }
    }

    // ---- 閱讀 ----

    private void openPost(int id) {
        reading = store.post(board.name, id);
        if (reading == null) {
            reloadPosts(-1);
            error("文章已被刪除");
            return;
        }
        state = State.READ;
        readTop = 0;
        markRead(reading);
    }

    private void readKey(Key k) {
        int total = readLines().size();
        int maxTop = Math.max(0, total - READ_ROWS);
        if (k.kind == Kind.UP) {
            readTop = Math.max(0, readTop - 1);
        } else if (k.kind == Kind.DOWN) {
            readTop = Math.min(maxTop, readTop + 1);
        } else if (k.kind == Kind.PGUP) {
            readTop = Math.max(0, readTop - READ_ROWS);
        } else if (k.kind == Kind.PGDN || k.isChar(' ')) {
            readTop = Math.min(maxTop, readTop + READ_ROWS);
        } else if (k.kind == Kind.HOME) {
            readTop = 0;
        } else if (k.kind == Kind.END || k.isChar('$')) {
            readTop = maxTop;
        } else if (k.kind == Kind.LEFT || k.isChar('q')) {
            state = State.POSTS;
            reloadPosts(reading.id);
        } else if (k.isChar('x')) {
            startPush(State.READ);
        } else if (k.isChar('r') || k.isChar('y')) {
            startCompose(reading);
        } else if (k.isChar('e')) {
            startEdit(reading);
        } else if (k.isChar('[') || k.isChar(']')) {
            threadJump(k.isChar(']') ? 1 : -1, true);
        } else if (k.isCtrl('p')) {
            startCompose(null);
        } else if (admin && k.isChar('p')) {
            if (reading.pushes.isEmpty()) {
                error("這篇文章沒有推文");
            } else {
                pushSel = reading.pushes.size() - 1;
                state = State.PUSH_SELECT;
            }
        } else if (admin && k.isChar('l')) {
            toggleLock(reading.id);
        } else if (admin && k.isChar('m')) {
            startMove(reading.id);
        } else if (admin && k.isChar('t')) {
            togglePin(reading.id);
        }
    }

    // ---- 推文 ----

    private void startPush(State back) {
        if (guest) {
            error(GUEST_READONLY_HINT);
            return;
        }
        if (accountBlocked()) {
            return;
        }
        Post cur = store.post(board.name, reading.id);
        if (cur != null && cur.locked && !admin) {
            error(BbsStore.LOCKED_HINT);
            return;
        }
        pushReturn = back;
        state = State.PUSH_TYPE;
        input.setLength(0);
        clearMessage();
    }

    private void pushTypeKey(Key k) {
        if (k.kind == Kind.ESC || k.isChar('q') || k.kind == Kind.LEFT) {
            state = pushReturn;
            return;
        }
        if (k.isChar('1') || k.kind == Kind.ENTER) {
            pushType = BbsStore.PUSH_UP;
        } else if (k.isChar('2')) {
            pushType = BbsStore.PUSH_DOWN;
        } else if (k.isChar('3')) {
            pushType = BbsStore.PUSH_NOTE;
        } else {
            return;
        }
        state = State.PUSH_TEXT;
    }

    private void pushTextKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            state = pushReturn;
            return;
        }
        if (k.kind == Kind.ENTER) {
            String text = input.toString();
            if (text.trim().isEmpty()) {
                input.setLength(0);
                state = pushReturn;
                return;
            }
            try {
                Post p = store.addPush(board.name, reading.id, pushType, nickname, text, rateKey(), admin);
                input.setLength(0);
                state = pushReturn;
                if (pushReturn == State.READ) {
                    reading = p;
                    readTop = Math.max(0, readLines().size() - READ_ROWS);
                } else {
                    reloadPosts(p.id);
                }
                info("推文成功");
            } catch (BbsException e) {
                state = pushReturn;
                input.setLength(0);
                error(e.getMessage());
            }
            return;
        }
        lineEdit(k, BbsStore.PUSH_MAX_WIDTH);
    }

    // ---- 發文／回文 ----

    private void startCompose(Post replyTo) {
        if (guest) {
            error(GUEST_READONLY_HINT);
            return;
        }
        if (accountBlocked()) {
            return;
        }
        Board cur = store.board(board.name);
        if (cur != null && cur.readonly && !admin) {
            error(BbsStore.READONLY_HINT);
            return;
        }
        composeReturn = state == State.READ ? State.READ : State.POSTS;
        editingId = 0;
        editor = newBodyEditor();
        List<String> draft = new ArrayList<>();
        input.setLength(0);
        if (replyTo != null) {
            input.append(BbsStore.replyTitle(replyTo.title));
            draft.addAll(quoteLines(replyTo));
        }
        draft.add("");
        editor.load(String.join("\n", draft));
        state = State.TITLE;
    }

    static final int QUOTE_LINES = 6;

    /** 回文引言（#1774）：{@code ※ 引述} 加原文前幾行，每行以 {@code > } 標示；略過原文的引言與簽名檔。 */
    static List<String> quoteLines(Post p) {
        List<String> out = new ArrayList<>();
        out.add("※ 引述《" + p.author + "》之銘言：");
        int n = 0;
        for (String raw : (p.body == null ? "" : p.body).split("\n", -1)) {
            String line = BbsText.stripAnsi(raw);
            if (line.equals("--")) {
                break;
            }
            if (isQuote(line) || line.startsWith(">")) {
                continue;
            }
            if (n++ >= QUOTE_LINES) {
                out.add("> ...");
                break;
            }
            out.add(BbsText.truncate("> " + line, BODY_WIDTH));
        }
        while (out.size() > 1 && out.get(out.size() - 1).equals("> ")) {
            out.remove(out.size() - 1);
        }
        out.add("");
        return out;
    }

    /** 修改文章（#1774）：作者本人或站長，載入原標題與內文。 */
    private void startEdit(Post p) {
        if (guest) {
            error(GUEST_READONLY_HINT);
            return;
        }
        if (accountBlocked()) {
            return;
        }
        Post cur = store.post(board.name, p.id);
        if (cur == null) {
            reloadPosts(-1);
            error("文章已被刪除");
            return;
        }
        if (!admin && !BbsStore.canonical(cur.author).equals(BbsStore.canonical(nickname))) {
            error("只能修改自己的文章");
            return;
        }
        composeReturn = state == State.READ ? State.READ : State.POSTS;
        editingId = cur.id;
        editor = newBodyEditor();
        editor.load(cur.body);
        input.setLength(0);
        input.append(cur.title);
        state = State.TITLE;
    }

    /** 同標題（忽略 Re:）的上一篇（-1）／下一篇（+1）（#1774）。 */
    private void threadJump(int dir, boolean open) {
        Post cur = open ? reading : postList.get(postSel);
        String base = BbsStore.baseTitle(cur.title);
        int from = -1;
        for (int i = 0; i < postList.size(); i++) {
            if (postList.get(i).id == cur.id) {
                from = i;
            }
        }
        if (from < 0) {
            from = postSel;
        }
        for (int i = from + dir; i >= 0 && i < postList.size(); i += dir) {
            if (BbsStore.baseTitle(postList.get(i).title).equalsIgnoreCase(base)) {
                postSel = i;
                if (open) {
                    openPost(postList.get(i).id);
                }
                return;
            }
        }
        error(dir < 0 ? "沒有上一篇同標題文章" : "沒有下一篇同標題文章");
    }

    private void titleKey(Key k) {
        if (k.kind == Kind.ESC) {
            cancelCompose();
            return;
        }
        if (k.kind == Kind.ENTER || k.kind == Kind.DOWN) {
            String t = BbsText.clean(input.toString(), false).trim();
            if (t.isEmpty()) {
                error("請輸入標題");
                return;
            }
            draftTitle = t;
            input.setLength(0);
            state = State.BODY;
            return;
        }
        lineEdit(k, BbsStore.TITLE_MAX_WIDTH);
    }

    private void cancelCompose() {
        input.setLength(0);
        editor = newBodyEditor();
        state = composeReturn;
        info(editingId > 0 ? "已取消修改" : "已取消發文");
        editingId = 0;
    }

    static BbsEditor newBodyEditor() {
        return new BbsEditor(BODY_WIDTH, BbsStore.BODY_MAX_LINES, BbsStore.BODY_MAX_CHARS);
    }

    private void bodyKey(Key k) {
        if (k.kind == Kind.ESC) {
            cancelCompose();
            return;
        }
        if (k.isCtrl('x')) {
            submitPost();
            return;
        }
        editorKey(editor, k, State.BODY);
    }

    /** 編輯器共用按鍵（#1773）：游標移動、行內編輯、Ctrl+E 符號、Ctrl+C 上色、Ctrl+Y 刪行。 */
    private void editorKey(BbsEditor ed, Key k, State back) {
        String err = null;
        if (k.isCtrl('e')) {
            pickReturn = back;
            pickSel = 0;
            state = State.PICK_SYMBOL;
            return;
        }
        if (k.isCtrl('c')) {
            pickReturn = back;
            pickSel = 0;
            state = State.PICK_COLOR;
            return;
        }
        switch (k.kind) {
            case ENTER:
                err = ed.newline();
                break;
            case BACKSPACE:
                ed.backspace();
                break;
            case DELETE:
                ed.delete();
                break;
            case LEFT:
                ed.left();
                break;
            case RIGHT:
                ed.right();
                break;
            case UP:
                ed.up();
                break;
            case DOWN:
                ed.down();
                break;
            case HOME:
                ed.home();
                break;
            case END:
                ed.end();
                break;
            case TAB:
                err = ed.insert(" ");
                break;
            case CTRL:
                if (k.isCtrl('y')) {
                    ed.deleteLine();
                }
                break;
            case CHAR:
                if (BbsText.allowed(k.cp)) {
                    err = ed.insert(new String(Character.toChars(k.cp)));
                }
                break;
            default:
                break;
        }
        if (err != null) {
            error(err);
        }
    }

    // ---- 快選表（#1773） ----

    static final String[] PICK_CATEGORIES = {"顏文字", "符號", "表情"};
    static final String[][] PICK_ITEMS = {
            {"XD", "QAQ", "Orz", "(´・ω・｀)", "ˊ_>ˋ", "ヽ(●´∀`●)ﾉ", "╮(╯_╰)╭", "m(_ _)m", "(*´∀`)~♥", "T_T",
                    "^_^", ">_<", "(｡ŏ_ŏ)", "(ﾟ∀ﾟ)", "XDDD", "(￣▽￣)"},
            {"★", "☆", "→", "←", "↑", "↓", "─", "│", "【】", "「」", "※", "◆", "○", "●", "□", "■", "♥", "♪",
                    "┌", "┐", "└", "┘", "✔", "✖"},
            {"😀", "😂", "😅", "😭", "😍", "🤔", "😴", "🙏", "👍", "💪", "🎉", "🔥", "☕", "🍺", "🍜", "💤"},
    };
    /** 上色選單：名稱與 SGR 參數（空字串為還原預設色）。 */
    static final String[][] PICK_COLORS = {
            {"紅", "1;31"}, {"黃", "1;33"}, {"綠", "1;32"}, {"青", "1;36"}, {"藍", "1;34"}, {"紫", "1;35"},
            {"亮白", "1;37"}, {"還原", ""},
    };
    static final int PICK_PAGE = 10;
    /** 快選表選中項配色（#1789）：深藍底亮白字，對比約 16:1。 */
    static final String PICK_SELECTED = "1;37;44";

    private BbsEditor pickEditor() {
        return pickReturn == State.BODY ? editor : profileEditor();
    }

    private void pickKey(Key k) {
        boolean color = state == State.PICK_COLOR;
        int n = color ? PICK_COLORS.length : PICK_ITEMS[pickCat].length;
        if (k.kind == Kind.ESC || k.isCtrl('c') && color || k.isCtrl('e') && !color) {
            state = pickReturn;
            return;
        }
        int choose = -1;
        if (k.kind == Kind.LEFT) {
            pickSel = (pickSel - 1 + n) % n;
        } else if (k.kind == Kind.RIGHT) {
            pickSel = (pickSel + 1) % n;
        } else if (!color && (k.kind == Kind.UP || k.kind == Kind.DOWN || k.kind == Kind.TAB)) {
            int c = PICK_CATEGORIES.length;
            pickCat = (pickCat + (k.kind == Kind.UP ? c - 1 : 1)) % c;
            pickSel = 0;
        } else if (!color && k.kind == Kind.PGDN) {
            pickSel = Math.min(n - 1, (pickSel / PICK_PAGE + 1) * PICK_PAGE);
        } else if (!color && k.kind == Kind.PGUP) {
            pickSel = Math.max(0, (pickSel / PICK_PAGE - 1) * PICK_PAGE);
        } else if (k.kind == Kind.ENTER) {
            choose = pickSel;
        } else if (k.kind == Kind.CHAR && k.cp >= '0' && k.cp <= '9') {
            int d = k.cp - '0';
            if (color) {
                choose = d == 0 ? PICK_COLORS.length - 1 : d - 1;
            } else {
                choose = pickSel / PICK_PAGE * PICK_PAGE + (d == 0 ? 9 : d - 1);
            }
            if (choose >= n) {
                choose = -1;
            }
        }
        if (choose < 0) {
            return;
        }
        state = pickReturn;
        String text = color ? sgr(PICK_COLORS[choose][1]) : PICK_ITEMS[pickCat][choose];
        String err = pickEditor().insert(text);
        if (err != null) {
            error(err);
        } else {
            info(color ? "已插入色碼：" + PICK_COLORS[choose][0] + "（之後輸入的字會套用）" : "已插入 " + text);
        }
    }

    /** 快選表畫在第 21、22 列。 */
    private void renderPicker(String[] l) {
        if (state == State.PICK_COLOR) {
            StringBuilder sb = new StringBuilder(" 文字顏色：");
            for (int i = 0; i < PICK_COLORS.length; i++) {
                String key = i == PICK_COLORS.length - 1 ? "0" : String.valueOf(i + 1);
                String code = PICK_COLORS[i][1].isEmpty() ? "0;37" : PICK_COLORS[i][1];
                // 選中項不用反白：藍色 1;34;7 反白後是黑字配亮藍底（約 2.4:1），改用深藍底亮白字（#1789）
                sb.append(i == pickSel ? sgr(PICK_SELECTED) : sgr(code)).append(key).append('.')
                        .append(PICK_COLORS[i][0]).append(RESET).append(' ');
            }
            l[21] = sgr("1;37;45") + BbsText.pad(" ★ 文字上色　←→／數字選擇　Enter 插入　Esc 取消", COLS - 1) + RESET;
            l[22] = sb.toString();
            return;
        }
        StringBuilder tabs = new StringBuilder(" ★ 符號快選 ");
        for (int i = 0; i < PICK_CATEGORIES.length; i++) {
            tabs.append(i == pickCat ? "【" + PICK_CATEGORIES[i] + "】" : " " + PICK_CATEGORIES[i] + " ");
        }
        tabs.append(" ↑↓類別 ←→選擇 數字/Enter插入 Esc取消");
        l[21] = sgr("1;37;45") + BbsText.pad(tabs.toString(), COLS - 1) + RESET;
        String[] items = PICK_ITEMS[pickCat];
        int start = pickSel / PICK_PAGE * PICK_PAGE;
        StringBuilder sb = new StringBuilder();
        int w = 0;
        for (int i = start; i < Math.min(items.length, start + PICK_PAGE); i++) {
            String cell = ((i - start + 1) % 10) + "." + items[i];
            int cw = BbsText.width(cell) + 1;
            if (w + cw > COLS - 8) {
                break;
            }
            // 選中項原本 1;30;43 粗體黑字會被畫成灰字配暗黃底（約 1.06:1），改用深藍底亮白字（#1789）
            sb.append(i == pickSel ? sgr(PICK_SELECTED) : sgr("1;37")).append(cell).append(RESET).append(' ');
            w += cw;
        }
        int pages = (items.length + PICK_PAGE - 1) / PICK_PAGE;
        if (pages > 1) {
            sb.append(sgr("36")).append(start / PICK_PAGE + 1).append('/').append(pages).append(RESET);
        }
        l[22] = " " + sb;
    }

    private void submitPost() {
        StringBuilder body = new StringBuilder(editor.text());
        if (editingId > 0) {
            if (accountBlocked()) {
                return;
            }
            try {
                Post p = store.editPost(board.name, editingId, nickname, draftTitle, body.toString(), admin);
                editor = newBodyEditor();
                editingId = 0;
                reloadPosts(p.id);
                if (composeReturn == State.READ) {
                    reading = p;
                    readTop = 0;
                    state = State.READ;
                } else {
                    state = State.POSTS;
                }
                info("已修改文章：" + p.title);
            } catch (BbsException e) {
                error(e.getMessage());
            }
            return;
        }
        if (accountBlocked()) {
            return;
        }
        BbsStore.Account me = admin || guest ? null : store.account(nickname);
        if (me != null && me.signature != null && !me.signature.isBlank()) {
            String b = BbsStore.normalizeBody(body.toString());
            body.setLength(0);
            body.append(b).append("\n\n--\n").append(me.signature);
        }
        try {
            Post p = store.addPost(board.name, nickname, draftTitle, body.toString(), rateKey(), admin);
            markRead(p);
            filterTitle = null;
            filterAuthor = null;
            editor = newBodyEditor();
            reloadPosts(p.id);
            state = State.POSTS;
            info("發文成功：" + p.title);
        } catch (BbsException e) {
            error(e.getMessage());
        }
    }


    /** 一般帳號在連線期間被停權或刪除時，擋下發文／推文並斷線。 */
    private boolean accountBlocked() {
        if (admin || guest) {
            return false;
        }
        BbsStore.Account acc = store.account(nickname);
        if (acc == null || acc.banned) {
            error(acc == null ? "此帳號已被站長刪除" : BANNED_HINT);
            return true;
        }
        return false;
    }

    // ---- 站長：推文與文章管理（#1771） ----

    /** 站長切換文章置底（#1776）：置底文章顯示 ★，固定排在列表最下面。 */
    private void togglePin(int id) {
        try {
            boolean pinned = store.togglePin(board.name, id);
            if (state == State.READ && reading != null && reading.id == id) {
                reading = store.post(board.name, id);
            }
            reloadPosts(id);
            info(pinned ? "已置底（★ 固定在列表最下面）" : "已取消置底");
        } catch (BbsException e) {
            error(e.getMessage());
        }
    }

    // ---- 個人設定（#1776） ----

    static BbsEditor newSigEditor() {
        return new BbsEditor(BbsStore.SIGNATURE_MAX_WIDTH, BbsStore.SIGNATURE_MAX_LINES, BbsStore.SIGNATURE_MAX_CHARS);
    }

    private void startProfile() {
        if (guest) {
            error(GUEST_READONLY_HINT);
            return;
        }
        if (accountBlocked()) {
            return;
        }
        BbsStore.Account acc = store.account(nickname);
        input.setLength(0);
        input.append(acc.nickname == null ? "" : acc.nickname);
        sigEditor = newSigEditor();
        sigEditor.load(acc.signature == null ? "" : acc.signature);
        state = State.PROFILE_NICK;
    }

    private void profileKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            enterBoards();
            info("已取消個人設定");
            return;
        }
        if (state == State.PROFILE_NICK) {
            if (k.kind == Kind.ENTER || k.kind == Kind.DOWN) {
                String nick = BbsText.clean(input.toString(), false).trim();
                String bad = checkNickname(nick);
                if (bad != null) {
                    error(bad);
                    return;
                }
                profileNick = nick;
                state = State.PROFILE_SIG;
                return;
            }
            lineEdit(k, NICK_MAX_WIDTH);
            return;
        }
        if (k.isCtrl('x')) {
            if (accountBlocked()) {
                return;
            }
            try {
                BbsStore.Account acc = store.updateProfile(nickname, profileNick, sigEditor.text());
                displayNick = acc.nickname;
                input.setLength(0);
                enterBoards();
                info("已更新個人設定：暱稱「" + acc.nickname + "」" + (acc.signature == null ? "，無簽名檔" : "，已設定簽名檔"));
            } catch (BbsException e) {
                error(e.getMessage());
            }
            return;
        }
        editorKey(sigEditor, k, State.PROFILE_SIG);
    }

    private int[] renderProfile(String[] l) {
        l[0] = header("【個人設定】", siteName());
        l[2] = sgr("1;37") + " 帳號代號：" + RESET + sgr("1;33") + nickname + RESET;
        String label = " 顯示暱稱：";
        int[] cursor = null;
        if (state == State.PROFILE_NICK) {
            l[4] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 14) + RESET
                    + sgr("37") + " (Enter 下一步，最多 6 個中文字)" + RESET;
            cursor = new int[] {4, BbsText.width(label) + BbsText.width(input.toString())};
        } else {
            l[4] = sgr("1;37") + label + RESET + sgr("1;33") + profileNick + RESET;
        }
        l[6] = sgr("1;37") + " 簽名檔（最多 " + BbsStore.SIGNATURE_MAX_LINES + " 行，發文／回文時自動附在文末 -- 之後）：" + RESET;
        StringBuilder sep = new StringBuilder(sgr("36"));
        for (int i = 0; i < COLS / 2 - 1; i++) {
            sep.append('─');
        }
        l[7] = sep.append(RESET).toString();
        for (int i = 0; i < sigEditor.lines.size(); i++) {
            l[8 + i] = editorLine(sigEditor.lines.get(i).toString());
        }
        l[8 + BbsStore.SIGNATURE_MAX_LINES] = sep.toString();
        if (state == State.PROFILE_SIG) {
            cursor = new int[] {8 + sigEditor.row, sigEditor.cursorColumn()};
            l[14] = sgr("36") + " ↑↓←→ 移動 Del 刪字 ^Y 刪行 ^E 符號 ^C 上色　清空即取消簽名檔" + RESET;
        }
        String m = messageLine();
        if (m != null) {
            l[22] = " " + m;
        }
        if (state == State.PICK_SYMBOL || state == State.PICK_COLOR) {
            renderPicker(l);
            cursor = null;
        }
        l[23] = statusBar(state == State.PROFILE_NICK ? " 個人設定　[Enter]下一步 [Esc]取消"
                : " 個人設定　[Ctrl+X]儲存 [Esc]取消");
        return cursor;
    }

    private void toggleLock(int id) {
        try {
            boolean locked = store.toggleLock(board.name, id);
            if (state == State.READ && reading != null && reading.id == id) {
                reading = store.post(board.name, id);
                if (reading == null) {
                    state = State.POSTS;
                    reloadPosts(-1);
                }
            } else {
                reloadPosts(id);
            }
            info(locked ? "已鎖定推文（一般使用者不能再推文）" : "已解除推文鎖定");
        } catch (BbsException e) {
            error(e.getMessage());
        }
    }

    private void pushSelectKey(Key k) {
        int n = reading.pushes.size();
        if (k.kind == Kind.ESC || k.kind == Kind.LEFT || k.isChar('q')) {
            state = State.READ;
            return;
        }
        if (n == 0) {
            state = State.READ;
            return;
        }
        if (k.kind == Kind.UP) {
            pushSel = Math.max(0, pushSel - 1);
        } else if (k.kind == Kind.DOWN) {
            pushSel = Math.min(n - 1, pushSel + 1);
        } else if (k.kind == Kind.HOME) {
            pushSel = 0;
        } else if (k.kind == Kind.END) {
            pushSel = n - 1;
        } else if (k.kind == Kind.ENTER || k.isChar('d')) {
            pushSelAt = reading.pushes.get(pushSel).at;
            state = State.CONFIRM_PUSH_DELETE;
        }
    }

    private void confirmPushDeleteKey(Key k) {
        state = State.READ;
        if (!k.isChar('y')) {
            clearMessage();
            return;
        }
        try {
            reading = store.deletePush(board.name, reading.id, pushSel, pushSelAt);
            info("已刪除推文");
        } catch (BbsException e) {
            Post fresh = store.post(board.name, reading.id);
            if (fresh != null) {
                reading = fresh;
            }
            error(e.getMessage());
        }
    }

    private void startMove(int id) {
        moveReturn = state == State.READ ? State.READ : State.POSTS;
        moveId = id;
        input.setLength(0);
        state = State.MOVE_TARGET;
    }

    /** 可以搬過去的看板（排除目前看板，含隱藏板）。 */
    private List<Board> moveTargets() {
        List<Board> out = new ArrayList<>();
        for (Board b : store.boards(true)) {
            if (!b.name.equalsIgnoreCase(board.name)) {
                out.add(b);
            }
        }
        return out;
    }

    private void moveTargetKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            state = moveReturn;
            return;
        }
        if (k.kind == Kind.UP || k.kind == Kind.DOWN) {
            List<Board> targets = moveTargets();
            if (targets.isEmpty()) {
                return;
            }
            int cur = -1;
            for (int i = 0; i < targets.size(); i++) {
                if (targets.get(i).name.equalsIgnoreCase(input.toString().trim())) {
                    cur = i;
                }
            }
            int n = targets.size();
            int next = cur < 0 ? (k.kind == Kind.DOWN ? 0 : n - 1) : (cur + (k.kind == Kind.DOWN ? 1 : n - 1)) % n;
            input.setLength(0);
            input.append(targets.get(next).name);
            return;
        }
        if (k.kind == Kind.ENTER) {
            String target = input.toString().trim();
            input.setLength(0);
            if (target.isEmpty()) {
                state = moveReturn;
                return;
            }
            try {
                Post moved = store.movePost(board.name, moveId, target);
                state = State.POSTS;
                reading = null;
                reloadPosts(-1);
                info("已搬移到 " + moved.board + " 看板（新編號 " + moved.id + "）");
            } catch (BbsException e) {
                state = moveReturn;
                error(e.getMessage());
            }
            return;
        }
        lineEdit(k, 12);
    }

    // ---- 站長：帳號名單（#1771） ----

    /** 帳號名單：待審核的排最前面，其餘維持註冊順序。 */
    private List<BbsStore.Account> sortedAccounts() {
        List<BbsStore.Account> all = store.accounts();
        List<BbsStore.Account> out = new ArrayList<>();
        for (BbsStore.Account a : all) {
            if (a.isPending()) {
                out.add(a);
            }
        }
        for (BbsStore.Account a : all) {
            if (!a.isPending()) {
                out.add(a);
            }
        }
        return out;
    }

    private void enterAccounts() {
        accountList = sortedAccounts();
        accountSel = clamp(accountSel, accountList.size());
        state = State.ACCOUNTS;
    }

    private void refreshAccounts() {
        String keep = accountSel < accountList.size() ? accountList.get(accountSel).canonicalId : null;
        accountList = sortedAccounts();
        accountSel = clamp(accountSel, accountList.size());
        for (int i = 0; keep != null && i < accountList.size(); i++) {
            if (accountList.get(i).canonicalId.equals(keep)) {
                accountSel = i;
            }
        }
    }

    private void accountsKey(Key k) {
        if (!admin) {
            enterBoards();
            return;
        }
        refreshAccounts();
        int n = accountList.size();
        if (k.kind == Kind.UP) {
            accountSel = Math.max(0, accountSel - 1);
        } else if (k.kind == Kind.DOWN) {
            accountSel = Math.max(0, Math.min(n - 1, accountSel + 1));
        } else if (k.kind == Kind.PGUP) {
            accountSel = Math.max(0, accountSel - LIST_ROWS);
        } else if (k.kind == Kind.PGDN) {
            accountSel = Math.max(0, Math.min(n - 1, accountSel + LIST_ROWS));
        } else if (k.kind == Kind.HOME) {
            accountSel = 0;
        } else if (k.kind == Kind.END) {
            accountSel = Math.max(0, n - 1);
        } else if (k.kind == Kind.LEFT || k.kind == Kind.ESC || k.isChar('q')) {
            enterBoards();
        } else if (k.isChar('b') && n > 0) {
            accountTarget = accountList.get(accountSel).id;
            state = State.CONFIRM_BAN;
        } else if (k.isChar('d') && n > 0) {
            accountTarget = accountList.get(accountSel).id;
            state = State.CONFIRM_ACCOUNT_DELETE;
        } else if (k.isChar('a') && n > 0) {
            approveSelected();
        } else if (k.isChar('r') && n > 0) {
            BbsStore.Account a = accountList.get(accountSel);
            if (!a.isPending()) {
                error("只有待審核的帳號可以拒絕");
                return;
            }
            accountTarget = a.id;
            state = State.CONFIRM_REJECT;
        }
    }

    /** 站長核准選中的待審核帳號（不需再確認，核准可隨時用 b 停權收回）。 */
    private void approveSelected() {
        BbsStore.Account a = accountList.get(accountSel);
        if (!a.isPending()) {
            error("此帳號不是待審核狀態");
            return;
        }
        try {
            store.approveAccount(a.id);
            info("已核准 " + a.id + "，對方現在可以登入");
        } catch (BbsException e) {
            error(e.getMessage());
        }
        refreshAccounts();
    }

    private void confirmAccountKey(Key k) {
        State was = state;
        String id = accountTarget;
        accountTarget = null;
        state = State.ACCOUNTS;
        if (!admin || !k.isChar('y') || id == null) {
            clearMessage();
            return;
        }
        try {
            if (was == State.CONFIRM_BAN) {
                BbsStore.Account a = store.account(id);
                if (a == null) {
                    throw new BbsException("帳號不存在");
                }
                boolean ban = !a.banned;
                store.setBanned(id, ban);
                int kicked = ban && registry != null
                        ? registry.kickAccount(id, "此帳號已被站長停權，連線已中斷；如有疑問請洽站長") : 0;
                info(ban ? "已停權 " + a.id + (kicked > 0 ? "（已讓 " + kicked + " 條連線下線）" : "") : "已解除 " + a.id + " 的停權");
            } else if (was == State.CONFIRM_REJECT) {
                store.rejectAccount(id);
                info("已拒絕並移除待審核帳號 " + id);
            } else {
                store.deleteAccount(id);
                int kicked = registry != null ? registry.kickAccount(id, "此帳號已被站長刪除，連線已中斷") : 0;
                info("已刪除帳號 " + id + (kicked > 0 ? "（已讓 " + kicked + " 條連線下線）" : ""));
            }
        } catch (BbsException e) {
            error(e.getMessage());
        }
        refreshAccounts();
    }

    // ---- 線上名單（#1771） ----

    private void enterOnline() {
        onlineList = registry == null ? new ArrayList<>(List.of(this)) : registry.list();
        onlineSel = clamp(onlineSel, onlineList.size());
        state = State.ONLINE;
    }

    private void refreshOnline() {
        BbsSession keep = onlineSel < onlineList.size() ? onlineList.get(onlineSel) : null;
        onlineList = registry == null ? new ArrayList<>(List.of(this)) : registry.list();
        onlineSel = clamp(onlineSel, onlineList.size());
        int idx = keep == null ? -1 : onlineList.indexOf(keep);
        if (idx >= 0) {
            onlineSel = idx;
        }
    }

    private void onlineKey(Key k) {
        refreshOnline();
        int n = onlineList.size();
        if (k.kind == Kind.UP) {
            onlineSel = Math.max(0, onlineSel - 1);
        } else if (k.kind == Kind.DOWN) {
            onlineSel = Math.max(0, Math.min(n - 1, onlineSel + 1));
        } else if (k.kind == Kind.PGUP) {
            onlineSel = Math.max(0, onlineSel - LIST_ROWS);
        } else if (k.kind == Kind.PGDN) {
            onlineSel = Math.max(0, Math.min(n - 1, onlineSel + LIST_ROWS));
        } else if (k.kind == Kind.LEFT || k.kind == Kind.ESC || k.isChar('q')) {
            enterBoards();
        } else if (admin && k.isChar('k') && n > 0) {
            BbsSession target = onlineList.get(onlineSel);
            if (target == this) {
                error("不能把自己踢下線");
                return;
            }
            kickTarget = target;
            state = State.CONFIRM_KICK;
        }
    }

    private void confirmKickKey(Key k) {
        BbsSession target = kickTarget;
        kickTarget = null;
        state = State.ONLINE;
        if (!admin || !k.isChar('y') || target == null || target == this) {
            clearMessage();
            refreshOnline();
            return;
        }
        String who = target.presenceId() == null ? "（登入中）" : target.presenceId();
        target.kick("您已被站長請出 " + siteName() + "，如有疑問請洽站長。");
        refreshOnline();
        info("已將 " + who + " 踢下線");
    }

    // ---- 站長：進站設定（#1771） ----

    private void siteFormKey(Key k) {
        if (k.kind == Kind.ESC) {
            input.setLength(0);
            state = State.BOARDS;
            return;
        }
        if (k.kind != Kind.ENTER) {
            lineEdit(k, state == State.SITE_NAME ? BbsStore.SITE_NAME_MAX_WIDTH : BbsStore.ANNOUNCEMENT_MAX_WIDTH);
            return;
        }
        String v = BbsText.clean(input.toString(), false).trim();
        input.setLength(0);
        if (!admin) {
            enterBoards();
            return;
        }
        if (state == State.SITE_NAME) {
            if (v.isEmpty()) {
                error("站名不可空白");
                state = State.BOARDS;
                return;
            }
            siteNameDraft = v;
            input.append(store.announcement());
            state = State.SITE_ANNOUNCE;
            return;
        }
        try {
            store.setSite(siteNameDraft, v);
            info("已更新進站設定：站名「" + store.siteName() + "」");
        } catch (BbsException e) {
            error(e.getMessage());
        }
        enterBoards();
    }

    // ---- 共用 ----

    /** 頻率限制的單位：來源 IP＋暱稱（反向代理後看不到真實 IP 時，至少不會整站共用一個額度）。 */
    private String rateKey() {
        return source + "|" + nickname;
    }

    private void lineEdit(Key k, int maxWidth) {
        if (k.kind == Kind.BACKSPACE) {
            if (input.length() > 0) {
                int cp = input.codePointBefore(input.length());
                input.setLength(input.length() - Character.charCount(cp));
            }
        } else if (k.kind == Kind.CHAR && BbsText.allowed(k.cp)) {
            if (BbsText.width(input.toString()) + BbsText.width(k.cp) <= maxWidth) {
                input.appendCodePoint(k.cp);
            }
        }
    }

    private BbsEditor profileEditor() {
        return sigEditor;
    }

    private void info(String m) {
        message = m;
        messageError = false;
    }

    private void error(String m) {
        message = m;
        messageError = true;
    }

    private void clearMessage() {
        message = "";
        messageError = false;
    }

    private static int clamp(int v, int n) {
        return n <= 0 ? 0 : Math.max(0, Math.min(n - 1, v));
    }

    // ---- 畫面 ----

    static String sgr(String codes) {
        return "\u001b[" + codes + "m";
    }

    static final String RESET = "\u001b[m";

    void render() {
        String[] lines = new String[ROWS];
        int[] cursor = null;
        switch (state) {
            case NICK:
            case REG_ID:
            case REG_NICK:
            case REG_PASSWORD:
            case REG_PASSWORD2:
            case REG_CONFIRM:
            case LOGIN_PASSWORD:
            case PASSWORD:
                cursor = renderWelcome(lines);
                break;
            case BOARDS:
            case CONFIRM_LEAVE:
            case CONFIRM_BOARD_DELETE:
            case BOARD_NAME:
            case BOARD_TITLE:
            case BOARD_DESC:
            case SITE_NAME:
            case SITE_ANNOUNCE:
                cursor = renderBoards(lines);
                break;
            case PROFILE_NICK:
            case PROFILE_SIG:
                cursor = renderProfile(lines);
                break;
            case POSTS:
            case CONFIRM_DELETE:
            case SEARCH_TITLE:
            case SEARCH_AUTHOR:
                cursor = renderPosts(lines);
                break;
            case READ:
            case PUSH_SELECT:
            case CONFIRM_PUSH_DELETE:
                cursor = renderRead(lines);
                break;
            case MOVE_TARGET:
                cursor = moveReturn == State.READ ? renderRead(lines) : renderPosts(lines);
                break;
            case ACCOUNTS:
            case CONFIRM_BAN:
            case CONFIRM_ACCOUNT_DELETE:
            case CONFIRM_REJECT:
                cursor = renderAccounts(lines);
                break;
            case ONLINE:
            case CONFIRM_KICK:
                cursor = renderOnline(lines);
                break;
            case PUSH_TYPE:
            case PUSH_TEXT:
                cursor = pushReturn == State.READ ? renderRead(lines) : renderPosts(lines);
                break;
            case TITLE:
            case BODY:
                cursor = renderCompose(lines);
                break;
            case PICK_SYMBOL:
            case PICK_COLOR:
                cursor = pickReturn == State.BODY ? renderCompose(lines) : renderProfile(lines);
                break;
            default:
                return;
        }
        updatePlace();
        StringBuilder sb = new StringBuilder(4096);
        sb.append("\u001b[?25l").append(RESET).append("\u001b[H\u001b[2J");
        for (int r = 0; r < ROWS; r++) {
            if (lines[r] != null && !lines[r].isEmpty()) {
                sb.append("\u001b[").append(r + 1).append(";1H").append(lines[r]).append(RESET);
            }
        }
        if (cursor != null) {
            sb.append("\u001b[").append(cursor[0] + 1).append(';').append(cursor[1] + 1).append('H');
            sb.append("\u001b[?25h");
        } else {
            sb.append("\u001b[").append(ROWS).append(';').append(COLS).append('H');
        }
        sink.send(sb.toString());
    }

    /** 給線上名單看的目前動態（#1771）。 */
    private void updatePlace() {
        String b = board == null ? "" : board.name;
        boolean scoped = board != null && boardScoped();
        switch (state) {
            case NICK:
            case REG_ID:
            case REG_NICK:
            case REG_PASSWORD:
            case REG_PASSWORD2:
            case REG_CONFIRM:
            case LOGIN_PASSWORD:
            case PASSWORD:
                place = "登入中";
                break;
            case POSTS:
            case CONFIRM_DELETE:
            case SEARCH_TITLE:
            case SEARCH_AUTHOR:
            case MOVE_TARGET:
                place = b + " 看板";
                break;
            case READ:
            case PUSH_TYPE:
            case PUSH_TEXT:
            case PUSH_SELECT:
            case CONFIRM_PUSH_DELETE:
                place = "閱讀 " + b;
                break;
            case TITLE:
            case BODY:
            case PICK_SYMBOL:
            case PICK_COLOR:
                place = "發文 " + b;
                break;
            case ACCOUNTS:
            case CONFIRM_BAN:
            case CONFIRM_ACCOUNT_DELETE:
            case CONFIRM_REJECT:
                place = "帳號名單";
                break;
            case ONLINE:
            case CONFIRM_KICK:
                place = "線上名單";
                break;
            default:
                place = "看板列表";
                break;
        }
        placeHidden = scoped && board.hidden;
    }

    private String statusBar(String left) {
        String time = MDHM.format(Instant.ofEpochMilli(clock.getAsLong()));
        String who = nickname == null ? "訪客" : nickname;
        String right = " 線上 " + online.getAsInt() + " 人 │ " + who + " │ " + time + " ";
        int leftWidth = COLS - 1 - BbsText.width(right);
        return sgr("0;37;44") + BbsText.pad(left, leftWidth) + sgr("0;30;46") + right + RESET;
    }

    private String messageLine() {
        if (message.isEmpty()) {
            return null;
        }
        return (messageError ? sgr("1;31") + "✖ " : sgr("1;32") + "◆ ") + BbsText.truncate(message, 74) + RESET;
    }

    private int[] renderWelcome(String[] l) {
        String[] colors = {"1;36", "1;36", "1;35", "1;35", "1;34"};
        for (int i = 0; i < LOGO.length; i++) {
            l[1 + i] = "        " + sgr(colors[i]) + LOGO[i] + RESET;
        }
        l[7] = "                    " + sgr("1;33") + "★ 歡迎光臨 " + siteName() + " ★" + RESET;
        String ann = store.announcement();
        if (!ann.isEmpty()) {
            l[8] = "   " + sgr("1;35") + "【公告】" + RESET + sgr("1;37") + BbsText.truncate(ann, 66) + RESET;
        }
        l[9] = "   " + sgr("37") + "目前線上 " + sgr("1;32") + online.getAsInt() + sgr("0;37") + " 人　看板 "
                + sgr("1;33") + store.boards(false).size() + sgr("0;37") + " 個　文章 " + sgr("1;33")
                + store.totalPosts(false)
                + sgr("0;37") + " 篇" + RESET;
        l[11] = "   " + sgr("36") + "◆ " + RESET + "輸入代號再輸入密碼登入；首次請輸入 " + sgr("1;37") + NEW_LOGIN + RESET
                + " 註冊（需站長核准），或以 " + sgr("1;37") + GUEST_LOGIN + RESET + " 參觀";
        l[12] = "   " + sgr("36") + "◆ " + RESET + "操作：↑↓ 選擇　Enter/→ 進入　←/q 返回　Ctrl+P 發文　X 推文";
        l[13] = "   " + sgr("36") + "◆ " + RESET + "站長請輸入 " + sgr("1;37") + ADMIN_LOGIN + RESET + " 再輸入管理密碼";
        int[] cursor;
        if (state == State.PASSWORD) {
            l[14] = sgr("1;37;41") + BbsText.pad("   ★ 站長密碼驗證（Esc 返回暱稱輸入）★", 56) + RESET;
            String label = "   站長密碼：";
            StringBuilder stars = new StringBuilder();
            for (int i = 0; i < Math.min(input.length(), 20); i++) {
                stars.append('*');
            }
            l[16] = sgr("1;33") + label + RESET + sgr("1;37;41") + BbsText.pad(stars.toString(), 22) + RESET;
            cursor = new int[] {16, BbsText.width(label) + stars.length()};
        } else if (state == State.LOGIN_PASSWORD) {
            l[14] = sgr("1;37;44") + BbsText.pad("   ★ 帳號登入（Esc 返回代號輸入）★", 56) + RESET;
            l[15] = sgr("1;37") + "   帳號代號：" + RESET + sgr("1;33") + loginId + RESET;
            String label = "   密碼：";
            l[16] = sgr("1;33") + label + RESET + sgr("1;37;44") + BbsText.pad(stars(), 22) + RESET;
            cursor = new int[] {16, BbsText.width(label) + stars().length()};
        } else if (state == State.REG_PASSWORD || state == State.REG_PASSWORD2) {
            l[14] = sgr("1;37;42") + BbsText.pad("   ★ 註冊新帳號（Esc 取消）★", 56) + RESET;
            l[15] = sgr("1;37") + "   帳號代號：" + RESET + sgr("1;33") + regId + RESET
                    + "   " + sgr("1;37") + "暱稱：" + RESET + sgr("1;33") + regNick + RESET;
            String label = state == State.REG_PASSWORD ? "   設定密碼：" : "   確認密碼：";
            l[16] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(stars(), 22) + RESET;
            l[17] = "   " + sgr("36") + (state == State.REG_PASSWORD
                    ? "至少 " + BbsStore.PASSWORD_MIN + " 個字元（最多 " + BbsStore.PASSWORD_MAX + "），輸入時只顯示 *"
                    : "請再輸入一次相同的密碼") + RESET;
            cursor = new int[] {16, BbsText.width(label) + stars().length()};
        } else if (state == State.REG_ID) {
            l[14] = sgr("1;37;42") + BbsText.pad("   ★ 註冊新帳號（Esc 取消）★", 56) + RESET;
            String label = "   帳號代號：";
            l[16] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 14) + RESET;
            l[17] = "   " + sgr("36") + "2–12 字元，英文字母開頭，可含英文字母、數字與 _" + RESET;
            cursor = new int[] {16, BbsText.width(label) + BbsText.width(input.toString())};
        } else if (state == State.REG_NICK) {
            l[14] = sgr("1;37;42") + BbsText.pad("   ★ 註冊新帳號（Esc 取消）★", 56) + RESET;
            l[15] = sgr("1;37") + "   帳號代號：" + RESET + sgr("1;33") + regId + RESET;
            String label = "   暱稱：";
            l[16] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 14) + RESET;
            l[17] = "   " + sgr("36") + "可留空（預設同帳號代號），最多 12 格（6 個中文字）" + RESET;
            cursor = new int[] {16, BbsText.width(label) + BbsText.width(input.toString())};
        } else if (state == State.REG_CONFIRM) {
            l[14] = sgr("1;37;42") + BbsText.pad("   ★ 註冊新帳號（Esc 取消）★", 56) + RESET;
            l[15] = sgr("1;37") + "   帳號代號：" + RESET + sgr("1;33") + regId + RESET;
            l[16] = sgr("1;37") + "   暱稱：" + RESET + sgr("1;33") + regNick + RESET
                    + "   " + sgr("1;37") + "密碼：" + RESET + sgr("1;33") + "已設定" + RESET;
            l[17] = "   " + sgr("36") + "註冊後帳號為「審核中」，要等管理員核准才能登入" + RESET;
            String label = "   確認建立帳號？[Y/n] ";
            l[18] = sgr("1;37") + label + RESET;
            cursor = new int[] {18, BbsText.width(label)};
        } else {
            String label = "   請輸入代號，或以 guest 參觀，或以 new 註冊：";
            l[16] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 14) + RESET;
            cursor = new int[] {16, BbsText.width(label) + BbsText.width(input.toString())};
        }
        String m = messageLine();
        if (m != null) {
            l[state == State.REG_CONFIRM ? 20 : 18] = "   " + m;
        }
        String bar;
        if (state == State.LOGIN_PASSWORD) {
            bar = " 【帳號登入】 Enter 送出　Esc 返回代號輸入";
        } else if (state == State.REG_PASSWORD || state == State.REG_PASSWORD2) {
            bar = " 【註冊新帳號】 Enter 下一步　Esc 取消";
        } else if (state == State.PASSWORD) {
            bar = " 【站長密碼驗證】 Enter 送出　Esc 返回暱稱輸入";
        } else if (state == State.REG_ID || state == State.REG_NICK) {
            bar = " 【註冊新帳號】 Enter 下一步　Esc 取消";
        } else if (state == State.REG_CONFIRM) {
            bar = " 【註冊新帳號】 Enter/Y 確認　N/Esc 取消";
        } else {
            bar = " 【" + siteName() + "】 歡迎光臨";
        }
        l[23] = statusBar(bar);
        return cursor;
    }

    /** 目前輸入的密碼以星號顯示（最多 22 個）。 */
    private String stars() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(input.length(), 22); i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    private String header(String left, String center) {
        int w = BbsText.width(left);
        int cw = BbsText.width(center);
        int pos = Math.max(w + 1, (COLS - cw) / 2);
        StringBuilder sb = new StringBuilder();
        sb.append(sgr("1;37;44")).append(left);
        for (int i = w; i < pos; i++) {
            sb.append(' ');
        }
        sb.append(sgr("1;33;44")).append(center);
        int used = pos + cw;
        String right = "線上 " + online.getAsInt() + " 人 ";
        sb.append(sgr("1;37;44"));
        for (int i = used; i < COLS - BbsText.width(right); i++) {
            sb.append(' ');
        }
        sb.append(right).append(RESET);
        return sb.toString();
    }

    private int[] renderBoards(String[] l) {
        l[0] = header("【看板列表】", siteName());
        l[1] = admin
                ? " " + sgr("1;33") + "站長：(a)新增 (e)編輯 (d)刪除 (u/j)排序 (o)唯讀 (h)隱藏 (l)帳號 (s)進站" + RESET
                : " [←]離站 [→]進入 [↑↓]選擇 [w]線上名單 [u]個人設定（暱稱／簽名檔）";
        l[2] = sgr("30;47") + BbsText.pad("   編號  看 板          類別      中 文 敘 述                         文章", COLS)
                + RESET;
        int top = Math.max(0, boardSel - LIST_ROWS + 1);
        for (int i = 0; i < LIST_ROWS && top + i < boardList.size(); i++) {
            int idx = top + i;
            Board b = boardList.get(idx);
            boolean sel = idx == boardSel;
            StringBuilder sb = new StringBuilder();
            sb.append(sel ? sgr("1;33") + "  >" + RESET : "   ");
            sb.append(BbsText.padLeft(String.valueOf(idx + 1), 4)).append(' ');
            sb.append(boardUnread(b) ? sgr("1;33") + "+" + RESET : " ");
            sb.append(sel ? sgr("1;37") : sgr("37")).append(BbsText.pad(b.name, 14)).append(RESET);
            sb.append(sgr("32")).append(BbsText.pad(b.title, 10)).append(RESET);
            String tags = (b.readonly ? "[唯讀]" : "") + (b.hidden ? "[隱藏]" : "");
            String desc = b.description == null ? "" : b.description;
            if (!tags.isEmpty()) {
                sb.append(sgr("1;31")).append(tags).append(RESET);
            }
            sb.append(sgr("36")).append(BbsText.pad(desc, 36 - BbsText.width(tags))).append(RESET);
            sb.append(sgr("33")).append(BbsText.padLeft(String.valueOf(store.postCount(b.name)), 5)).append(RESET);
            l[LIST_TOP + i] = sb.toString();
        }
        int[] cursor = null;
        if (state == State.CONFIRM_LEAVE) {
            l[22] = sgr("1;33") + " 確定要離開 " + siteName() + " 嗎？(y/N) " + RESET;
            cursor = new int[] {22, BbsText.width(" 確定要離開 " + siteName() + " 嗎？(y/N) ")};
        } else if (state == State.SITE_NAME || state == State.SITE_ANNOUNCE) {
            String label = state == State.SITE_NAME ? " 站名（最多 10 個中文字）：" : " 進站公告（可留空）：";
            l[21] = sgr("1;37;45") + BbsText.pad(" ★ 進站設定（站長）　Enter 下一步／儲存　Esc 取消", COLS - 1) + RESET;
            l[22] = sgr("1;37") + label + RESET + sgr("1;37;44") + input + RESET;
            cursor = new int[] {22, BbsText.width(label) + BbsText.width(input.toString())};
        } else if (state == State.CONFIRM_BOARD_DELETE) {
            String q = " 確定刪除看板 " + boardToDelete + "（含全部 " + store.postCount(boardToDelete)
                    + " 篇文章）？按 y 確認，其他鍵取消 ";
            l[22] = sgr("1;31") + BbsText.truncate(q, 78) + RESET;
            cursor = new int[] {22, Math.min(78, BbsText.width(q))};
        } else if (state == State.BOARD_NAME || state == State.BOARD_TITLE || state == State.BOARD_DESC) {
            String label = state == State.BOARD_NAME ? " 新看板英文板名（2～12 字）："
                    : state == State.BOARD_TITLE ? (editingBoard ? " 看板 " + newBoardName + " 類別：" : " 類別（中文，最多 6 字）：")
                    : " 中文敘述：";
            l[22] = sgr("1;37") + label + RESET + sgr("1;37;44") + input + RESET + "  " + sgr("37") + "(Esc 取消)" + RESET;
            cursor = new int[] {22, BbsText.width(label) + BbsText.width(input.toString())};
        } else {
            String m = messageLine();
            if (m != null) {
                l[22] = " " + m;
            } else if (admin && store.pendingCount() > 0) {
                l[22] = " " + sgr("1;33") + "◆ 有 " + store.pendingCount() + " 個帳號待審核，按 l 進入帳號名單核准或拒絕" + RESET;
            }
        }
        l[23] = statusBar(admin ? " [←]離站 [→]進入 [w]線上名單" : " 選擇看板");
        return cursor;
    }

    /**
     * 推文淨數（#1775）：1～9 亮綠、10～99 亮紅、100 以上亮紅「爆」；
     * 負數暗灰（-1～-9 顯示 -N、-10 以下 X1～X9、-100 以下 XX）；0 留白。固定 2 格。
     */
    static String badge(int score) {
        if (score >= 100) {
            return sgr("1;31") + "爆" + RESET;
        }
        if (score >= 10) {
            return sgr("1;31") + score + RESET;
        }
        if (score > 0) {
            return sgr("1;32") + " " + score + RESET;
        }
        if (score <= -100) {
            return sgr("1;30") + "XX" + RESET;
        }
        if (score <= -10) {
            return sgr("1;30") + "X" + (-score / 10) + RESET;
        }
        if (score < 0) {
            return sgr("1;30") + score + RESET;
        }
        return "  ";
    }

    private int[] renderPosts(String[] l) {
        l[0] = header("【板主：站長】", board.name + " 看板 《" + board.title + "》");
        if (admin) {
            l[1] = " [^P]發 [y]回 [E]改 [X]推 " + sgr("1;33") + "站長：(d)刪文 (t)置底 (l)鎖推 (m)搬移" + RESET
                    + (board.readonly ? sgr("1;31") + " [唯讀]" + RESET : "")
                    + (board.hidden ? sgr("1;31") + " [隱藏]" + RESET : "");
        } else {
            l[1] = " [←]離開 [^P]發文 [y]回文 [E]修改 [X]推文 [[ ]]同串"
                    + (board.readonly ? "  " + sgr("1;31") + "[唯讀] 只有站長可以發文" + RESET : "");
        }
        l[2] = sgr("30;47") + BbsText.pad("   編號  推 日 期 作  者        文  章  標  題", COLS) + RESET;
        int n = postList.size();
        int top = n <= LIST_ROWS ? 0 : Math.max(0, Math.min(n - LIST_ROWS, postSel - LIST_ROWS / 2));
        if (n == 0) {
            l[5] = "        " + sgr("1;33") + "本看板目前還沒有文章，按 Ctrl+P 發表第一篇吧！" + RESET;
        }
        for (int i = 0; i < LIST_ROWS && top + i < n; i++) {
            int idx = top + i;
            Post p = postList.get(idx);
            boolean sel = idx == postSel;
            StringBuilder sb = new StringBuilder();
            sb.append(sel ? sgr("1;33") + "  >" + RESET : "   ");
            sb.append(p.pinned ? sgr("1;33") + "  ★" + RESET : BbsText.padLeft(String.valueOf(p.id), 5).substring(1));
            sb.append(isUnread(p) ? sgr("1;33") + "+" + RESET : " ").append(badge(p.score())).append(' ');
            sb.append(MD.format(Instant.ofEpochMilli(p.createdAt))).append(' ');
            sb.append(BbsText.pad(p.author, 13));
            String title = p.title;
            String lock = p.locked ? "[鎖定]" : "";
            boolean re = title.startsWith("Re: ");
            sb.append(re ? "R: " : "□ ");
            if (p.locked) {
                sb.append(sgr("1;31")).append(lock).append(RESET);
            }
            sb.append(sel ? sgr("1;37") : "").append(BbsText.truncate(re ? title.substring(4) : title, 46 - BbsText.width(lock)));
            sb.append(RESET);
            l[LIST_TOP + i] = sb.toString();
        }
        // 列表用「>」標示目前項目，不顯示游標（只有輸入時才顯示）
        int[] cursor = null;
        if (state == State.SEARCH_TITLE || state == State.SEARCH_AUTHOR) {
            String label = state == State.SEARCH_TITLE ? " 搜尋標題關鍵字（Esc 取消）：" : " 搜尋作者代號（Esc 取消）：";
            l[22] = sgr("1;33") + label + RESET + sgr("1;37;44")
                    + BbsText.pad(input.toString(), state == State.SEARCH_TITLE ? 20 : NICK_MAX_WIDTH) + RESET;
            cursor = new int[] {22, BbsText.width(label) + BbsText.width(input.toString())};
        } else if (state == State.CONFIRM_DELETE) {
            String q = " 確定要刪除這篇文章嗎？(y/N) ";
            l[22] = sgr("1;31") + q + RESET;
            cursor = new int[] {22, BbsText.width(q)};
        } else if (state == State.MOVE_TARGET) {
            cursor = renderMovePrompt(l, 22);
            l[23] = statusBar(" 搬移文章　↑↓ 選看板　Enter 確定　Esc 取消");
            return cursor;
        } else if (state == State.PUSH_TYPE || state == State.PUSH_TEXT) {
            cursor = renderPushPrompt(l);
            l[23] = statusBar(" 推文中");
            return cursor;
        } else {
            String m = messageLine();
            if (m != null) {
                l[22] = " " + m;
            }
        }
        String filter = filterTitle != null ? "標題含「" + filterTitle + "」" : "";
        if (filterAuthor != null) {
            filter += (filter.isEmpty() ? "" : "、") + "作者 " + filterAuthor;
        }
        l[23] = statusBar(filter.isEmpty() ? " 共 " + n + " 篇 [/]搜標題 [a]搜作者 [+]未讀"
                : " 篩選：" + BbsText.truncate(filter, 24) + " " + n + " 篇 [Esc]清除");
        return cursor;
    }

    private List<String> readLines() {
        List<String> out = new ArrayList<>();
        for (String line : BbsText.wrapAnsi(reading.body, COLS - 1)) {
            if (isQuote(BbsText.stripAnsi(line))) {
                out.add(sgr("36") + BbsText.stripAnsi(line) + RESET);
            } else {
                out.add(line);
            }
        }
        if (!java.util.Arrays.asList(BbsText.stripAnsi(reading.body).split("\n", -1)).contains("--")) {
            out.add("");
            out.add("--");
        }
        out.add(sgr("32") + "※ 發信站: " + siteName() + "，文章網址：bbs://" + reading.board + "/" + reading.id + RESET);
        if (reading.editedAt > 0) {
            out.add(sgr("32") + "※ 編輯: " + (reading.editedBy == null ? "" : reading.editedBy) + " ("
                    + MDHM.format(Instant.ofEpochMilli(reading.editedAt)) + ")" + RESET);
        }
        if (reading.locked) {
            out.add(sgr("1;31") + "※ [鎖定] 本文已被站長鎖定，不開放推文" + RESET);
        }
        for (Push p : reading.pushes) {
            out.add(pushLine(p));
        }
        return out;
    }

    static String pushLine(Push p) {
        String color = BbsStore.PUSH_UP.equals(p.type) ? "1;32" : BbsStore.PUSH_DOWN.equals(p.type) ? "1;31" : "1;30";
        String date = MDHM.format(Instant.ofEpochMilli(p.at));
        int avail = COLS - 1 - BbsText.width(date) - 1;
        String head = p.type + " ";
        String author = p.author;
        int textWidth = avail - BbsText.width(head) - BbsText.width(author) - 2;
        String text = BbsText.truncate(p.text, Math.max(0, textWidth));
        int pad = avail - BbsText.width(head) - BbsText.width(author) - 2 - BbsText.width(text);
        StringBuilder sb = new StringBuilder();
        sb.append(sgr(color)).append(head).append(sgr("0;33")).append(author).append(RESET)
                .append(sgr("33")).append(": ").append(text).append(RESET);
        for (int i = 0; i < pad; i++) {
            sb.append(' ');
        }
        sb.append(' ').append(sgr("37")).append(date).append(RESET);
        return sb.toString();
    }

    private int[] renderRead(String[] l) {
        String label = sgr("0;34;47");
        String value = sgr("0;37;44");
        String boardTag = " 看板 ";
        String boardName = " " + reading.board + " ";
        int restWidth = COLS - 6 - BbsText.width(boardTag) - BbsText.width(boardName);
        l[0] = label + " 作者 " + value + BbsText.pad(" " + reading.author, restWidth) + label + boardTag + value
                + boardName + RESET;
        String lockTag = reading.locked ? " [鎖定]" : "";
        l[1] = label + " 標題 " + value + BbsText.pad(" " + BbsText.truncate(reading.title, COLS - 8 - BbsText.width(lockTag)),
                COLS - 6 - BbsText.width(lockTag)) + (reading.locked ? sgr("1;31;44") + lockTag : "") + RESET;
        l[2] = label + " 時間 " + value + BbsText.pad(" " + FULL.format(Instant.ofEpochMilli(reading.createdAt)),
                COLS - 6) + RESET;
        StringBuilder sep = new StringBuilder(sgr("36"));
        for (int i = 0; i < COLS / 2 - 1; i++) {
            sep.append('─');
        }
        l[3] = sep.append(RESET).toString();
        List<String> lines = readLines();
        int maxTop = Math.max(0, lines.size() - READ_ROWS);
        boolean selecting = state == State.PUSH_SELECT || state == State.CONFIRM_PUSH_DELETE;
        int selLine = -1;
        if (selecting && !reading.pushes.isEmpty()) {
            pushSel = clamp(pushSel, reading.pushes.size());
            selLine = lines.size() - reading.pushes.size() + pushSel;
            if (selLine < readTop) {
                readTop = selLine;
            } else if (selLine >= readTop + READ_ROWS) {
                readTop = selLine - READ_ROWS + 1;
            }
        }
        readTop = Math.max(0, Math.min(readTop, maxTop));
        for (int i = 0; i < READ_ROWS && readTop + i < lines.size(); i++) {
            String line = lines.get(readTop + i);
            if (readTop + i == selLine) {
                line = sgr("1;37;45") + BbsText.pad(stripAnsi(line), COLS - 1) + RESET;
            }
            l[READ_TOP + i] = line;
        }
        if (state == State.PUSH_TYPE || state == State.PUSH_TEXT) {
            return renderPushPrompt(l);
        }
        if (state == State.PUSH_SELECT) {
            l[23] = sgr("1;37;45") + BbsText.pad(" 【刪除推文】第 " + (pushSel + 1) + "/" + reading.pushes.size()
                    + " 則　↑↓ 選擇　Enter 刪除　Esc 取消", COLS - 1) + RESET;
            return null;
        }
        if (state == State.CONFIRM_PUSH_DELETE) {
            String q = " 確定刪除第 " + (pushSel + 1) + " 則推文？(y/N) ";
            l[23] = sgr("1;31") + q + RESET;
            return new int[] {23, BbsText.width(q)};
        }
        if (state == State.MOVE_TARGET) {
            return renderMovePrompt(l, 23);
        }
        String m = messageLine();
        int pages = Math.max(1, (lines.size() + READ_ROWS - 1) / READ_ROWS);
        int page = Math.min(pages, readTop / READ_ROWS + 1 + (readTop % READ_ROWS > 0 ? 1 : 0));
        int pct = lines.size() <= READ_ROWS ? 100 : Math.min(100, (readTop + READ_ROWS) * 100 / lines.size());
        if (m != null) {
            l[23] = " " + m;
        } else {
            String left = " 瀏覽 第 " + page + "/" + pages + " 頁 (" + pct + "%) ";
            String help = admin ?  " [y]回 [E]改 站長：(p)刪推文 (l)鎖推 (m)搬移 (t)置底"
                    : " [X]推文 [y]回文 [E]修改 [[ ]]同串 [^P]發文 [←]返回";
            l[23] = sgr("0;37;44") + left + sgr("0;34;47")
                    + BbsText.pad(help, COLS - 1 - BbsText.width(left)) + RESET;
        }
        return null;
    }

    static boolean isQuote(String plain) {
        return plain.startsWith("> ") || plain.startsWith(": ") || plain.startsWith("※ 引述");
    }

    /** 編輯器的一列：引言整列青色，其他照色碼顯示。 */
    static String editorLine(String line) {
        String plain = BbsText.stripAnsi(line);
        return isQuote(plain) ? sgr("36") + plain + RESET : line + RESET;
    }

    static String stripAnsi(String s) {
        return BbsText.stripAnsi(s);
    }

    private int[] renderMovePrompt(String[] l, int row) {
        String label = " 搬移到看板（↑↓ 選擇，Esc 取消）：";
        l[row] = sgr("1;33") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 12) + RESET;
        return new int[] {row, BbsText.width(label) + BbsText.width(input.toString())};
    }

    private int[] renderAccounts(String[] l) {
        l[0] = header("【帳號名單】", siteName());
        l[1] = " [←]返回 [↑↓]選擇  " + sgr("1;33") + "站長：(a)核准 (r)拒絕待審 (b)停權／解封 (d)刪除" + RESET;
        l[2] = sgr("30;47") + BbsText.pad("   編號  帳 號         暱 稱         註冊日      最後上站     發文  狀態", COLS)
                + RESET;
        java.util.Map<String, Integer> counts = store.postCountsByAuthor();
        int n = accountList.size();
        int top = Math.max(0, accountSel - LIST_ROWS + 1);
        if (n == 0) {
            l[5] = "        " + sgr("1;33") + "目前還沒有註冊帳號" + RESET;
        }
        for (int i = 0; i < LIST_ROWS && top + i < n; i++) {
            int idx = top + i;
            BbsStore.Account a = accountList.get(idx);
            boolean sel = idx == accountSel;
            StringBuilder sb = new StringBuilder();
            sb.append(sel ? sgr("1;33") + "  >" + RESET : "   ");
            sb.append(BbsText.padLeft(String.valueOf(idx + 1), 4)).append("  ");
            sb.append(sel ? sgr("1;37") : sgr("37")).append(BbsText.pad(a.id, 14)).append(RESET);
            sb.append(sgr("32")).append(BbsText.pad(BbsText.truncate(a.nickname, 12), 14)).append(RESET);
            sb.append(BbsText.pad(a.createdAt > 0 ? YMD.format(Instant.ofEpochMilli(a.createdAt)) : "-", 12));
            sb.append(BbsText.pad(a.lastLoginAt > 0 ? MDHM.format(Instant.ofEpochMilli(a.lastLoginAt)) : "-", 13));
            sb.append(sgr("33")).append(BbsText.padLeft(String.valueOf(counts.getOrDefault(a.canonicalId, 0)), 4))
                    .append(RESET).append("  ");
            sb.append(a.isPending() ? sgr("1;33") + "待審"
                    : a.banned ? sgr("1;31") + "停權" : sgr("1;32") + "正常").append(RESET);
            l[LIST_TOP + i] = sb.toString();
        }
        int[] cursor = null;
        if (state == State.CONFIRM_BAN || state == State.CONFIRM_ACCOUNT_DELETE || state == State.CONFIRM_REJECT) {
            BbsStore.Account a = store.account(accountTarget);
            String q;
            if (state == State.CONFIRM_REJECT) {
                q = " 確定拒絕並移除待審核帳號 " + accountTarget + "？(y/N) ";
            } else if (state == State.CONFIRM_ACCOUNT_DELETE) {
                q = " 確定刪除帳號 " + accountTarget + "？無法復原（文章保留）按 y 確認，其他鍵取消 ";
            } else if (a != null && a.banned) {
                q = " 確定解除 " + accountTarget + " 的停權？(y/N) ";
            } else {
                q = " 確定停權 " + accountTarget + "？停權後無法登入並立即斷線 (y/N) ";
            }
            l[22] = sgr("1;31") + BbsText.truncate(q, 78) + RESET;
            cursor = new int[] {22, Math.min(78, BbsText.width(q))};
        } else {
            String m = messageLine();
            if (m != null) {
                l[22] = " " + m;
            }
        }
        int pending = store.pendingCount();
        l[23] = statusBar(" 帳號名單　共 " + n + " 個" + (pending > 0 ? "，待審核 " + pending + " 個" : ""));
        return cursor;
    }

    private int[] renderOnline(String[] l) {
        l[0] = header("【線上名單】", siteName());
        l[1] = " [←]返回 [↑↓]選擇" + (admin ? "  " + sgr("1;33") + "站長：(k)踢下線" + RESET : "");
        l[2] = sgr("30;47") + BbsText.pad("   編號  代 號         暱 稱         動 態               上站   閒置", COLS)
                + RESET;
        long now = clock.getAsLong();
        int n = onlineList.size();
        int top = Math.max(0, onlineSel - LIST_ROWS + 1);
        for (int i = 0; i < LIST_ROWS && top + i < n; i++) {
            int idx = top + i;
            BbsSession o = onlineList.get(idx);
            boolean sel = idx == onlineSel;
            String id = o.presenceId() == null ? "（登入中）" : o.presenceId();
            long idleMin = Math.max(0, (now - o.lastActive()) / 60_000L);
            StringBuilder sb = new StringBuilder();
            sb.append(sel ? sgr("1;33") + "  >" + RESET : "   ");
            sb.append(BbsText.padLeft(String.valueOf(idx + 1), 4)).append("  ");
            sb.append(sel ? sgr("1;37") : sgr("37")).append(BbsText.pad(id + (o == this ? "*" : ""), 14)).append(RESET);
            sb.append(sgr("32")).append(BbsText.pad(BbsText.truncate(o.presenceNick(), 12), 14)).append(RESET);
            sb.append(sgr("36")).append(BbsText.pad(BbsText.truncate(o.presencePlace(admin), 18), 20)).append(RESET);
            sb.append(BbsText.pad(HM.format(Instant.ofEpochMilli(o.connectedAt())), 7));
            sb.append(BbsText.padLeft(idleMin > 0 ? idleMin + "分" : "", 5));
            l[LIST_TOP + i] = sb.toString();
        }
        int[] cursor = null;
        if (state == State.CONFIRM_KICK && kickTarget != null) {
            String who = kickTarget.presenceId() == null ? "（登入中）" : kickTarget.presenceId();
            String q = " 確定將 " + who + " 踢下線？(y/N) ";
            l[22] = sgr("1;31") + q + RESET;
            cursor = new int[] {22, BbsText.width(q)};
        } else {
            String m = messageLine();
            if (m != null) {
                l[22] = " " + m;
            }
        }
        l[23] = statusBar(" 線上名單　共 " + n + " 人（* 為自己）");
        return cursor;
    }


    private int[] renderPushPrompt(String[] l) {
        if (state == State.PUSH_TYPE) {
            String q = "您覺得這篇文章 ";
            l[22] = sgr("1;37") + q + sgr("1;32") + "1.值得推薦 " + sgr("1;31") + "2.給它噓聲 " + sgr("1;37")
                    + "3.只加→註解 " + sgr("0;37") + "[1]? " + RESET + sgr("37") + "(Esc 取消)" + RESET;
            String m = messageLine();
            if (m != null) {
                l[23] = " " + m;
            }
            return new int[] {22, BbsText.width(q + "1.值得推薦 2.給它噓聲 3.只加→註解 [1]? ")};
        }
        String color = BbsStore.PUSH_UP.equals(pushType) ? "1;32" : BbsStore.PUSH_DOWN.equals(pushType) ? "1;31" : "1;37";
        String head = pushType + " " + nickname + ": ";
        l[22] = sgr(color) + pushType + " " + sgr("0;33") + nickname + ": " + RESET + sgr("1;37;44")
                + BbsText.pad(input.toString(), BbsStore.PUSH_MAX_WIDTH) + RESET;
        l[23] = sgr("37") + " Enter 送出　Esc 取消（最多 " + BbsStore.PUSH_MAX_WIDTH / 2 + " 個中文字）" + RESET;
        return new int[] {22, BbsText.width(head) + BbsText.width(input.toString())};
    }

    private int[] renderCompose(String[] l) {
        l[0] = header(editingId > 0 ? "【修改文章】" : "【發表文章】", board.name + " 看板 《" + board.title + "》");
        String label = " 標題：";
        int[] cursor;
        if (state == State.TITLE) {
            l[1] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), BbsStore.TITLE_MAX_WIDTH)
                    + RESET + sgr("37") + " (Enter 下一步)" + RESET;
            cursor = new int[] {1, BbsText.width(label) + BbsText.width(input.toString())};
        } else {
            l[1] = sgr("1;37") + label + RESET + sgr("1;33") + draftTitle + RESET;
            cursor = null;
        }
        l[2] = sgr("36") + BbsText.truncate(" ↑↓←→ 移動 Home/End 行首尾 Del 刪字 ^Y 刪行 ^E 符號 ^C 上色", COLS - 1) + RESET;
        int top = editor.scroll(BODY_ROWS);
        for (int i = 0; i < BODY_ROWS && top + i < editor.lines.size(); i++) {
            l[BODY_TOP + i] = editorLine(editor.lines.get(top + i).toString());
        }
        if (state == State.BODY) {
            cursor = new int[] {BODY_TOP + (editor.row - top), editor.cursorColumn()};
        }
        String m = messageLine();
        if (m != null) {
            l[22] = " " + m;
        }
        if (state == State.PICK_SYMBOL || state == State.PICK_COLOR) {
            renderPicker(l);
            cursor = null;
        }
        l[23] = statusBar(state == State.TITLE ? " 輸入標題　[Esc]取消" : " [Ctrl+X]送出 [Enter]換行 [Esc]取消");
        return cursor;
    }
}
