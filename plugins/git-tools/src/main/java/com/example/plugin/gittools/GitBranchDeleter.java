package com.example.plugin.gittools;

import com.example.ui.CandyTextField;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「刪除分支…」對話框（#1893）：列出本機分支（目前所在的分支不列出），
 * 可勾選「同時刪除遠端分支」（預設不勾，只有這個分支在遠端有同名分支時才能勾）。
 * 只在使用者按下按鈕之後出現，不搶焦點、不出聲；分支清單在背景載入（#1454）。
 */
final class GitBranchDeleter {

    static final String TITLE = "刪除分支";
    static final String DELETE_ACTION = "刪除";
    static final String CANCEL_ACTION = "取消";
    static final String REMOTE_LABEL = "同時刪除遠端分支";
    static final String LOADING_TEXT = "載入中…";
    static final String PICK_HINT = "選一個要刪除的本機分支（目前所在的分支不能刪）：";
    static final String NO_REMOTE_TEXT = "這個分支在遠端沒有同名的分支，只會刪除本機分支";
    static final String FORCE_TITLE = "分支尚未合併";
    static final String FORCE_ACTION = "仍要刪除";

    private GitBranchDeleter() {
    }

    /** 對話框內容；畫面、截圖與測試共用。 */
    static final class DeleterView {
        final JPanel panel;
        final JLabel hint = new JLabel(LOADING_TEXT);
        final CandyTextField filter = new CandyTextField("", 24);
        final DefaultListModel<GitBranch> model = new DefaultListModel<>();
        final JList<GitBranch> list = new JList<>(model);
        final JCheckBox remoteBox = new JCheckBox(REMOTE_LABEL, false);
        final JLabel remoteInfo = new JLabel(" ");
        private List<GitBranch> deletable = new ArrayList<>();
        private List<GitBranch> remote = new ArrayList<>();
        private JButton okButton;
        private boolean loaded;

        DeleterView() {
            Font font = UiFonts.chinesePlain(13);
            hint.setFont(font);
            filter.setFont(font);
            filter.setToolTipText("輸入分支名稱的一部分（不分大小寫）");
            list.setFont(font);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            remoteBox.setFont(font);
            remoteBox.setOpaque(false);
            remoteBox.setEnabled(false);
            remoteInfo.setFont(UiFonts.chinesePlain(12));
            remoteInfo.setBorder(BorderFactory.createEmptyBorder(0, 22, 0, 0));
            filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    refill();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    refill();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    refill();
                }
            });
            list.addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    onSelection();
                }
            });
            JScrollPane scroll = new JScrollPane(list);
            scroll.setPreferredSize(new Dimension(420, 180));
            JPanel north = new JPanel(new BorderLayout(0, 4));
            north.setOpaque(false);
            north.add(hint, BorderLayout.NORTH);
            north.add(filter, BorderLayout.CENTER);
            JPanel south = new JPanel(new BorderLayout(0, 2));
            south.setOpaque(false);
            south.add(remoteBox, BorderLayout.NORTH);
            south.add(remoteInfo, BorderLayout.CENTER);
            panel = new JPanel(new BorderLayout(0, 6));
            panel.setOpaque(false);
            panel.add(north, BorderLayout.NORTH);
            panel.add(scroll, BorderLayout.CENTER);
            panel.add(south, BorderLayout.SOUTH);
        }

        void bindOk(JButton ok) {
            this.okButton = ok;
            ok.setEnabled(false);
        }

        /** 背景載入完成：填入可刪的分支（排除目前所在的分支）。 */
        void setData(BranchLoad.Data data) {
            String current = data.status == null ? null : data.status.branch;
            deletable = GitService.deletableBranches(data.local, current);
            remote = data.remote == null ? new ArrayList<>() : new ArrayList<>(data.remote);
            loaded = true;
            hint.setText(deletable.isEmpty() ? "沒有可以刪除的分支（目前所在的分支不能刪）" : PICK_HINT);
            refill();
        }

        void setError(String text) {
            loaded = false;
            hint.setText("載入失敗：" + (text == null ? "" : text));
            model.clear();
            onSelection();
        }

        private void refill() {
            String q = filter.getText() == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
            GitBranch keep = list.getSelectedValue();
            model.clear();
            for (GitBranch b : deletable) {
                if (q.isEmpty() || b.name.toLowerCase(Locale.ROOT).contains(q)) {
                    model.addElement(b);
                }
            }
            if (keep != null && model.contains(keep)) {
                list.setSelectedValue(keep, true);
            } else if (!model.isEmpty()) {
                list.setSelectedIndex(0);
            }
            onSelection();
        }

        private void onSelection() {
            GitBranch sel = list.getSelectedValue();
            GitBranch counterpart = sel == null ? null : GitService.remoteCounterpart(remote, sel.name);
            if (sel == null) {
                remoteBox.setEnabled(false);
                remoteBox.setSelected(false);
                remoteInfo.setText(" ");
            } else if (counterpart == null) {
                remoteBox.setEnabled(false);
                remoteBox.setSelected(false);
                remoteInfo.setText(NO_REMOTE_TEXT);
                remoteBox.setToolTipText("只有遠端有同名分支時才能一併刪除");
            } else {
                remoteBox.setEnabled(true);
                remoteInfo.setText("勾選後會再執行 git push " + counterpart.name.substring(0, counterpart.name.indexOf('/'))
                        + " --delete " + counterpart.localName);
                remoteBox.setToolTipText("刪掉本機分支後，一併刪掉遠端的 " + counterpart.name);
            }
            if (okButton != null) {
                okButton.setEnabled(loaded && sel != null);
            }
        }

        /** 目前的選擇；沒選分支回 null。 */
        DeleteBranchRequest request() {
            GitBranch sel = list.getSelectedValue();
            if (sel == null) {
                return null;
            }
            GitBranch counterpart = GitService.remoteCounterpart(remote, sel.name);
            String ref = remoteBox.isSelected() && remoteBox.isEnabled() && counterpart != null ? counterpart.name : null;
            return new DeleteBranchRequest(sel.name, ref);
        }
    }

    static DeleteBranchRequest show(Component parent, BranchLoad load) {
        DeleterView view = new DeleterView();
        JButton ok = new JButton(DELETE_ACTION);
        JButton cancel = new JButton(CANCEL_ACTION);
        view.bindOk(ok);
        load.whenDone(() -> {
            if (load.data() == null) {
                view.setError(load.error());
            } else {
                view.setData(load.data());
            }
        });
        boolean accepted = GitBranchPicker.runDialog(parent, TITLE, view.panel, ok, cancel, view.filter);
        return accepted ? view.request() : null;
    }

    /** 警告內容：分支有尚未合併的 commit，強制刪除後可能找不回來。 */
    static JPanel createForceView(String branch) {
        JLabel msg = new JLabel("<html>分支「" + escape(branch) + "」有尚未合併的 commit。<br>"
                + "強制刪除後，這些 commit 可能找不回來。<br>確定要刪除這個分支嗎？</html>");
        msg.setFont(UiFonts.chinesePlain(13));
        msg.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(msg, BorderLayout.CENTER);
        panel.setPreferredSize(new Dimension(420, 90));
        return panel;
    }

    /** 預設選「取消」；只有使用者明確按「仍要刪除」才回 true。 */
    static boolean confirmForce(Component parent, String branch) {
        Object[] options = {FORCE_ACTION, CANCEL_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, createForceView(branch), FORCE_TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, CANCEL_ACTION);
        return choice == 0;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
