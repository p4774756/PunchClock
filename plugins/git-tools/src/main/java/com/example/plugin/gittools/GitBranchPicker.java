package com.example.plugin.gittools;

import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 切換分支的選單與「有未提交變更」確認框（#1432）。
 * 只在使用者按下「切換分支…」之後才出現，不搶焦點、不出聲。
 */
final class GitBranchPicker {

    static final String SWITCH_ACTION = "切換";
    static final String CANCEL_ACTION = "取消";
    static final String REMOTE_CHECKBOX = "也列出遠端分支";
    static final String STASH_ACTION = "先 stash 再切";
    static final String CARRY_ACTION = "帶著變更切";
    static final String PICK_TITLE = "切換分支";
    static final String DIRTY_TITLE = "還有未提交的變更";

    private GitBranchPicker() {
    }

    /** 選分支的內容區（清單＋遠端勾選），對話框與截圖共用。 */
    static PickerView createPickerView(List<GitBranch> local, List<GitBranch> remote, String current) {
        return new PickerView(local == null ? List.of() : local, remote == null ? List.of() : remote, current);
    }

    static JPanel createDirtyView(String current, String target, int changeCount) {
        Font font = UiFonts.chinesePlain(13);
        String cur = current == null || current.isEmpty() ? "（未知）" : current;
        String dest = target == null || target.isEmpty() ? "（未知）" : target;
        JLabel msg = new JLabel("<html>目前在「" + escape(cur) + "」，還有 "
                + Math.max(0, changeCount) + " 項未提交的變更。<br>要切換到「"
                + escape(dest) + "」嗎？不會強制覆蓋衝突的變更。</html>");
        msg.setFont(font);
        msg.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(msg, BorderLayout.CENTER);
        panel.setPreferredSize(new Dimension(420, 90));
        return panel;
    }

    static GitBranch showPicker(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
        PickerView view = createPickerView(local, remote, current);
        if (view.model.isEmpty()) {
            UiFonts.showWarning(parent, "這個專案目前沒有可以切換的分支。", PICK_TITLE);
            return null;
        }
        Object[] options = {SWITCH_ACTION, CANCEL_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, view.panel, PICK_TITLE,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, CANCEL_ACTION);
        if (choice != 0) {
            return null;
        }
        return view.list.getSelectedValue();
    }

    static BranchSwitchAsker.DirtyChoice showDirty(Component parent, String current, String target, int changeCount) {
        JPanel body = createDirtyView(current, target, changeCount);
        Object[] options = {STASH_ACTION, CARRY_ACTION, CANCEL_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, body, DIRTY_TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, CANCEL_ACTION);
        if (choice == 0) {
            return BranchSwitchAsker.DirtyChoice.STASH;
        }
        if (choice == 1) {
            return BranchSwitchAsker.DirtyChoice.CARRY;
        }
        return BranchSwitchAsker.DirtyChoice.CANCEL;
    }

    static final class PickerView {
        final JPanel panel;
        final JList<GitBranch> list;
        final JCheckBox remoteBox;
        final DefaultListModel<GitBranch> model = new DefaultListModel<>();
        private final List<GitBranch> local;
        private final List<GitBranch> remote;
        private final String current;
        private final Set<String> localNames;

        PickerView(List<GitBranch> local, List<GitBranch> remote, String current) {
            this.local = local;
            this.remote = remote;
            this.current = current;
            this.localNames = new LinkedHashSet<>();
            for (GitBranch b : local) {
                localNames.add(b.localName);
            }
            Font font = UiFonts.chinesePlain(13);
            list = new JList<>(model);
            list.setFont(font);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer((lst, value, index, selected, focus) -> {
                JLabel l = new JLabel(value == null ? "" : value.listLabel(current, localNames));
                l.setOpaque(true);
                l.setFont(font);
                l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
                l.setBackground(selected ? lst.getSelectionBackground() : lst.getBackground());
                l.setForeground(selected ? lst.getSelectionForeground() : lst.getForeground());
                return l;
            });
            refill(false);
            JScrollPane scroll = new JScrollPane(list);
            scroll.setPreferredSize(new Dimension(420, 200));
            remoteBox = new JCheckBox(REMOTE_CHECKBOX);
            remoteBox.setFont(font);
            remoteBox.setOpaque(false);
            remoteBox.setEnabled(!remote.isEmpty());
            if (remote.isEmpty()) {
                remoteBox.setToolTipText("目前沒有已抓下來的遠端分支（可先 fetch）");
            } else {
                remoteBox.setToolTipText("一併列出已經 fetch 下來的遠端分支，選了會建立同名本機追蹤分支再切過去");
            }
            remoteBox.addActionListener(e -> refill(remoteBox.isSelected()));
            panel = new JPanel(new BorderLayout(0, 6));
            panel.setOpaque(false);
            JLabel hint = new JLabel("選一個要切過去的分支：");
            hint.setFont(font);
            panel.add(hint, BorderLayout.NORTH);
            panel.add(scroll, BorderLayout.CENTER);
            panel.add(remoteBox, BorderLayout.SOUTH);
        }

        void setShowRemotes(boolean on) {
            remoteBox.setSelected(on);
            refill(on);
        }

        private void refill(boolean includeRemote) {
            GitBranch selected = list.getSelectedValue();
            model.clear();
            for (GitBranch b : local) {
                model.addElement(b);
            }
            if (includeRemote) {
                for (GitBranch b : remote) {
                    model.addElement(b);
                }
            }
            if (selected != null && model.contains(selected)) {
                list.setSelectedValue(selected, true);
                return;
            }
            GitBranch firstOther = null;
            for (int i = 0; i < model.size(); i++) {
                GitBranch b = model.get(i);
                if (!b.remote && b.localName.equals(current)) {
                    continue;
                }
                firstOther = b;
                break;
            }
            if (firstOther != null) {
                list.setSelectedValue(firstOther, true);
            } else if (!model.isEmpty()) {
                list.setSelectedIndex(0);
            }
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 實際畫面用的詢問實作。 */
    static final class SwingAsker implements BranchSwitchAsker {
        @Override
        public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
            return showPicker(parent, local, remote, current);
        }

        @Override
        public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
            return showDirty(parent, current, target, changeCount);
        }
    }
}
