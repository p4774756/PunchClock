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
 * 「合併分支…」對話框（#1916）：選一個本機或遠端分支，合併進目前分支；可勾「允許快轉」。
 * 衝突提示只提供「放棄合併」，不在 App 裡解衝突。只在使用者按下按鈕之後出現，不搶焦點、不出聲。
 */
final class GitMergeDialog {

    static final String TITLE = "合併分支";
    static final String MERGE_ACTION = "合併";
    static final String CANCEL_ACTION = "取消";
    static final String REMOTE_CHECKBOX = "也列出遠端分支";
    static final String FF_CHECKBOX = "允許快轉（可以時不另外產生合併提交）";
    static final String LOADING_TEXT = "載入中…";
    static final String CONFLICT_TITLE = "合併發生衝突";
    static final String ABORT_ACTION = "放棄合併";

    private GitMergeDialog() {
    }

    /** 某個分支會帶進來幾個 commit（在背景呼叫）。 */
    interface IncomingCounter {
        int count(String branch);
    }

    /** 對話框內容；畫面、截圖與測試共用。 */
    static final class MergeView {
        final JPanel panel;
        final JLabel hint = new JLabel(LOADING_TEXT);
        final CandyTextField filter = new CandyTextField("", 24);
        final DefaultListModel<GitBranch> model = new DefaultListModel<>();
        final JList<GitBranch> list = new JList<>(model);
        final JCheckBox remoteBox = new JCheckBox(REMOTE_CHECKBOX, true);
        final JCheckBox ffBox = new JCheckBox(FF_CHECKBOX, false);
        final JLabel info = new JLabel(" ");
        private List<GitBranch> local = new ArrayList<>();
        private List<GitBranch> remote = new ArrayList<>();
        private String current = "";
        private JButton okButton;
        private boolean loaded;
        private IncomingCounter counter;
        private int incoming = -1;
        private String incomingFor;
        private int countGeneration;

