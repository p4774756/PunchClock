package com.example.plugin.gittools;

import com.example.ui.CandyButton;
import com.example.ui.CandyTextField;
import com.example.ui.CandyTheme;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 「Git 快捷」分頁（#1279、#1432）：多個本機專案的分支／變更／ahead-behind，
 * 切換分支、fetch／pull(--ff-only)／開啟資料夾，patch 匯出與「先檢查再套用」，以及「歷史」分支線圖（#1545）。
 * 只呼叫本機 git CLI，不做 force push、hard reset 等破壞性操作。
 */
public final class GitPanel extends JPanel {

    static final String ADD_LABEL = "新增專案…";
    static final String REMOVE_LABEL = "移除";
    static final String REFRESH_LABEL = "重新整理";
    static final String FETCH_LABEL = "fetch";
    static final String PULL_LABEL = "pull";
    static final String OPEN_LABEL = "開啟資料夾";
    static final String EXPORT_WORK_LABEL = "匯出未提交變更";
    static final String EXPORT_COMMIT_LABEL = "匯出 commit";
    static final String APPLY_LABEL = "套用 patch…";
    static final String SWITCH_LABEL = "切換分支…";
    static final String CREATE_LABEL = "建立分支…";
    static final String RUNNING_TEXT = "執行中…";
    static final String STATUS_TAB = "狀態與操作";
    static final String HISTORY_TAB = "歷史";
    static final String SYNC_GROUP = "同步";
    static final String PATCH_GROUP = "Patch 搬移";
    static final String COMMIT_HINT = "HEAD、分支名或 hash";

