package com.example.plugin.gittools;

import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;

/** 刪除本機分支前的兩種確認對話框：一般刪除確認、未合併時的強制刪除確認。預設都停在「取消」。 */
final class GitBranchConfirm {

    static final String DELETE_TITLE = "刪除分支";
    static final String DELETE_ACTION = "刪除";
    static final String FORCE_TITLE = "分支尚未合併";
    static final String FORCE_ACTION = "強制刪除";
    static final String CANCEL_ACTION = "取消";

    private GitBranchConfirm() {
    }

    static String deleteText(String branch) {
        return "<html>確定要刪除本機分支「<b>" + escape(branch) + "</b>」嗎？<br>"
                + "只會刪除本機分支，不會動到遠端分支，也不會刪除任何檔案。</html>";
    }

    static String forceText(String branch) {
        return "<html>分支「<b>" + escape(branch) + "</b>」有尚未合併的 commit，還沒有刪除。<br>"
                + "強制刪除（git branch -D）後，這些 commit 可能找不回來。<br>確定要強制刪除這個分支嗎？</html>";
    }

    static JPanel view(String html) {
        JLabel msg = new JLabel(html);
        msg.setFont(UiFonts.chinesePlain(13));
        msg.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(msg, BorderLayout.CENTER);
        return panel;
    }

    static boolean confirmDelete(Component parent, String branch) {
        Object[] options = {DELETE_ACTION, CANCEL_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, view(deleteText(branch)), DELETE_TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, CANCEL_ACTION);
        return choice == 0;
    }

    static boolean confirmForce(Component parent, String branch) {
        Object[] options = {FORCE_ACTION, CANCEL_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, view(forceText(branch)), FORCE_TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, CANCEL_ACTION);
        return choice == 0;
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