        MergeView() {
            Font font = UiFonts.chinesePlain(13);
            hint.setFont(font);
            filter.setFont(font);
            filter.setToolTipText("輸入分支名稱的一部分（不分大小寫）");
            list.setFont(font);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer((lst, value, index, selected, focus) -> {
                JLabel l = new JLabel(value == null ? "" : value.remote ? value.name + "（遠端）" : value.name);
                l.setOpaque(true);
                l.setFont(font);
                l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
                l.setBackground(selected ? lst.getSelectionBackground() : lst.getBackground());
                l.setForeground(selected ? lst.getSelectionForeground() : lst.getForeground());
                return l;
            });
            remoteBox.setFont(font);
            remoteBox.setOpaque(false);
            remoteBox.setToolTipText("一併列出已經 fetch 下來的遠端分支");
            ffBox.setFont(font);
            ffBox.setOpaque(false);
            ffBox.setToolTipText("不勾：一定產生一個合併提交（git merge --no-ff）。勾選：目前分支沒有新 commit 時直接快轉");
            info.setFont(UiFonts.chinesePlain(12));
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
            remoteBox.addActionListener(e -> refill());
            list.addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    onSelection();
                }
            });
            JScrollPane scroll = new JScrollPane(list);
            scroll.setPreferredSize(new Dimension(440, 180));
            JPanel north = new JPanel(new BorderLayout(0, 4));
            north.setOpaque(false);
            north.add(hint, BorderLayout.NORTH);
            north.add(filter, BorderLayout.CENTER);
            JPanel south = new JPanel(new BorderLayout(0, 2));
            south.setOpaque(false);
            south.add(remoteBox, BorderLayout.NORTH);
            JPanel south2 = new JPanel(new BorderLayout(0, 2));
            south2.setOpaque(false);
            south2.add(ffBox, BorderLayout.NORTH);
            south2.add(info, BorderLayout.CENTER);
            south.add(south2, BorderLayout.CENTER);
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

        void setCounter(IncomingCounter c) {
            this.counter = c;
        }

        String current() {
            return current;
        }

        /** 背景載入完成：列出本機分支（目前分支除外）與遠端分支。 */
        void setData(BranchLoad.Data data) {
            local = data.local == null ? new ArrayList<>() : new ArrayList<>(data.local);
            remote = data.remote == null ? new ArrayList<>() : new ArrayList<>(data.remote);
            current = data.status == null || data.status.detached ? "" : data.status.branch;
            loaded = true;
            hint.setText("把選取的分支合併進「" + (current.isEmpty() ? "目前分支" : current) + "」：");
            remoteBox.setEnabled(!remote.isEmpty());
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
            for (GitBranch b : local) {
                if (!b.name.equals(current) && (q.isEmpty() || b.name.toLowerCase(Locale.ROOT).contains(q))) {
                    model.addElement(b);
                }
            }
            if (remoteBox.isSelected()) {
                for (GitBranch b : remote) {
                    if (b.name.endsWith("/HEAD") || b.name.equals("HEAD")) {
                        continue;
                    }
                    if (q.isEmpty() || b.name.toLowerCase(Locale.ROOT).contains(q)) {
                        model.addElement(b);
                    }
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
            if (okButton != null) {
                okButton.setEnabled(loaded && sel != null);
            }
            if (sel == null) {
                info.setText(loaded && model.isEmpty() ? "沒有可以合併的其他分支" : " ");
                return;
            }
            if (counter == null) {
                info.setText(" ");
                return;
            }
            if (sel.name.equals(incomingFor)) {
                showIncoming(sel.name, incoming);
                return;
            }
            info.setText("計算中…");
            final int gen = ++countGeneration;
            final String name = sel.name;
            final IncomingCounter c = counter;
            Thread t = new Thread(() -> {
                int n = c.count(name);
                javax.swing.SwingUtilities.invokeLater(() -> {
                    if (gen != countGeneration) {
                        return;
                    }
                    incoming = n;
                    incomingFor = name;
                    showIncoming(name, n);
                });
            }, "git-tools-merge-count");
            t.setDaemon(true);
            t.start();
        }

        private void showIncoming(String name, int n) {
            if (n < 0) {
                info.setText(" ");
            } else if (n == 0) {
                info.setText(name + " 沒有目前分支沒有的 commit（合併不會有變化）");
            } else {
                info.setText("合併 " + name + " 會帶進 " + n + " 個 commit");
            }
        }

        /** 截圖用：直接設定提示文字。 */
        void setInfoForTest(String text) {
            info.setText(text);
        }

        MergeBranchRequest request() {
            GitBranch sel = list.getSelectedValue();
            if (sel == null) {
                return null;
            }
            return new MergeBranchRequest(sel.name, ffBox.isSelected(), sel.name.equals(incomingFor) ? incoming : -1);
        }
    }

    static MergeBranchRequest show(Component parent, BranchLoad load, IncomingCounter counter) {
        MergeView view = new MergeView();
        view.setCounter(counter);
        JButton ok = new JButton(MERGE_ACTION);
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

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 衝突提示內容：列出衝突檔案，說明到編輯器解決。 */
    static JPanel createConflictView(String branch, List<String> conflicts) {
        StringBuilder sb = new StringBuilder("<html>合併");
        if (branch != null && !branch.isEmpty()) {
            sb.append("「").append(escape(branch)).append("」");
        }
        sb.append("時發生衝突，已停在合併中。<br>");
        if (conflicts == null || conflicts.isEmpty()) {
            sb.append("合併沒有完成。<br>");
        } else {
            sb.append("衝突檔案（").append(conflicts.size()).append("）：<br>");
            int max = 12;
            for (int i = 0; i < conflicts.size() && i < max; i++) {
                sb.append("　・").append(escape(conflicts.get(i))).append("<br>");
            }
            if (conflicts.size() > max) {
                sb.append("　…另外 ").append(conflicts.size() - max).append(" 個<br>");
            }
        }
        sb.append("<br>要自己解決的話，請到編輯器修改衝突檔案並儲存，<br>再回到這裡輸入訊息按 commit 完成合併。<br>")
                .append("「放棄合併」會回到合併前的狀態（git merge --abort）。</html>");
        JLabel msg = new JLabel(sb.toString());
        msg.setFont(UiFonts.chinesePlain(13));
        msg.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(msg, BorderLayout.CENTER);
        return panel;
    }

    /**
     * 衝突提示：只提供「放棄合併」；直接關閉（Esc 或關閉鈕）＝留在合併中，之後可在分支列 commit 完成或放棄。
     * @return true＝使用者選了放棄合併
     */
    static boolean showConflict(Component parent, String branch, List<String> conflicts) {
        Object[] options = {ABORT_ACTION};
        int choice = JOptionPane.showOptionDialog(parent, createConflictView(branch, conflicts), CONFLICT_TITLE,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, ABORT_ACTION);
        return choice == 0;
    }
}
