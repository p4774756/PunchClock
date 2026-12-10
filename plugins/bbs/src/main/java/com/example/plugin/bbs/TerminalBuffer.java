package com.example.plugin.bbs;

import java.util.Arrays;

/**
 * 80×24 終端機畫面（#1656）。每格存一個字元與屬性；全形字佔兩格（左格放字、右格標成「續格」）。
 * 支援游標移動、清除、捲動區（DECSTBM）、插入／刪除行與字元、延後換行（寫到第 80 欄不立刻換行）。
 *
 * <p>網路執行緒寫、畫面執行緒讀：所有方法都鎖在這個物件上，畫圖時也 {@code synchronized (buffer)}。
 */
final class TerminalBuffer {

    static final int COLS = 80;
    static final int ROWS = 24;
    /** 預設前景／背景（調色盤索引 16 代表預設）。 */
    static final int DEFAULT = 16;

    static final int FLAG_BOLD = 1;
    static final int FLAG_UNDERLINE = 2;
    static final int FLAG_REVERSE = 4;
    static final int FLAG_BLINK = 8;

    /** 寬度標記：一般、全形左格、全形右格（續格）。 */
    static final byte NARROW = 0;
    static final byte WIDE = 1;
    static final byte TRAIL = 2;

    final int cols;
    final int rows;
    private final int[] chars;
    private final int[] attrs;
    private final byte[] widths;

    private int x;
    private int y;
    private boolean pendingWrap;
    private int savedX;
    private int savedY;
    private int savedAttr;
    private int top;
    private int bottom;
    private int attr = attr(DEFAULT, DEFAULT, 0);
    private boolean cursorVisible = true;
    private long version;

    TerminalBuffer() {
        this(COLS, ROWS);
    }

    TerminalBuffer(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
        chars = new int[cols * rows];
        attrs = new int[cols * rows];
        widths = new byte[cols * rows];
        reset();
    }

    // ---- 屬性打包：前景 5 bit、背景 5 bit、旗標 ----

    static int attr(int fg, int bg, int flags) {
        return (fg & 0x1f) | ((bg & 0x1f) << 5) | (flags << 10);
    }

    static int fg(int a) {
        return a & 0x1f;
    }

    static int bg(int a) {
        return (a >> 5) & 0x1f;
    }

    static int flags(int a) {
        return a >>> 10;
    }

    synchronized void reset() {
        Arrays.fill(chars, ' ');
        Arrays.fill(attrs, attr(DEFAULT, DEFAULT, 0));
        Arrays.fill(widths, NARROW);
        x = 0;
        y = 0;
        pendingWrap = false;
        top = 0;
        bottom = rows - 1;
        attr = attr(DEFAULT, DEFAULT, 0);
        cursorVisible = true;
        savedX = 0;
        savedY = 0;
        savedAttr = attr;
        version++;
    }

    // ---- 讀取（畫面用） ----

    synchronized int charAt(int col, int row) {
        return chars[row * cols + col];
    }

    synchronized int attrAt(int col, int row) {
        return attrs[row * cols + col];
    }

    synchronized byte widthAt(int col, int row) {
        return widths[row * cols + col];
    }

    synchronized int cursorX() {
        return Math.min(x, cols - 1);
    }

    synchronized int cursorY() {
        return y;
    }

    synchronized boolean cursorVisible() {
        return cursorVisible;
    }

    synchronized long version() {
        return version;
    }

    synchronized int currentAttr() {
        return attr;
    }

    /** 一列的純文字（全形字只出現一次），測試與網址偵測用；{@code colOf[i]} 是第 i 個 char 所在欄。 */
    synchronized String rowText(int row, int[] colOf) {
        StringBuilder sb = new StringBuilder(cols);
        for (int c = 0; c < cols; c++) {
            int i = row * cols + c;
            if (widths[i] == TRAIL) {
                continue;
            }
            int before = sb.length();
            sb.appendCodePoint(chars[i] == 0 ? ' ' : chars[i]);
            if (colOf != null) {
                for (int k = before; k < sb.length() && k < colOf.length; k++) {
                    colOf[k] = c;
                }
            }
        }
        return sb.toString();
    }

    synchronized String rowText(int row) {
        return rowText(row, null);
    }

