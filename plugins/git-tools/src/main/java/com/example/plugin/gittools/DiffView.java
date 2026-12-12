package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * 差異檢視（#1570）：等寬字型、一行一列，左邊舊／新行號；刪除行紅底、新增行綠底、hunk 標頭淡色。
 * 長行水平捲動；可多選後 Ctrl+C 複製。選取列用深藍底白字，左邊保留一條紅／綠色條看得出是刪除或新增。
 */
final class DiffView extends JPanel {

    static final String EMPTY_TEXT = "點選檔案查看差異";
    static final Color ADD_BG = new Color(0xDD, 0xF7, 0xDD);
    static final Color DEL_BG = new Color(0xFC, 0xDE, 0xDE);
    static final Color HUNK_BG = new Color(0xEC, 0xEE, 0xF6);
    static final Color HUNK_FG = new Color(0x55, 0x5E, 0x80);
    static final Color META_FG = new Color(0x60, 0x60, 0x60);
    static final Color NOTE_FG = new Color(0x70, 0x50, 0x00);
    static final Color GUTTER_BG = new Color(0xF2, 0xF2, 0xF2);
    static final Color GUTTER_FG = new Color(0x70, 0x70, 0x70);
    static final Color ADD_MARK = new Color(0x2E, 0x8B, 0x2E);
    static final Color DEL_MARK = new Color(0xC0, 0x30, 0x30);

    private final JLabel title = new JLabel(EMPTY_TEXT);
    private final DefaultListModel<GitDiff.Line> model = new DefaultListModel<>();
    private final JList<GitDiff.Line> list = new JList<>(model);
    private final Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    private final LineRenderer renderer = new LineRenderer();
    private GitDiff current;

    DiffView() {
        super(new BorderLayout(0, 4));
        setOpaque(false);
        title.setFont(UiFonts.chineseBold(12));
        title.setForeground(CandyTheme.INK);
        list.setFont(mono);
        list.setBackground(CandyTheme.FIELD);
        list.setForeground(CandyTheme.INK);
        list.setSelectionBackground(CandyTheme.ROW_SELECT);
        list.setSelectionForeground(CandyTheme.PINK_INK);
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setCellRenderer(renderer);
        list.setFixedCellHeight(lineHeight());
        list.setFixedCellWidth(300);
        list.setToolTipText(null);
        JScrollPane sp = new JScrollPane(list);
        sp.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        sp.getViewport().setBackground(CandyTheme.FIELD);
        sp.getVerticalScrollBar().setUnitIncrement(lineHeight() * 3);
        sp.getHorizontalScrollBar().setUnitIncrement(24);
        add(title, BorderLayout.NORTH);
        add(sp, BorderLayout.CENTER);
        setMessage(EMPTY_TEXT);
    }

    private int lineHeight() {
        return getFontMetrics(mono).getHeight() + 2;
    }

    /** 只顯示一行說明（讀取中、沒有選檔案、讀取失敗）。 */
    void setMessage(String text) {
        current = null;
        title.setText(text);
        model.clear();
        list.setFixedCellWidth(300);
    }

    void setDiff(GitDiff diff) {
        current = diff;
        String t = diff.title;
        int add = diff.count(GitDiff.Kind.ADD);
        int del = diff.count(GitDiff.Kind.DEL);
        if (!diff.binary && (add > 0 || del > 0)) {
            t += "　+" + add + " −" + del;
        }
        if (diff.truncated) {
            t += "　（已截斷）";
        }
        title.setText(t);
        title.setToolTipText(diff.title);
        model.clear();
        int maxChars = 20;
        for (GitDiff.Line l : diff.lines) {
            model.addElement(l);
            maxChars = Math.max(maxChars, displayWidth(l.text));
        }
        renderer.setGutterDigits(gutterDigits(diff));
        FontMetrics fm = getFontMetrics(mono);
        list.setFixedCellWidth(renderer.gutterWidth(fm) + 16 + maxChars * fm.charWidth('m'));
        list.revalidate();
        if (!model.isEmpty()) {
            list.ensureIndexIsVisible(0);
        }
    }

