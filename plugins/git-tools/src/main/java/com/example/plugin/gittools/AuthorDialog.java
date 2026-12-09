package com.example.plugin.gittools;

import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/** 作者設定框（#1570）：只寫這個專案（git config --local），不動全域設定。由使用者按「設定…」或 commit 前缺作者時開啟。 */
final class AuthorDialog {

    static final String TITLE = "commit 作者（只限這個專案）";

    /** 問作者；取消回 null，否則回 {名字, email}。 */
    interface Asker {
        String[] ask(Component parent, GitService.Author current, boolean beforeCommit);
    }

    private AuthorDialog() {
    }

    static final class Form {
        final JPanel panel = new JPanel(new GridBagLayout());
        final CandyTextField name = new CandyTextField("", 22);
        final CandyTextField email = new CandyTextField("", 22);

        Form(GitService.Author current, boolean beforeCommit) {
            panel.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(3, 3, 3, 3);
            c.anchor = GridBagConstraints.WEST;
            c.gridx = 0;
            c.gridy = 0;
            c.gridwidth = 2;
            JLabel hint = new JLabel(beforeCommit
                    ? "<html>這個專案和全域都還沒設定 commit 作者，請先填寫。<br>只會寫入這個專案（git config --local），不會改全域設定。</html>"
                    : "<html>只會寫入這個專案（git config --local），不會改全域設定。<br>其他專案照樣使用各自或全域的設定。</html>");
            hint.setFont(UiFonts.chinesePlain(12));
            hint.setForeground(CandyTheme.MUTED);
            panel.add(hint, c);
            c.gridwidth = 1;
            c.gridy = 1;
            panel.add(label("名字"), c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            panel.add(name, c);
            c.gridx = 0;
            c.gridy = 2;
            c.fill = GridBagConstraints.NONE;
            c.weightx = 0;
            panel.add(label("email"), c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            panel.add(email, c);
            if (current != null) {
                name.setText(current.name == null ? "" : current.name);
                email.setText(current.email == null ? "" : current.email);
            }
            name.setFont(UiFonts.chinesePlain(13));
            email.setFont(UiFonts.chinesePlain(13));
        }

        private static JLabel label(String t) {
            JLabel l = new JLabel(t);
            l.setFont(UiFonts.chineseBold(13));
            return l;
        }
    }

    /** 正式版：一般的確定／取消對話框（使用者自己按下才開，不會自己跳出來）。 */
    static final class SwingAsker implements Asker {
        @Override
        public String[] ask(Component parent, GitService.Author current, boolean beforeCommit) {
            Form f = new Form(current, beforeCommit);
            while (true) {
                int r = JOptionPane.showConfirmDialog(parent, f.panel, TITLE, JOptionPane.OK_CANCEL_OPTION,
                        JOptionPane.PLAIN_MESSAGE);
                if (r != JOptionPane.OK_OPTION) {
                    return null;
                }
                String n = f.name.getText().trim();
                String e = f.email.getText().trim();
                String err = validate(n, e);
                if (err == null) {
                    return new String[] {n, e};
                }
                UiFonts.showWarning(parent, err, TITLE);
            }
        }
    }

    static String validate(String name, String email) {
        if (name == null || name.trim().isEmpty()) {
            return "請填名字";
        }
        if (email == null || email.trim().isEmpty()) {
            return "請填 email";
        }
        String e = email.trim();
        if (!e.contains("@") || e.contains(" ") || e.startsWith("@") || e.endsWith("@")) {
            return "email 格式不正確";
        }
        return null;
    }
}
