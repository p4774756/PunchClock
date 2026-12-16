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
    static final String FETCH_LABEL = "fetch 全部";
    /** #1636 只 fetch 目前分支追蹤的遠端分支。 */
    static final String FETCH_CURRENT_LABEL = "fetch 本分支";
    static final String FETCH_ALL_TIP = "fetch 全部（git fetch）：更新所有遠端分支資訊，看得到別人新建的遠端分支";
    static final String FETCH_CURRENT_TIP = "只 fetch 目前分支（git fetch <遠端> <分支>）：只更新目前分支追蹤的那一個遠端分支，分支多時比較快";
    static final String PULL_LABEL = "pull";
    static final String OPEN_LABEL = "開啟資料夾";
    static final String EXPORT_WORK_LABEL = "匯出未提交變更";
    static final String INCLUDE_UNTRACKED_LABEL = "包含未追蹤檔";
    static final String GIT_PATH_LABEL = "Git 路徑…";
    static final String INCLUDE_UNTRACKED_KEY = "patchIncludeUntracked";
    static final String EXPORT_COMMIT_LABEL = "匯出 commit";
    static final String APPLY_LABEL = "套用 patch…";
    static final String SWITCH_LABEL = "切換分支…";
    static final String CREATE_LABEL = "建立分支…";
    static final String DELETE_LABEL = "刪除分支…";
    static final String BACK_TO_BRANCH_LABEL = "回到分支";
    static final String CLEANUP_LABEL = "清理瘦身…";
    static final String MERGE_LABEL = "合併分支…";
    static final String ABORT_MERGE_LABEL = "放棄合併";
    static final String COPY_PATH_LABEL = "複製";
    static final String COPY_PATH_MENU = "複製路徑";
    static final String PATH_PREFIX = "目錄：";
    static final String RUNNING_TEXT = "執行中…";
    static final String STATUS_TAB = "狀態與操作";
    static final String HISTORY_TAB = "歷史";
    static final String BUILD_TAB = "建置指令";
    static final String STASH_TAB = "暫存";
    static final String PATCH_GROUP = "Patch 搬移";
    static final String PATCH_TAB = "Patch";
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
    private final JList<Path> projectList = new JList<>(projectModel) {
        @Override
        public String getToolTipText(java.awt.event.MouseEvent e) {
            // 清單本身要轉交每一列的 tooltip，滑鼠移到專案上才看得到完整路徑（#1915）
            int i = locationToIndex(e.getPoint());
            if (i >= 0) {
                java.awt.Rectangle cell = getCellBounds(i, i);
                if (cell != null && cell.contains(e.getPoint())) {
                    return projectTooltip(getModel().getElementAt(i));
                }
            }
            return null;
        }
    };
    /** 目前專案的實際目錄（#1915），在「目前分支」上方；唯讀，可複製。 */
    private final MiddleEllipsisLabel pathLabel = new MiddleEllipsisLabel();
    private CandyButton copyPathButton;
    private CandyButton mergeButton;
    private CandyButton abortMergeButton;
    /** 最近一次讀到的合併中狀態（#1916）。 */
    private GitService.MergeState lastMerge;
    /** 變更檔案清單（含勾選框，#1570）。 */
    private final ChangeList changes = new ChangeList();
    private final DiffView diffView = new DiffView();
    private final JLabel checkedLabel = new JLabel(" ");
    private final JLabel authorLabel = new JLabel(" ");
    /** #1630 作者第二行：信箱。 */
    private final JLabel authorMailLabel = new JLabel(" ");
    private final JTextArea messageArea = new HintArea(MESSAGE_HINT);
    private final CandyButton checkAll;
    private final CandyButton checkNone;
    /** #1922：捨棄勾選檔案的變更。 */
    private final CandyButton discardSelected;
    static final String DISCARD_LABEL = "捨棄所選變更";
    private GitDiscard.Trash trash = GitDiscard.SYSTEM_TRASH;
    interface DiscardAsker {
        boolean confirmDiscard(java.awt.Component parent, java.util.List<GitStatus.Change> selected);
    }
    private DiscardAsker discardAsker = (parent, selected) -> {
        Object[] options = {DISCARD_LABEL, "取消"};
        int r = JOptionPane.showOptionDialog(parent, discardConfirmView(selected), DISCARD_LABEL,
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]);
        return r == 0;
    };
    private final CandyButton authorButton;
    private final CandyButton commitButton;
    private final CandyButton commitPushButton;
    private final CandyButton pushButton;
    private AuthorDialog.Asker authorAsker = new AuthorDialog.SwingAsker();
    /** 最近一次讀到的狀態／作者／要 push 的 commit 數（只在 EDT 讀寫）。 */
    private GitStatus lastStatus;
    /** #1636「fetch 本分支」：沒有上游或分離 HEAD 時停用，tooltip 寫原因。 */
    private CandyButton fetchCurrentButton;
    private GitService.Author author;
    private int unpushed;
    private int diffGeneration;
    private final ExecutorService diffWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "git-tools-diff");
        t.setDaemon(true);
        return t;
    });
    private CandyButton backToBranchButton;
    /** 最近一次讀到的 HEAD 位置（含分離狀態、短 hash、摘要）。 */
    private GitService.HeadInfo lastHead;
    private final JLabel branchLabel = new JLabel("請先新增一個本機 Git 專案資料夾");
    private final JTextArea log = new JTextArea();
    private final CandyTextField commitField = new HintField(COMMIT_HINT, 14);
    private final GitHistoryPanel history;
    /** 「建置指令」分頁（#1571）。 */
    private final MavenPanel maven;
    /** 「暫存」分頁（#1585）。 */
    private final StashPanel stashPanel;
    /** 可收合的輸出區（#1596）。 */
    private OutputPane outputPane;
    /** Patch 分頁裡的輸出（與狀態頁輸出共用同一份內容）。 */
    private JTextArea patchLog;
    private boolean stashStale = true;
    private final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
    /** 歷史分頁要不要重讀（換專案／重新整理後，等使用者切到歷史分頁才讀）。 */
    private boolean historyStale = true;
    private final CandyButton[] repoButtons;
    /** 進行中的背景工作數（只在 EDT 讀寫）；大於 0 時所有按鈕停用，避免重複觸發。 */
    private int busy;
    /** 每個專案的遠端分支清單快取；fetch／pull 之後清掉，重複打開「切換分支」不必再跑 git branch -r。 */
    private final java.util.Map<Path, java.util.List<GitBranch>> remoteCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final GitToolsPrefs prefs;
    private javax.swing.JCheckBox includeUntracked;
    private CandyButton gitPathButton;

    javax.swing.JCheckBox includeUntrackedForTest() {
        return includeUntracked;
    }

    CandyButton gitPathButtonForTest() {
        return gitPathButton;
    }
    /** 左側專案清單與右側之間的可拖曳分隔線（#1569）。 */
    private final javax.swing.JSplitPane split;
    /** #1630 變更清單（上）與提交區（下）之間的上下分隔。 */
    private final javax.swing.JSplitPane filesVSplit;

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
        GitLocator.setConfiguredPath(this.prefs.get(GitLocator.GIT_PATH_KEY, ""));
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
        pathLabel.setFont(main);
        pathLabel.setForeground(CandyTheme.MUTED);
        copyPathButton = button(COPY_PATH_LABEL, CandyButton.Variant.SECONDARY, main, "複製目前專案的完整目錄路徑");
        copyPathButton.addActionListener(e -> copyProjectPath());
        copyPathButton.setVisible(false);
        javax.swing.JPopupMenu pathMenu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem copyItem = new javax.swing.JMenuItem(COPY_PATH_MENU);
        copyItem.addActionListener(e -> copyProjectPath());
        pathMenu.add(copyItem);
        pathLabel.setComponentPopupMenu(pathMenu);
        javax.swing.ToolTipManager.sharedInstance().registerComponent(projectList);
        changes.setFont(main);
        JScrollPane cscroll = new JScrollPane(changes);
        cscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        cscroll.getViewport().setBackground(CandyTheme.FIELD);
        cscroll.setPreferredSize(new Dimension(260, 130));
        changes.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showDiff();
            }
        });
        changes.setOnCheckChange(this::updateButtons);
        checkAll = button(CHECK_ALL_LABEL, CandyButton.Variant.SECONDARY, bold, "勾選全部變更檔案");
        checkNone = button(CHECK_NONE_LABEL, CandyButton.Variant.SECONDARY, bold, "取消全部勾選");
        checkAll.addActionListener(e -> changes.setAllChecked(true));
        checkNone.addActionListener(e -> changes.setAllChecked(false));
        discardSelected = button(DISCARD_LABEL, CandyButton.Variant.SECONDARY, bold,
                "捨棄勾選檔案的變更：已追蹤的檔案還原成最後一次 commit 的樣子，新增或未追蹤的檔案移到垃圾桶；會先確認");
        discardSelected.setEnabled(false);
        discardSelected.addActionListener(e -> discardChecked());
        checkedLabel.setFont(main);
        checkedLabel.setForeground(CandyTheme.MUTED);
        authorLabel.setFont(main);
        authorLabel.setForeground(CandyTheme.INK);
        authorButton = button(AUTHOR_LABEL, CandyButton.Variant.SECONDARY, bold,
                "設定這個專案的 commit 作者（git config --local），不會改全域設定");
        authorButton.addActionListener(e -> editAuthor());
        messageArea.setFont(main);
        messageArea.setLineWrap(true);
        messageArea.setWrapStyleWord(true);
        messageArea.setBackground(CandyTheme.FIELD);
        messageArea.setToolTipText("commit 訊息，可多行；第一行是標題");
        messageArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                updateButtons();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                updateButtons();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                updateButtons();
            }
        });
        commitButton = button(COMMIT_LABEL, CandyButton.Variant.PRIMARY, bold, "只提交勾選的檔案（沒勾的不受影響）");
        commitPushButton = button(COMMIT_PUSH_LABEL, CandyButton.Variant.SECONDARY, bold, "提交勾選的檔案後接著 push");
        commitButton.addActionListener(e -> doCommit(false));
        commitPushButton.addActionListener(e -> doCommit(true));
        pushButton = button(PUSH_LABEL, CandyButton.Variant.SECONDARY, bold,
                "git push：領先遠端時才能按；沒有上游會用 -u origin <分支>。不提供強制推送");
        pushButton.addActionListener(e -> doPush());

        CandyButton refresh = button(REFRESH_LABEL, CandyButton.Variant.PRIMARY, bold, "重新讀取分支與變更");
        CandyButton fetch = button(FETCH_LABEL, CandyButton.Variant.SECONDARY, bold, FETCH_ALL_TIP);
        fetchCurrentButton = button(FETCH_CURRENT_LABEL, CandyButton.Variant.SECONDARY, bold, FETCH_CURRENT_TIP);
        CandyButton pull = button(PULL_LABEL, CandyButton.Variant.SECONDARY, bold, "git pull --ff-only（只快轉，不會產生合併提交）");
        CandyButton open = button(OPEN_LABEL, CandyButton.Variant.SECONDARY, bold, "用檔案管理員開啟專案資料夾");
        refresh.addActionListener(e -> refresh(true));
        fetch.addActionListener(e -> runAction("fetch", git::fetch, true));
        fetchCurrentButton.addActionListener(e -> runAction(fetchCurrentTitle(lastStatus), git::fetchCurrentBranch, true));
        pull.addActionListener(e -> runAction("pull --ff-only", git::pull, true));
        open.addActionListener(e -> openFolder());

        CandyButton switchBranch = button(SWITCH_LABEL, CandyButton.Variant.PRIMARY, bold,
                "切換到本機或遠端分支；有未提交變更時會先詢問，不會強制覆蓋");
        switchBranch.addActionListener(e -> startSwitchBranch());
        CandyButton createBranch = button(CREATE_LABEL, CandyButton.Variant.SECONDARY, bold,
                "建立新分支：可從目前位置、指定分支或 commit 建立，並可選擇建立後切換過去");
        createBranch.addActionListener(e -> startCreateBranch());

        CandyButton deleteBranch = button(DELETE_LABEL, CandyButton.Variant.SECONDARY, bold,
                "刪除本機分支（目前所在的分支不能刪）；可選擇一併刪除遠端分支，沒合併的分支會再確認一次");
        deleteBranch.addActionListener(e -> startDeleteBranch());

        CandyButton cleanup = button(CLEANUP_LABEL, CandyButton.Variant.SECONDARY, bold,
                "清掉遠端已刪除的追蹤分支與 reflog，再回收沒用的物件，讓 .git 變小；清完刪掉的分支和舊 commit 就救不回來");
        cleanup.addActionListener(e -> startCleanup());

        mergeButton = button(MERGE_LABEL, CandyButton.Variant.SECONDARY, bold,
                "把選取的本機或遠端分支合併進目前分支；工作區有未提交變更時不會合併，遇到衝突會停下來，只提供放棄合併");
        mergeButton.addActionListener(e -> startMergeBranch());

        CandyButton exportWork = button(EXPORT_WORK_LABEL, CandyButton.Variant.SECONDARY, bold, "把目前未提交的變更（含已暫存）存成 .patch");
        CandyButton exportCommit = button(EXPORT_COMMIT_LABEL, CandyButton.Variant.SECONDARY, bold, "把右邊輸入的 commit 存成 .patch（format-patch）；留空＝HEAD");
        CandyButton apply = button(APPLY_LABEL, CandyButton.Variant.PRIMARY, bold, "選 .patch，先檢查有無衝突，確認後才套用");
        exportWork.addActionListener(e -> exportWorkingTree());
        exportCommit.addActionListener(e -> exportCommit());
        apply.addActionListener(e -> applyPatch());
        commitField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        commitField.setToolTipText("要匯出的 commit：HEAD、HEAD~1、分支名或 hash；留空＝HEAD");

        repoButtons = new CandyButton[] {refresh, fetch, fetchCurrentButton, pull, open, exportWork, exportCommit, apply, switchBranch,
                createBranch, deleteBranch, cleanup, mergeButton};
        setRepoActionsEnabled(false);

        // #1596：同步按鈕移到頂列；Patch 搬移搬到獨立分頁
        sameSize(exportWork, apply, exportCommit);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        log.setBackground(CandyTheme.FIELD);
        log.setLineWrap(true);
        outputPane = new OutputPane(log, main, this.prefs);

        // #1596／#1630：頂部兩列——第一列只放分支名稱（領先／落後），第二列放同步按鈕＋建立／切換分支，
        // 分支名稱不再被按鈕擠掉（過長仍截成…，tooltip 顯示完整）
        JPanel branchRow = new JPanel(new BorderLayout(0, 4));
        branchRow.setOpaque(false);
        branchLabel.setMinimumSize(new Dimension(24, 20));
        pushButton.setText(PUSH_LABEL);
        // 按鈕列窄的時候自動換行，不會把「切換分支…」擠出畫面
        JPanel topButtons = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, 4, 0));
        topButtons.setOpaque(false);
        for (CandyButton b : new CandyButton[] {refresh, fetch, fetchCurrentButton, pull, pushButton, open}) {
            Dimension d = b.getPreferredSize();
            b.setMinimumSize(d);
            b.setMaximumSize(d);
            topButtons.add(b);
        }
        topButtons.add(javax.swing.Box.createHorizontalStrut(4));
        CandyButton gitPath = button(GIT_PATH_LABEL, CandyButton.Variant.SECONDARY, bold,
                "指定 git 執行檔的位置；留空＝自動尋找（PATH 與常見安裝位置）");
        gitPath.addActionListener(e -> editGitPath());
        gitPathButton = gitPath;
        backToBranchButton = button(BACK_TO_BRANCH_LABEL, CandyButton.Variant.PRIMARY, bold,
                "從目前的 commit 切回切過來之前所在的分支");
        backToBranchButton.addActionListener(e -> startReturnToBranch());
        backToBranchButton.setVisible(false);
        for (CandyButton b : new CandyButton[] {createBranch, switchBranch, mergeButton, deleteBranch, cleanup, gitPath, backToBranchButton}) {
            Dimension d = b.getPreferredSize();
            b.setMinimumSize(d);
            b.setMaximumSize(d);
            topButtons.add(b);
        }
        abortMergeButton = button(ABORT_MERGE_LABEL, CandyButton.Variant.SECONDARY, bold,
                "放棄進行中的合併，回到合併前的狀態（git merge --abort）");
        abortMergeButton.addActionListener(e -> abortMerge());
        abortMergeButton.setVisible(false);
        {
            Dimension d = abortMergeButton.getPreferredSize();
            abortMergeButton.setMinimumSize(d);
            abortMergeButton.setMaximumSize(d);
            topButtons.add(abortMergeButton);
        }
        branchRow.add(topButtons, BorderLayout.CENTER);
        // #1915：目錄列在「目前分支」上方，右邊一個小「複製」
        JPanel pathRow = new JPanel(new BorderLayout(6, 0));
        pathRow.setOpaque(false);
        pathRow.add(pathLabel, BorderLayout.CENTER);
        JPanel copyWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        copyWrap.setOpaque(false);
        copyWrap.add(copyPathButton);
        pathRow.add(copyWrap, BorderLayout.EAST);
        JPanel headRows = new JPanel(new BorderLayout(0, 2));
        headRows.setOpaque(false);
        headRows.add(pathRow, BorderLayout.NORTH);
        headRows.add(branchLabel, BorderLayout.CENTER);
        branchRow.add(headRows, BorderLayout.NORTH);
        // #1570：中間＝左邊變更檔案（勾選＋commit），右邊差異檢視；下面＝同步／Patch 與輸出
        JPanel checkRow = new JPanel(new BorderLayout(4, 0));
        checkRow.setOpaque(false);
        JPanel checkButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        checkButtons.setOpaque(false);
        checkButtons.add(checkAll);
        checkButtons.add(checkNone);
        checkButtons.add(discardSelected);
        checkRow.add(checkButtons, BorderLayout.WEST);
        checkRow.add(checkedLabel, BorderLayout.EAST);
        // #1630：作者獨占一列（名字／來源一行、信箱一行），「設定…」移到下一列左邊
        JPanel authorRow = new JPanel(new BorderLayout(4, 0));
        authorRow.setOpaque(false);
        authorLabel.setMinimumSize(new Dimension(40, 20));
        authorMailLabel.setMinimumSize(new Dimension(40, 20));
        authorMailLabel.setFont(authorLabel.getFont());
        authorMailLabel.setForeground(authorLabel.getForeground());
        authorRow.add(authorLabel, BorderLayout.NORTH);
        authorRow.add(authorMailLabel, BorderLayout.CENTER);
        JScrollPane msgScroll = new JScrollPane(messageArea);
        msgScroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        msgScroll.setPreferredSize(new Dimension(200, 84));
        msgScroll.setMinimumSize(new Dimension(100, MIN_MESSAGE_HEIGHT));
        messageArea.setRows(4);
        JPanel commitButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        commitButtons.setOpaque(false);
        commitButtons.add(commitButton);
        commitButtons.add(commitPushButton);
        // #1630：作者列與 commit／commit 並 push 分成兩列，作者姓名與信箱不會被按鈕擠掉
        JPanel commitFoot = new JPanel(new BorderLayout(0, 4));
        commitFoot.setOpaque(false);
        JPanel actionRow = new JPanel(new BorderLayout(4, 0));
        actionRow.setOpaque(false);
        JPanel authorButtonBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        authorButtonBox.setOpaque(false);
        authorButtonBox.add(authorButton);
        actionRow.add(authorButtonBox, BorderLayout.WEST);
        actionRow.add(commitButtons, BorderLayout.EAST);
        commitFoot.add(authorRow, BorderLayout.NORTH);
        commitFoot.add(actionRow, BorderLayout.SOUTH);
        // #1893：群組標題畫在上緣的留白裡，內容（作者兩行＋按鈕列）一旦比提交區高，BorderLayout 會把它往上擠，
        // 蓋住「提交」標題，看起來像「作提交」。所以最小高度要跟著內容算，不能寫死。
        // （最小高度由 refreshCommitMin() 在每次排版前依內容更新）
        JPanel commitBox = PanelFactory.createGroupPanel(COMMIT_GROUP, bold);
        commitBox.setLayout(new BorderLayout(0, 4));
        this.commitBox = commitBox;
        this.commitFoot = commitFoot;
        commitBox.add(msgScroll, BorderLayout.CENTER);
        commitBox.add(commitFoot, BorderLayout.SOUTH);
        JPanel filesTop = new JPanel(new BorderLayout(0, 4));
        filesTop.setOpaque(false);
        filesTop.add(checkRow, BorderLayout.NORTH);
        filesTop.add(cscroll, BorderLayout.CENTER);
        filesTop.setMinimumSize(new Dimension(160, MIN_FILES_HEIGHT));
        // #1630：變更清單與提交區之間可上下拖曳；視窗變高時多出來的高度給清單，提交區維持記住的高度
        int savedCommit = this.prefs.getInt(GitToolsPrefs.COMMIT_HEIGHT, -1);
        if (savedCommit > 0) {
            refreshCommitMin();
            commitBox.setPreferredSize(new Dimension(commitBox.getPreferredSize().width,
                    Math.max(commitBox.getMinimumSize().height, clampCommitHeight(savedCommit))));
        }
        filesVSplit = gripSplit(javax.swing.JSplitPane.VERTICAL_SPLIT, filesTop, commitBox, 1.0);
        ((GripSplitPaneUI) filesVSplit.getUI()).getDivider().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                rememberCommitHeight();
            }
        });
        JPanel filesPanel = new JPanel(new BorderLayout());
        filesPanel.setOpaque(false);
        filesPanel.add(filesVSplit, BorderLayout.CENTER);
        filesPanel.setMinimumSize(new Dimension(220, 160));
        filesPanel.setPreferredSize(new Dimension(390, 300));
        diffView.setMinimumSize(new Dimension(160, 100));
        diffView.setPreferredSize(new Dimension(320, 300));
        javax.swing.JSplitPane filesSplit = gripSplit(javax.swing.JSplitPane.HORIZONTAL_SPLIT, filesPanel, diffView, 0.42);

        // #1596：中間整塊給變更清單與差異；底部只有可收合的輸出
        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.setOpaque(false);
        center.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        center.add(branchRow, BorderLayout.NORTH);
        center.add(filesSplit, BorderLayout.CENTER);
        center.add(outputPane, BorderLayout.SOUTH);

        history = new GitHistoryPanel(git, this::fillExportCommit);
        history.setCheckoutHandler(this::startCheckoutCommit);
        history.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        tabs.setFont(bold);
        tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.addTab(STATUS_TAB, center);
        tabs.addTab(HISTORY_TAB, history);
        maven = new MavenPanel(this.prefs);
        maven.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        tabs.addTab(BUILD_TAB, maven);
        tabs.setToolTipTextAt(2, "在這個專案執行 Maven 指令");
        stashPanel = new StashPanel(git, this::appendLog, this::refresh);
        stashPanel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        tabs.addTab(STASH_TAB, stashPanel);
        tabs.setToolTipTextAt(3, "列出 git stash，查看差異，套用、套用並刪除或刪除");
        JPanel patchPanel = buildPatchTab(exportWork, apply, exportCommit, main, bold);
        tabs.addTab(PATCH_TAB, patchPanel);
        tabs.setToolTipTextAt(4, "匯出未提交變更、套用 patch、匯出 commit");
        tabs.setToolTipTextAt(0, "目前分支、未提交變更、提交與同步");
        tabs.setToolTipTextAt(1, "提交歷史與分支線圖；可選一個 commit 切過去看看當時的樣子");
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedIndex() == 1) {
                reloadHistoryIfStale();
            } else if (tabs.getSelectedIndex() == 3) {
                reloadStashIfStale();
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
        // 直接指定位置：右邊內容的偏好寬度再大，也照記住的寬度（或預設 150）擺左側
        split.setDividerLocation(left.getPreferredSize().width);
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

    static final int MIN_FILES_HEIGHT = 60;
    static final int MIN_COMMIT_HEIGHT = 96;
    /** commit 訊息框縮到最小時至少留的高度（#1893）。 */
    static final int MIN_MESSAGE_HEIGHT = 40;
    static final int MAX_COMMIT_HEIGHT = 800;

    static int clampCommitHeight(int h) {
        return Math.max(MIN_COMMIT_HEIGHT, Math.min(MAX_COMMIT_HEIGHT, h));
    }

    /** 提交區（群組框）與它底部的作者／按鈕區，最小高度要跟著內容算（#1893）。 */
    private JPanel commitBox;
    private JPanel commitFoot;

    /** 最小高度＝群組框上下留白（含標題）＋訊息框最小高度＋底部內容的實際高度。 */
    void refreshCommitMin() {
        if (commitBox == null || commitFoot == null) {
            return;
        }
        java.awt.Insets in = commitBox.getInsets();
        int h = in.top + in.bottom + MIN_MESSAGE_HEIGHT + 4 + commitFoot.getPreferredSize().height;
        Dimension want = new Dimension(160, Math.max(MIN_COMMIT_HEIGHT, h));
        if (!want.equals(commitBox.getMinimumSize()) || !commitBox.isMinimumSizeSet()) {
            commitBox.setMinimumSize(want);
        }
    }

    @Override
    public void doLayout() {
        refreshCommitMin();
        super.doLayout();
    }

    /** 提交區目前高度（分隔線以下）。 */
    int commitHeight() {
        java.awt.Component bottom = filesVSplit.getBottomComponent();
        return bottom == null ? 0 : bottom.getHeight();
    }

    /** 使用者拖完上下分隔線放開時，把提交區高度存進外掛設定（#1630）。 */
    void rememberCommitHeight() {
        if (filesVSplit.getHeight() <= 0) {
            return;
        }
        int h = commitHeight();
        if (h > 0) {
            prefs.putInt(GitToolsPrefs.COMMIT_HEIGHT, clampCommitHeight(h));
        }
    }

    /** #1630 作者分兩行：「作者：名字（來源）」與「&lt;信箱&gt;」，窄的時候也看得到完整信箱。 */
    static String[] authorLines(GitService.Author a) {
        String d = a.display();
        int lt = d.indexOf(" <");
        int gt = d.indexOf('>', Math.max(lt, 0));
        if (lt < 0 || gt < 0) {
            return new String[] {d, ""};
        }
        return new String[] {d.substring(0, lt) + d.substring(gt + 1), d.substring(lt + 1, gt + 1)};
    }

    private void showAuthor(GitService.Author a) {
        String[] lines = authorLines(a);
        authorLabel.setText(lines[0]);
        authorMailLabel.setText(lines[1].isEmpty() ? " " : lines[1]);
        authorLabel.setToolTipText(a.display());
        authorMailLabel.setToolTipText(a.display());
    }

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
                    if (splitPane != null && splitPane.getOrientation() == javax.swing.JSplitPane.VERTICAL_SPLIT) {
                        // 上下分隔：橫向一排小點
                        int cy = h / 2 - 1;
                        int spanX = Math.min(w - 8, 60);
                        int x0 = (w - spanX) / 2;
                        for (int x = x0; x < x0 + spanX; x += 5) {
                            g.setColor(java.awt.Color.WHITE);
                            g.fillRect(x, cy - 1, 2, 2);
                            g.setColor(CandyTheme.EDGE);
                            g.fillRect(x + 1, cy, 2, 2);
                        }
                        return;
                    }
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

    static final String CHECK_ALL_LABEL = "全選";
    static final String CHECK_NONE_LABEL = "全不選";
    static final String AUTHOR_LABEL = "設定…";
    static final String COMMIT_LABEL = "commit";
    static final String COMMIT_PUSH_LABEL = "commit 並 push";
    static final String PUSH_LABEL = "push";
    static final String COMMIT_GROUP = "提交";
    static final String MESSAGE_HINT = "commit 訊息（第一行是標題）";

    static javax.swing.JSplitPane gripSplit(int orientation, java.awt.Component a, java.awt.Component b, double weight) {
        javax.swing.JSplitPane sp = new javax.swing.JSplitPane(orientation, a, b);
        sp.setUI(new GripSplitPaneUI());
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.setContinuousLayout(true);
        sp.setDividerSize(DIVIDER_SIZE);
        sp.setResizeWeight(weight);
        return sp;
    }

    /** 多行輸入框，空白時顯示灰色提示（#1570）。 */
    static final class HintArea extends JTextArea {
        private final String hint;

        HintArea(String hint) {
            this.hint = hint;
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && hint != null) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(UiFonts.chinesePlain(12));
                g2.setColor(new java.awt.Color(118, 118, 118));
                java.awt.Insets in = getInsets();
                g2.drawString(hint, in.left + 2, in.top + g2.getFontMetrics().getAscent());
                g2.dispose();
            }
        }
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

    /** 「Patch」分頁（#1596）：原本在狀態頁下方的 Patch 搬移區塊，功能不變；下方放同一份輸出紀錄。 */
    private JPanel buildPatchTab(CandyButton exportWork, CandyButton apply, CandyButton exportCommit, Font main,
                                 Font bold) {
        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row1.setOpaque(false);
        row1.add(exportWork);
        includeUntracked = new javax.swing.JCheckBox(INCLUDE_UNTRACKED_LABEL,
                Boolean.parseBoolean(prefs.get(INCLUDE_UNTRACKED_KEY, "false")));
        includeUntracked.setFont(main);
        includeUntracked.setOpaque(false);
        includeUntracked.setForeground(CandyTheme.INK);
        includeUntracked.setToolTipText("勾選時，匯出的 patch 也包含未追蹤的新檔案（遵守 .gitignore）；不會動到暫存區");
        includeUntracked.addActionListener(e -> prefs.put(INCLUDE_UNTRACKED_KEY,
                Boolean.toString(includeUntracked.isSelected())));
        row1.add(includeUntracked);
        row1.add(apply);
        JPanel row2 = new JPanel(new BorderLayout(4, 0));
        row2.setOpaque(false);
        row2.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        row2.add(exportCommit, BorderLayout.WEST);
        row2.add(commitField, BorderLayout.CENTER);
        JPanel group = PanelFactory.createGroupPanel(PATCH_GROUP, bold);
        group.setLayout(new GridLayout(2, 1, 0, 6));
        group.add(row1);
        group.add(row2);
        JLabel hint = new JLabel("<html>匯出：把未提交的變更，或指定的 commit，存成 .patch 檔。<br>"
                + "套用：選一個 .patch，先檢查有沒有衝突，確認後才套用。<br>"
                + "執行結果會寫在下方的輸出裡。</html>");
        hint.setFont(main);
        hint.setForeground(CandyTheme.MUTED);
        hint.setBorder(BorderFactory.createEmptyBorder(8, 6, 0, 6));
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(group, BorderLayout.NORTH);
        top.add(hint, BorderLayout.CENTER);
        patchLog = new JTextArea();
        patchLog.setEditable(false);
        patchLog.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        patchLog.setBackground(CandyTheme.FIELD);
        patchLog.setLineWrap(true);
        patchLog.setDocument(log.getDocument());
        JScrollPane ps = new JScrollPane(patchLog);
        ps.setBorder(BorderFactory.createTitledBorder(BorderFactory.createLineBorder(CandyTheme.EDGE), OutputPane.TITLE));
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(top, BorderLayout.NORTH);
        panel.add(ps, BorderLayout.CENTER);
        return panel;
    }

    /** 歷史分頁「填入匯出 commit」：填到輸入框並切到「Patch」分頁。 */
    void fillExportCommit(String hash) {
        commitField.setText(hash);
        tabs.setSelectedIndex(tabs.indexOfTab(PATCH_TAB));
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
        if (commitButton == null || pushButton == null) {
            return; // 建構中
        }
        int total = changes.changeCount();
        int checkedN = changes.checkedChanges().size();
        boolean msgOk = !messageArea.getText().trim().isEmpty();
        checkAll.setEnabled(on && total > 0);
        checkNone.setEnabled(on && checkedN > 0);
        if (discardSelected != null) {
            discardSelected.setEnabled(on && checkedN > 0 && !merging());
        }
        authorButton.setEnabled(on);
        commitButton.setEnabled(on && checkedN > 0 && msgOk);
        commitPushButton.setEnabled(on && checkedN > 0 && msgOk);
        if (merging()) {
            // 合併中：沒有衝突就能 commit 完成合併（訊息留空時用 git 準備的合併訊息）
            boolean canFinish = on && lastMerge.conflicts.isEmpty();
            commitButton.setEnabled(canFinish);
            commitPushButton.setEnabled(canFinish);
            commitButton.setToolTipText("完成進行中的合併：提交合併結果；訊息留空時使用 git 準備的合併訊息");
        }
        if (abortMergeButton != null) {
            abortMergeButton.setEnabled(on && merging());
        }
        if (mergeButton != null && merging()) {
            mergeButton.setEnabled(false);
        }
        pushButton.setEnabled(on && unpushed > 0);
        if (fetchCurrentButton != null) {
            String blocker = GitService.currentFetchBlocker(lastStatus);
            fetchCurrentButton.setEnabled(on && blocker == null);
            fetchCurrentButton.setToolTipText(fetchCurrentTip(lastStatus));
        }
        pushButton.setText(unpushed > 0 ? PUSH_LABEL + "（" + unpushed + "）" : PUSH_LABEL);
        checkedLabel.setText(total == 0 ? "沒有變更" : "已勾選 " + checkedN + "／" + total);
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
        changes.clearChanges();
        diffView.setMessage(DiffView.EMPTY_TEXT);
        branchLabel.setText("請先新增一個本機 Git 專案資料夾");
        setPathText(null);
        reloadProjects();
        if (projectModel.isEmpty()) {
            setRepoActionsEnabled(false);
        }
    }

    // ---- 狀態與快捷操作 ----

    void refresh() {
        refresh(false);
    }

    private void reloadStashIfStale() {
        Path dir = projectList.getSelectedValue();
        if (stashStale || !java.util.Objects.equals(dir, stashPanel.project())) {
            stashStale = false;
            stashPanel.setProject(dir);
        }
    }

    private Path mavenProject;

    /** 建置分頁跟著選中的專案走（換專案時，其他專案正在跑的建置繼續跑）。 */
    private void syncMavenProject() {
        Path dir = projectList.getSelectedValue();
        if (!java.util.Objects.equals(dir, mavenProject)) {
            mavenProject = dir;
            maven.setProject(dir);
        }
    }

    /** @param announce true＝使用者按下按鈕：輸出區寫「執行中…」；選專案時的自動刷新不寫。 */
    private void refresh(boolean announce) {
        Path dir = projectList.getSelectedValue();
        markHistoryStale();
        syncMavenProject();
        stashStale = true;
        if (tabs.getSelectedIndex() == 3) {
            reloadStashIfStale();
        }
        if (dir == null) {
            setRepoActionsEnabled(false);
            setPathText(null);
            return;
        }
        setPathText(dir);
        setRepoActionsEnabled(true);
        submit(() -> {
            GitStatus st = git.parsedStatus(dir);
            GitService.MergeState merge = git.mergeState(dir);
            GitService.Author a = git.author(dir);
            int n = git.unpushedCount(dir, st);
            GitService.HeadInfo head = null;
            try {
                head = git.headInfo(dir);
            } catch (IOException ignore) {
                // 讀不到 HEAD 資訊時照舊顯示分支
            }
            return new Snapshot(dir, st, a, n, head, merge);
        }, (snap, streamed) -> {
            if (!java.util.Objects.equals(snap.dir, projectList.getSelectedValue())) {
                return; // 已換專案，丟掉舊結果
            }
            GitStatus status = snap.status;
            lastStatus = status;
            author = snap.author;
            unpushed = Math.max(0, snap.unpushed);
            lastHead = snap.head;
            lastMerge = snap.merge;
            String summary = branchSummary(status, snap.head, snap.merge);
            branchLabel.setText(summary);
            branchLabel.setToolTipText(summary);
            updateMergeControls(snap.merge);
            updateBackToBranch(dir, status, snap.head);
            showAuthor(author);
            pushButton.setToolTipText(snap.unpushed < 0 ? "這個專案沒有 origin 遠端，無法 push"
                    : status.detached ? "分離 HEAD，請先切換到分支再 push"
                    : unpushed > 0 ? "git " + String.join(" ", GitService.pushArgs(status)) + "：推送 " + unpushed + " 個 commit（不提供強制推送）"
                    : "沒有要推送的 commit");
            GitStatus.Change before = changes.getSelectedValue();
            changes.setChanges(status.changes);
            if (changes.getSelectedValue() == null) {
                diffView.setMessage(status.clean() ? "工作區乾淨，沒有未提交的變更" : DiffView.EMPTY_TEXT);
            } else if (before != null) {
                showDiff(); // 同一個檔案內容可能變了，重讀差異
            }
            updateButtons();
            if (status.clean()) {
                appendLog("工作區乾淨，沒有未提交的變更");
            }
        }, true, announce, false);
    }

    private static final class Snapshot {
        final Path dir;
        final GitStatus status;
        final GitService.Author author;
        final int unpushed;
        final GitService.HeadInfo head;
        final GitService.MergeState merge;

        Snapshot(Path dir, GitStatus status, GitService.Author author, int unpushed, GitService.HeadInfo head,
                 GitService.MergeState merge) {
            this.dir = dir;
            this.status = status;
            this.author = author;
            this.unpushed = unpushed;
            this.head = head;
            this.merge = merge;
        }
    }

    // ---- 切到某個 commit／回到分支 ----

    /** 切到 commit／回到分支時的確認與提示對話框；測試可換成自動回答。 */
    interface CheckoutAsker {
        boolean confirmCheckout(java.awt.Component parent, String message);

        void showProblem(java.awt.Component parent, String title, String message);
    }

    private CheckoutAsker checkoutAsker = new CheckoutAsker() {
        @Override
        public boolean confirmCheckout(java.awt.Component parent, String message) {
            Object[] options = {GitHistoryPanel.CHECKOUT_LABEL, "取消"};
            int r = JOptionPane.showOptionDialog(parent, message, GitHistoryPanel.CHECKOUT_LABEL,
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
            return r == 0;
        }

        @Override
        public void showProblem(java.awt.Component parent, String title, String message) {
            JOptionPane.showMessageDialog(parent, message, title, JOptionPane.WARNING_MESSAGE);
        }
    };

    void setCheckoutAskerForTest(CheckoutAsker a) {
        checkoutAsker = a;
    }

    CandyButton backToBranchButtonForTest() {
        return backToBranchButton;
    }

    static final String DETACH_RETURN_PREFIX = "detachReturn.";

    /** 每個專案各自記住切走前的分支；prefs 鍵長度有限，用路徑的雜湊。 */
    static String detachReturnKey(Path dir) {
        String p = dir.toAbsolutePath().normalize().toString();
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest(p.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
                sb.append(String.format("%02x", b));
            }
            return DETACH_RETURN_PREFIX + sb.substring(0, 24);
        } catch (java.security.NoSuchAlgorithmException e) {
            return DETACH_RETURN_PREFIX + Integer.toHexString(p.hashCode());
        }
    }

    /** 頂部分支列文字：分離 HEAD 時不寫「目前分支」，改寫目前在哪個 commit。 */
    static String branchSummary(GitStatus status, GitService.HeadInfo head) {
        return branchSummary(status, head, null);
    }

    /** 合併中（MERGE_HEAD 存在）時在分支列後面加上「合併中」（#1916）。 */
    static String branchSummary(GitStatus status, GitService.HeadInfo head, GitService.MergeState merge) {
        String base = plainBranchSummary(status, head);
        if (merge == null || !merge.inProgress) {
            return base;
        }
        String m = merge.from.isEmpty() ? "合併中" : "合併中（合併 " + merge.from + "）";
        if (!merge.conflicts.isEmpty()) {
            m += "，還有 " + merge.conflicts.size() + " 個衝突未解決";
        } else {
            m += "，可 commit 完成或放棄";
        }
        return base + "　【" + m + "】";
    }

    private static String plainBranchSummary(GitStatus status, GitService.HeadInfo head) {
        if (status.detached) {
            if (head == null || head.shortHash.isEmpty()) {
                return "目前不在分支上（分離 HEAD）";
            }
            String s = "目前在 commit " + head.shortHash + "（不在分支上）";
            return head.subject.isEmpty() ? s : s + "　" + head.subject;
        }
        return "目前分支：" + status.summary();
    }

    private void updateBackToBranch(Path dir, GitStatus status, GitService.HeadInfo head) {
        if (backToBranchButton == null) {
            return;
        }
        boolean detached = status.detached;
        backToBranchButton.setVisible(detached);
        String saved = prefs.get(detachReturnKey(dir), "");
        if (detached) {
            backToBranchButton.setText(saved.isEmpty() ? BACK_TO_BRANCH_LABEL : BACK_TO_BRANCH_LABEL + "（" + saved + "）");
            backToBranchButton.setToolTipText(saved.isEmpty()
                    ? "回到切過來之前的位置（git checkout -）；找不到時可以改用「切換分支…」"
                    : "切回分支 " + saved);
        }
        boolean on = hasProject && busy == 0;
        backToBranchButton.setEnabled(on && detached);
        history.setCheckoutBusy(busy != 0);
        java.awt.Container parent = backToBranchButton.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    private void setCheckoutBusy(boolean busy) {
        history.setCheckoutBusy(busy);
    }

    /** 「歷史」分頁的「切到這個 commit」（按鈕或右鍵選單）。 */
    void startCheckoutCommit(GitCommit c) {
        Path dir = projectList.getSelectedValue();
        if (dir == null || c == null) {
            return;
        }
        final String hash = c.hash;
        final String shortHash = c.shortHash();
        final String subject = c.subject;
        setCheckoutBusy(true);
        submit(() -> {
            GitStatus st = git.parsedStatus(dir);
            GitService.HeadInfo head = git.headInfo(dir);
            return new Object[] {st, head};
        }, (o, streamed) -> {
            setCheckoutBusy(false);
            if (!java.util.Objects.equals(dir, projectList.getSelectedValue())) {
                return;
            }
            GitStatus st = (GitStatus) o[0];
            GitService.HeadInfo head = (GitService.HeadInfo) o[1];
            if (head.hash.equals(hash)) {
                appendLog("目前已經在 commit " + shortHash);
                return;
            }
            if (GitService.hasTrackedChanges(st)) {
                String msg = "工作區有 " + GitService.trackedChangeCount(st) + " 個未提交的變更，不能切到 commit "
                        + shortHash + "。\n" + GitService.DIRTY_SUFFIX;
                appendLog(msg.replace('\n', ' '));
                checkoutAsker.showProblem(this, GitHistoryPanel.CHECKOUT_LABEL, msg);
                return;
            }
            String from = head.detached ? "commit " + head.shortHash + "（不在分支上）" : "分支 " + head.branch;
            String msg = "要切到 commit " + shortHash + "「" + subject + "」嗎？\n\n"
                    + "工作區的檔案會變成這個 commit 當時的樣子。\n"
                    + "分支不會移動，之後可以按「" + BACK_TO_BRANCH_LABEL + "」切回" 
                    + (head.detached ? "原本的分支" : "「" + head.branch + "」") + "。\n"
                    + "目前位置：" + from;
            if (!checkoutAsker.confirmCheckout(this, msg)) {
                appendLog("已取消切到 commit " + shortHash);
                return;
            }
            // 從分支切走才記住分支；已經在分離狀態再切到別的 commit 時，保留原本記住的分支
            if (!head.detached && head.branch != null) {
                prefs.put(detachReturnKey(dir), head.branch);
            }
            appendLog("$ git checkout --detach " + shortHash);
            setCheckoutBusy(true);
            submit(() -> git.checkoutCommit(dir, hash, shortHash), (res, n) -> {
                setCheckoutBusy(false);
                appendLog(res.message);
                if (res.blocked || !res.ok) {
                    checkoutAsker.showProblem(this, GitHistoryPanel.CHECKOUT_LABEL, res.message);
                }
                refresh();
            }, true, false, false);
        }, true, false, false);
    }

    /** 「回到分支」。 */
    void startReturnToBranch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        final String saved = prefs.get(detachReturnKey(dir), "");
        submit(() -> git.parsedStatus(dir), (st, streamed) -> {
            if (!st.detached) {
                refresh();
                return;
            }
            if (GitService.hasTrackedChanges(st)) {
                String msg = "工作區有 " + GitService.trackedChangeCount(st) + " 個未提交的變更，不能回到分支。\n"
                        + GitService.DIRTY_SUFFIX;
                appendLog(msg.replace('\n', ' '));
                checkoutAsker.showProblem(this, BACK_TO_BRANCH_LABEL, msg);
                return;
            }
            if (!saved.isEmpty()) {
                doReturnToBranch(dir, saved, false);
                return;
            }
            // 不知道原本在哪個分支：先試 git checkout -，不行再讓使用者挑分支
            doReturnToBranch(dir, null, true);
        }, true, false, false);
    }

    private void doReturnToBranch(Path dir, String branch, boolean fallbackToPicker) {
        appendLog(branch == null ? "$ git checkout -" : "$ git checkout " + branch);
        submit(() -> git.returnToBranch(dir, branch), (res, n) -> {
            if (!res.ok && fallbackToPicker && !res.blocked) {
                appendLog(res.message);
                appendLog("找不到原本的分支，請選一個要切換過去的分支");
                refresh();
                startSwitchBranch();
                return;
            }
            appendLog(res.message);
            if (res.blocked || !res.ok) {
                checkoutAsker.showProblem(this, BACK_TO_BRANCH_LABEL, res.message);
            }
            if (res.ok) {
                prefs.put(detachReturnKey(dir), null);
            }
            refresh();
        }, true, false, false);
    }

    // ---- 差異、commit、push、作者（#1570） ----

    /** 背景讀選取檔案的差異；換選取時舊結果丟掉。 */
    private void showDiff() {
        Path dir = projectList.getSelectedValue();
        GitStatus.Change c = changes.getSelectedValue();
        final int gen = ++diffGeneration;
        if (dir == null || c == null) {
            return;
        }
        diffView.setMessage(c.newPath() + "　" + RUNNING_TEXT);
        diffWorker.submit(() -> {
            GitDiff d;
            String err = null;
            try {
                d = git.workingDiff(dir, c);
            } catch (Exception ex) {
                d = null;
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

    private void editAuthor() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        String[] v = authorAsker.ask(this, author, false);
        if (v == null) {
            return;
        }
        appendLog("$ git config --local user.name / user.email");
        submit(() -> git.setLocalAuthor(dir, v[0], v[1]), (r, streamed) -> {
            appendLog(r.ok() ? "已設定這個專案的作者：" + v[0] + " <" + v[1] + ">" : "設定作者失敗：" + r.text());
            refresh();
        }, true, false, false);
    }

    private static final class CommitOutcome {
        final GitRunner.Result author;
        final GitRunner.Result commit;
        final GitRunner.Result push;

        CommitOutcome(GitRunner.Result author, GitRunner.Result commit, GitRunner.Result push) {
            this.author = author;
            this.commit = commit;
            this.push = push;
        }
    }

    /** 只提交勾選的檔案；作者兩邊都沒設時先開設定框。pushAfter＝成功後接著 push。合併中則完成合併提交（#1916）。 */
    void doCommit(boolean pushAfter) {
        Path dir = projectList.getSelectedValue();
        if (dir != null && lastMerge != null && lastMerge.inProgress) {
            doMergeCommit(dir, pushAfter);
            return;
        }
        java.util.List<GitStatus.Change> sel = changes.checkedChanges();
        String msg = messageArea.getText();
        if (dir == null || sel.isEmpty() || msg.trim().isEmpty() || busy > 0) {
            return;
        }
        String[] newAuthor = null;
        if (author == null || !author.complete()) {
            newAuthor = authorAsker.ask(this, author, true);
            if (newAuthor == null) {
                appendLog("已取消 commit（尚未設定作者）");
                return;
            }
        }
        final String[] na = newAuthor;
        if (na != null) {
            appendLog("$ git config --local user.name / user.email");
        }
        appendLog("$ git add／commit（只提交勾選的 " + sel.size() + " 個檔案）");
        if (pushAfter) {
            remoteCache.clear();
        }
        submit(() -> {
            if (na != null) {
                GitRunner.Result r = git.setLocalAuthor(dir, na[0], na[1]);
                if (!r.ok()) {
                    return new CommitOutcome(r, null, null);
                }
            }
            GitRunner.Result c = git.commitSelected(dir, sel, msg);
            GitRunner.Result p = c.ok() && pushAfter ? git.push(dir) : null;
            return new CommitOutcome(null, c, p);
        }, (o, streamed) -> {
            if (o.author != null) {
                appendLog("設定作者失敗：" + o.author.text());
            } else {
                String t = o.commit.text();
                appendLog(t.isEmpty() ? (o.commit.ok() ? "完成" : "失敗（代碼 " + o.commit.exit + "）") : t);
                if (o.commit.ok()) {
                    appendLog("commit 完成（" + sel.size() + " 個檔案）");
                    messageArea.setText("");
                } else {
                    appendLog("commit 失敗（代碼 " + o.commit.exit + "）");
                }
                if (o.push != null) {
                    String pt = o.push.text();
                    if (!pt.isEmpty()) {
                        appendLog(pt);
                    }
                    logPush(o.push);
                }
            }
            refresh();
        }, true, true, false);
    }

    // ---- 捨棄所選變更（#1922） ----

    void setDiscardAskerForTest(DiscardAsker a) {
        discardAsker = a;
    }

    void setTrashForTest(GitDiscard.Trash t) {
        trash = t;
    }

    CandyButton discardButtonForTest() {
        return discardSelected;
    }

    /** 確認對話框內容：數量、檔名清單（太多時捲動）與說明。 */
    static javax.swing.JComponent discardConfirmView(java.util.List<GitStatus.Change> selected) {
        JPanel box = new JPanel(new BorderLayout(0, 6));
        JLabel head = new JLabel("要捨棄這 " + selected.size() + " 個檔案的變更嗎？");
        head.setFont(UiFonts.chineseBold(13));
        box.add(head, BorderLayout.NORTH);
        javax.swing.DefaultListModel<String> m = new javax.swing.DefaultListModel<>();
        for (GitStatus.Change c : selected) {
            m.addElement(c.label() + "　" + GitDiscard.displayName(c));
        }
        javax.swing.JList<String> list = new javax.swing.JList<>(m);
        list.setFont(UiFonts.chinesePlain(12));
        list.setFocusable(false);
        JScrollPane sp = new JScrollPane(list);
        sp.setPreferredSize(new Dimension(380, Math.min(220, Math.max(60, selected.size() * 20 + 6))));
        box.add(sp, BorderLayout.CENTER);
        JLabel note = new JLabel("<html>已追蹤的檔案會還原成最後一次 commit 的樣子；<br>新增或未追蹤的檔案會移到垃圾桶（系統不支援垃圾桶時會保留並在輸出說明）。</html>");
        note.setFont(UiFonts.chinesePlain(12));
        box.add(note, BorderLayout.SOUTH);
        return box;
    }

    void discardChecked() {
        Path dir = projectList.getSelectedValue();
        java.util.List<GitStatus.Change> sel = changes.checkedChanges();
        if (dir == null || sel.isEmpty() || busy > 0) {
            return;
        }
        if (merging()) {
            appendLog("合併中不能捨棄所選變更");
            return;
        }
        if (!discardAsker.confirmDiscard(this, sel)) {
            appendLog("已取消捨棄所選變更");
            return;
        }
        final GitDiscard.Trash t = trash;
        submit(() -> GitDiscard.discard(git, dir, sel, t), (o, streamed) -> {
            for (String line : o.log) {
                appendLog(line);
            }
            refresh();
        }, true, true, false);
    }

    // ---- 目錄路徑（#1915） ----

    private void setPathText(Path dir) {
        if (dir == null) {
            pathLabel.setFullText("");
            pathLabel.setToolTipText(null);
            copyPathButton.setVisible(false);
            return;
        }
        String full = dir.toAbsolutePath().normalize().toString();
        pathLabel.setFullText(PATH_PREFIX + full);
        pathLabel.setToolTipText("<html>" + escapeHtml(full) + "</html>");
        copyPathButton.setVisible(true);
    }

    void copyProjectPath() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        String full = dir.toAbsolutePath().normalize().toString();
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new java.awt.datatransfer.StringSelection(full), null);
            appendLog("已複製目錄路徑：" + full);
        } catch (RuntimeException ex) {
            appendLog("複製目錄路徑失敗：" + ex.getMessage());
        }
    }

    // ---- 合併分支（#1916） ----

    /** 合併相關的詢問；測試可換成自動回答。 */
    interface MergeAsker {
        /** 選要合併進來的分支；取消回 null。 */
        MergeBranchRequest askMerge(java.awt.Component parent, BranchLoad load, GitMergeDialog.IncomingCounter counter);

        /** 工作區不乾淨等原因不能合併時的提示。 */
        void showBlocked(java.awt.Component parent, String message);

        /** 衝突提示；回 true＝放棄合併。 */
        boolean showConflict(java.awt.Component parent, String branch, java.util.List<String> conflicts);
    }

    private MergeAsker mergeAsker = new MergeAsker() {
        @Override
        public MergeBranchRequest askMerge(java.awt.Component parent, BranchLoad load, GitMergeDialog.IncomingCounter counter) {
            return GitMergeDialog.show(parent, load, counter);
        }

        @Override
        public void showBlocked(java.awt.Component parent, String message) {
            JOptionPane.showMessageDialog(parent, message, GitMergeDialog.TITLE, JOptionPane.WARNING_MESSAGE);
        }

        @Override
        public boolean showConflict(java.awt.Component parent, String branch, java.util.List<String> conflicts) {
            return GitMergeDialog.showConflict(parent, branch, conflicts);
        }
    };

    void setMergeAskerForTest(MergeAsker a) {
        mergeAsker = a;
    }

    private boolean merging() {
        return lastMerge != null && lastMerge.inProgress;
    }

    private void updateMergeControls(GitService.MergeState merge) {
        if (abortMergeButton == null) {
            return;
        }
        boolean in = merge != null && merge.inProgress;
        abortMergeButton.setVisible(in);
        abortMergeButton.setEnabled(in && hasProject && busy == 0);
        if (mergeButton != null && in) {
            mergeButton.setEnabled(false);
            mergeButton.setToolTipText("目前在合併中，請先 commit 完成合併或放棄合併");
        } else if (mergeButton != null) {
            mergeButton.setToolTipText("把選取的本機或遠端分支合併進目前分支；工作區有未提交變更時不會合併，遇到衝突會停下來，只提供放棄合併");
        }
        java.awt.Container parent = abortMergeButton.getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    void startMergeBranch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null || busy > 0) {
            return;
        }
        if (merging()) {
            mergeAsker.showBlocked(this, "目前已經在合併中，請先完成合併（commit）或放棄合併。");
            return;
        }
        if (lastStatus != null && lastStatus.detached) {
            mergeAsker.showBlocked(this, "目前不在分支上（分離 HEAD），請先切換到分支再合併。");
            return;
        }
        if (lastStatus != null && !lastStatus.clean()) {
            mergeAsker.showBlocked(this, "工作區有 " + lastStatus.changes.size()
                    + " 個未提交的變更，不能合併。\n" + GitService.DIRTY_SUFFIX);
            return;
        }
        BranchLoad load = startLoading(dir);
        MergeBranchRequest req = mergeAsker.askMerge(this, load, b -> git.incomingCount(dir, b));
        if (req == null) {
            if (load.error() != null) {
                appendLog("失敗：" + load.error());
            }
            appendLog("已取消合併分支");
            return;
        }
        String cmd = req.allowFastForward ? "merge --no-edit " + req.branch : "merge --no-ff --no-edit " + req.branch;
        appendLog("$ git " + cmd);
        remoteCache.clear();
        submit(() -> git.merge(dir, req.branch, req.allowFastForward), (res, streamed) -> {
            appendLog(res.message);
            if (res.kind == GitService.MergeResult.Kind.CONFLICT) {
                boolean abort = mergeAsker.showConflict(this, req.branch, res.conflicts);
                if (abort) {
                    // 這裡還在 EDT 事件裡、busy 尚未歸零，排到下一輪再放棄；abortMerge 結束後會重新整理
                    SwingUtilities.invokeLater(() -> abortMerge(dir));
                } else {
                    refresh();
                }
                return;
            }
            if (res.kind == GitService.MergeResult.Kind.BLOCKED) {
                mergeAsker.showBlocked(this, res.message);
            }
            refresh();
        }, true, true, false);
    }

    void abortMerge() {
        Path dir = projectList.getSelectedValue();
        if (dir != null) {
            abortMerge(dir);
        }
    }

    private void abortMerge(Path dir) {
        if (busy > 0) {
            return;
        }
        appendLog("$ git merge --abort");
        remoteCache.clear();
        submit(() -> git.abortMerge(dir), (r, streamed) -> {
            String t = r.text();
            if (!t.isEmpty()) {
                appendLog(t);
            }
            appendLog(r.ok() ? "已放棄合併，回到合併前的狀態" : "放棄合併失敗（代碼 " + r.exit + "）");
            refresh();
        }, true, true, false);
    }

    /** 合併中的 commit：完成合併提交。還有衝突未解決時不提交。 */
    private void doMergeCommit(Path dir, boolean pushAfter) {
        if (busy > 0) {
            return;
        }
        if (!lastMerge.conflicts.isEmpty()) {
            mergeAsker.showBlocked(this, "還有 " + lastMerge.conflicts.size() + " 個衝突檔案沒解決：\n"
                    + String.join("\n", lastMerge.conflicts) + "\n請在編輯器解決衝突並儲存後，再回來 commit。");
            return;
        }
        String[] newAuthor = null;
        if (author == null || !author.complete()) {
            newAuthor = authorAsker.ask(this, author, true);
            if (newAuthor == null) {
                appendLog("已取消 commit（尚未設定作者）");
                return;
            }
        }
        final String[] na = newAuthor;
        final String msg = messageArea.getText();
        appendLog("$ git commit（完成合併）");
        if (pushAfter) {
            remoteCache.clear();
        }
        submit(() -> {
            if (na != null) {
                GitRunner.Result r = git.setLocalAuthor(dir, na[0], na[1]);
                if (!r.ok()) {
                    return new CommitOutcome(r, null, null);
                }
            }
            GitRunner.Result c = git.commitMerge(dir, msg);
            GitRunner.Result p = c.ok() && pushAfter ? git.push(dir) : null;
            return new CommitOutcome(null, c, p);
        }, (o, streamed) -> {
            if (o.author != null) {
                appendLog("設定作者失敗：" + o.author.text());
            } else {
                String t = o.commit.text();
                if (!t.isEmpty()) {
                    appendLog(t);
                }
                appendLog(o.commit.ok() ? "合併完成" : "合併提交失敗（代碼 " + o.commit.exit + "）");
                if (o.commit.ok()) {
                    messageArea.setText("");
                }
                if (o.push != null) {
                    String pt = o.push.text();
                    if (!pt.isEmpty()) {
                        appendLog(pt);
                    }
                    logPush(o.push);
                }
            }
            refresh();
        }, true, true, false);
    }

    void doPush() {
        Path dir = projectList.getSelectedValue();
        if (dir == null || unpushed <= 0 || busy > 0) {
            return;
        }
        appendLog("$ git " + (lastStatus == null ? "push" : String.join(" ", GitService.pushArgs(lastStatus))));
        remoteCache.clear();
        submit(() -> git.push(dir), (r, streamed) -> {
            if (streamed == 0 || !r.ok()) {
                String t = r.text();
                if (!t.isEmpty()) {
                    appendLog(t);
                }
            }
            logPush(r);
            refresh();
        }, true, true, true);
    }

    private void logPush(GitRunner.Result r) {
        if (r.ok()) {
            appendLog("push 完成");
        } else if (GitService.isPushRejected(r)) {
            appendLog(GitService.PUSH_REJECTED_TEXT);
        } else {
            appendLog("push 失敗（代碼 " + r.exit + "）" + (r.text().isEmpty() ? "" : "：" + r.text()));
        }
    }

    /** 「只 fetch 目前分支」的說明：可以時寫出會抓哪個遠端分支，不行時寫原因（#1636）。 */
    static String fetchCurrentTip(GitStatus st) {
        if (st == null) {
            return FETCH_CURRENT_TIP;
        }
        String blocker = GitService.currentFetchBlocker(st);
        if (blocker != null) {
            return blocker;
        }
        return "只 fetch 目前分支：只更新 " + st.upstream + "（不抓其他遠端分支；要看別人新建的分支請用「fetch 全部」）";
    }

    static String fetchCurrentTitle(GitStatus st) {
        return st == null || st.upstream == null || st.upstream.isEmpty()
                ? "fetch（只抓目前分支）"
                : "fetch（只抓目前分支 " + st.upstream + "）";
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

    /** 「清理瘦身…」（#1893）：先確認，再在背景依序 fetch --prune、reflog expire、gc；跑的時候所有按鈕（含這顆）停用。 */
    private void startCleanup() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        CleanupRequest req = asker.askCleanup(this);
        if (req == null) {
            appendLog("已取消清理瘦身");
            return;
        }
        appendLog("$ 清理瘦身" + (req.aggressive ? "（深度壓縮）" : ""));
        remoteCache.clear();
        submit(() -> git.cleanup(dir, req.aggressive, line -> SwingUtilities.invokeLater(() -> appendLog(line))),
                (r, streamed) -> {
                    String t = r.text();
                    appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
                    if (!r.ok()) {
                        appendLog("失敗（代碼 " + r.exit + "）");
                    }
                    refresh();
                }, true, true, false);
    }

    /** 「刪除分支…」（#1893）：對話框先開、清單背景載入；刪除也在背景執行，結果與錯誤都寫進輸出區。 */
    private void startDeleteBranch() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        BranchLoad load = startLoading(dir);
        DeleteBranchRequest req = asker.askDeleteBranch(this, load);
        if (req == null) {
            if (load.error() != null) {
                appendLog("失敗：" + load.error());
            }
            appendLog("已取消刪除分支");
            return;
        }
        runDelete(dir, req, false);
    }

    /** force＝false 先用 branch -d；因為沒合併而失敗時，再確認一次才用 -D 重來（不會自動強制）。 */
    private void runDelete(Path dir, DeleteBranchRequest req, boolean force) {
        appendLog("$ git branch " + (force ? "-D " : "-d ") + req.name
                + (req.remoteRef == null ? "" : "（成功後再刪遠端 " + req.remoteRef + "）"));
        remoteCache.clear();
        submit(() -> git.deleteBranch(dir, req.name, req.remoteRef, force), (r, streamed) -> {
            if (!force && GitService.isNotFullyMerged(r)) {
                appendLog("分支 " + req.name + " 有尚未合併的 commit，還沒有刪除");
                if (asker.confirmForceDelete(this, req.name)) {
                    runDelete(dir, req, true);
                } else {
                    appendLog("已取消刪除分支，保留 " + req.name);
                    refresh();
                }
                return;
            }
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog("失敗（代碼 " + r.exit + "）");
            }
            refresh();
        }, true, true, false);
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
        final boolean withUntracked = includeUntracked != null && includeUntracked.isSelected();
        backgroundBusy(() -> git.exportWorkingTree(dir, withUntracked), wp -> {
            if (wp.patch == null) {
                appendLog(withUntracked ? "沒有未提交的變更可匯出（也沒有未追蹤的新檔案）"
                        : "沒有未提交的變更可匯出（未追蹤的新檔案可勾選「包含未追蹤檔」一起匯出）");
                return;
            }
            if (withUntracked) {
                appendLog("包含 " + wp.untracked + " 個未追蹤檔");
            }
            savePatch(dir, wp.patch, "changes.patch");
        });
    }

    /** 「Git 路徑…」：指定 git 執行檔，存在外掛設定（#1903）。 */
    private void editGitPath() {
        CandyTextField field = new CandyTextField(prefs.get(GitLocator.GIT_PATH_KEY, ""), 30);
        JPanel form = gitPathForm(field);
        Object[] options = {"確定", "取消"};
        int r = JOptionPane.showOptionDialog(this, form, "Git 路徑", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (r != JOptionPane.OK_OPTION) {
            return;
        }
        String v = field.getText().trim();
        String err = GitLocator.validateConfigured(v);
        if (err != null) {
            appendLog("Git 路徑沒有變更：" + err + "（" + v + "）");
            return;
        }
        prefs.put(GitLocator.GIT_PATH_KEY, v);
        GitLocator.setConfiguredPath(v);
        appendLog(v.isEmpty() ? "Git 路徑：自動尋找" : "Git 路徑：" + v);
        if (projectList.getSelectedValue() != null) {
            refresh();
        }
    }

    static JPanel gitPathForm(CandyTextField field) {
        JPanel p = new JPanel(new BorderLayout(4, 6));
        JLabel hint = new JLabel("<html>指定 git 執行檔的完整路徑。<br>留空＝自動尋找：先用系統 PATH，再找常見安裝位置<br>"
                + "（例如 /usr/bin/git、/opt/homebrew/bin/git、/opt/local/bin/git）。</html>");
        hint.setFont(UiFonts.chinesePlain(12));
        hint.setForeground(CandyTheme.MUTED);
        p.add(hint, BorderLayout.NORTH);
        JPanel row = new JPanel(new BorderLayout(6, 0));
        JLabel l = new JLabel("git 路徑");
        l.setFont(UiFonts.chineseBold(13));
        l.setLabelFor(field);
        row.add(l, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        p.add(row, BorderLayout.CENTER);
        return p;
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
        if (outputPane != null) {
            outputPane.refreshLastLine();
        }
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

    MiddleEllipsisLabel pathLabelForTest() {
        return pathLabel;
    }

    CandyButton copyPathButtonForTest() {
        return copyPathButton;
    }

    CandyButton mergeButtonForTest() {
        return mergeButton;
    }

    CandyButton abortMergeButtonForTest() {
        return abortMergeButton;
    }

    JList<Path> projectListForTest() {
        return projectList;
    }

    String branchTextForTest() {
        return branchLabel.getText();
    }

    int changeCountForTest() {
        return changes.changeCount();
    }

    ChangeList changesForTest() {
        return changes;
    }

    DiffView diffForTest() {
        return diffView;
    }

    JTextArea messageForTest() {
        return messageArea;
    }

    JLabel branchLabelForTest() {
        return branchLabel;
    }

    JLabel authorMailLabelForTest() {
        return authorMailLabel;
    }

    JLabel authorLabelForTest() {
        return authorLabel;
    }

    JPanel commitBoxForTest() {
        return commitBox;
    }

    CandyButton commitButtonForTest() {
        return commitButton;
    }

    CandyButton commitPushButtonForTest() {
        return commitPushButton;
    }

    CandyButton pushButtonForTest() {
        return pushButton;
    }

    void setAuthorAskerForTest(AuthorDialog.Asker a) {
        authorAsker = a;
    }

    /** 測試用：直接指定目前作者（例如模擬「全域設定」或「未設定」）。 */
    void setAuthorForTest(GitService.Author a) {
        author = a;
        showAuthor(a);
    }

    int unpushedForTest() {
        return unpushed;
    }

    int projectCountForTest() {
        return projectModel.size();
    }

    OutputPane outputForTest() {
        return outputPane;
    }

    JTextArea patchLogForTest() {
        return patchLog;
    }

    JTextArea logAreaForTest() {
        return log;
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
        diffWorker.shutdownNow();
        maven.stopAll();
        stashPanel.stop();
        history.stop();
    }

    StashPanel stashForTest() {
        return stashPanel;
    }

    MavenPanel mavenForTest() {
        return maven;
    }

    GitHistoryPanel historyForTest() {
        return history;
    }

    javax.swing.JTabbedPane tabsForTest() {
        return tabs;
    }

    javax.swing.JSplitPane filesVSplitForTest() {
        return filesVSplit;
    }

    javax.swing.JSplitPane splitForTest() {
        return split;
    }

    CandyTextField commitFieldForTest() {
        return commitField;
    }
}
