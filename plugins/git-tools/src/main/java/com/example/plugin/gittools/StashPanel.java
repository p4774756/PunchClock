package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 「暫存」分頁（#1585）：列出 git stash list（名稱、分支、時間），點一筆沿用差異檢視看內容，
 * 「套用」（保留 stash）、「套用並刪除」（pop；衝突時 git 保留 stash，這裡顯示說明）、「刪除」（drop，先確認）。
 * 絕不自動丟棄；所有 git 動作在背景執行緒。
 */
final class StashPanel extends JPanel {

    static final String REFRESH_LABEL = "重新整理";
    static final String APPLY_LABEL = "套用";
    static final String POP_LABEL = "套用並刪除";
    static final String DROP_LABEL = "刪除";
    static final String EMPTY_TEXT = "沒有暫存的變更";

    /** 刪除前的確認；預設用確認對話框，測試可替換。 */
    interface Confirmer {
        boolean confirmDrop(Component parent, GitService.StashEntry entry);
    }

    private final GitService git;
    private final Consumer<String> log;
    private final Runnable onChanged;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "git-tools-stash");
        t.setDaemon(true);
        return t;
    });
    private final DefaultListModel<GitService.StashEntry> model = new DefaultListModel<>();
    private final JList<GitService.StashEntry> list = new JList<>(model);
    private final DiffView diffView = new DiffView();
    private final JLabel status = new JLabel(" ");
    /** 上一個操作的結果（成功／衝突說明），放在清單下方，不被重新讀取蓋掉。 */
    private final JLabel resultLabel = new JLabel(" ");
    private final CandyButton refreshButton;
    private final CandyButton applyButton;
    private final CandyButton popButton;
    private final CandyButton dropButton;
    private Confirmer confirmer = (parent, e) -> UiFonts.showConfirm(parent,
            "要刪除 " + e.ref + "「" + e.message + "」嗎？\n刪除後無法從這裡救回。", "刪除暫存",
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    private Path project;
    private int generation;
    private int diffGeneration;
    private int busy;

    StashPanel(GitService git, Consumer<String> log, Runnable onChanged) {
        super(new BorderLayout(0, 6));
        this.git = git;
        this.log = log == null ? s -> { } : log;
        this.onChanged = onChanged == null ? () -> { } : onChanged;
        setOpaque(false);
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        refreshButton = button(REFRESH_LABEL, CandyButton.Variant.SECONDARY, bold, "重新讀取暫存清單");
        applyButton = button(APPLY_LABEL, CandyButton.Variant.PRIMARY, bold, "git stash apply：套用到目前工作區，暫存仍保留");
        popButton = button(POP_LABEL, CandyButton.Variant.SECONDARY, bold,
                "git stash pop：套用後刪除；有衝突時會保留暫存");
        dropButton = button(DROP_LABEL, CandyButton.Variant.SECONDARY, bold, "git stash drop：刪除這筆暫存（會先確認）");
        refreshButton.addActionListener(e -> reload());
        applyButton.addActionListener(e -> run(APPLY_LABEL));
        popButton.addActionListener(e -> run(POP_LABEL));
        dropButton.addActionListener(e -> run(DROP_LABEL));
        status.setFont(main);
        status.setForeground(CandyTheme.MUTED);

        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setOpaque(false);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttons.setOpaque(false);
        buttons.add(refreshButton);
        buttons.add(applyButton);
        buttons.add(popButton);
        buttons.add(dropButton);
        bar.add(buttons, BorderLayout.WEST);
        bar.add(status, BorderLayout.CENTER);

        list.setFont(main);
        list.setBackground(CandyTheme.FIELD);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectionBackground(CandyTheme.ROW_SELECT);
        list.setSelectionForeground(CandyTheme.PINK_INK);
        list.setCellRenderer(new Renderer(main));
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showDiff();
                updateButtons();
            }
        });
        JScrollPane ls = new JScrollPane(list);
        ls.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        ls.getViewport().setBackground(CandyTheme.FIELD);
        ls.setMinimumSize(new Dimension(220, 100));
        ls.setPreferredSize(new Dimension(360, 300));
        diffView.setMinimumSize(new Dimension(200, 100));
        JSplitPane split = GitPanel.gripSplit(JSplitPane.HORIZONTAL_SPLIT, ls, diffView, 0.4);

        resultLabel.setFont(main);
        resultLabel.setForeground(CandyTheme.INK);
        resultLabel.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        add(bar, BorderLayout.NORTH);
        add(resultLabel, BorderLayout.SOUTH);
        add(split, BorderLayout.CENTER);
        updateButtons();
    }

    private static CandyButton button(String text, CandyButton.Variant v, Font f, String tip) {
        CandyButton b = new CandyButton(text, v, CandyButton.Size.COMPACT);
        b.setFont(f);
        b.setToolTipText(tip);
        return b;
    }

    void setConfirmer(Confirmer c) {
        confirmer = c;
    }

    /** 換專案（null＝沒有）並重新讀取。 */
    void setProject(Path dir) {
        project = dir;
        reload();
    }

    Path project() {
        return project;
    }

    void reload() {
        final int gen = ++generation;
        final Path dir = project;
        model.clear();
        diffView.setMessage(dir == null ? "請先選一個專案" : DiffView.EMPTY_TEXT);
        if (dir == null) {
            status.setText(" ");
            updateButtons();
            return;
        }
        status.setText("讀取中…");
        worker.submit(() -> {
            List<GitService.StashEntry> items = null;
            String err = null;
            try {
                items = git.stashList(dir);
            } catch (Exception ex) {
                err = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            }
            List<GitService.StashEntry> fi = items;
            String fe = err;
            SwingUtilities.invokeLater(() -> {
                if (gen != generation) {
                    return;
                }
                if (fi == null) {
                    status.setText("讀取暫存失敗：" + fe);
                    return;
                }
                for (GitService.StashEntry e : fi) {
                    model.addElement(e);
                }
                status.setText(fi.isEmpty() ? EMPTY_TEXT : "共 " + fi.size() + " 筆暫存");
                if (!fi.isEmpty()) {
                    list.setSelectedIndex(0);
                } else {
                    diffView.setMessage(EMPTY_TEXT);
                }
                updateButtons();
            });
        });
    }

    private void showDiff() {
        GitService.StashEntry e = list.getSelectedValue();
        Path dir = project;
        final int gen = ++diffGeneration;
        if (e == null || dir == null) {
            return;
        }
        diffView.setMessage(e.ref + "　讀取中…");
        worker.submit(() -> {
            GitDiff d = null;
            String err = null;
            try {
                d = git.stashDiff(dir, e);
            } catch (Exception ex) {
                err = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            }
            GitDiff fd = d;
            String fe = err;
            SwingUtilities.invokeLater(() -> {
                if (gen != diffGeneration) {
                    return;
                }
                if (fd != null) {
                    diffView.setDiff(fd);
                } else {
                    diffView.setMessage("讀取差異失敗：" + fe);
                }
            });
        });
    }

    private interface Op {
        GitRunner.Result run(Path dir, String ref) throws Exception;
    }

    void run(String which) {
        GitService.StashEntry e = list.getSelectedValue();
        Path dir = project;
        if (e == null || dir == null || busy > 0) {
            return;
        }
        Op op;
        String cmd;
        switch (which) {
            case APPLY_LABEL:
                op = git::stashApply;
                cmd = "stash apply ";
                break;
            case POP_LABEL:
                op = git::stashPop;
                cmd = "stash pop ";
                break;
            default:
                if (!confirmer.confirmDrop(this, e)) {
                    log.accept("已取消刪除 " + e.ref);
                    return;
                }
                op = git::stashDrop;
                cmd = "stash drop ";
                break;
        }
        log.accept("$ git " + cmd + e.ref);
        busy++;
        updateButtons();
        resultLabel.setToolTipText(null);
        resultLabel.setText(" ");
        status.setText("執行中…");
        worker.submit(() -> {
            GitRunner.Result r;
            try {
                r = op.run(dir, e.ref);
            } catch (Exception ex) {
                r = new GitRunner.Result(-1, "", ex.getMessage() == null ? ex.toString() : ex.getMessage());
            }
            GitRunner.Result fr = r;
            SwingUtilities.invokeLater(() -> {
                busy = Math.max(0, busy - 1);
                String t = fr.text();
                if (!t.isEmpty()) {
                    log.accept(t);
                }
                if (!fr.ok()) {
                    log.accept("失敗（代碼 " + fr.exit + "）");
                }
                String shown = fr.ok() ? firstLine(fr.out) : firstLine(fr.err);
                resultLabel.setToolTipText("<html>" + (fr.ok() ? fr.out : fr.err).trim().replace("&", "&amp;")
                        .replace("<", "&lt;").replace("\n", "<br>") + "</html>");
                resultLabel.setText(shown.trim().isEmpty() ? " " : shown.trim());
                int before = generation;
                onChanged.run(); // 可能經由 GitPanel.refresh() 已重新讀取過一次
                if (generation == before) {
                    reload();
                }
            });
        });
    }

    private static String firstLine(String s) {
        if (s == null) {
            return " ";
        }
        String t = s.trim();
        int nl = t.indexOf('\n');
        return t.isEmpty() ? " " : (nl < 0 ? t : t.substring(0, nl));
    }

    private void updateButtons() {
        boolean has = project != null && list.getSelectedValue() != null && busy == 0;
        applyButton.setEnabled(has);
        popButton.setEnabled(has);
        dropButton.setEnabled(has);
        refreshButton.setEnabled(project != null && busy == 0);
    }

    void stop() {
        worker.shutdownNow();
    }

    /** 清單列：stash@{N}　名稱　〔分支〕　時間；選取列顏色走清單的選取色，文字做對比檢查。 */
    private static final class Renderer extends JPanel implements javax.swing.ListCellRenderer<GitService.StashEntry> {
        private final JLabel ref = new JLabel();
        private final JLabel msg = new JLabel();
        private final JLabel meta = new JLabel();

        Renderer(Font f) {
            super(new BorderLayout(8, 0));
            ref.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            ref.setPreferredSize(new Dimension(76, 18));
            msg.setFont(f);
            meta.setFont(UiFonts.chinesePlain(12));
            add(ref, BorderLayout.WEST);
            add(msg, BorderLayout.CENTER);
            add(meta, BorderLayout.EAST);
            setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends GitService.StashEntry> l, GitService.StashEntry v,
                                                      int index, boolean selected, boolean focus) {
            Color bg = selected ? l.getSelectionBackground() : l.getBackground();
            Color fg = selected ? l.getSelectionForeground() : l.getForeground();
            setOpaque(true);
            setBackground(bg);
            ref.setText(v.ref);
            msg.setText(v.message);
            String when = v.time <= 0 ? "" : new SimpleDateFormat("yyyy-MM-dd  HH:mm").format(new Date(v.time * 1000L));
            meta.setText((v.branch.isEmpty() ? "" : "〔" + v.branch + "〕　") + when);
            ref.setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
            msg.setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
            meta.setForeground(StateColors.ensureContrast(selected ? fg : CandyTheme.MUTED, bg, StateColors.MIN_CONTRAST));
            setToolTipText(v.ref + "　" + v.message + (v.branch.isEmpty() ? "" : "　（" + v.branch + "）"));
            return this;
        }
    }

    // ---- 測試用 ----

    JList<GitService.StashEntry> listForTest() {
        return list;
    }

    DiffView diffForTest() {
        return diffView;
    }

    String statusForTest() {
        return status.getText();
    }

    String resultForTest() {
        return resultLabel.getText();
    }

    boolean busyForTest() {
        return busy > 0;
    }

    CandyButton buttonForTest(String label) {
        for (CandyButton b : new CandyButton[] {refreshButton, applyButton, popButton, dropButton}) {
            if (label.equals(b.getText())) {
                return b;
            }
        }
        return null;
    }
}
