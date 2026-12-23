package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.List;

/**
 * 變更檔案的改動（差異）檢視：等寬字型的 {@link JTextPane}（不可編輯，可選取後 Ctrl+C 複製），
 * 左邊舊／新行號；新增行綠底、刪除行紅底、hunk 標頭強調色、檔頭資訊淡色。
 * 淺色（經典灰底）與深色（BBS 深黑）主題各有一組配色；選取文字時整段改用選取底色＋選取字色，確保看得清楚。
 * 顯示行數上限 {@link #MAX_SHOW_LINES}，超過只顯示前段並註明已截斷，避免畫面卡住。
 */
final class DiffView extends JPanel {

    static final String EMPTY_TEXT = "在「目前變更的檔案」選一個檔案，按「查看改動」或雙擊該列";
    static final String LOADING_TEXT = "讀取改動中…";
    static final String BINARY_TEXT = "二進位檔案，無法顯示文字差異";
    /** 畫面最多顯示的差異行數。 */
    static final int MAX_SHOW_LINES = 3000;

    /** 差異檢視配色：淺色主題用淡紅／淡綠底；深色主題用深紅／深綠底＋亮字。 */
    static final class Palette {
        final Color addBg;
        final Color delBg;
        final Color addFg;
        final Color delFg;
        final Color hunkBg;
        final Color hunkFg;
        final Color metaFg;
        final Color noteFg;
        final Color gutterFg;
        final Color text;

        Palette(boolean dark) {
            if (dark) {
                addBg = new Color(0x12, 0x33, 0x1E);
                delBg = new Color(0x3D, 0x16, 0x1A);
                addFg = new Color(0x86, 0xEF, 0xAC);
                delFg = new Color(0xFC, 0xA5, 0xA5);
                hunkBg = new Color(0x14, 0x24, 0x3B);
                hunkFg = new Color(0x7D, 0xD3, 0xFC);
                metaFg = new Color(0xA8, 0xB4, 0xC4);
                noteFg = new Color(0xF5, 0xE0, 0x50);
                gutterFg = new Color(0x8F, 0x9E, 0xB3);
                text = new Color(0xF1, 0xF5, 0xF9);
            } else {
                addBg = new Color(0xDD, 0xF7, 0xDD);
                delBg = new Color(0xFC, 0xDE, 0xDE);
                addFg = new Color(0x00, 0x5A, 0x00);
                delFg = new Color(0xA0, 0x00, 0x00);
                hunkBg = new Color(0xEC, 0xEE, 0xF6);
                hunkFg = new Color(0x1D, 0x4E, 0x89);
                metaFg = new Color(0x55, 0x55, 0x55);
                noteFg = new Color(0x70, 0x50, 0x00);
                gutterFg = new Color(0x66, 0x66, 0x66);
                text = Color.BLACK;
            }
        }
    }

    static boolean darkTheme() {
        return StateColors.luminance(CandyTheme.FIELD) < 0.179;
    }

