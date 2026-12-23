package com.example.plugin.gittools;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;

/**
 * 「查看改動」視窗：顯示 Patch 分頁選取的變更檔案差異（非強制回應，可一邊看一邊換選別的檔案）。
 * 讀取與過期結果保護在 {@link FileDiffLoader}。
 */
final class FileDiffDialog extends JDialog {

    static final String TITLE = "查看改動";

    interface Loader {
        GitDiff load(Path dir, GitStatus.Change c) throws Exception;
    }

    private final DiffView view = new DiffView();
    private final FileDiffLoader logic;

    FileDiffDialog(Window owner, Loader loader) {
        super(owner, TITLE, Dialog.ModalityType.MODELESS);
        logic = new FileDiffLoader(view, loader);
        JPanel root = new JPanel(new BorderLayout(0, 6));
        root.setBackground(CandyTheme.PANEL);
        root.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        root.add(view, BorderLayout.CENTER);
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setOpaque(false);
        JLabel tip = new JLabel("可選取文字後按 Ctrl+C 複製");
        tip.setFont(UiFonts.chinesePlain(12));
        tip.setForeground(CandyTheme.MUTED);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.setOpaque(false);
        CandyButton close = new CandyButton("關閉", CandyButton.Variant.SECONDARY);
        close.setFont(UiFonts.chinesePlain(12));
        close.addActionListener(e -> setVisible(false));
        right.add(close);
        bar.add(tip, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        root.add(bar, BorderLayout.SOUTH);
        setContentPane(root);
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeDiff");
        root.getActionMap().put("closeDiff", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                setVisible(false);
            }
        });
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        setSize(new Dimension(760, 560));
        setMinimumSize(new Dimension(420, 300));
        setLocationRelativeTo(owner);
    }

    void show(Path dir, GitStatus.Change c) {
        logic.show(dir, c);
    }

    /** 清單重新整理後更新視窗內容（視窗沒開就不做事）。 */
    void refreshIfShowing(Path dir, List<GitStatus.Change> changes, GitStatus.Change selected) {
        if (isVisible()) {
            logic.refresh(dir, changes, selected);
        }
    }

    void disposeWorker() {
        logic.shutdown();
        dispose();
    }

    DiffView viewForTest() {
        return view;
    }
}
