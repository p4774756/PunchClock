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
        NICK, REG_ID, REG_NICK, REG_CONFIRM, PASSWORD, BOARDS, POSTS, READ, TITLE, BODY, PUSH_TYPE, PUSH_TEXT,
        CONFIRM_DELETE, CONFIRM_BOARD_DELETE, CONFIRM_LEAVE, BOARD_NAME, BOARD_TITLE, BOARD_DESC, BYE
    }

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("MM/dd", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter MDHM = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.ROOT).withZone(ZONE);
    private static final DateTimeFormatter FULL =
            DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy", Locale.ENGLISH).withZone(ZONE);

    static final String SITE_NAME = "像素小站";
    static final String[] LOGO = {
            " ____  _          _   ____  ____  ____  ",
            "|  _ \\(_)_  _____| | | __ )| __ )/ ___| ",
            "| |_) | \\ \\/ / _ \\ | |  _ \\|  _ \\\\___ \\ ",
            "|  __/| |>  <  __/ | | |_) | |_) |___) |",
            "|_|   |_/_/\\_\\___|_| |____/|____/|____/ ",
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

    private State state = State.NICK;
    private String nickname;
    private boolean admin;
    /** guest 唯讀參觀（#1721）：可瀏覽，不能發文、推文。 */
    private boolean guest;
    private String regId;
    private String regNick;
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
    private final List<StringBuilder> draftBody = new ArrayList<>();
    private State composeReturn = State.POSTS;
    private String newBoardName;
    private String newBoardTitle;
    private boolean editingBoard;
    /** 等待站長確認刪除的看板名（#1683）。 */
    private String boardToDelete;

    public BbsSession(BbsStore store, IntSupplier online, AdminAuth auth, String source, Sink sink) {
        this(store, online, auth, source, sink, System::currentTimeMillis);
    }

    BbsSession(BbsStore store, IntSupplier online, AdminAuth auth, String source, Sink sink,
               java.util.function.LongSupplier clock) {
        this.store = store;
        this.online = online;
        this.auth = auth;
        this.source = source;
        this.sink = sink;
        this.clock = clock;
    }

    public void start() {
        render();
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
        if (k.isCtrl('l')) {
            return; // 重畫
        }
        if (boardGone()) {
            return;
        }
        if (!(state == State.PUSH_TEXT || state == State.PUSH_TYPE)) {
            // 提示訊息顯示到下一個按鍵為止（推文流程自己管）
            if (state != State.CONFIRM_DELETE && state != State.CONFIRM_LEAVE && state != State.CONFIRM_BOARD_DELETE) {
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
            case REG_CONFIRM:
                regConfirmKey(k);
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
            default:
                break;
        }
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
                enterBoards();
                info("guest 唯讀參觀模式：可瀏覽看板與文章；要發文／推文請先以 new 註冊帳號");
                return;
            }
            BbsStore.Account acc = store.recordLogin(id);
            if (acc == null) {
                error("查無此帳號，請輸入 new 註冊新帳號或以 guest 參觀");
                return;
            }
            nickname = acc.id;
            enterBoards();
            info("歡迎回來，" + acc.id + "（第 " + acc.loginCount + " 次上站）");
            return;
        }
        lineEdit(k, NICK_MAX_WIDTH);
    }

    // ---- 註冊（new） ----

    private void cancelRegistration() {
        input.setLength(0);
        regId = null;
        regNick = null;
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
            state = State.REG_CONFIRM;
            return;
        }
        lineEdit(k, NICK_MAX_WIDTH);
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
            BbsStore.Account acc = store.registerAccount(regId, regNick, source);
            nickname = acc.id;
            regId = null;
            regNick = null;
            enterBoards();
            info("註冊完成，歡迎 " + acc.id + "！（第 " + acc.loginCount + " 次上站）");
        } catch (BbsException e) {
            // 例如剛好被別人搶先註冊：回到步驟一重填
            input.setLength(0);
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
                enterBoards();
                info("站長登入成功（a 新增 e 編輯 d 刪除 u/j 排序看板；文章列表 d 刪文、t 置頂）");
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
        boardList = store.boards();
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
        } else if (k.kind == Kind.CHAR && Character.isDigit(k.cp)) {
            int idx = k.cp - '1';
            if (idx >= 0 && idx < n) {
                boardSel = idx;
            }
        }
    }

    /** 重新讀取看板清單（別的連線可能剛新增、刪除或調整順序），選取位置跟著看板名走。 */
    private void refreshBoards() {
        String keep = boardSel >= 0 && boardSel < boardList.size() ? boardList.get(boardSel).name : null;
        boardList = store.boards();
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
            boardList = store.boards();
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
        if (now != null && now.createdAt == board.createdAt) {
            return false;
        }
        board = null;
        reading = null;
        postList = new ArrayList<>();
        draftBody.clear();
        draftTitle = "";
        input.setLength(0);
        enterBoards();
        error("這個看板已被站長刪除，已回到看板列表");
        return true;
    }

    private boolean boardScoped() {
        switch (state) {
            case POSTS:
            case READ:
            case TITLE:
            case BODY:
            case PUSH_TYPE:
            case PUSH_TEXT:
            case CONFIRM_DELETE:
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
        StringBuilder sb = new StringBuilder();
        sb.append("\u001b[?25l\u001b[m\u001b[H\u001b[2J");
        sb.append("\u001b[10;20H\u001b[1;33m").append(nickname == null ? "" : nickname)
                .append("\u001b[m，謝謝光臨 \u001b[1;36m").append(SITE_NAME).append(" BBS\u001b[m，下次見！");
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
        if (board == null) {
            enterBoards();
            error("看板不存在");
            return;
        }
        state = State.POSTS;
        postList = store.posts(board.name);
        postSel = Math.max(0, postList.size() - 1);
    }

    private void reloadPosts(int keepId) {
        postList = store.posts(board.name);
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
        } else if (k.isCtrl('p')) {
            startCompose(null);
        } else if (k.isChar('r') && n > 0) {
            startCompose(postList.get(postSel));
        } else if (k.isChar('x') && n > 0) {
            reading = postList.get(postSel);
            startPush(State.POSTS);
        } else if (admin && k.isChar('d') && n > 0) {
            state = State.CONFIRM_DELETE;
        } else if (admin && k.isChar('t') && n > 0) {
            Post p = postList.get(postSel);
            try {
                boolean pinned = store.togglePin(board.name, p.id);
                reloadPosts(p.id);
                info(pinned ? "已置頂" : "已取消置頂");
            } catch (BbsException e) {
                error(e.getMessage());
            }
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
        } else if (k.isChar('r')) {
            startCompose(reading);
        } else if (k.isCtrl('p')) {
            startCompose(null);
        }
    }

    // ---- 推文 ----

    private void startPush(State back) {
        if (guest) {
            error(GUEST_READONLY_HINT);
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
                Post p = store.addPush(board.name, reading.id, pushType, nickname, text, rateKey());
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
        composeReturn = state == State.READ ? State.READ : State.POSTS;
        draftBody.clear();
        input.setLength(0);
        if (replyTo != null) {
            String t = replyTo.title.startsWith("Re: ") ? replyTo.title : "Re: " + replyTo.title;
            input.append(BbsText.truncate(t, BbsStore.TITLE_MAX_WIDTH));
            draftBody.add(new StringBuilder("※ 引述《" + replyTo.author + "》之銘言："));
            int n = 0;
            for (String line : replyTo.body.split("\n", -1)) {
                if (line.startsWith(": ") || line.startsWith("※ 引述")) {
                    continue;
                }
                if (n++ >= 6) {
                    draftBody.add(new StringBuilder(": ..."));
                    break;
                }
                draftBody.add(new StringBuilder(BbsText.truncate(": " + line, BODY_WIDTH)));
            }
            draftBody.add(new StringBuilder());
        }
        draftBody.add(new StringBuilder());
        state = State.TITLE;
    }

    private void titleKey(Key k) {
        if (k.kind == Kind.ESC || k.isCtrl('c')) {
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
        draftBody.clear();
        state = composeReturn;
        info("已取消發文");
    }

    private void bodyKey(Key k) {
        if (k.kind == Kind.ESC || k.isCtrl('c')) {
            cancelCompose();
            return;
        }
        StringBuilder cur = draftBody.get(draftBody.size() - 1);
        if (k.isCtrl('x')) {
            submitPost();
            return;
        }
        if (k.kind == Kind.ENTER) {
            if (draftBody.size() < BbsStore.BODY_MAX_LINES) {
                draftBody.add(new StringBuilder());
            }
            return;
        }
        if (k.kind == Kind.BACKSPACE) {
            if (cur.length() > 0) {
                int cp = cur.codePointBefore(cur.length());
                cur.setLength(cur.length() - Character.charCount(cp));
            } else if (draftBody.size() > 1) {
                draftBody.remove(draftBody.size() - 1);
            }
            return;
        }
        if (k.kind == Kind.TAB) {
            k = new Key(Kind.CHAR, ' ');
        }
        if (k.kind == Kind.CHAR && BbsText.allowed(k.cp)) {
            if (bodyChars() >= BbsStore.BODY_MAX_CHARS) {
                error("內文已達上限");
                return;
            }
            if (BbsText.width(cur.toString()) + BbsText.width(k.cp) > BODY_WIDTH) {
                if (draftBody.size() >= BbsStore.BODY_MAX_LINES) {
                    return;
                }
                cur = new StringBuilder();
                draftBody.add(cur);
            }
            cur.appendCodePoint(k.cp);
        }
    }

    private int bodyChars() {
        int n = 0;
        for (StringBuilder sb : draftBody) {
            n += sb.length() + 1;
        }
        return n;
    }

    private void submitPost() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < draftBody.size(); i++) {
            if (i > 0) {
                body.append('\n');
            }
            body.append(draftBody.get(i));
        }
        try {
            Post p = store.addPost(board.name, nickname, draftTitle, body.toString(), rateKey());
            draftBody.clear();
            reloadPosts(p.id);
            state = State.POSTS;
            info("發文成功：" + p.title);
        } catch (BbsException e) {
            error(e.getMessage());
        }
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
            case REG_CONFIRM:
            case PASSWORD:
                cursor = renderWelcome(lines);
                break;
            case BOARDS:
            case CONFIRM_LEAVE:
            case CONFIRM_BOARD_DELETE:
            case BOARD_NAME:
            case BOARD_TITLE:
            case BOARD_DESC:
                cursor = renderBoards(lines);
                break;
            case POSTS:
            case CONFIRM_DELETE:
                cursor = renderPosts(lines);
                break;
            case READ:
                cursor = renderRead(lines);
                break;
            case PUSH_TYPE:
            case PUSH_TEXT:
                cursor = pushReturn == State.READ ? renderRead(lines) : renderPosts(lines);
                break;
            case TITLE:
            case BODY:
                cursor = renderCompose(lines);
                break;
            default:
                return;
        }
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
        l[7] = "                    " + sgr("1;33") + "★ 歡迎光臨 " + SITE_NAME + " BBS ★" + RESET;
        l[9] = "   " + sgr("37") + "目前線上 " + sgr("1;32") + online.getAsInt() + sgr("0;37") + " 人　看板 "
                + sgr("1;33") + store.boards().size() + sgr("0;37") + " 個　文章 " + sgr("1;33") + store.totalPosts()
                + sgr("0;37") + " 篇" + RESET;
        l[11] = "   " + sgr("36") + "◆ " + RESET + "免密碼帳號：輸入代號登入；首次請輸入 " + sgr("1;37") + NEW_LOGIN + RESET
                + " 註冊，或以 " + sgr("1;37") + GUEST_LOGIN + RESET + " 唯讀參觀";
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
            l[16] = sgr("1;37") + "   暱稱：" + RESET + sgr("1;33") + regNick + RESET;
            String label = "   確認建立帳號？[Y/n] ";
            l[17] = sgr("1;37") + label + RESET;
            cursor = new int[] {17, BbsText.width(label)};
        } else {
            String label = "   請輸入代號，或以 guest 參觀，或以 new 註冊：";
            l[16] = sgr("1;37") + label + RESET + sgr("1;37;44") + BbsText.pad(input.toString(), 14) + RESET;
            cursor = new int[] {16, BbsText.width(label) + BbsText.width(input.toString())};
        }
        String m = messageLine();
        if (m != null) {
            l[18] = "   " + m;
        }
        String bar;
        if (state == State.PASSWORD) {
            bar = " 【站長密碼驗證】 Enter 送出　Esc 返回暱稱輸入";
        } else if (state == State.REG_ID || state == State.REG_NICK) {
            bar = " 【註冊新帳號】 Enter 下一步　Esc 取消";
        } else if (state == State.REG_CONFIRM) {
            bar = " 【註冊新帳號】 Enter/Y 確認　N/Esc 取消";
        } else {
            bar = " 【" + SITE_NAME + " BBS】 歡迎光臨";
        }
        l[23] = statusBar(bar);
        return cursor;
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
        l[0] = header("【看板列表】", SITE_NAME + " BBS");
        l[1] = " [←]離站 [→]進入 [↑↓]選擇" + (admin ? "  " + sgr("1;33") + "站長：(a)新增 (e)編輯 (d)刪除 (u/j)排序" + RESET : "");
        l[2] = sgr("30;47") + BbsText.pad("   編號  看 板          類別      中 文 敘 述                         文章", COLS)
                + RESET;
        int top = Math.max(0, boardSel - LIST_ROWS + 1);
        for (int i = 0; i < LIST_ROWS && top + i < boardList.size(); i++) {
            int idx = top + i;
            Board b = boardList.get(idx);
            boolean sel = idx == boardSel;
            StringBuilder sb = new StringBuilder();
            sb.append(sel ? sgr("1;33") + "  >" + RESET : "   ");
            sb.append(BbsText.padLeft(String.valueOf(idx + 1), 4)).append("  ");
            sb.append(sel ? sgr("1;37") : sgr("37")).append(BbsText.pad(b.name, 14)).append(RESET);
            sb.append(sgr("32")).append(BbsText.pad(b.title, 10)).append(RESET);
            sb.append(sgr("36")).append(BbsText.pad(b.description == null ? "" : b.description, 36)).append(RESET);
            sb.append(sgr("33")).append(BbsText.padLeft(String.valueOf(store.postCount(b.name)), 5)).append(RESET);
            l[LIST_TOP + i] = sb.toString();
        }
        int[] cursor = null;
        if (state == State.CONFIRM_LEAVE) {
            l[22] = sgr("1;33") + " 確定要離開 " + SITE_NAME + " 嗎？(y/N) " + RESET;
            cursor = new int[] {22, BbsText.width(" 確定要離開 " + SITE_NAME + " 嗎？(y/N) ")};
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
            }
        }
        l[23] = statusBar(" 選擇看板");
        return cursor;
    }

    static String badge(int score) {
        if (score >= 100) {
            return sgr("1;31") + "爆" + RESET;
        }
        if (score >= 10) {
            return sgr("1;33") + score + RESET;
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
        return "  ";
    }

    private int[] renderPosts(String[] l) {
        l[0] = header("【板主：站長】", board.name + " 看板 《" + board.title + "》");
        l[1] = " [←]離開 [→]閱讀 [Ctrl+P]發文 [R]回文 [X]推文"
                + (admin ? "  " + sgr("1;33") + "站長：(d)刪文 (t)置頂" + RESET : "");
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
            sb.append(' ').append(badge(p.score())).append(' ');
            sb.append(MD.format(Instant.ofEpochMilli(p.createdAt))).append(' ');
            sb.append(BbsText.pad(p.author, 13));
            String title = p.title;
            if (title.startsWith("Re: ")) {
                sb.append("R: ").append(sel ? sgr("1;37") : "").append(BbsText.truncate(title.substring(4), 46));
            } else {
                sb.append("□ ").append(sel ? sgr("1;37") : "").append(BbsText.truncate(title, 46));
            }
            sb.append(RESET);
            l[LIST_TOP + i] = sb.toString();
        }
        // 列表用「>」標示目前項目，不顯示游標（只有輸入時才顯示）
        int[] cursor = null;
        if (state == State.CONFIRM_DELETE) {
            String q = " 確定要刪除這篇文章嗎？(y/N) ";
            l[22] = sgr("1;31") + q + RESET;
            cursor = new int[] {22, BbsText.width(q)};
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
        l[23] = statusBar(" 文章列表　共 " + n + " 篇");
        return cursor;
    }

    private List<String> readLines() {
        List<String> out = new ArrayList<>();
        for (String line : BbsText.wrap(reading.body, COLS - 1)) {
            if (line.startsWith(": ") || line.startsWith("※ 引述")) {
                out.add(sgr("36") + line + RESET);
            } else {
                out.add(line);
            }
        }
        out.add("");
        out.add("--");
        out.add(sgr("32") + "※ 發信站: " + SITE_NAME + " BBS，文章網址：bbs://" + reading.board + "/" + reading.id + RESET);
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
        l[1] = label + " 標題 " + value + BbsText.pad(" " + reading.title, COLS - 6) + RESET;
        l[2] = label + " 時間 " + value + BbsText.pad(" " + FULL.format(Instant.ofEpochMilli(reading.createdAt)),
                COLS - 6) + RESET;
        StringBuilder sep = new StringBuilder(sgr("36"));
        for (int i = 0; i < COLS / 2 - 1; i++) {
            sep.append('─');
        }
        l[3] = sep.append(RESET).toString();
        List<String> lines = readLines();
        int maxTop = Math.max(0, lines.size() - READ_ROWS);
        readTop = Math.max(0, Math.min(readTop, maxTop));
        for (int i = 0; i < READ_ROWS && readTop + i < lines.size(); i++) {
            l[READ_TOP + i] = lines.get(readTop + i);
        }
        if (state == State.PUSH_TYPE || state == State.PUSH_TEXT) {
            return renderPushPrompt(l);
        }
        String m = messageLine();
        int pages = Math.max(1, (lines.size() + READ_ROWS - 1) / READ_ROWS);
        int page = Math.min(pages, readTop / READ_ROWS + 1 + (readTop % READ_ROWS > 0 ? 1 : 0));
        int pct = lines.size() <= READ_ROWS ? 100 : Math.min(100, (readTop + READ_ROWS) * 100 / lines.size());
        if (m != null) {
            l[23] = " " + m;
        } else {
            String left = " 瀏覽 第 " + page + "/" + pages + " 頁 (" + pct + "%) ";
            String help = " [↑↓]捲動 [X]推文 [R]回文 [Ctrl+P]發文 [←]返回 ";
            l[23] = sgr("0;37;44") + left + sgr("0;34;47")
                    + BbsText.pad(help, COLS - 1 - BbsText.width(left)) + RESET;
        }
        return null;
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
        l[0] = header("【發表文章】", board.name + " 看板 《" + board.title + "》");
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
        StringBuilder sep = new StringBuilder(sgr("36"));
        for (int i = 0; i < COLS / 2 - 1; i++) {
            sep.append('─');
        }
        l[2] = sep.append(RESET).toString();
        int n = draftBody.size();
        int top = Math.max(0, n - BODY_ROWS);
        for (int i = 0; i < BODY_ROWS && top + i < n; i++) {
            String line = draftBody.get(top + i).toString();
            l[BODY_TOP + i] = line.startsWith(": ") || line.startsWith("※ 引述") ? sgr("36") + line + RESET : line;
        }
        if (state == State.BODY) {
            String cur = draftBody.get(n - 1).toString();
            cursor = new int[] {BODY_TOP + (n - 1 - top), BbsText.width(cur)};
        }
        String m = messageLine();
        if (m != null) {
            l[22] = " " + m;
        }
        l[23] = statusBar(state == State.TITLE ? " 輸入標題　[Esc]取消" : " [Ctrl+X]送出 [Enter]換行 [Esc]取消");
        return cursor;
    }
}
