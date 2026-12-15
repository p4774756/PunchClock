package com.example.plugin.gittools;

import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;

/**
 * 「清理瘦身…」確認對話框（#1893）：用白話說明會做什麼、不會動什麼、清完救不回來的是什麼。
 * 只在使用者按下按鈕之後出現，不搶焦點、不出聲。
 */
final class GitCleanupDialog {

    static final String TITLE = "清理瘦身";
    static final String START_ACTION = "開始清理";
    static final String CANCEL_ACTION = "取消";
    static final String AGGRESSIVE_LABEL = "深度壓縮（較慢）";
    static final String AGGRESSIVE_TIP = "gc 加上 --aggressive：壓得更緊，但大專案會跑比較久";

    static final String DOES_TEXT = "會清掉遠端已經刪除的 origin/ 追蹤分支、清空 reflog（操作紀錄），再把沒有任何分支指向的物件回收掉。";
    static final String SAFE_TEXT = "本機分支、commit，以及工作區還沒 commit 的修改都不會受影響。";
    static final String WARN_TEXT = "清完之後，刪掉的分支和舊 commit 就再也救不回來了；如果有存好幾筆 stash，較舊的那幾筆會被清掉，只留最新一筆。";

    static final int TEXT_WIDTH = 400;

    /** 逐字換行時需要幾行（和 JTextArea 的 lineWrap 一致：放不下就換行）。 */
    static int wrappedLines(String text, java.awt.FontMetrics fm, int width) {
        int lines = 1;
        int x = 0;
        for (int i = 0; i < text.length(); i++) {
            int w = fm.charWidth(text.charAt(i));
            if (x + w > width) {
                lines++;
                x = 0;
            }
            x += w;
        }
        return lines;
    }

    private GitCleanupDialog() {
    }

    /** 對話框內容；畫面、截圖與測試共用。 */
    static final class CleanupView {
        final JPanel panel;
        final JCheckBox aggressiveBox = new JCheckBox(AGGRESSIVE_LABEL, false);

        CleanupView() {
            Font font = UiFonts.chinesePlain(13);
            Font bold = UiFonts.chineseBold(13);
            JPanel box = new JPanel();
            box.setOpaque(false);
            box.setLayout(new javax.swing.BoxLayout(box, javax.swing.BoxLayout.Y_AXIS));
            addSection(box, "這個動作會：", DOES_TEXT, bold, font);
            addSection(box, "不會動到：", SAFE_TEXT, bold, font);
            addSection(box, "請先想清楚：", WARN_TEXT, bold, font);
            aggressiveBox.setFont(font);
            aggressiveBox.setOpaque(false);
            aggressiveBox.setToolTipText(AGGRESSIVE_TIP);
            panel = new JPanel(new BorderLayout(0, 4));
            panel.setOpaque(false);
            panel.add(box, BorderLayout.CENTER);
            panel.add(aggressiveBox, BorderLayout.SOUTH);
        }

        /** 用會換行的文字區（不是 HTML），中文字寬度才量得準，不會被切掉。 */
        private static void addSection(JPanel box, String title, String text, Font bold, Font font) {
            JLabel head = new JLabel(title);
            head.setFont(bold);
            head.setAlignmentX(Component.LEFT_ALIGNMENT);
            javax.swing.JTextArea area = new javax.swing.JTextArea("• " + text);
            area.setFont(font);
            area.setForeground(head.getForeground());
            area.setEditable(false);
            area.setFocusable(false);
            area.setOpaque(false);
            area.setLineWrap(true);
            area.setWrapStyleWord(false);
            area.setBorder(BorderFactory.createEmptyBorder(2, 0, 10, 0));
            area.setAlignmentX(Component.LEFT_ALIGNMENT);
            java.awt.FontMetrics fm = area.getFontMetrics(font);
            int h = wrappedLines(area.getText(), fm, TEXT_WIDTH) * fm.getHeight() + 12;
            area.setPreferredSize(new Dimension(TEXT_WIDTH, h));
            area.setMaximumSize(new Dimension(TEXT_WIDTH, h));
            box.add(head);
            box.add(area);
        }

        CleanupRequest request() {
            return new CleanupRequest(aggressiveBox.isSelected());
        }
    }

    /** 按「開始清理」回傳選擇；取消或關閉回 null。預設按鈕是「取消」。 */
    static CleanupRequest show(Component parent) {
        CleanupView view = new CleanupView();
        JButton ok = new JButton(START_ACTION);
        JButton cancel = new JButton(CANCEL_ACTION);
        boolean accepted = GitBranchPicker.runDialog(parent, TITLE, view.panel, ok, cancel, cancel);
        return accepted ? view.request() : null;
    }
}
