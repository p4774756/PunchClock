package com.example.plugin.gittools;

import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import java.awt.FlowLayout;
import java.awt.Window;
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
        DefaultListModel<GitBranch> model = new DefaultListModel<>();
        final JLabel hint;
        private List<GitBranch> local;
        private List<GitBranch> remote;
        private String current;
        private Set<String> localNames;

        PickerView(List<GitBranch> local, List<GitBranch> remote, String current) {
            this.local = local;
            this.remote = remote;
            this.current = current;
            this.localNames = namesOf(local);
            Font font = UiFonts.chinesePlain(13);
            list = new JList<>(model);
            list.setFont(font);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer((lst, value, index, selected, focus) -> {
                JLabel l = new JLabel(value == null ? "" : value.listLabel(this.current, this.localNames));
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
            hint = new JLabel("選一個要切過去的分支：");
            hint.setFont(font);
            panel.add(hint, BorderLayout.NORTH);
            panel.add(scroll, BorderLayout.CENTER);
            panel.add(remoteBox, BorderLayout.SOUTH);
        }

        void setShowRemotes(boolean on) {
            remoteBox.setSelected(on);
            refill(on);
        }

        /** 還沒載入完：只顯示「載入中…」，不放任何分支。 */
        void setLoading() {
            hint.setText("載入中…");
            remoteBox.setEnabled(false);
            list.setModel(new DefaultListModel<>());
        }

        void setError(String message) {
            hint.setText("載入失敗：" + message);
            remoteBox.setEnabled(false);
            list.setModel(new DefaultListModel<>());
        }

        /** 背景載入完成後填入清單（EDT）。 */
        void setData(List<GitBranch> local, List<GitBranch> remote, String current) {
            this.local = local == null ? List.of() : local;
            this.remote = remote == null ? List.of() : remote;
            this.current = current;
            this.localNames = namesOf(this.local);
            hint.setText("選一個要切過去的分支：");
            remoteBox.setEnabled(!this.remote.isEmpty());
            remoteBox.setToolTipText(this.remote.isEmpty()
                    ? "目前沒有已抓下來的遠端分支（可先 fetch）"
                    : "一併列出已經 fetch 下來的遠端分支，選了會建立同名本機追蹤分支再切過去");
            refill(remoteBox.isSelected());
        }

        /** 先在清單外建好完整 model 再一次換上，不在 EDT 逐筆 addElement 觸發重繪。 */
        private void refill(boolean includeRemote) {
            GitBranch selected = list.getSelectedValue();
            DefaultListModel<GitBranch> next = new DefaultListModel<>();
            List<GitBranch> all = new ArrayList<>(local);
            if (includeRemote) {
                all.addAll(remote);
            }
            next.addAll(all);
            model = next;
            list.setModel(next);
            if (selected != null && next.contains(selected)) {
                list.setSelectedValue(selected, true);
                return;
            }
            GitBranch firstOther = null;
            for (int i = 0; i < next.size(); i++) {
                GitBranch b = next.get(i);
                if (!b.remote && b.localName.equals(current)) {
                    continue;
                }
                firstOther = b;
                break;
            }
            if (firstOther != null) {
                list.setSelectedValue(firstOther, true);
            } else if (!next.isEmpty()) {
                list.setSelectedIndex(0);
            }
        }
    }

    private static Set<String> namesOf(List<GitBranch> local) {
        Set<String> names = new LinkedHashSet<>();
        for (GitBranch b : local) {
            names.add(b.localName);
        }
        return names;
    }

    /** 對話框先打開、分支清單在背景載入後填入（#1454）。切換後回傳選到的分支，取消回 null。 */
    static GitBranch showPickerLoading(Component parent, BranchLoad load) {
        PickerView view = new PickerView(List.of(), List.of(), "");
        view.setLoading();
        JButton ok = new JButton(SWITCH_ACTION);
        JButton cancel = new JButton(CANCEL_ACTION);
        ok.setEnabled(false);
        view.list.addListSelectionListener(e -> ok.setEnabled(load.data() != null && view.list.getSelectedValue() != null));
        load.whenDone(() -> {
            if (load.data() == null) {
                view.setError(load.error());
            } else {
                BranchLoad.Data d = load.data();
                view.setData(d.local, d.remote, d.status.branch);
                if (view.model.isEmpty()) {
                    view.hint.setText("這個專案目前沒有可以切換的分支。");
                }
            }
            ok.setEnabled(load.data() != null && view.list.getSelectedValue() != null);
        });
        boolean accepted = runDialog(parent, PICK_TITLE, view.panel, ok, cancel);
        return accepted ? view.list.getSelectedValue() : null;
    }

    /** 簡單的 modal 對話框：回傳是否按下確定。只在使用者按鈕之後出現。 */
    static boolean runDialog(Component parent, String title, JPanel body, JButton ok, JButton cancel) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        boolean[] accepted = {false};
        ok.addActionListener(e -> {
            accepted[0] = true;
            dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(ok);
        buttons.add(cancel);
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        content.add(body, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return accepted[0];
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
        public boolean opensDialogFirst() {
            return true;
        }

        @Override
        public GitBranch chooseBranchLoading(Component parent, BranchLoad load) {
            return showPickerLoading(parent, load);
        }

        @Override
        public NewBranchRequest askNewBranch(Component parent, BranchLoad load) {
            return GitBranchCreator.show(parent, load);
        }

        @Override
        public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
            return showDirty(parent, current, target, changeCount);
        }
    }
}