    /** 全形字算兩格寬。 */
    static int displayWidth(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            w += cp == '\t' ? 4 : (cp >= 0x1100 && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN ? 2 : 1);
        }
        return w;
    }

    private static int gutterDigits(GitDiff d) {
        int max = 1;
        for (GitDiff.Line l : d.lines) {
            max = Math.max(max, Math.max(l.oldNo, l.newNo));
        }
        return Math.max(3, String.valueOf(max).length());
    }

    GitDiff currentForTest() {
        return current;
    }

    String titleForTest() {
        return title.getText();
    }

    JList<GitDiff.Line> listForTest() {
        return list;
    }

    /** 每列自己畫：行號欄＋前綴＋內容，速度快，幾千行也不卡。 */
    static final class LineRenderer extends JComponent implements ListCellRenderer<GitDiff.Line> {
        private GitDiff.Line line;
        private boolean selected;
        private Color selBg = CandyTheme.ROW_SELECT;
        private Color selFg = CandyTheme.PINK_INK;
        private Color fieldBg = CandyTheme.FIELD;
        private int digits = 3;

        void setGutterDigits(int d) {
            digits = d;
        }

        int gutterWidth(FontMetrics fm) {
            return (digits * 2 + 3) * fm.charWidth('0') + 8;
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends GitDiff.Line> list, GitDiff.Line value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            line = value;
            selected = isSelected;
            selBg = list.getSelectionBackground();
            selFg = list.getSelectionForeground();
            fieldBg = list.getBackground();
            setFont(list.getFont());
            return this;
        }

        static Color background(GitDiff.Kind k, Color field) {
            switch (k) {
                case ADD:
                    return ADD_BG;
                case DEL:
                    return DEL_BG;
                case HUNK:
                    return HUNK_BG;
                default:
                    return field;
            }
        }

        static Color foreground(GitDiff.Kind k) {
            switch (k) {
                case HUNK:
                    return HUNK_FG;
                case META:
                    return META_FG;
                case NOTE:
                    return NOTE_FG;
                default:
                    return CandyTheme.INK;
            }
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (line == null) {
                return;
            }
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            FontMetrics fm = g.getFontMetrics(getFont());
            int w = getWidth();
            int h = getHeight();
            int gutter = gutterWidth(fm);
            Color bg = selected ? selBg : background(line.kind, fieldBg);
            Color fg = StateColors.ensureContrast(selected ? selFg : foreground(line.kind), bg, StateColors.MIN_CONTRAST);
            Color gbg = selected ? selBg : GUTTER_BG;
            Color gfg = StateColors.ensureContrast(selected ? selFg : GUTTER_FG, gbg, StateColors.MIN_CONTRAST);
            g.setColor(bg);
            g.fillRect(0, 0, w, h);
            g.setColor(gbg);
            g.fillRect(0, 0, gutter, h);
            if (line.kind == GitDiff.Kind.ADD || line.kind == GitDiff.Kind.DEL) {
                g.setColor(line.kind == GitDiff.Kind.ADD ? ADD_MARK : DEL_MARK);
                g.fillRect(0, 0, 3, h);
            }
            int y = (h + fm.getAscent() - fm.getDescent()) / 2;
            int cw = fm.charWidth('0');
            g.setFont(getFont());
            g.setColor(gfg);
            if (line.oldNo > 0) {
                String s = String.valueOf(line.oldNo);
                g.drawString(s, 4 + (digits - s.length()) * cw, y);
            }
            if (line.newNo > 0) {
                String s = String.valueOf(line.newNo);
                g.drawString(s, 4 + (digits + 1 + digits - s.length()) * cw, y);
            }
            String prefix;
            switch (line.kind) {
                case ADD:
                    prefix = "+";
                    break;
                case DEL:
                    prefix = "-";
                    break;
                default:
                    prefix = " ";
                    break;
            }
            Font f = getFont();
            if (line.kind == GitDiff.Kind.NOTE) {
                f = UiFonts.chinesePlain(12);
            }
            g.setColor(fg);
            g.setFont(f);
            String text = line.text.replace("\t", "    ");
            if (line.kind == GitDiff.Kind.NOTE || line.kind == GitDiff.Kind.HUNK || line.kind == GitDiff.Kind.META) {
                // 標頭與說明可能含中文，用支援中文的字型畫
                g.setFont(line.kind == GitDiff.Kind.NOTE ? f : getFont());
                drawMixed(g, text, gutter + 6, y);
            } else {
                g.drawString(prefix, gutter + 4, y);
                drawMixed(g, text, gutter + 4 + cw + 2, y);
            }
            g.dispose();
        }

        /** 等寬字型缺中文字時改用中文字型畫那幾個字，避免出現方塊。 */
        private static void drawMixed(Graphics2D g, String text, int x, int y) {
            Font base = g.getFont();
            if (base.canDisplayUpTo(text) < 0) {
                g.drawString(text, x, y);
                return;
            }
            Font cjk = UiFonts.chinesePlain(base.getSize());
            int i = 0;
            while (i < text.length()) {
                int cp = text.codePointAt(i);
                int n = Character.charCount(cp);
                Font f = base.canDisplay(cp) ? base : cjk;
                g.setFont(f);
                String s = text.substring(i, i + n);
                g.drawString(s, x, y);
                x += g.getFontMetrics(f).stringWidth(s);
                i += n;
            }
            g.setFont(base);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(300, 16);
        }
    }
}
