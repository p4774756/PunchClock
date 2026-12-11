package com.example.plugin.bbs;

import com.example.ui.UiFonts;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.InputMethodListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.TextHitInfo;
import java.awt.im.InputMethodRequests;
import java.text.AttributedCharacterIterator;
import java.text.AttributedString;
import java.text.CharacterIterator;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * 80×24 終端機畫面（#1656）：Swing 直接畫格子，中文字佔兩格置中。依元件大小自動算字型大小。
 *
 * <p>鍵盤：方向鍵、PageUp/PageDown、Home/End、Enter、退格、Esc、Ctrl+A～Z、中文輸入法；
 * Ctrl+Shift+V／Shift+Insert 貼上。中文輸入法（#1678）走主動式 IME client：組字中的注音只畫在游標處（底線），
 * 確認選字後才把整段文字送出；選字窗貼齊 BBS 游標。滑鼠滾輪送 ↑↓（按住 Ctrl 或 Shift 送 PageUp/PageDown）。
 * 網址有底線，點一下用系統瀏覽器開。只有使用者點畫面才拿鍵盤焦點，不搶焦點。
 */
final class TerminalCanvas extends JComponent {

    /** 標準 16 色（BBS 常見的 PCMan／VGA 配色）。 */
    static final Color[] PALETTE = {
            new Color(0x000000), new Color(0x800000), new Color(0x008000), new Color(0x808000),
            new Color(0x000080), new Color(0x800080), new Color(0x008080), new Color(0xc0c0c0),
            new Color(0x808080), new Color(0xff0000), new Color(0x00ff00), new Color(0xffff00),
            new Color(0x0000ff), new Color(0xff00ff), new Color(0x00ffff), new Color(0xffffff),
    };
    static final Color DEFAULT_FG = PALETTE[7];
    static final Color DEFAULT_BG = PALETTE[0];
    static final Color URL_COLOR = new Color(0x55aaff);

    private final TerminalBuffer buffer;
    private final Consumer<byte[]> sender;
    private Consumer<String> urlOpener;
    private Consumer<String> textSender;
    private volatile String placeholder = "";
    private volatile boolean connected;
    private List<UrlDetector.Span> urls = Collections.emptyList();
    private long urlVersion = -1;
    private UrlDetector.Span hover;
    /** 輸入法組字中、還沒確認的文字（#1678）；只畫不送。EDT 存取。 */
    private String composed = "";
    private final InputMethodRequests imeRequests = new ImeRequests();

    private Font latin;
    private Font cjk;
    private int fontSizeFor = -1;
    private int cellW = 9;
    private int cellH = 18;
    private int originX;
    private int originY;
    private int ascent;

