package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyTheme;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;

/**
 * 可收合的輸出區（#1596）：預設收合，標題列只顯示最後一行結果；點一下（或 Enter／空白鍵）展開完整紀錄。
 * 展開狀態記在外掛設定。失敗時維持收合，但最後一行用明顯的顏色標出來。
 */
final class OutputPane extends JPanel {

    static final String EXPANDED_KEY = "outputExpanded";
    static final String TITLE = "輸出";
    static final String EMPTY_TEXT = "（尚無輸出）";
    static final int EXPANDED_LOG_HEIGHT = 150;

    private final JTextArea log;
    private final JPanel header = new JPanel(new BorderLayout(6, 0));
    private final JLabel arrow = new JLabel();
    private final JLabel lastLine = new JLabel();
    private final JScrollPane scroll;
    private final GitToolsPrefs prefs;
    private boolean expanded;
    private Runnable onToggle = () -> { };

    OutputPane(JTextArea log, Font font, GitToolsPrefs prefs) {
        super(new BorderLayout(0, 2));
        this.log = log;
        this.prefs = prefs == null ? GitToolsPrefs.memory() : prefs;
        setOpaque(false);
        arrow.setFont(font);
        arrow.setForeground(CandyTheme.INK);
        lastLine.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        lastLine.setForeground(CandyTheme.INK);
        JLabel title = new JLabel(TITLE);
        title.setFont(font);
        title.setForeground(CandyTheme.INK);
        JPanel left = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
        left.setOpaque(false);
        left.add(arrow);
        left.add(title);
        header.add(left, BorderLayout.WEST);
        header.add(lastLine, BorderLayout.CENTER);
        header.setOpaque(true);
        header.setBackground(CandyTheme.PANEL);
        header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(CandyTheme.EDGE),
                BorderFactory.createEmptyBorder(2, 4, 2, 4)));
        header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        header.setFocusable(true);
        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) {
                    toggle();
                }
            }
        };
        addClick(header, click);
        header.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE) {
                    toggle();
                }
            }
        });

        scroll = new JScrollPane(log);
        scroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        scroll.setPreferredSize(new Dimension(300, EXPANDED_LOG_HEIGHT));
        add(header, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);

        expanded = "true".equalsIgnoreCase(this.prefs.get(EXPANDED_KEY, "false"));
        applyState();
        refreshLastLine();
    }

    private static void addClick(java.awt.Component c, MouseAdapter click) {
        c.addMouseListener(click);
        if (c instanceof java.awt.Container) {
            for (java.awt.Component k : ((java.awt.Container) c).getComponents()) {
                addClick(k, click);
            }
        }
    }

    void setOnToggle(Runnable r) {
        onToggle = r == null ? () -> { } : r;
    }

    boolean isExpanded() {
        return expanded;
    }

    void setExpanded(boolean on) {
        if (expanded == on) {
            return;
        }
        expanded = on;
        prefs.put(EXPANDED_KEY, Boolean.toString(on));
        applyState();
        onToggle.run();
    }

    void toggle() {
        setExpanded(!expanded);
    }

    private void applyState() {
        scroll.setVisible(expanded);
        arrow.setText(expanded ? "▾" : "▸");
        String tip = expanded ? "點一下收合輸出，只留最後一行" : "點一下展開完整輸出";
        header.setToolTipText(tip);
        revalidate();
        repaint();
    }

    /** 內容變了：更新標題列的最後一行；展開時捲到底。 */
    void refreshLastLine() {
        String line = lastNonEmptyLine(log.getText());
        lastLine.setText(line.isEmpty() ? EMPTY_TEXT : line);
        lastLine.setToolTipText(line.isEmpty() ? null : "<html>" + GitPanel.escapeHtml(line) + "</html>");
        boolean failed = looksFailed(line);
        Color bg = header.getBackground();
        lastLine.setForeground(StateColors.ensureContrast(failed ? new Color(0xA0, 0x10, 0x10) : CandyTheme.INK, bg, StateColors.MIN_CONTRAST));
        if (expanded) {
            log.setCaretPosition(log.getDocument().getLength());
        }
    }

    static String lastNonEmptyLine(String text) {
        if (text == null) {
            return "";
        }
        String[] lines = text.split("\\R", -1);
        for (int i = lines.length - 1; i >= 0; i--) {
            if (!lines[i].trim().isEmpty()) {
                return lines[i].trim();
            }
        }
        return "";
    }

    /** 這一行看起來是不是失敗（只影響最後一行的顏色，不會自動展開）。 */
    static boolean looksFailed(String line) {
        if (line == null) {
            return false;
        }
        String s = line.toLowerCase(Locale.ROOT);
        return s.contains("失敗") || s.contains("錯誤") || s.contains("衝突") || s.contains("error")
                || s.contains("fatal") || s.contains("rejected") || s.contains("conflict");
    }

    JLabel lastLineForTest() {
        return lastLine;
    }

    JPanel headerForTest() {
        return header;
    }

    boolean logVisibleForTest() {
        return scroll.isVisible();
    }
}