    private final Palette colors = new Palette(darkTheme());
    private final JLabel title = new JLabel(EMPTY_TEXT);
    private final JLabel subtitle = new JLabel(" ");
    private final JTextPane pane = new JTextPane() {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            // 長行不換行，改用水平捲軸；內容比視窗窄時仍撐滿寬度
            return getParent() == null || getUI().getPreferredSize(this).width <= getParent().getWidth();
        }
    };
    private final Font mono = monoFont();
    private GitDiff current;
    private String plainText = "";

    DiffView() {
        super(new BorderLayout(0, 4));
        setOpaque(false);
        title.setFont(UiFonts.chineseBold(13));
        title.setForeground(CandyTheme.INK);
        subtitle.setFont(UiFonts.chinesePlain(12));
        subtitle.setForeground(CandyTheme.MUTED);
        JPanel head = new JPanel(new BorderLayout(0, 2));
        head.setOpaque(false);
        head.add(title, BorderLayout.NORTH);
        head.add(subtitle, BorderLayout.SOUTH);
        pane.setEditable(false);
        pane.setFont(mono);
        pane.setBackground(CandyTheme.FIELD);
        pane.setForeground(CandyTheme.INK);
        pane.setSelectionColor(CandyTheme.ROW_SELECT);
        pane.setSelectedTextColor(CandyTheme.PINK_INK);
        pane.setCaretColor(CandyTheme.INK);
        pane.getCaret().setVisible(false);
        pane.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JScrollPane sp = new JScrollPane(pane);
        sp.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        sp.getViewport().setBackground(CandyTheme.FIELD);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.getHorizontalScrollBar().setUnitIncrement(24);
        add(head, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        setMessage(EMPTY_TEXT);
    }

    private static Font monoFont() {
        try {
            for (String fam : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
                if (fam.equalsIgnoreCase("Noto Sans Mono CJK TC")) {
                    return new Font(fam, Font.PLAIN, 13);
                }
            }
        } catch (Throwable ignored) {
            // 沒有圖形環境就用預設等寬字型
        }
        return new Font(Font.MONOSPACED, Font.PLAIN, 13);
    }

    static String statusText(GitStatus.Change c) {
        if (c.untracked()) {
            return "未追蹤";
        }
        String base = c.label();
        if (c.staged() && c.unstaged()) {
            return base + "（已暫存＋未暫存）";
        }
        if ("更名".equals(base)) {
            base = "重新命名";
        } else if ("刪除".equals(base)) {
            base = "已刪除";
        }
        if (c.staged()) {
            return base.startsWith("已暫存") ? base : "已暫存・" + base;
        }
        if ("修改".equals(base)) {
            return "已修改";
        }
        if ("刪除".equals(base)) {
            return "已刪除";
        }
        return base;
    }

    static String pathText(GitStatus.Change c) {
        return c.renamed() ? c.oldPath() + " → " + c.newPath() : c.newPath();
    }

    /** 只顯示一行說明（讀取中、沒有選檔案、讀取失敗）。 */
    void setMessage(String text) {
        current = null;
        title.setText(text);
        title.setToolTipText(null);
        subtitle.setText(" ");
        plainText = "";
        pane.setText("");
    }

    void showChange(GitStatus.Change c, GitDiff diff) {
        current = diff;
        title.setText(pathText(c));
        title.setToolTipText(pathText(c));
        StringBuilder sub = new StringBuilder("狀態：").append(statusText(c));
        int add = diff.count(GitDiff.Kind.ADD);
        int del = diff.count(GitDiff.Kind.DEL);
        if (!diff.binary && (add > 0 || del > 0)) {
            sub.append("　新增 ").append(add).append(" 行・刪除 ").append(del).append(" 行");
        }
        boolean cut = diff.truncated || diff.lines.size() > MAX_SHOW_LINES;
        if (cut) {
            sub.append("　（內容太大，已截斷）");
        }
        subtitle.setText(sub.toString());
        render(diff, cut);
    }

    private SimpleAttributeSet attr(Color fg, Color bg) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        StyleConstants.setFontFamily(a, mono.getFamily());
        StyleConstants.setFontSize(a, mono.getSize());
        StyleConstants.setForeground(a, StateColors.ensureContrast(fg, bg == null ? CandyTheme.FIELD : bg, StateColors.MIN_CONTRAST));
        if (bg != null) {
            StyleConstants.setBackground(a, bg);
        }
        return a;
    }

    private void render(GitDiff diff, boolean cut) {
        StyledDocument doc = new DefaultStyledDocument();
        StringBuilder plain = new StringBuilder();
        int digits = 3;
        for (GitDiff.Line l : diff.lines) {
            digits = Math.max(digits, String.valueOf(Math.max(l.oldNo, l.newNo)).length());
        }
        List<GitDiff.Line> lines = diff.lines;
        int limit = Math.min(lines.size(), MAX_SHOW_LINES);
        try {
            for (int i = 0; i < limit; i++) {
                GitDiff.Line l = lines.get(i);
                appendLine(doc, plain, l, digits, diff.binary);
            }
            if (lines.size() > MAX_SHOW_LINES) {
                String note = "（內容太大，只顯示前 " + MAX_SHOW_LINES + " 行，已截斷）";
                doc.insertString(doc.getLength(), note + "\n", attr(colors.noteFg, null));
                plain.append(note).append('\n');
            }
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
        pane.setDocument(doc);
        pane.setCaretPosition(0);
        plainText = plain.toString();
    }

    private void appendLine(StyledDocument doc, StringBuilder plain, GitDiff.Line l, int digits, boolean binary)
            throws BadLocationException {
        boolean numbered = l.kind == GitDiff.Kind.ADD || l.kind == GitDiff.Kind.DEL || l.kind == GitDiff.Kind.CTX;
        Color bg = null;
        Color fg;
        switch (l.kind) {
            case ADD:
                bg = colors.addBg;
                fg = colors.addFg;
                break;
            case DEL:
                bg = colors.delBg;
                fg = colors.delFg;
                break;
            case HUNK:
                bg = colors.hunkBg;
                fg = colors.hunkFg;
                break;
            case META:
                fg = colors.metaFg;
                break;
            case NOTE:
                fg = colors.noteFg;
                break;
            default:
                fg = colors.text;
                break;
        }
        if (numbered) {
            String g = pad(l.oldNo, digits) + " " + pad(l.newNo, digits) + " │ ";
            doc.insertString(doc.getLength(), g, attr(colors.gutterFg, bg));
            plain.append(g);
        }
        String body;
        String text = l.text.replace("\t", "    ");
        if (binary && l.kind == GitDiff.Kind.NOTE && l.text.startsWith("二進位檔案")) {
            int p = l.text.indexOf('（');
            body = BINARY_TEXT + (p >= 0 ? l.text.substring(p) : "");
        } else if (l.kind == GitDiff.Kind.ADD) {
            body = "+ " + text;
        } else if (l.kind == GitDiff.Kind.DEL) {
            body = "- " + text;
        } else if (l.kind == GitDiff.Kind.CTX) {
            body = "  " + text;
        } else {
            body = text;
        }
        doc.insertString(doc.getLength(), body, attr(fg, bg));
        plain.append(body);
        // 行底色延伸到行尾：補空白讓底色看起來是整條
        doc.insertString(doc.getLength(), "\n", attr(fg, bg));
        plain.append('\n');
    }

    private static String pad(int n, int digits) {
        if (n <= 0) {
            return " ".repeat(digits);
        }
        String s = String.valueOf(n);
        return " ".repeat(Math.max(0, digits - s.length())) + s;
    }

    GitDiff currentForTest() {
        return current;
    }

    String titleForTest() {
        return title.getText();
    }

    String subtitleForTest() {
        return subtitle.getText();
    }

    String plainTextForTest() {
        return plainText;
    }

    JTextPane paneForTest() {
        return pane;
    }

    Palette colorsForTest() {
        return colors;
    }
}