    private final GitProjects projects;
    private final GitService git;
    private final BranchSwitchAsker asker;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "git-tools");
        t.setDaemon(true);
        return t;
    });
    private final DefaultListModel<Path> projectModel = new DefaultListModel<>();
    private final JList<Path> projectList = new JList<>(projectModel);
    private final DefaultListModel<GitStatus.Change> changeModel = new DefaultListModel<>();
    private final JList<GitStatus.Change> changeList = new JList<>(changeModel);
    private final JLabel branchLabel = new JLabel("請先新增一個本機 Git 專案資料夾");
    private final JTextArea log = new JTextArea();
    private final CandyTextField commitField = new HintField(COMMIT_HINT, 14);
    private final GitHistoryPanel history;
    private final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
    /** 歷史分頁要不要重讀（換專案／重新整理後，等使用者切到歷史分頁才讀）。 */
    private boolean historyStale = true;
    private final CandyButton[] repoButtons;
    /** 進行中的背景工作數（只在 EDT 讀寫）；大於 0 時所有按鈕停用，避免重複觸發。 */
    private int busy;
    /** 每個專案的遠端分支清單快取；fetch／pull 之後清掉，重複打開「切換分支」不必再跑 git branch -r。 */
    private final java.util.Map<Path, java.util.List<GitBranch>> remoteCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final GitToolsPrefs prefs;
    /** 左側專案清單與右側之間的可拖曳分隔線（#1569）。 */
    private final javax.swing.JSplitPane split;

    public GitPanel() {
        this(new GitProjects(), new GitService(), new GitBranchPicker.SwingAsker(), GitToolsPrefs.system());
    }

    GitPanel(GitProjects projects, GitService git) {
        this(projects, git, new GitBranchPicker.SwingAsker());
    }

    GitPanel(GitProjects projects, GitService git, BranchSwitchAsker asker) {
        this(projects, git, asker, GitToolsPrefs.memory());
    }

    GitPanel(GitProjects projects, GitService git, BranchSwitchAsker asker, GitToolsPrefs prefs) {
        super(new BorderLayout(8, 0));
        this.projects = projects;
        this.git = git;
        this.asker = asker == null ? new GitBranchPicker.SwingAsker() : asker;
        this.prefs = prefs == null ? GitToolsPrefs.memory() : prefs;
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 4, 8, 4));

        projectList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        projectList.setFont(main);
        projectList.setBackground(CandyTheme.FIELD);
        projectList.setCellRenderer((list, value, index, selected, focus) -> {
            String name = value.getFileName() == null ? value.toString() : value.getFileName().toString();
            JLabel l = new JLabel(name);
            l.setToolTipText(projectTooltip(value));
            l.setOpaque(true);
            l.setFont(main);
            l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            l.setBackground(selected ? CandyTheme.PINK : CandyTheme.FIELD);
            l.setForeground(selected ? CandyTheme.PINK_INK : CandyTheme.INK);
            return l;
        });
        projectList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                refresh();
            }
        });
        CandyButton addButton = button(ADD_LABEL, CandyButton.Variant.PRIMARY, bold, "選一個本機 Git 專案資料夾加入清單");
        CandyButton removeButton = button(REMOVE_LABEL, CandyButton.Variant.SECONDARY, bold, "只從清單移除，不會動磁碟上的檔案");
        addButton.addActionListener(e -> chooseProject());
        removeButton.addActionListener(e -> removeSelected());

        JPanel left = PanelFactory.createGroupPanel("專案", bold);
        left.setLayout(new BorderLayout(0, 6));
        JScrollPane lscroll = new JScrollPane(projectList);
        lscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        left.add(lscroll, BorderLayout.CENTER);
        JPanel lbtn = new JPanel(new GridLayout(2, 1, 0, 4));
        lbtn.setOpaque(false);
        lbtn.add(addButton);
        lbtn.add(removeButton);
        left.add(lbtn, BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(clampLeftWidth(this.prefs.getInt(GitToolsPrefs.LEFT_WIDTH, DEFAULT_LEFT_WIDTH)), 300));
        left.setMinimumSize(new Dimension(MIN_LEFT_WIDTH, 120));

        branchLabel.setFont(bold);
        branchLabel.setForeground(CandyTheme.INK);
        changeList.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        changeList.setBackground(CandyTheme.FIELD);
        changeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JScrollPane cscroll = new JScrollPane(changeList);
        cscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        cscroll.setPreferredSize(new Dimension(300, 130));

        CandyButton refresh = button(REFRESH_LABEL, CandyButton.Variant.PRIMARY, bold, "重新讀取分支與變更");
        CandyButton fetch = button(FETCH_LABEL, CandyButton.Variant.SECONDARY, bold, "git fetch（只更新遠端資訊）");
        CandyButton pull = button(PULL_LABEL, CandyButton.Variant.SECONDARY, bold, "git pull --ff-only（只快轉，不會產生合併提交）");
        CandyButton open = button(OPEN_LABEL, CandyButton.Variant.SECONDARY, bold, "用檔案管理員開啟專案資料夾");
        refresh.addActionListener(e -> refresh(true));
        fetch.addActionListener(e -> runAction("fetch", git::fetch, true));
        pull.addActionListener(e -> runAction("pull --ff-only", git::pull, true));
        open.addActionListener(e -> openFolder());

        CandyButton switchBranch = button(SWITCH_LABEL, CandyButton.Variant.PRIMARY, bold,
                "切換到本機或遠端分支；有未提交變更時會先詢問，不會強制覆蓋");
        switchBranch.addActionListener(e -> startSwitchBranch());
        CandyButton createBranch = button(CREATE_LABEL, CandyButton.Variant.SECONDARY, bold,
                "建立新分支：可從目前位置、指定分支或 commit 建立，並可選擇建立後切換過去");
        createBranch.addActionListener(e -> startCreateBranch());

        CandyButton exportWork = button(EXPORT_WORK_LABEL, CandyButton.Variant.SECONDARY, bold, "把目前未提交的變更（含已暫存）存成 .patch");
        CandyButton exportCommit = button(EXPORT_COMMIT_LABEL, CandyButton.Variant.SECONDARY, bold, "把右邊輸入的 commit 存成 .patch（format-patch）；留空＝HEAD");
        CandyButton apply = button(APPLY_LABEL, CandyButton.Variant.PRIMARY, bold, "選 .patch，先檢查有無衝突，確認後才套用");
        exportWork.addActionListener(e -> exportWorkingTree());
        exportCommit.addActionListener(e -> exportCommit());
        apply.addActionListener(e -> applyPatch());
        commitField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        commitField.setToolTipText("要匯出的 commit：HEAD、HEAD~1、分支名或 hash；留空＝HEAD");

        repoButtons = new CandyButton[] {refresh, fetch, pull, open, exportWork, exportCommit, apply, switchBranch,
                createBranch};
        setRepoActionsEnabled(false);

        // #1545：按鈕分成「同步」與「Patch 搬移」兩組，同組按鈕一樣寬
        sameSize(refresh, fetch, pull, open);
        sameSize(exportWork, apply, exportCommit);
        // 窄窗時四顆按鈕一起縮（最小寬度較小），不會互相蓋到或被擠出畫面
        JPanel sync = PanelFactory.createGroupPanel(SYNC_GROUP, bold);
        sync.setLayout(new javax.swing.BoxLayout(sync, javax.swing.BoxLayout.X_AXIS));
        sync.add(javax.swing.Box.createHorizontalStrut(4));
        CandyButton[] syncButtons = {refresh, fetch, pull};
        for (int i = 0; i < syncButtons.length; i++) {
            shrinkable(syncButtons[i]);
            sync.add(syncButtons[i]);
            sync.add(javax.swing.Box.createHorizontalStrut(4));
        }
        sync.add(javax.swing.Box.createHorizontalGlue());
        shrinkable(open);
        sync.add(open);
        sync.add(javax.swing.Box.createHorizontalStrut(4));

        JPanel patchRow1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        patchRow1.setOpaque(false);
        patchRow1.add(exportWork);
        patchRow1.add(apply);
        JPanel patchRow2 = new JPanel(new BorderLayout(4, 0));
        patchRow2.setOpaque(false);
        patchRow2.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        patchRow2.add(exportCommit, BorderLayout.WEST);
        patchRow2.add(commitField, BorderLayout.CENTER);
        JPanel patch = PanelFactory.createGroupPanel(PATCH_GROUP, bold);
        patch.setLayout(new GridLayout(2, 1, 0, 4));
        patch.add(patchRow1);
        patch.add(patchRow2);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        log.setBackground(CandyTheme.FIELD);
        log.setLineWrap(true);
        JScrollPane lg = new JScrollPane(log);
        lg.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        lg.setPreferredSize(new Dimension(300, 110));

        JPanel branchRow = new JPanel(new BorderLayout(8, 0));
        branchRow.setOpaque(false);
        branchLabel.setMinimumSize(new Dimension(40, 20));
        branchRow.add(branchLabel, BorderLayout.CENTER);
        JPanel branchButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        branchButtons.setOpaque(false);
        branchButtons.add(createBranch);
        branchButtons.add(switchBranch);
        branchRow.add(branchButtons, BorderLayout.EAST);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(branchRow, BorderLayout.NORTH);
        top.add(cscroll, BorderLayout.CENTER);
        JPanel actions = new JPanel(new BorderLayout(0, 4));
        actions.setOpaque(false);
        actions.add(sync, BorderLayout.NORTH);
        actions.add(patch, BorderLayout.SOUTH);
        top.add(actions, BorderLayout.SOUTH);

        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.setOpaque(false);
        center.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        center.add(top, BorderLayout.NORTH);
        center.add(lg, BorderLayout.CENTER);

        history = new GitHistoryPanel(git, this::fillExportCommit);
        history.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        tabs.setFont(bold);
        tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.addTab(STATUS_TAB, center);
        tabs.addTab(HISTORY_TAB, history);
        tabs.setToolTipTextAt(0, "目前分支、未提交變更、同步與 patch");
        tabs.setToolTipTextAt(1, "提交歷史與分支線圖（只讀）");
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedIndex() == 1) {
                reloadHistoryIfStale();
            }
        });

        tabs.setMinimumSize(new Dimension(MIN_RIGHT_WIDTH, 200));
        split = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, left, tabs);
        split.setUI(new GripSplitPaneUI());
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setContinuousLayout(true);
        split.setDividerSize(DIVIDER_SIZE);
        split.setResizeWeight(0);
        javax.swing.plaf.basic.BasicSplitPaneDivider divider = ((GripSplitPaneUI) split.getUI()).getDivider();
        // 只在使用者真的拖完放開時記住寬度（初次排版、視窗縮放造成的位置變化不寫入設定）
        divider.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                rememberLeftWidth();
            }
        });
        add(split, BorderLayout.CENTER);
        setPreferredSize(new Dimension(640, 420));

        reloadProjects();
    }

    static final int DEFAULT_LEFT_WIDTH = 150;
    static final int MIN_LEFT_WIDTH = 110;
    static final int MAX_LEFT_WIDTH = 600;
    static final int MIN_RIGHT_WIDTH = 320;
    static final int DIVIDER_SIZE = 8;

    static int clampLeftWidth(int w) {
        return Math.max(MIN_LEFT_WIDTH, Math.min(MAX_LEFT_WIDTH, w));
    }

    /** 清單 tooltip：完整名稱＋完整路徑（#1569）。 */
    static String projectTooltip(Path p) {
        String name = p.getFileName() == null ? p.toString() : p.getFileName().toString();
        return "<html><b>" + escapeHtml(name) + "</b><br>" + escapeHtml(p.toString()) + "</html>";
    }

    static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 把目前左側寬度存進外掛設定。 */
    void rememberLeftWidth() {
        int loc = split.getDividerLocation();
        if (loc >= MIN_LEFT_WIDTH) {
            prefs.putInt(GitToolsPrefs.LEFT_WIDTH, clampLeftWidth(loc));
        }
    }

    /** 分隔線：Win95 灰底，中間一排凸起小點當拖曳把手，滑鼠移上去是左右箭頭游標。 */
    static final class GripSplitPaneUI extends javax.swing.plaf.basic.BasicSplitPaneUI {
        @Override
        public javax.swing.plaf.basic.BasicSplitPaneDivider createDefaultDivider() {
            return new javax.swing.plaf.basic.BasicSplitPaneDivider(this) {
                @Override
                public void paint(java.awt.Graphics g) {
                    int w = getWidth();
                    int h = getHeight();
                    g.setColor(CandyTheme.PANEL);
                    g.fillRect(0, 0, w, h);
                    int cx = w / 2 - 1;
                    int span = Math.min(h - 8, 60);
                    int y0 = (h - span) / 2;
                    for (int y = y0; y < y0 + span; y += 5) {
                        g.setColor(java.awt.Color.WHITE);
                        g.fillRect(cx - 1, y, 2, 2);
                        g.setColor(CandyTheme.EDGE);
                        g.fillRect(cx, y + 1, 2, 2);
                    }
                }

                @Override
                public void setBorder(javax.swing.border.Border b) {
                    super.setBorder(null);
                }
            };
        }
    }

    /** 同組按鈕取最寬的那個當共同大小。 */
    private static void sameSize(CandyButton... buttons) {
        int w = 0;
        int h = 0;
        for (CandyButton b : buttons) {
            Dimension d = b.getPreferredSize();
            w = Math.max(w, d.width);
            h = Math.max(h, d.height);
        }
        Dimension d = new Dimension(w, h);
        for (CandyButton b : buttons) {
            b.setPreferredSize(d);
            b.setMinimumSize(d);
        }
    }

    private static void shrinkable(CandyButton b) {
        Dimension p = b.getPreferredSize();
        b.setMinimumSize(new Dimension(Math.min(p.width, 48), p.height));
        b.setMaximumSize(p);
    }

    /** 灰色提示字的輸入框（#1545）：內容空白時顯示提示，不影響實際值。 */
    static final class HintField extends CandyTextField {
        private final String hint;

        HintField(String hint, int columns) {
            super("", columns);
            this.hint = hint;
        }

        String hint() {
            return hint;
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && hint != null) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(UiFonts.chinesePlain(12));
                g2.setColor(new java.awt.Color(128, 128, 128));
                java.awt.Insets in = getInsets();
                java.awt.FontMetrics fm = g2.getFontMetrics();
                int y = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                g2.drawString(hint, in.left + 2, y);
                g2.dispose();
            }
        }
    }

    /** 歷史分頁「填入匯出 commit」：填到輸入框並切回「狀態與操作」。 */
    void fillExportCommit(String hash) {
        commitField.setText(hash);
        tabs.setSelectedIndex(0);
        appendLog("已填入匯出 commit：" + hash);
    }

    private void markHistoryStale() {
        historyStale = true;
        if (tabs.getSelectedIndex() == 1) {
            reloadHistoryIfStale();
        }
    }

    private void reloadHistoryIfStale() {
        Path dir = projectList.getSelectedValue();
        if (historyStale || !java.util.Objects.equals(dir, history.project())) {
            historyStale = false;
            history.setProject(dir);
        }
    }

    private static CandyButton button(String text, CandyButton.Variant v, Font f, String tip) {
        CandyButton b = new CandyButton(text, v, CandyButton.Size.COMPACT);
        b.setFont(f);
        b.setToolTipText(tip);
        return b;
    }

    private boolean hasProject;

    private void setRepoActionsEnabled(boolean on) {
        hasProject = on;
        updateButtons();
    }

    private void updateButtons() {
        boolean on = hasProject && busy == 0;
        for (CandyButton b : repoButtons) {
            b.setEnabled(on);
        }
    }

    /** 結束一件背景工作（EDT）。 */
    private void endBusy() {
        busy = Math.max(0, busy - 1);
        updateButtons();
    }

    // ---- 專案清單 ----

    void reloadProjects() {
        projectModel.clear();
        for (Path p : projects.list()) {
            projectModel.addElement(p);
        }
        if (!projectModel.isEmpty() && projectList.getSelectedIndex() < 0) {
            projectList.setSelectedIndex(0);
        }
    }

    private void chooseProject() {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("選擇 Git 專案資料夾");
        if (UiFonts.showOpenDialog(chooser, this) == JFileChooser.APPROVE_OPTION) {
            addProject(chooser.getSelectedFile().toPath());
        }
    }

    /** 加入專案（必須是 Git 工作目錄）；背景檢查。 */
    void addProject(Path dir) {
        worker.submit(() -> {
            boolean repo = git.isRepo(dir);
            SwingUtilities.invokeLater(() -> {
                if (!repo) {
                    UiFonts.showWarning(this, "這個資料夾不是 Git 專案：\n" + dir, "新增專案");
                    return;
                }
                projects.add(dir);
                reloadProjects();
                projectList.setSelectedValue(dir.toAbsolutePath().normalize(), true);
            });
        });
    }

    private void removeSelected() {
        Path p = projectList.getSelectedValue();
        if (p == null) {
            return;
        }
        projects.remove(p);
        changeModel.clear();
        branchLabel.setText("請先新增一個本機 Git 專案資料夾");
        reloadProjects();
        if (projectModel.isEmpty()) {
            setRepoActionsEnabled(false);
        }
    }

    // ---- 狀態與快捷操作 ----

    void refresh() {
        refresh(false);
    }

    /** @param announce true＝使用者按下按鈕：輸出區寫「執行中…」；選專案時的自動刷新不寫。 */
    private void refresh(boolean announce) {
        Path dir = projectList.getSelectedValue();
        markHistoryStale();
        if (dir == null) {
            setRepoActionsEnabled(false);
            return;
        }
        setRepoActionsEnabled(true);
        submit(() -> git.parsedStatus(dir), (status, streamed) -> {
            String summary = "目前分支：" + status.summary();
            branchLabel.setText(summary);
            branchLabel.setToolTipText(summary);
            changeModel.clear();
            for (GitStatus.Change c : status.changes) {
                changeModel.addElement(c);
            }
            if (status.clean()) {
                appendLog("工作區乾淨，沒有未提交的變更");
            }
        }, true, announce, false);
    }

    private void runAction(String title, java.util.function.Function<Path, GitRunner.Result> action, boolean refreshAfter) {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        appendLog("$ git " + title);
        // 任何會動到分支或遠端的操作之後，遠端清單快取都視為過期
        remoteCache.clear();
        submit(() -> action.apply(dir), (r, streamed) -> {
            String t = r.text();
            if (streamed == 0 || !r.ok()) {
                // 已經即時顯示過輸出就不重複貼整段；失敗時仍補上完整訊息（含逾時、中文說明）
                appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            } else {
                appendLog("完成");
            }
            if (!r.ok()) {
                appendLog("失敗（代碼 " + r.exit + "）");
            }
            if (refreshAfter) {
                refresh();
            }
        }, true, true, streamsOutput(title));
    }

    /** 只有 fetch／pull 這類會跑比較久、輸出就是 git 原文的指令即時串流；其餘結果由 service 組好中文說明再一次顯示。 */
    static boolean streamsOutput(String title) {
        return title.startsWith("fetch") || title.startsWith("pull");
    }

    /** 先打開對話框、清單在背景載入；用 BranchLoad 把 git 結果交給對話框。 */
    private BranchLoad startLoading(Path dir) {
        BranchLoad load = new BranchLoad();
        worker.submit(() -> {
            try {
                java.util.List<GitBranch> local = git.listLocalBranches(dir);
                java.util.List<GitBranch> remote = remoteCache.get(dir);
                if (remote == null) {
                    remote = git.listRemoteBranches(dir);
                    remoteCache.put(dir, remote);
                }
                GitStatus status = git.parsedStatus(dir);
                load.complete(new BranchLoad.Data(local, remote, status));
            } catch (Exception ex) {
                load.fail(ex.getMessage());
            }
        });
        return load;
    }

    private void startSwitchBranch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        if (asker.opensDialogFirst()) {
            BranchLoad load = startLoading(dir);
            GitBranch dest = asker.chooseBranchLoading(this, load);
            BranchLoad.Data data = load.data();
            if (dest == null || data == null) {
                if (load.error() != null) {
                    appendLog("失敗：" + load.error());
                }
                appendLog("已取消切換分支");
                return;
            }
            continueSwitch(dest, new SwitchContext(data.local, data.remote, data.status));
            return;
        }
        submit(() -> {
            java.util.List<GitBranch> local = git.listLocalBranches(dir);
            java.util.List<GitBranch> remote = git.listRemoteBranches(dir);
            GitStatus status = git.parsedStatus(dir);
            return new SwitchContext(local, remote, status);
        }, (ctx, streamed) -> {
            GitBranch dest = asker.chooseBranch(this, ctx.local, ctx.remote, ctx.status.branch);
            continueSwitch(dest, ctx);
        }, true, false, false);
    }

    private void continueSwitch(GitBranch dest, SwitchContext ctx) {
        if (dest == null) {
            appendLog("已取消切換分支");
            return;
        }
        if (!ctx.status.detached && dest.localName.equals(ctx.status.branch)) {
            appendLog("目前已在 " + dest.localName);
            return;
        }
        GitService.SwitchMode mode = GitService.SwitchMode.DIRECT;
        if (!ctx.status.clean()) {
            BranchSwitchAsker.DirtyChoice choice = asker.confirmDirty(
                    this, ctx.status.branch, dest.localName, ctx.status.changes.size());
            if (choice == null || choice == BranchSwitchAsker.DirtyChoice.CANCEL) {
                appendLog("已取消切換分支");
                return;
            }
            if (choice == BranchSwitchAsker.DirtyChoice.STASH) {
                mode = GitService.SwitchMode.STASH_FIRST;
            }
        }
        final GitService.SwitchMode chosen = mode;
        String title = dest.remote && !localNameExists(ctx.local, dest.localName)
                ? "switch -c " + dest.localName + " --track " + dest.name
                : "switch " + dest.localName;
        runAction(title, d -> git.switchTo(d, dest, chosen), true);
    }

    /** 「建立分支…」（#1503）：對話框先開、清單背景載入；建立也在背景執行，結果寫進輸出區。 */
    private void startCreateBranch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        BranchLoad load = startLoading(dir);
        NewBranchRequest req = asker.askNewBranch(this, load);
        if (req == null) {
            appendLog("已取消建立分支");
            return;
        }
        String title = (req.switchAfter ? "switch -c " : "branch ") + req.name
                + (req.start == null ? "" : " " + req.start);
        runAction(title, d -> git.createBranch(d, req.name, req.start, req.switchAfter), true);
    }

    private static boolean localNameExists(java.util.List<GitBranch> local, String name) {
        for (GitBranch b : local) {
            if (b.localName.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static final class SwitchContext {
        final java.util.List<GitBranch> local;
        final java.util.List<GitBranch> remote;
        final GitStatus status;

        SwitchContext(java.util.List<GitBranch> local, java.util.List<GitBranch> remote, GitStatus status) {
            this.local = local;
            this.remote = remote;
            this.status = status;
        }
    }

    private void openFolder() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
            } else {
                UiFonts.showWarning(this, "這個系統不支援從程式開啟資料夾：\n" + dir, "開啟資料夾");
            }
        } catch (IOException ex) {
            UiFonts.showWarning(this, "無法開啟資料夾：" + ex.getMessage(), "開啟資料夾");
        }
    }

    // ---- Patch ----

    private void exportWorkingTree() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        backgroundBusy(() -> git.diffOfWorkingTree(dir), patch -> {
            if (patch == null) {
                appendLog("沒有未提交的變更可匯出（未追蹤的新檔案請先 git add -N 或加入暫存）");
                return;
            }
            savePatch(dir, patch, "changes.patch");
        });
    }

    private void exportCommit() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        String rev = GitService.normalizeRev(commitField.getText());
        backgroundBusy(() -> {
            String patch = git.formatPatch(dir, rev);
            String[] sum = git.commitSummary(dir, rev);
            return new String[] {patch, GitService.patchFileName(sum[0], sum[1])};
        }, r -> savePatch(dir, r[0], r[1]));
    }

    private void savePatch(Path dir, String patch, String suggested) {
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("儲存 patch");
        chooser.setFileFilter(new FileNameExtensionFilter("Patch (*.patch)", "patch"));
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), suggested));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File f = chooser.getSelectedFile();
        if (!f.getName().contains(".")) {
            f = new File(f.getParentFile(), f.getName() + ".patch");
        }
        if (f.exists() && UiFonts.showConfirm(this, "檔案已存在，要覆蓋嗎？\n" + f, "儲存 patch",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        File target = f;
        backgroundBusy(() -> {
            git.writePatch(target.toPath(), patch);
            return target;
        }, saved -> appendLog("已匯出 patch：" + saved + "（" + patch.length() + " 字元）"));
    }

    private void applyPatch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        JFileChooser chooser = UiFonts.fileChooser();
        chooser.setDialogTitle("選擇要套用的 patch");
        chooser.setFileFilter(new FileNameExtensionFilter("Patch (*.patch, *.diff)", "patch", "diff"));
        if (UiFonts.showOpenDialog(chooser, this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path patch = chooser.getSelectedFile().toPath();
        appendLog("$ git apply --check " + patch.getFileName());
        backgroundBusy(() -> git.checkPatch(dir, patch), r -> {
            if (!r.ok()) {
                appendLog("檢查失敗，無法乾淨套用（不會動到任何檔案）：\n" + r.text());
                return;
            }
            appendLog("檢查通過，沒有衝突：\n" + r.text());
            int choice = UiFonts.showConfirm(this, "檢查通過，沒有衝突。要把這個 patch 套用到\n" + dir + "\n嗎？",
                    "套用 patch", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (choice == JOptionPane.YES_OPTION) {
                runAction("apply " + patch.getFileName(), d -> git.applyPatch(d, patch), true);
            }
        });
    }

    // ---- 工具 ----

    private void appendLog(String text) {
        log.append(text + "\n");
        log.setCaretPosition(log.getDocument().getLength());
    }

    /** 鎖按鈕＋寫「執行中…」的背景工作（匯出、套用 patch 檢查等）。 */
    private <T> void backgroundBusy(Callable<T> job, Consumer<T> onDone) {
        submit(job, (v, streamed) -> onDone.accept(v), true, true, false);
    }

    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }

    /**
     * 所有 git 呼叫都經過這裡進單一背景執行緒，不佔 Swing EDT（#1454）。
     * @param busyMode 執行期間停用按鈕，結束（成功或失敗）後恢復
     * @param announce 在輸出區寫「執行中…」
     * @param stream git 每吐一行就即時追加到輸出區；onDone 會知道有沒有即時輸出過
     */
    private <T> void submit(Callable<T> job, java.util.function.BiConsumer<T, Integer> onDone,
                            boolean busyMode, boolean announce, boolean stream) {
        if (busyMode) {
            onEdt(() -> {
                busy++;
                updateButtons();
                if (announce) {
                    appendLog(RUNNING_TEXT);
                }
            });
        }
        java.util.concurrent.atomic.AtomicInteger streamed = new java.util.concurrent.atomic.AtomicInteger();
        worker.submit(() -> {
            if (stream) {
                GitRunner.setProgress(line -> {
                    streamed.incrementAndGet();
                    SwingUtilities.invokeLater(() -> appendLog(line));
                });
            }
            try {
                T v = job.call();
                SwingUtilities.invokeLater(() -> {
                    if (busyMode) {
                        endBusy();
                    }
                    onDone.accept(v, streamed.get());
                });
            } catch (Exception ex) {
                String msg = ex.getMessage() == null || ex.getMessage().isEmpty() ? ex.toString() : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    if (busyMode) {
                        endBusy();
                    }
                    appendLog("失敗：" + msg);
                });
            } finally {
                GitRunner.setProgress(null);
            }
        });
    }

    // ---- 測試用 ----

    String branchTextForTest() {
        return branchLabel.getText();
    }

    int changeCountForTest() {
        return changeModel.size();
    }

    int projectCountForTest() {
        return projectModel.size();
    }

    String logForTest() {
        return log.getText();
    }

    void selectProjectForTest(Path p) {
        projectList.setSelectedValue(p, false);
    }

    boolean switchButtonEnabledForTest() {
        for (CandyButton b : repoButtons) {
            if (SWITCH_LABEL.equals(b.getText())) {
                return b.isEnabled();
            }
        }
        return false;
    }

    CandyButton buttonForTest(String label) {
        for (CandyButton b : repoButtons) {
            if (label.equals(b.getText())) {
                return b;
            }
        }
        return null;
    }

    boolean busyForTest() {
        return busy > 0;
    }

    CandyButton switchButtonForTest() {
        for (CandyButton b : repoButtons) {
            if (SWITCH_LABEL.equals(b.getText())) {
                return b;
            }
        }
        return null;
    }

    public void stop() {
        worker.shutdownNow();
        history.stop();
    }

    GitHistoryPanel historyForTest() {
        return history;
    }

    javax.swing.JTabbedPane tabsForTest() {
        return tabs;
    }

    javax.swing.JSplitPane splitForTest() {
        return split;
    }

    CandyTextField commitFieldForTest() {
        return commitField;
    }
}
