package com.example.plugin.gittools;

import com.example.ui.UiFonts;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 「建立分支…」對話框（#1503）：新分支名稱、起點（目前位置／分支／標籤／commit）、建立後是否切換過去。
 * 名稱與起點邊打邊檢查，錯誤直接寫在對話框內，不彈窗、不出聲；分支清單在背景載入（#1454）。
 */
final class GitBranchCreator {

    static final String TITLE = "建立分支";
    static final String CREATE_ACTION = "建立";
    static final String CANCEL_ACTION = "取消";
    static final String SWITCH_AFTER_LABEL = "建立後切換過去";
    static final String LOADING_TEXT = "載入中…";
    static final Color ERROR_COLOR = new Color(0xB0, 0x00, 0x20);

    private GitBranchCreator() {
    }

    /** 對話框內容；畫面、截圖與測試共用。 */
    static final class CreatorView {
        final JPanel panel;
        final JTextField nameField = new com.example.ui.CandyTextField("", 24);
        final JComboBox<String> startBox = new JComboBox<>();
        final JCheckBox switchBox = new JCheckBox(SWITCH_AFTER_LABEL, true);
        final JLabel message = new JLabel(" ");
        final JLabel startHint = new JLabel(" ");
        private Set<String> existing = new LinkedHashSet<>();
        private boolean loaded;
        private JButton okButton;

        CreatorView() {
            Font font = UiFonts.chinesePlain(13);
            nameField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            startBox.setEditable(true);
            startBox.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            startBox.setModel(new DefaultComboBoxModel<>(new String[] {"HEAD"}));
            switchBox.setFont(font);
            switchBox.setOpaque(false);
            message.setFont(font);
            message.setForeground(ERROR_COLOR);
            startHint.setFont(UiFonts.chinesePlain(12));
            startHint.setForeground(new Color(0x40, 0x40, 0x40));
            nameField.setToolTipText("新分支名稱，例如 feature/login 或 fix-1503");
            startBox.setToolTipText("HEAD 是目前位置；可選分支，或輸入標籤、commit SHA、HEAD~1");

            panel = new JPanel(new GridBagLayout());
            panel.setOpaque(false);
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(3, 2, 3, 2);
            c.anchor = GridBagConstraints.WEST;
            c.gridx = 0;
            c.gridy = 0;
            JLabel nameLabel = new JLabel("新分支名稱：");
            nameLabel.setFont(font);
            panel.add(nameLabel, c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            panel.add(nameField, c);
            c.gridx = 0;
            c.gridy = 1;
            c.fill = GridBagConstraints.NONE;
            c.weightx = 0;
            JLabel startLabel = new JLabel("從哪裡建立：");
            startLabel.setFont(font);
            panel.add(startLabel, c);
            c.gridx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            panel.add(startBox, c);
            c.gridx = 1;
            c.gridy = 2;
            panel.add(startHint, c);
            c.gridy = 3;
            panel.add(switchBox, c);
            c.gridy = 4;
            panel.add(message, c);
            panel.setPreferredSize(new Dimension(440, 190));

            DocumentListener revalidate = new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    validateNow();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    validateNow();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    validateNow();
                }
            };
            nameField.getDocument().addDocumentListener(revalidate);
            startEditor().getDocument().addDocumentListener(revalidate);
            startBox.addActionListener(e -> validateNow());
            message.setText(LOADING_TEXT);
            message.setForeground(new Color(0x40, 0x40, 0x40));
        }

        private JTextField startEditor() {
            return (JTextField) startBox.getEditor().getEditorComponent();
        }

        void bindOk(JButton ok) {
            this.okButton = ok;
            validateNow();
        }

        /** 背景載入完成：填入起點清單與已存在的分支名稱。 */
        void setData(BranchLoad.Data data) {
            existing = new LinkedHashSet<>();
            for (GitBranch b : data.local) {
                existing.add(b.localName);
            }
            LinkedHashSet<String> items = new LinkedHashSet<>();
            items.add("HEAD");
            for (GitBranch b : data.local) {
                items.add(b.name);
            }
            for (GitBranch b : data.remote) {
                items.add(b.name);
            }
            String typed = startEditor().getText();
            startBox.setModel(new DefaultComboBoxModel<>(items.toArray(new String[0])));
            startBox.setSelectedItem(typed.isBlank() ? "HEAD" : typed);
            String cur = data.status == null ? "" : data.status.branch;
            startHint.setText(cur == null || cur.isEmpty() ? " " : "HEAD ＝ 目前所在的 " + cur);
            loaded = true;
            validateNow();
        }

        void setError(String text) {
            loaded = false;
            showError("載入失敗：" + text);
            if (okButton != null) {
                okButton.setEnabled(false);
            }
        }

        private void showError(String text) {
            message.setForeground(ERROR_COLOR);
            message.setText(text == null || text.isEmpty() ? " " : text);
        }

        /** 目前輸入的錯誤說明；沒有錯（可建立）回 null，還沒輸入回 ""。 */
        String problem() {
            if (!loaded) {
                return LOADING_TEXT;
            }
            String nameErr = GitService.validateBranchName(nameField.getText(), existing);
            if (nameErr != null) {
                return nameErr;
            }
            return GitService.validateStartPoint(startEditor().getText());
        }

        void validateNow() {
            String p = problem();
            if (!loaded) {
                message.setForeground(new Color(0x40, 0x40, 0x40));
                message.setText(LOADING_TEXT);
            } else {
                showError(p == null ? " " : p);
            }
            if (okButton != null) {
                okButton.setEnabled(loaded && p == null);
            }
        }

        NewBranchRequest request() {
            String start = startEditor().getText();
            return new NewBranchRequest(nameField.getText().trim(), start, switchBox.isSelected());
        }
    }

    static NewBranchRequest show(Component parent, BranchLoad load) {
        CreatorView view = new CreatorView();
        JButton ok = new JButton(CREATE_ACTION);
        JButton cancel = new JButton(CANCEL_ACTION);
        view.bindOk(ok);
        load.whenDone(() -> {
            if (load.data() == null) {
                view.setError(load.error());
            } else {
                view.setData(load.data());
            }
        });
        boolean accepted = GitBranchPicker.runDialog(parent, TITLE, view.panel, ok, cancel);
        return accepted ? view.request() : null;
    }
}
