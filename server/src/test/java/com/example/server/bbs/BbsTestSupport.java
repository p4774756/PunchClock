package com.example.server.bbs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** BBS 測試共用：收集輸出的假連線、可調時鐘、去色碼。 */
final class BbsTestSupport {

    private BbsTestSupport() {
    }

    /** 測試帳號統一用的密碼。 */
    static final String PW = "Passw0rd-test";

    /** 建立「已核准」的測試帳號（密碼為 {@link #PW}）。 */
    static void seed(BbsStore store, String id, String nick) throws BbsStore.BbsException {
        store.registerAccount(id, nick, PW, "setup");
        store.approveAccount(id);
    }

    /** 以帳號代號登入要打的按鍵（guest 不用密碼）。 */
    static String loginKeys(String id) {
        return id + "\r" + (id.equalsIgnoreCase("guest") ? "" : PW + "\r");
    }

    static final class FakeSink implements BbsSession.Sink {
        final List<String> frames = new ArrayList<>();
        boolean closed;

        @Override
        public void send(String ansi) {
            frames.add(ansi);
        }

        @Override
        public void close() {
            closed = true;
        }

        String last() {
            return frames.isEmpty() ? "" : frames.get(frames.size() - 1);
        }

        /** 最後一個畫面去掉色碼後的 24 列文字。 */
        String[] lastRows() {
            return rows(last());
        }

        String lastText() {
            return String.join("\n", lastRows());
        }
    }

    static final class Clock {
        final AtomicLong now = new AtomicLong(1_765_000_000_000L);

        long get() {
            return now.get();
        }

        void advance(long ms) {
            now.addAndGet(ms);
        }
    }

    static final class FakeAuth implements BbsSession.AdminAuth {
        final String password;
        int failures;

        FakeAuth(String password) {
            this.password = password;
        }

        @Override
        public int lockedSeconds(String source) {
            return failures >= 3 ? 60 : 0;
        }

        @Override
        public boolean check(String pw, String source) {
            if (password.equals(pw)) {
                return true;
            }
            failures++;
            return false;
        }
    }

    /**
     * 把整畫面重畫的 ANSI 輸出還原成 24 列文字（只處理 BbsSession 會送的 CUP 與 SGR），
     * 每列依字寬放到正確欄位，用來檢查對齊與內容。
     */
    static String[] rows(String ansi) {
        String[][] grid = new String[BbsSession.ROWS][BbsSession.COLS];
        int row = 0;
        int col = 0;
        for (int i = 0; i < ansi.length(); ) {
            char c = ansi.charAt(i);
            if (c == 0x1b && i + 1 < ansi.length() && ansi.charAt(i + 1) == '[') {
                int j = i + 2;
                while (j < ansi.length() && !(ansi.charAt(j) >= 0x40 && ansi.charAt(j) <= 0x7e)) {
                    j++;
                }
                String params = ansi.substring(i + 2, j);
                char fin = ansi.charAt(j);
                if (fin == 'H') {
                    if (params.isEmpty()) {
                        row = 0;
                        col = 0;
                    } else {
                        String[] p = params.split(";");
                        row = Integer.parseInt(p[0]) - 1;
                        col = p.length > 1 ? Integer.parseInt(p[1]) - 1 : 0;
                    }
                } else if (fin == 'J') {
                    grid = new String[BbsSession.ROWS][BbsSession.COLS];
                }
                i = j + 1;
                continue;
            }
            int cp = ansi.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 0x20) {
                continue;
            }
            int w = BbsText.width(cp);
            if (col + w > BbsSession.COLS) {
                throw new AssertionError("第 " + (row + 1) + " 列超過 80 格：" + new String(Character.toChars(cp)));
            }
            grid[row][col] = new String(Character.toChars(cp));
            if (w == 2) {
                grid[row][col + 1] = "";
            }
            col += w;
        }
        String[] out = new String[BbsSession.ROWS];
        for (int r = 0; r < BbsSession.ROWS; r++) {
            StringBuilder sb = new StringBuilder();
            for (int c = 0; c < BbsSession.COLS; c++) {
                sb.append(grid[r][c] == null ? " " : grid[r][c]);
            }
            out[r] = sb.toString().replaceAll("\\s+$", "");
        }
        return out;
    }
}