    /** 整個畫面的文字（每列去掉尾端空白，用換行串起來）。 */
    synchronized String screenText() {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < rows; r++) {
            String line = rowText(r);
            int end = line.length();
            while (end > 0 && line.charAt(end - 1) == ' ') {
                end--;
            }
            sb.append(line, 0, end).append('\n');
        }
        return sb.toString();
    }

    // ---- 寫入 ----

    synchronized void setAttr(int a) {
        attr = a;
    }

    synchronized void setCursorVisible(boolean v) {
        cursorVisible = v;
        version++;
    }

    /** 寫一個字：{@code w} 為 2 時佔兩格；{@code leftAttr} 是全形字左半的屬性（Big5 雙色字），一般跟目前屬性相同。 */
    synchronized void put(int cp, int w, int leftAttr) {
        if (w <= 0) {
            return;
        }
        if (pendingWrap) {
            pendingWrap = false;
            x = 0;
            lineFeedLocked();
        }
        if (w == 2 && x >= cols - 1) {
            // 放不下全形字：補空白換到下一行
            if (x == cols - 1) {
                clearCell(x, y);
            }
            x = 0;
            lineFeedLocked();
        }
        if (w == 2) {
            breakWide(x, y);
            breakWide(x + 1, y);
            int i = y * cols + x;
            chars[i] = cp;
            attrs[i] = leftAttr;
            widths[i] = WIDE;
            chars[i + 1] = ' ';
            attrs[i + 1] = attr;
            widths[i + 1] = TRAIL;
        } else {
            breakWide(x, y);
            int i = y * cols + x;
            chars[i] = cp;
            attrs[i] = attr;
            widths[i] = NARROW;
        }
        x += w;
        if (x >= cols) {
            x = cols - 1;
            pendingWrap = true;
        }
        version++;
    }

    synchronized void put(int cp, int w) {
        put(cp, w, attr);
    }

    /** 覆寫全形字的其中一半時，把另一半變成空白，避免畫出半個字。 */
    private void breakWide(int c, int r) {
        if (c < 0 || c >= cols) {
            return;
        }
        int i = r * cols + c;
        if (widths[i] == WIDE && c + 1 < cols) {
            chars[i + 1] = ' ';
            widths[i + 1] = NARROW;
        } else if (widths[i] == TRAIL && c > 0) {
            chars[i - 1] = ' ';
            widths[i - 1] = NARROW;
        }
        widths[i] = NARROW;
    }

    private void clearCell(int c, int r) {
        breakWide(c, r);
        int i = r * cols + c;
        chars[i] = ' ';
        attrs[i] = blankAttr();
        widths[i] = NARROW;
    }

    /** 清除用的屬性：只留目前背景色（BCE）。 */
    private int blankAttr() {
        return attr(DEFAULT, bg(attr), 0);
    }

    synchronized void carriageReturn() {
        x = 0;
        pendingWrap = false;
        version++;
    }

    synchronized void lineFeed() {
        pendingWrap = false;
        lineFeedLocked();
        version++;
    }

    private void lineFeedLocked() {
        if (y == bottom) {
            scrollUpLocked(top, bottom, 1);
        } else if (y < rows - 1) {
            y++;
        }
    }

    synchronized void reverseIndex() {
        pendingWrap = false;
        if (y == top) {
            scrollDownLocked(top, bottom, 1);
        } else if (y > 0) {
            y--;
        }
        version++;
    }

    synchronized void backspace() {
        pendingWrap = false;
        if (x > 0) {
            x--;
        }
        version++;
    }

    synchronized void tab() {
        pendingWrap = false;
        x = Math.min(cols - 1, (x / 8 + 1) * 8);
        version++;
    }

    synchronized void moveTo(int col, int row) {
        pendingWrap = false;
        x = clamp(col, 0, cols - 1);
        y = clamp(row, 0, rows - 1);
        version++;
    }

    synchronized void moveBy(int dx, int dy) {
        pendingWrap = false;
        x = clamp(x + dx, 0, cols - 1);
        int minY = y >= top && y <= bottom ? top : 0;
        int maxY = y >= top && y <= bottom ? bottom : rows - 1;
        y = clamp(y + dy, minY, maxY);
        version++;
    }

    synchronized void setColumn(int col) {
        pendingWrap = false;
        x = clamp(col, 0, cols - 1);
        version++;
    }

    synchronized void setRow(int row) {
        pendingWrap = false;
        y = clamp(row, 0, rows - 1);
        version++;
    }

    synchronized void saveCursor() {
        savedX = x;
        savedY = y;
        savedAttr = attr;
    }

    synchronized void restoreCursor() {
        x = savedX;
        y = savedY;
        attr = savedAttr;
        pendingWrap = false;
        version++;
    }

    synchronized void setScrollRegion(int t, int b) {
        int nt = clamp(t, 0, rows - 1);
        int nb = clamp(b, 0, rows - 1);
        if (nt >= nb) {
            nt = 0;
            nb = rows - 1;
        }
        top = nt;
        bottom = nb;
        x = 0;
        y = 0;
        pendingWrap = false;
        version++;
    }

    /** ED：0 游標到結尾、1 開頭到游標、2 全部。 */
    synchronized void eraseDisplay(int mode) {
        if (mode == 2 || mode == 3) {
            for (int r = 0; r < rows; r++) {
                eraseCells(r, 0, cols);
            }
        } else if (mode == 1) {
            for (int r = 0; r < y; r++) {
                eraseCells(r, 0, cols);
            }
            eraseCells(y, 0, x + 1);
        } else {
            eraseCells(y, x, cols);
            for (int r = y + 1; r < rows; r++) {
                eraseCells(r, 0, cols);
            }
        }
        version++;
    }

    /** EL：0 游標到行尾、1 行首到游標、2 整行。 */
    synchronized void eraseLine(int mode) {
        if (mode == 2) {
            eraseCells(y, 0, cols);
        } else if (mode == 1) {
            eraseCells(y, 0, x + 1);
        } else {
            eraseCells(y, x, cols);
        }
        version++;
    }

    /** ECH：從游標起清掉 n 格（游標不動）。 */
    synchronized void eraseChars(int n) {
        eraseCells(y, x, Math.min(cols, x + Math.max(1, n)));
        version++;
    }

    private void eraseCells(int r, int from, int to) {
        for (int c = Math.max(0, from); c < Math.min(cols, to); c++) {
            clearCell(c, r);
        }
    }

    synchronized void insertLines(int n) {
        if (y < top || y > bottom) {
            return;
        }
        scrollDownLocked(y, bottom, Math.max(1, n));
        x = 0;
        pendingWrap = false;
        version++;
    }

    synchronized void deleteLines(int n) {
        if (y < top || y > bottom) {
            return;
        }
        scrollUpLocked(y, bottom, Math.max(1, n));
        x = 0;
        pendingWrap = false;
        version++;
    }

    synchronized void scrollUp(int n) {
        scrollUpLocked(top, bottom, Math.max(1, n));
        version++;
    }

    synchronized void scrollDown(int n) {
        scrollDownLocked(top, bottom, Math.max(1, n));
        version++;
    }

    private void scrollUpLocked(int t, int b, int n) {
        n = Math.min(n, b - t + 1);
        for (int r = t; r <= b - n; r++) {
            copyRow(r + n, r);
        }
        for (int r = b - n + 1; r <= b; r++) {
            blankRow(r);
        }
    }

    private void scrollDownLocked(int t, int b, int n) {
        n = Math.min(n, b - t + 1);
        for (int r = b; r >= t + n; r--) {
            copyRow(r - n, r);
        }
        for (int r = t; r < t + n; r++) {
            blankRow(r);
        }
    }

    private void copyRow(int from, int to) {
        System.arraycopy(chars, from * cols, chars, to * cols, cols);
        System.arraycopy(attrs, from * cols, attrs, to * cols, cols);
        System.arraycopy(widths, from * cols, widths, to * cols, cols);
    }

    private void blankRow(int r) {
        int a = blankAttr();
        for (int c = 0; c < cols; c++) {
            int i = r * cols + c;
            chars[i] = ' ';
            attrs[i] = a;
            widths[i] = NARROW;
        }
    }

    /** ICH：在游標處插入 n 個空白，右邊往後推。 */
    synchronized void insertChars(int n) {
        n = Math.max(1, Math.min(n, cols - x));
        int base = y * cols;
        breakWide(x, y);
        for (int c = cols - 1; c >= x + n; c--) {
            chars[base + c] = chars[base + c - n];
            attrs[base + c] = attrs[base + c - n];
            widths[base + c] = widths[base + c - n];
        }
        for (int c = x; c < x + n; c++) {
            chars[base + c] = ' ';
            attrs[base + c] = blankAttr();
            widths[base + c] = NARROW;
        }
        fixEdges(y);
        version++;
    }

    /** DCH：刪掉游標處 n 格，右邊往前補。 */
    synchronized void deleteChars(int n) {
        n = Math.max(1, Math.min(n, cols - x));
        int base = y * cols;
        breakWide(x, y);
        breakWide(Math.min(cols - 1, x + n), y);
        for (int c = x; c < cols - n; c++) {
            chars[base + c] = chars[base + c + n];
            attrs[base + c] = attrs[base + c + n];
            widths[base + c] = widths[base + c + n];
        }
        for (int c = cols - n; c < cols; c++) {
            chars[base + c] = ' ';
            attrs[base + c] = blankAttr();
            widths[base + c] = NARROW;
        }
        fixEdges(y);
        version++;
    }

    /** 行首不能是續格、行尾不能是全形左格。 */
    private void fixEdges(int r) {
        int base = r * cols;
        if (widths[base] == TRAIL) {
            widths[base] = NARROW;
            chars[base] = ' ';
        }
        if (widths[base + cols - 1] == WIDE) {
            widths[base + cols - 1] = NARROW;
            chars[base + cols - 1] = ' ';
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