    TerminalCanvas(TerminalBuffer buffer, Consumer<byte[]> sender, Consumer<String> textSender) {
        this.buffer = buffer;
        this.sender = sender;
        this.textSender = textSender;
        setOpaque(true);
        setBackground(DEFAULT_BG);
        setFocusable(true);
        setRequestFocusEnabled(true);
        setFocusTraversalKeysEnabled(false);
        enableInputMethods(true);
        addKeyListener(new Keys());
        addInputMethodListener(new Ime());
        Mouse mouse = new Mouse();
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                clearComposition();
                repaint();
            }
        });
    }

    void setUrlOpener(Consumer<String> opener) {
        this.urlOpener = opener;
    }

    void setPlaceholder(String text) {
        placeholder = text == null ? "" : text;
        repaint();
    }

    void setConnected(boolean c) {
        connected = c;
        if (!c) {
            clearComposition();
        }
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(TerminalBuffer.COLS * 9 + 8, TerminalBuffer.ROWS * 19 + 8);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(TerminalBuffer.COLS * 5, TerminalBuffer.ROWS * 10);
    }

    // ---- 版面 ----

    private void layoutCells() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        int byH = (int) Math.floor(h / (double) buffer.rows / 1.18);
        int byW = (int) Math.floor(w / (double) buffer.cols / 0.6);
        int size = Math.max(6, Math.min(byH, byW));
        if (size != fontSizeFor || latin == null) {
            fontSizeFor = size;
            latin = new Font(Font.MONOSPACED, Font.PLAIN, size);
            // 中文、全形符號與框線字用介面的中文字型（Windows／macOS 都有），英數用等寬字型
            cjk = UiFonts.chinesePlain(size);
        }
        FontMetrics fm = getFontMetrics(latin);
        cellW = Math.max(4, Math.min(w / buffer.cols, Math.max(fm.charWidth('M'), (int) Math.ceil(size * 0.6))));
        cellH = Math.max(8, Math.min(h / buffer.rows, fm.getHeight()));
        ascent = Math.min(cellH - 1, fm.getAscent() + Math.max(0, (cellH - fm.getHeight()) / 2));
        originX = Math.max(0, (w - cellW * buffer.cols) / 2);
        originY = Math.max(0, (h - cellH * buffer.rows) / 2);
    }

    int cellWidth() {
        layoutCells();
        return cellW;
    }

    int cellHeight() {
        layoutCells();
        return cellH;
    }

    /** 滑鼠座標轉成 {欄, 列}；在畫面外回傳 {@code null}。 */
    int[] cellAt(int px, int py) {
        layoutCells();
        int c = (px - originX) / cellW;
        int r = (py - originY) / cellH;
        if (px < originX || py < originY || c >= buffer.cols || r >= buffer.rows) {
            return null;
        }
        return new int[] {c, r};
    }

    // ---- 畫圖 ----

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(DEFAULT_BG);
            g.fillRect(0, 0, getWidth(), getHeight());
            layoutCells();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            synchronized (buffer) {
                refreshUrls();
                for (int r = 0; r < buffer.rows; r++) {
                    for (int c = 0; c < buffer.cols; c++) {
                        paintCell(g, c, r);
                    }
                }
                paintUrls(g);
                paintCursor(g);
                paintComposition(g);
            }
            if (!connected && !placeholder.isEmpty()) {
                paintPlaceholder(g);
            }
        } finally {
            g.dispose();
        }
    }

    private void refreshUrls() {
        long v = buffer.version();
        if (v != urlVersion) {
            urlVersion = v;
            urls = UrlDetector.scan(buffer);
            if (hover != null && !urls.contains(hover)) {
                hover = null;
            }
        }
    }

    static Color fgColor(int attr) {
        int fg = TerminalBuffer.fg(attr);
        int bg = TerminalBuffer.bg(attr);
        int flags = TerminalBuffer.flags(attr);
        boolean bold = (flags & TerminalBuffer.FLAG_BOLD) != 0;
        int f = fg == TerminalBuffer.DEFAULT ? 7 : fg;
        if (bold && f < 8) {
            f += 8;
        }
        int b = bg == TerminalBuffer.DEFAULT ? 0 : bg;
        return (flags & TerminalBuffer.FLAG_REVERSE) != 0 ? PALETTE[b] : PALETTE[f];
    }

    static Color bgColor(int attr) {
        int fg = TerminalBuffer.fg(attr);
        int bg = TerminalBuffer.bg(attr);
        int flags = TerminalBuffer.flags(attr);
        boolean bold = (flags & TerminalBuffer.FLAG_BOLD) != 0;
        int f = fg == TerminalBuffer.DEFAULT ? 7 : fg;
        if (bold && f < 8) {
            f += 8;
        }
        int b = bg == TerminalBuffer.DEFAULT ? 0 : bg;
        return (flags & TerminalBuffer.FLAG_REVERSE) != 0 ? PALETTE[f] : PALETTE[b];
    }

    private void paintCell(Graphics2D g, int c, int r) {
        byte w = buffer.widthAt(c, r);
        if (w == TerminalBuffer.TRAIL) {
            return; // 由左格一起畫
        }
        int x = originX + c * cellW;
        int y = originY + r * cellH;
        int attr = buffer.attrAt(c, r);
        int cp = buffer.charAt(c, r);
        if (w == TerminalBuffer.WIDE && c + 1 < buffer.cols) {
            int rightAttr = buffer.attrAt(c + 1, r);
            g.setColor(bgColor(attr));
            g.fillRect(x, y, cellW, cellH);
            g.setColor(bgColor(rightAttr));
            g.fillRect(x + cellW, y, cellW, cellH);
            if (rightAttr == attr || fgColor(attr).equals(fgColor(rightAttr))) {
                drawGlyph(g, cp, x, y, 2, fgColor(attr), attr);
            } else {
                // 雙色字：左右兩半各畫自己的顏色
                Shape old = g.getClip();
                g.clipRect(x, y, cellW, cellH);
                drawGlyph(g, cp, x, y, 2, fgColor(attr), attr);
                g.setClip(old);
                g.clipRect(x + cellW, y, cellW, cellH);
                drawGlyph(g, cp, x, y, 2, fgColor(rightAttr), rightAttr);
                g.setClip(old);
            }
            return;
        }
        g.setColor(bgColor(attr));
        g.fillRect(x, y, cellW, cellH);
        drawGlyph(g, cp, x, y, 1, fgColor(attr), attr);
    }

    private void drawGlyph(Graphics2D g, int cp, int x, int y, int cells, Color fg, int attr) {
        if (cp == ' ' || cp == 0) {
            if ((TerminalBuffer.flags(attr) & TerminalBuffer.FLAG_UNDERLINE) != 0) {
                g.setColor(fg);
                g.fillRect(x, y + cellH - 2, cellW * cells, 1);
            }
            return;
        }
        g.setColor(fg);
        int width = cellW * cells;
        if (drawBlock(g, cp, x, y, width)) {
            return;
        }
        Font f = cells == 1 && latin.canDisplay(cp) ? latin : cjk;
        g.setFont(f);
        String s = new String(Character.toChars(cp));
        FontMetrics fm = g.getFontMetrics(f);
        int gw = fm.stringWidth(s);
        int gx = x + Math.max(0, (width - gw) / 2);
        if (gw > width) {
            gx = x;
        }
        g.drawString(s, gx, y + ascent);
        if ((TerminalBuffer.flags(attr) & TerminalBuffer.FLAG_UNDERLINE) != 0) {
            g.fillRect(x, y + cellH - 2, width, 1);
        }
    }

    /** 方塊字（▁▂▃▄▅▆▇█▏▎▍▌▋▊▉▀▐）直接畫矩形、常用框線字直接畫線，ANSI 圖與表格才會密合。 */
    private boolean drawBlock(Graphics2D g, int cp, int x, int y, int width) {
        if (cp >= 0x2500 && cp <= 0x2570 && drawBox(g, cp, x, y, width)) {
            return true;
        }
        if (cp >= 0x2581 && cp <= 0x2588) {
            int eighths = cp - 0x2580;
            int h = Math.round(cellH * eighths / 8f);
            g.fillRect(x, y + cellH - h, width, h);
            return true;
        }
        if (cp >= 0x2589 && cp <= 0x258f) {
            int eighths = 0x2590 - cp;
            g.fillRect(x, y, Math.round(width * eighths / 8f), cellH);
            return true;
        }
        if (cp == 0x2580) {
            g.fillRect(x, y, width, cellH / 2);
            return true;
        }
        if (cp == 0x2590) {
            g.fillRect(x + width / 2, y, width - width / 2, cellH);
            return true;
        }
        if (cp == 0x2594) {
            g.fillRect(x, y, width, Math.max(1, cellH / 8));
            return true;
        }
        if (cp == 0x2595) {
            int w = Math.max(1, width / 8);
            g.fillRect(x + width - w, y, w, cellH);
            return true;
        }
        return false;
    }

    /**
     * 框線字：依字元決定中心往上下左右哪幾個方向出線（細、粗、雙線），線一路畫到格子邊緣，
     * 相鄰的框線字才會接起來。不認得的框線字回傳 {@code false} 交給字型畫。
     */
    private boolean drawBox(Graphics2D g, int cp, int x, int y, int width) {
        // 每個字：上、下、左、右（0 無、1 細、2 粗、3 雙）
        int[] d = boxArms(cp);
        if (d == null) {
            return false;
        }
        Shape oldClip = g.getClip();
        g.clipRect(x, y, width, cellH);
        int cx = x + width / 2;
        int cy = y + cellH / 2;
        int thin = Math.max(1, cellH / 16);
        int thick = Math.max(2, cellH / 8);
        int gap = Math.max(2, cellH / 7);
        // 上下
        arm(g, d[0], cx, y, cx, cy, thin, thick, gap, true);
        arm(g, d[1], cx, cy, cx, y + cellH, thin, thick, gap, true);
        // 左右
        arm(g, d[2], x, cy, cx, cy, thin, thick, gap, false);
        arm(g, d[3], cx, cy, x + width, cy, thin, thick, gap, false);
        g.setClip(oldClip);
        return true;
    }

    private static void arm(Graphics2D g, int kind, int x1, int y1, int x2, int y2, int thin, int thick, int gap,
                            boolean vertical) {
        if (kind == 0) {
            return;
        }
        int w = kind == 2 ? thick : thin;
        if (kind == 3) {
            for (int off : new int[] {-gap / 2 - thin / 2, gap / 2 - thin / 2 + (gap % 2)}) {
                if (vertical) {
                    g.fillRect(x1 + off, Math.min(y1, y2) - thin, thin, Math.abs(y2 - y1) + thin * 2);
                } else {
                    g.fillRect(Math.min(x1, x2) - thin, y1 + off, Math.abs(x2 - x1) + thin * 2, thin);
                }
            }
            return;
        }
        if (vertical) {
            g.fillRect(x1 - w / 2, Math.min(y1, y2) - w / 2, w, Math.abs(y2 - y1) + w);
        } else {
            g.fillRect(Math.min(x1, x2) - w / 2, y1 - w / 2, Math.abs(x2 - x1) + w, w);
        }
    }

    /** 常用框線字的上、下、左、右線型。 */
    static int[] boxArms(int cp) {
        switch (cp) {
            case 0x2500: return new int[] {0, 0, 1, 1}; // ─
            case 0x2501: return new int[] {0, 0, 2, 2}; // ━
            case 0x2502: return new int[] {1, 1, 0, 0}; // │
            case 0x2503: return new int[] {2, 2, 0, 0}; // ┃
            case 0x250c: return new int[] {0, 1, 0, 1}; // ┌
            case 0x250f: return new int[] {0, 2, 0, 2}; // ┏
            case 0x2510: return new int[] {0, 1, 1, 0}; // ┐
            case 0x2513: return new int[] {0, 2, 2, 0}; // ┓
            case 0x2514: return new int[] {1, 0, 0, 1}; // └
            case 0x2517: return new int[] {2, 0, 0, 2}; // ┗
            case 0x2518: return new int[] {1, 0, 1, 0}; // ┘
            case 0x251b: return new int[] {2, 0, 2, 0}; // ┛
            case 0x251c: return new int[] {1, 1, 0, 1}; // ├
            case 0x2523: return new int[] {2, 2, 0, 2}; // ┣
            case 0x2524: return new int[] {1, 1, 1, 0}; // ┤
            case 0x252b: return new int[] {2, 2, 2, 0}; // ┫
            case 0x252c: return new int[] {0, 1, 1, 1}; // ┬
            case 0x2533: return new int[] {0, 2, 2, 2}; // ┳
            case 0x2534: return new int[] {1, 0, 1, 1}; // ┴
            case 0x253b: return new int[] {2, 0, 2, 2}; // ┻
            case 0x253c: return new int[] {1, 1, 1, 1}; // ┼
            case 0x254b: return new int[] {2, 2, 2, 2}; // ╋
            case 0x2550: return new int[] {0, 0, 3, 3}; // ═
            case 0x2551: return new int[] {3, 3, 0, 0}; // ║
            case 0x2554: return new int[] {0, 3, 0, 3}; // ╔
            case 0x2557: return new int[] {0, 3, 3, 0}; // ╗
            case 0x255a: return new int[] {3, 0, 0, 3}; // ╚
            case 0x255d: return new int[] {3, 0, 3, 0}; // ╝
            case 0x2560: return new int[] {3, 3, 0, 3}; // ╠
            case 0x2563: return new int[] {3, 3, 3, 0}; // ╣
            case 0x2566: return new int[] {0, 3, 3, 3}; // ╦
            case 0x2569: return new int[] {3, 0, 3, 3}; // ╩
            case 0x256c: return new int[] {3, 3, 3, 3}; // ╬
            case 0x256d: return new int[] {0, 1, 0, 1}; // ╭
            case 0x256e: return new int[] {0, 1, 1, 0}; // ╮
            case 0x256f: return new int[] {1, 0, 1, 0}; // ╯
            case 0x2570: return new int[] {1, 0, 0, 1}; // ╰
            default: return null;
        }
    }

    private void paintUrls(Graphics2D g) {
        for (UrlDetector.Span s : urls) {
            int x = originX + s.startCol * cellW;
            int y = originY + s.row * cellH;
            g.setColor(s == hover ? URL_COLOR.brighter() : URL_COLOR);
            g.fillRect(x, y + cellH - 2, (s.endCol - s.startCol) * cellW, 1);
        }
    }

    private void paintCursor(Graphics2D g) {
        if (!connected || !buffer.cursorVisible()) {
            return;
        }
        int c = buffer.cursorX();
        int r = buffer.cursorY();
        int x = originX + c * cellW;
        int y = originY + r * cellH;
        g.setColor(new Color(0xc0, 0xc0, 0xc0));
        if (isFocusOwner()) {
            g.fillRect(x, y + cellH - Math.max(2, cellH / 6), cellW, Math.max(2, cellH / 6));
        } else {
            g.drawRect(x, y, cellW - 1, cellH - 1);
        }
    }

    /** 組字中的文字（#1678）：從游標處開始畫，白底黑字加底線；超出右邊就往左挪，不換行。 */
    private void paintComposition(Graphics2D g) {
        String text = composed;
        if (text.isEmpty()) {
            return;
        }
        int cells = compositionCells(text);
        int startCol = Math.max(0, Math.min(buffer.cursorX(), buffer.cols - cells));
        int x = originX + startCol * cellW;
        int y = originY + Math.min(buffer.cursorY(), buffer.rows - 1) * cellH;
        g.setColor(new Color(0xff, 0xff, 0xe0));
        g.fillRect(x, y, Math.min(cells, buffer.cols) * cellW, cellH);
        g.setColor(Color.BLACK);
        int cx = x;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            int w = CellWidth.isWide(cp) ? 2 : 1;
            Font f = w == 2 || !latin.canDisplay(cp) ? cjk : latin;
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            String ch = new String(Character.toChars(cp));
            int dx = Math.max(0, (w * cellW - fm.stringWidth(ch)) / 2);
            g.drawString(ch, cx + dx, y + ascent);
            cx += w * cellW;
        }
        g.fillRect(x, y + cellH - 2, Math.min(cells, buffer.cols) * cellW, 1);
    }

    static int compositionCells(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            n += CellWidth.isWide(cp) ? 2 : 1;
        }
        return n;
    }

    private void paintPlaceholder(Graphics2D g) {
        Font f = UiFonts.chinesePlain(Math.max(12, Math.min(18, cellH)));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        String[] lines = placeholder.split("\n");
        int total = lines.length * (fm.getHeight() + 4);
        int y = (getHeight() - total) / 2 + fm.getAscent();
        g.setColor(new Color(0xa0, 0xa0, 0xa0));
        for (String line : lines) {
            g.drawString(line, (getWidth() - fm.stringWidth(line)) / 2, y);
            y += fm.getHeight() + 4;
        }
    }

    // ---- 輸入 ----

    /** 輸入法組字中（#1678）：這時按鍵交給輸入法，不送 BBS。 */
    boolean isComposing() {
        return !composed.isEmpty();
    }

    String composedText() {
        return composed;
    }

    private void clearComposition() {
        if (!composed.isEmpty()) {
            composed = "";
            repaint();
        }
    }

    @Override
    public InputMethodRequests getInputMethodRequests() {
        return imeRequests;
    }

    /** 游標所在格（元件座標）；選字窗貼在這格下方。 */
    Rectangle cursorBounds() {
        layoutCells();
        int c = Math.max(0, Math.min(buffer.cursorX(), buffer.cols - 1));
        int r = Math.max(0, Math.min(buffer.cursorY(), buffer.rows - 1));
        return new Rectangle(originX + c * cellW, originY + r * cellH, cellW, cellH);
    }

    /** 給輸入法的游標位置（螢幕座標）；元件還沒顯示時回元件座標。 */
    Rectangle textLocation(TextHitInfo offset) {
        Rectangle r = cursorBounds();
        if (offset != null && !composed.isEmpty()) {
            int idx = Math.max(0, Math.min(offset.getInsertionIndex(), composed.length()));
            int cells = compositionCells(composed.substring(0, idx));
            r.x = Math.min(r.x + cells * cellW, originX + (buffer.cols - 1) * cellW);
        }
        if (isShowing()) {
            Point p = getLocationOnScreen();
            r.translate(p.x, p.y);
        }
        return r;
    }

    /** 處理輸入法文字：確認的部分送出（依站台編碼由 textSender 轉），其餘當組字中預覽。 */
    void handleInputMethodText(AttributedCharacterIterator text, int committedCount) {
        StringBuilder commit = new StringBuilder();
        StringBuilder rest = new StringBuilder();
        if (text != null) {
            int i = 0;
            for (char ch = text.first(); ch != CharacterIterator.DONE; ch = text.next(), i++) {
                (i < committedCount ? commit : rest).append(ch);
            }
        }
        if (commit.length() > 0 && textSender != null) {
            textSender.accept(commit.toString());
        }
        composed = rest.toString();
        repaint();
    }

    private final class Ime implements InputMethodListener {
        @Override
        public void inputMethodTextChanged(InputMethodEvent e) {
            handleInputMethodText(e.getText(), e.getCommittedCharacterCount());
            e.consume();
        }

        @Override
        public void caretPositionChanged(InputMethodEvent e) {
            repaint();
            e.consume();
        }
    }

    private final class ImeRequests implements InputMethodRequests {
        private final AttributedCharacterIterator empty = new AttributedString("").getIterator();

        @Override
        public Rectangle getTextLocation(TextHitInfo offset) {
            return textLocation(offset);
        }

        @Override
        public TextHitInfo getLocationOffset(int x, int y) {
            return null;
        }

        @Override
        public int getInsertPositionOffset() {
            return 0;
        }

        @Override
        public AttributedCharacterIterator getCommittedText(int beginIndex, int endIndex,
                AttributedCharacterIterator.Attribute[] attributes) {
            return empty;
        }

        @Override
        public int getCommittedTextLength() {
            return 0;
        }

        @Override
        public AttributedCharacterIterator cancelLatestCommittedText(AttributedCharacterIterator.Attribute[] attributes) {
            return null;
        }

        @Override
        public AttributedCharacterIterator getSelectedText(AttributedCharacterIterator.Attribute[] attributes) {
            return empty;
        }
    }

    private void send(byte[] data) {
        if (data != null && data.length > 0 && sender != null) {
            sender.accept(data);
        }
    }

    void paste() {
        try {
            Object v = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (v instanceof String && textSender != null && !((String) v).isEmpty()) {
                textSender.accept((String) v);
            }
        } catch (Exception ignored) {
            // 剪貼簿不是文字：不動作
        }
    }

    private final class Keys extends KeyAdapter {
        @Override
        public void keyPressed(KeyEvent e) {
            if (isComposing()) {
                return; // 組字中：方向鍵、Enter、Esc、退格交給輸入法
            }
            int mods = e.getModifiersEx();
            boolean ctrl = (mods & InputEvent.CTRL_DOWN_MASK) != 0;
            boolean shift = (mods & InputEvent.SHIFT_DOWN_MASK) != 0;
            boolean meta = (mods & InputEvent.META_DOWN_MASK) != 0;
            if ((ctrl && shift && e.getKeyCode() == KeyEvent.VK_V) || (shift && e.getKeyCode() == KeyEvent.VK_INSERT)
                    || (meta && e.getKeyCode() == KeyEvent.VK_V)) {
                paste();
                e.consume();
                return;
            }
            byte[] b = KeyEncoder.pressed(e.getKeyCode(), mods);
            if (b != null) {
                send(b);
                e.consume();
            }
        }

        @Override
        public void keyTyped(KeyEvent e) {
            if (isComposing()) {
                return;
            }
            char c = e.getKeyChar();
            if (KeyEncoder.isTypedText(c, e.getModifiersEx()) && textSender != null) {
                textSender.accept(String.valueOf(c));
                e.consume();
            }
        }
    }

    private final class Mouse extends MouseAdapter {
        @Override
        public void mousePressed(MouseEvent e) {
            requestFocusInWindow();
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            int[] cell = cellAt(e.getX(), e.getY());
            if (cell == null || e.getButton() != MouseEvent.BUTTON1) {
                return;
            }
            UrlDetector.Span s = urlAt(cell[0], cell[1]);
            if (s != null && urlOpener != null) {
                urlOpener.accept(s.url);
            }
        }

        @Override
        public void mouseMoved(MouseEvent e) {
            int[] cell = cellAt(e.getX(), e.getY());
            UrlDetector.Span s = cell == null ? null : urlAt(cell[0], cell[1]);
            if (s != hover) {
                hover = s;
                setCursor(s == null ? Cursor.getDefaultCursor() : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setToolTipText(s == null ? null : s.url);
                repaint();
            }
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            if (!connected) {
                return;
            }
            int notches = e.getWheelRotation();
            boolean page = (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK)) != 0;
            byte[] key = notches < 0 ? (page ? KeyEncoder.PAGE_UP : KeyEncoder.UP)
                    : (page ? KeyEncoder.PAGE_DOWN : KeyEncoder.DOWN);
            for (int i = 0; i < Math.min(5, Math.abs(notches)); i++) {
                send(key);
            }
            e.consume();
        }
    }

    UrlDetector.Span urlAt(int c, int r) {
        synchronized (buffer) {
            refreshUrls();
            for (UrlDetector.Span s : urls) {
                if (s.contains(c, r)) {
                    return s;
                }
            }
        }
        return null;
    }
}
