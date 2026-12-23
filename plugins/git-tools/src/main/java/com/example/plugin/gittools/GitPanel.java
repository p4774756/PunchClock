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
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 「Git 快捷與 Patch」外掛面板：左邊專案清單，右邊上方是目前專案目錄與「複製」「開啟資料夾」「Git 路徑…」，
 * 中間三個分頁「Patch」（變更檔案勾選清單、匯出已勾選變更、套用 patch）、「分支」（本機與遠端分支清單、切換分支、刪除分支）
 * 與「清理瘦身」，底部是可收合的輸出區。
 * 只呼叫本機 git CLI。
 */
public final class GitPanel extends JPanel {

    static final String ADD_LABEL = "新增專案…";
    static final String REMOVE_LABEL = "移除";
    static final String OPEN_LABEL = "開啟資料夾";
    static final String EXPORT_WORK_LABEL = "匯出已勾選變更";
    static final String RENAME_LABEL = "重新命名…";
    static final String REFRESH_FILES_LABEL = "重新整理";
    static final String SELECT_ALL_LABEL = "全選";
    static final String SELECT_NONE_LABEL = "全不選";
    static final String GIT_PATH_LABEL = "Git 路徑…";
    static final String APPLY_LABEL = "套用 patch…";
    static final String CLEANUP_LABEL = "清理瘦身…";
    static final String COPY_PATH_LABEL = "複製";
    static final String COPY_PATH_MENU = "複製路徑";
    static final String PATH_PREFIX = "目錄：";
    static final String RUNNING_TEXT = "執行中…";
    static final String PATCH_GROUP = "Patch 搬移";
    static final String PATCH_TAB = "Patch";
    static final String CLEANUP_TAB = "清理瘦身";
    static final String BRANCH_TAB = "分支";
    static final String SWITCH_LABEL = "切換分支";
    static final String DELETE_BRANCH_LABEL = "刪除分支";
    static final String REFRESH_BRANCHES_LABEL = "重新整理";
    static final String CURRENT_SUFFIX = "（目前）";
    static final String REMOTE_PREFIX = "［遠端］";
    static final String FETCH_REMOTE_LABEL = "Fetch 抓取";
    static final String PULL_LABEL = "Pull 拉取";
    static final String PUSH_LABEL = "Push 推送";
    static final String SHOW_REMOTE_LABEL = "顯示遠端分支";
    static final String FILTER_LABEL = "過濾：";
    static final String FILTER_HINT = "輸入關鍵字篩選分支…";
    static final String CLEAR_FILTER_LABEL = "清除";
    static final String VIEW_DIFF_LABEL = "查看改動";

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
                    Path v = getModel().getElementAt(i);
                    return projectTooltip(v, projects.nickname(v));
                }
            }
            return null;
        }
    };
    /** 目前專案的實際目錄（#1915）；唯讀，可複製。 */
    private final MiddleEllipsisLabel pathLabel = new MiddleEllipsisLabel();
    private CandyButton copyPathButton;
    private CandyButton openButton;
    private final JTextArea log = new JTextArea();
    /** 可收合的輸出區（#1596），Patch 與清理瘦身共用。 */
    private OutputPane outputPane;
    private final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
    private CandyButton[] repoButtons;
    private CandyButton cleanupButton;
    /** 進行中的背景工作數（只在 EDT 讀寫）；大於 0 時所有按鈕停用，避免重複觸發。 */
    private int busy;
    private final GitToolsPrefs prefs;
    private final ChangeList changeList = new ChangeList();
    private CandyButton viewDiffButton;
    private FileDiffDialog diffDialog;
    private final JLabel changeCount = new JLabel(" ");
    private CandyButton[] fileButtons = new CandyButton[0];
    private CandyButton renameButton;
    /** 變更清單目前顯示的是哪個專案；換專案時勾選回到預設。 */
    private Path changesDir;
    private int changesSeq;
    private CandyButton gitPathButton;
    /** 左側專案清單與右側之間的可拖曳分隔線（#1569）。 */
    private final javax.swing.JSplitPane split;
    /** 「分支」分頁：本機分支清單（目前所在的分支標「（目前）」）。 */
    private final DefaultListModel<GitBranch> branchModel = new DefaultListModel<>();
    private final JList<GitBranch> branchList = new JList<>(branchModel) {
        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            // 沒有符合的分支時，在空白清單中間顯示提示（不是清單項目，不能選取）
            String msg = branchFilterStatus == null ? null : branchFilterStatus.getText();
            if (getModel().getSize() == 0 && msg != null && msg.startsWith("沒有符合")) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setFont(getFont());
                g2.setColor(CandyTheme.MUTED);
                java.awt.FontMetrics fm = g2.getFontMetrics();
                String shown = msg;
                int avail = getWidth() - 12;
                if (fm.stringWidth(shown) > avail) {
                    while (shown.length() > 1 && fm.stringWidth(shown + "…") > avail) {
                        shown = shown.substring(0, shown.length() - 1);
                    }
                    shown = shown + "…";
                }
                int x = Math.max(6, (getWidth() - fm.stringWidth(shown)) / 2);
                int y = Math.min(getHeight() - 6, fm.getAscent() + 10);
                g2.drawString(shown, x, y);
                g2.dispose();
            }
        }
    };
    private final JLabel branchCurrent = new JLabel("請先在左邊選擇專案");
    private CandyButton switchBranchButton;
    private CandyButton deleteBranchButton;
    private CandyButton refreshBranchesButton;
    private CandyButton fetchRemoteButton;
    private CandyButton pullButton;
    private CandyButton pushButton;
    /** 「顯示遠端分支」勾選框；預設不勾，設定會記住。 */
    private javax.swing.JCheckBox showRemoteBox;
    private List<GitBranch> loadedLocalBranches = new java.util.ArrayList<>();
    /** 分支過濾輸入框；只在記憶體中過濾，不保存，開啟時是空的。 */
    private HintField branchFilter;
    private CandyButton clearFilterButton;
    private final JLabel branchFilterStatus = new JLabel(" ");
    private List<GitBranch> loadedRemoteBranches = new java.util.ArrayList<>();
    /** 目前所在的本機分支；分離 HEAD 時為 null。 */
    private String currentBranch;
    private boolean detachedHead;
    private boolean branchesLoaded;
    private int branchesSeq;

    ChangeList changeListForTest() {
        return changeList;
    }

    JLabel changeCountForTest() {
        return changeCount;
    }

    CandyButton renameButtonForTest() {
        return renameButton;
    }

    GitProjects projectsForTest() {
        return projects;
    }

    CandyButton gitPathButtonForTest() {
        return gitPathButton;
    }

    public GitPanel() {
        this(new GitProjects(), new GitService(), new SwingCleanupAsker(), GitToolsPrefs.system());
    }

    GitPanel(GitProjects projects, GitService git) {
        this(projects, git, new SwingCleanupAsker());
    }

    GitPanel(GitProjects projects, GitService git, BranchSwitchAsker asker) {
        this(projects, git, asker, GitToolsPrefs.memory());
    }

    GitPanel(GitProjects projects, GitService git, BranchSwitchAsker asker, GitToolsPrefs prefs) {
        super(new BorderLayout(8, 0));
        this.projects = projects;
        this.git = git;
        this.asker = asker == null ? new SwingCleanupAsker() : asker;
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
            JLabel l = new JLabel(projects.displayName(value));
            l.setToolTipText(projectTooltip(value, projects.nickname(value)));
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
        renameButton = button(RENAME_LABEL, CandyButton.Variant.SECONDARY, bold,
                "替選取的專案取一個暱稱，方便分辨放在不同地方的同名專案；留空＝恢復資料夾名稱");
        renameButton.addActionListener(e -> renameSelected());
        renameButton.setEnabled(false);
        projectList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                selectUnderMouse(e);
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)
                        && projectList.getSelectedValue() != null
                        && projectList.locationToIndex(e.getPoint()) >= 0
                        && projectList.getCellBounds(projectList.locationToIndex(e.getPoint()),
                                projectList.locationToIndex(e.getPoint())).contains(e.getPoint())) {
                    renameSelected();
                }
            }
        });
        javax.swing.JPopupMenu projectMenu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem renameItem = new javax.swing.JMenuItem(RENAME_LABEL);
        renameItem.addActionListener(e -> renameSelected());
        projectMenu.add(renameItem);
        javax.swing.JMenuItem removeItem = new javax.swing.JMenuItem(REMOVE_LABEL);
        removeItem.addActionListener(e -> removeSelected());
        projectMenu.add(removeItem);
        projectList.setComponentPopupMenu(projectMenu);

        JPanel left = PanelFactory.createGroupPanel("專案", bold);
        left.setLayout(new BorderLayout(0, 6));
        JScrollPane lscroll = new JScrollPane(projectList);
        lscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        left.add(lscroll, BorderLayout.CENTER);
        JPanel lbtn = new JPanel(new GridLayout(3, 1, 0, 4));
        lbtn.setOpaque(false);
        lbtn.add(addButton);
        lbtn.add(renameButton);
        lbtn.add(removeButton);
        left.add(lbtn, BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(clampLeftWidth(this.prefs.getInt(GitToolsPrefs.LEFT_WIDTH, DEFAULT_LEFT_WIDTH)), 300));
        left.setMinimumSize(new Dimension(MIN_LEFT_WIDTH, 120));

        // ---- 頂列：目錄＋複製／開啟資料夾／Git 路徑… ----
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

        openButton = button(OPEN_LABEL, CandyButton.Variant.SECONDARY, bold, "用檔案管理員開啟專案資料夾");
        openButton.addActionListener(e -> openFolder());
        gitPathButton = button(GIT_PATH_LABEL, CandyButton.Variant.SECONDARY, bold,
                "指定 git 執行檔的位置；留空＝自動尋找（PATH 與常見安裝位置）");
        gitPathButton.addActionListener(e -> editGitPath());

        JPanel pathRow = new JPanel(new BorderLayout(6, 0));
        pathRow.setOpaque(false);
        pathRow.add(pathLabel, BorderLayout.CENTER);
        JPanel headButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        headButtons.setOpaque(false);
        headButtons.add(copyPathButton);
        headButtons.add(openButton);
        headButtons.add(gitPathButton);
        pathRow.add(headButtons, BorderLayout.EAST);

        // ---- Patch 分頁 ----
        CandyButton exportWork = button(EXPORT_WORK_LABEL, CandyButton.Variant.SECONDARY, bold,
                "把下方清單中勾選的變更檔案存成 .patch");
        CandyButton apply = button(APPLY_LABEL, CandyButton.Variant.PRIMARY, bold, "選 .patch，先檢查有無衝突，確認後才套用");
        exportWork.addActionListener(e -> exportWorkingTree());
        apply.addActionListener(e -> applyPatch());
        sameSize(exportWork, apply);

        // ---- 清理瘦身分頁 ----
        cleanupButton = button(CLEANUP_LABEL, CandyButton.Variant.SECONDARY, bold,
                "清掉遠端已刪除的追蹤分支與 reflog，再回收沒用的物件，讓 .git 變小；清完刪掉的分支和舊 commit 就救不回來");
        cleanupButton.addActionListener(e -> startCleanup());

        repoButtons = new CandyButton[] {openButton, exportWork, apply, cleanupButton};
        setRepoActionsEnabled(false);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        log.setBackground(CandyTheme.FIELD);
        log.setLineWrap(true);
        outputPane = new OutputPane(log, main, this.prefs);

        tabs.setFont(bold);
        tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.addTab(PATCH_TAB, buildPatchTab(exportWork, apply, main, bold));
        tabs.setToolTipTextAt(0, "查看目前變更的檔案，勾選要匯出的檔案存成 .patch，或套用 patch");
        tabs.addTab(BRANCH_TAB, scrollWhenShort(buildBranchTab(main, bold)));
        tabs.setToolTipTextAt(1, "列出本機分支，切換到選取的分支，或刪除選取的分支");
        tabs.addTab(CLEANUP_TAB, buildCleanupTab(main, bold));
        tabs.setToolTipTextAt(2, "清掉遠端已刪除的追蹤分支與 reflog，回收沒用的物件，讓 .git 變小");
        tabs.setSelectedIndex(0);

        JPanel right = new JPanel(new BorderLayout(0, 6));
        right.setOpaque(false);
        right.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        right.add(pathRow, BorderLayout.NORTH);
        right.add(tabs, BorderLayout.CENTER);
        right.add(outputPane, BorderLayout.SOUTH);
        right.setMinimumSize(new Dimension(MIN_RIGHT_WIDTH, 200));

        split = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, left, right);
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

    static int clampLeftWidth(int w) {
        return Math.max(MIN_LEFT_WIDTH, Math.min(MAX_LEFT_WIDTH, w));
    }

    /** 清單 tooltip：完整名稱（有暱稱時加上資料夾名稱）＋完整路徑（#1569）。 */
    static String projectTooltip(Path p) {
        return projectTooltip(p, null);
    }

    static String projectTooltip(Path p, String nickname) {
        String name = p.getFileName() == null ? p.toString() : p.getFileName().toString();
        if (nickname != null && !nickname.isBlank()) {
            return "<html><b>" + escapeHtml(nickname.trim()) + "</b>（" + escapeHtml(name) + "）<br>"
                    + escapeHtml(p.toString()) + "</html>";
        }
        return "<html><b>" + escapeHtml(name) + "</b><br>" + escapeHtml(p.toString()) + "</html>";
    }

    private void selectUnderMouse(java.awt.event.MouseEvent e) {
        int i = projectList.locationToIndex(e.getPoint());
        if (i >= 0 && projectList.getCellBounds(i, i).contains(e.getPoint())) {
            projectList.setSelectedIndex(i);
        }
    }

    /** 「重新命名…」：輸入暱稱；留空＝恢復資料夾名稱。 */
    private void renameSelected() {
        Path p = projectList.getSelectedValue();
        if (p == null) {
            return;
        }
        String dirName = p.getFileName() == null ? p.toString() : p.getFileName().toString();
        String cur = projects.nickname(p);
        Object input = JOptionPane.showInputDialog(this,
                "替這個專案取一個暱稱（只改清單上顯示的名稱，不會動資料夾）：\n" + p
                        + "\n留空＝恢復資料夾名稱「" + dirName + "」",
                "重新命名專案", JOptionPane.PLAIN_MESSAGE, null, null, cur == null ? dirName : cur);
        if (input == null) {
            return;
        }
        renameProject(p, input.toString());
    }

    /** 設定暱稱並更新清單（測試也用這個）。 */
    void renameProject(Path p, String nickname) {
        projects.setNickname(p, nickname);
        projectList.repaint();
        appendLog("專案「" + (p.getFileName() == null ? p.toString() : p.getFileName().toString()) + "」在清單上顯示為「"
                + projects.displayName(p) + "」");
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

    /** 「Patch」分頁：變更檔案勾選清單、匯出已勾選變更、套用 patch。輸出寫在底部共用的輸出區。 */
    private JPanel buildPatchTab(CandyButton exportWork, CandyButton apply, Font main, Font bold) {
        CandyButton refreshFiles = button(REFRESH_FILES_LABEL, CandyButton.Variant.SECONDARY, main, "重新讀取目前變更的檔案");
        CandyButton selectAll = button(SELECT_ALL_LABEL, CandyButton.Variant.SECONDARY, main, "勾選清單中所有檔案");
        CandyButton selectNone = button(SELECT_NONE_LABEL, CandyButton.Variant.SECONDARY, main, "取消勾選清單中所有檔案");
        refreshFiles.addActionListener(e -> loadChanges(false));
        selectAll.addActionListener(e -> changeList.setAllChecked(true));
        selectNone.addActionListener(e -> changeList.setAllChecked(false));
        viewDiffButton = button(VIEW_DIFF_LABEL, CandyButton.Variant.SECONDARY, main,
                "查看清單中選取檔案的改動（差異）；也可以直接雙擊該檔案。已暫存與未暫存的變更會分段一起顯示");
        viewDiffButton.setEnabled(false);
        viewDiffButton.addActionListener(e -> openDiff(changeList.getSelectedValue()));
        fileButtons = new CandyButton[] {refreshFiles, selectAll, selectNone};
        changeList.addListSelectionListener(e -> {
            viewDiffButton.setEnabled(hasProject && busy == 0 && changeList.getSelectedValue() != null);
            // 改動視窗開著時，換選檔案就跟著換顯示的改動
            if (!e.getValueIsAdjusting() && diffDialog != null && diffDialog.isVisible()
                    && changeList.getSelectedValue() != null && projectList.getSelectedValue() != null) {
                diffDialog.show(projectList.getSelectedValue(), changeList.getSelectedValue());
            }
        });
        changeList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                int i = changeList.locationToIndex(e.getPoint());
                if (i < 0 || !changeList.getCellBounds(i, i).contains(e.getPoint())
                        || e.getX() - changeList.getCellBounds(i, i).x < ChangeList.BOX_W) {
                    return; // 點在勾選框上是切換勾選，不開改動視窗
                }
                openDiff(changeList.getModel().getElementAt(i));
            }
        });

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row1.setOpaque(false);
        row1.add(exportWork);
        row1.add(apply);
        JPanel group = PanelFactory.createGroupPanel(PATCH_GROUP, bold);
        group.setLayout(new BorderLayout());
        group.add(row1, BorderLayout.CENTER);

        JPanel listBar = new JPanel(new BorderLayout(4, 0));
        listBar.setOpaque(false);
        JLabel title = new JLabel("目前變更的檔案");
        title.setFont(bold);
        title.setForeground(CandyTheme.INK);
        listBar.add(title, BorderLayout.WEST);
        JPanel listButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        listButtons.setOpaque(false);
        listButtons.add(viewDiffButton);
        listButtons.add(refreshFiles);
        listButtons.add(selectAll);
        listButtons.add(selectNone);
        listBar.add(listButtons, BorderLayout.EAST);

        changeList.setFont(main);
        changeList.setOnCheckChange(this::updateChangeCount);
        JScrollPane cscroll = new JScrollPane(changeList);
        cscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        cscroll.getViewport().setBackground(CandyTheme.FIELD);

        changeCount.setFont(main);
        changeCount.setForeground(CandyTheme.MUTED);
        JLabel hint = new JLabel("<html>勾選要匯出的檔案，按「" + EXPORT_WORK_LABEL + "」只把勾選的檔案存成 .patch。<br>"
                + "已追蹤的變更預設勾選，未追蹤的新檔案預設不勾。<br>"
                + "套用：選一個 .patch，先檢查有沒有衝突，確認後才套用。</html>");
        hint.setFont(main);
        hint.setForeground(CandyTheme.MUTED);
        JPanel bottom = new JPanel(new BorderLayout(0, 2));
        bottom.setOpaque(false);
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 2));
        bottom.add(changeCount, BorderLayout.NORTH);
        bottom.add(hint, BorderLayout.CENTER);

        JPanel files = new JPanel(new BorderLayout(0, 4));
        files.setOpaque(false);
        files.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        files.add(listBar, BorderLayout.NORTH);
        files.add(cscroll, BorderLayout.CENTER);
        files.add(bottom, BorderLayout.SOUTH);

        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(group, BorderLayout.NORTH);
        panel.add(files, BorderLayout.CENTER);
        return panel;
    }

    /** 開啟（或更新）「查看改動」視窗，顯示選取檔案的差異。 */
    void openDiff(GitStatus.Change c) {
        Path dir = projectList.getSelectedValue();
        if (dir == null || c == null) {
            return;
        }
        if (diffDialog == null) {
            diffDialog = new FileDiffDialog(SwingUtilities.getWindowAncestor(this), git::workingDiff);
        }
        diffDialog.show(dir, c);
        if (!diffDialog.isVisible()) {
            diffDialog.setVisible(true);
        }
        diffDialog.toFront();
    }

    private void updateChangeCount() {
        int total = changeList.changeCount();
        if (projectList.getSelectedValue() == null) {
            changeCount.setText("請先在左邊選擇專案");
        } else if (total == 0) {
            changeCount.setText("目前沒有未提交變更");
        } else {
            changeCount.setText("已勾選 " + changeList.checkedCount() + " / " + total + " 個變更檔案");
        }
    }

    /** 讀取目前專案的變更檔案清單（背景）。reset＝換了專案，勾選回到預設。 */
    void loadChanges(boolean reset) {
        Path dir = projectList.getSelectedValue();
        final int seq = ++changesSeq;
        if (dir == null) {
            changesDir = null;
            changeList.clearChanges();
            if (diffDialog != null) {
                diffDialog.refreshIfShowing(null, null, null);
            }
            return;
        }
        final boolean doReset = reset || !dir.equals(changesDir);
        changesDir = dir;
        submit(() -> git.changedFiles(dir), (list, streamed) -> {
            if (seq != changesSeq || !dir.equals(projectList.getSelectedValue())) {
                return;
            }
            changeList.setChanges(list, doReset);
            if (diffDialog != null) {
                diffDialog.refreshIfShowing(dir, list, changeList.getSelectedValue());
            }
        }, false, false, false);
    }

    /** 「分支」分頁：目前分支、本機與遠端分支清單，以及「切換分支」「刪除分支」「重新整理」「抓取遠端」。 */
    private JPanel buildBranchTab(Font main, Font bold) {
        switchBranchButton = button(SWITCH_LABEL, CandyButton.Variant.PRIMARY, bold,
                "切換到清單中選取的分支（git switch）；選到遠端分支時，本機已有同名分支就切到本機分支，沒有就建立追蹤遠端的本機分支再切過去。有未提交變更而且會被覆蓋時，git 會拒絕並說明原因");
        deleteBranchButton = button(DELETE_BRANCH_LABEL, CandyButton.Variant.SECONDARY, bold,
                "刪除清單中選取的本機分支（git branch -d）；會先確認，目前所在的分支與遠端分支不能刪，沒合併的分支會再確認一次才強制刪除");
        refreshBranchesButton = button(REFRESH_BRANCHES_LABEL, CandyButton.Variant.SECONDARY, main, "重新讀取本機與遠端分支清單（不連線）");
        fetchRemoteButton = button(FETCH_REMOTE_LABEL, CandyButton.Variant.SECONDARY, main,
                "Fetch：連到遠端抓取最新的分支資訊（git fetch --prune），並清掉遠端已刪除的追蹤分支；不會改動工作區檔案");
        pullButton = button(PULL_LABEL, CandyButton.Variant.SECONDARY, bold,
                "Pull：把目前分支上游的新 commit 拉下來（git pull --ff-only，只允許快轉）；有未提交變更會被覆蓋或無法快轉時不會更新並說明原因");
        pushButton = button(PUSH_LABEL, CandyButton.Variant.SECONDARY, bold,
                "Push：把目前分支推到遠端（git push）；還沒有上游的新分支會推到 origin 並設定上游（git push -u）。不提供強制推送");
        switchBranchButton.addActionListener(e -> startSwitchBranch());
        deleteBranchButton.addActionListener(e -> startDeleteBranch());
        refreshBranchesButton.addActionListener(e -> loadBranches(false));
        fetchRemoteButton.addActionListener(e -> fetchRemote());
        pullButton.addActionListener(e -> syncRemote("pull"));
        pushButton.addActionListener(e -> syncRemote("push"));
        sameSize(switchBranchButton, deleteBranchButton);

        branchCurrent.setFont(bold);
        branchCurrent.setForeground(CandyTheme.INK);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row.setOpaque(false);
        row.add(switchBranchButton);
        row.add(deleteBranchButton);
        row.add(refreshBranchesButton);
        row.add(fetchRemoteButton);
        row.add(pullButton);
        row.add(pushButton);
        showRemoteBox = new javax.swing.JCheckBox(SHOW_REMOTE_LABEL,
                "true".equalsIgnoreCase(this.prefs.get(GitToolsPrefs.SHOW_REMOTE, "false")));
        showRemoteBox.setFont(main);
        showRemoteBox.setOpaque(true);
        showRemoteBox.setBackground(CandyTheme.PANEL);
        showRemoteBox.setForeground(CandyTheme.INK);
        showRemoteBox.setToolTipText("勾選後在本機分支下面列出遠端分支（標「" + REMOTE_PREFIX + "」）；設定會記住");
        showRemoteBox.addActionListener(e -> {
            prefs.put(GitToolsPrefs.SHOW_REMOTE, Boolean.toString(showRemoteBox.isSelected()));
            refillBranchList(branchList.getSelectedValue());
        });
        JPanel currentRow = new JPanel(new BorderLayout(6, 0));
        currentRow.setOpaque(false);
        currentRow.add(branchCurrent, BorderLayout.CENTER);
        currentRow.add(showRemoteBox, BorderLayout.EAST);
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.setOpaque(false);
        top.add(currentRow, BorderLayout.NORTH);
        top.add(row, BorderLayout.CENTER);

        branchList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        branchList.setFont(main);
        branchList.setBackground(CandyTheme.FIELD);
        branchList.setCellRenderer((list, value, index, selected, focus) -> {
            boolean current = isCurrentBranch(value);
            JLabel l = new JLabel(branchLabel(value, current));
            l.setOpaque(true);
            l.setFont(current ? bold : main);
            l.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
            l.setBackground(selected ? CandyTheme.PINK : CandyTheme.FIELD);
            l.setForeground(selected ? CandyTheme.PINK_INK : CandyTheme.INK);
            l.setToolTipText(value.remote
                    ? value.name + "：遠端分支；切換時本機已有 " + value.localName + " 就切到本機分支，沒有就建立本機分支 " + value.localName + " 並追蹤它"
                    : current ? value.name + "：目前所在的分支" : value.name);
            return l;
        });
        branchList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateButtons();
            }
        });
        branchList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)
                        && switchBranchButton.isEnabled()) {
                    int i = branchList.locationToIndex(e.getPoint());
                    if (i >= 0 && branchList.getCellBounds(i, i).contains(e.getPoint())) {
                        startSwitchBranch();
                    }
                }
            }
        });
        JScrollPane bscroll = new JScrollPane(branchList);
        bscroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        bscroll.getViewport().setBackground(CandyTheme.FIELD);
        // 視窗很矮時外層可捲動，分支清單至少保留約 3 列高度
        bscroll.setMinimumSize(new Dimension(60, 3 * branchList.getFontMetrics(branchList.getFont()).getHeight() + 8));

        branchFilter = new HintField(FILTER_HINT, 16);
        branchFilter.setFont(main);
        branchFilter.setToolTipText("輸入分支名稱的一部分（不分大小寫）；按 Esc 清除");
        clearFilterButton = button(CLEAR_FILTER_LABEL, CandyButton.Variant.SECONDARY, main, "清除過濾關鍵字，顯示全部分支");
        clearFilterButton.addActionListener(e -> clearBranchFilter());
        branchFilter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                onBranchFilterChanged();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                onBranchFilterChanged();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                onBranchFilterChanged();
            }
        });
        branchFilter.registerKeyboardAction(e -> clearBranchFilter(),
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                javax.swing.JComponent.WHEN_FOCUSED);
        JLabel filterLabel = new JLabel(FILTER_LABEL);
        filterLabel.setFont(main);
        filterLabel.setForeground(CandyTheme.INK);
        filterLabel.setLabelFor(branchFilter);
        branchFilterStatus.setFont(main);
        branchFilterStatus.setForeground(CandyTheme.MUTED);
        JPanel filterRow = new JPanel(new BorderLayout(4, 0));
        filterRow.setOpaque(false);
        JPanel filterLeft = new JPanel(new BorderLayout(4, 0));
        filterLeft.setOpaque(false);
        filterLeft.add(filterLabel, BorderLayout.WEST);
        filterLeft.add(branchFilter, BorderLayout.CENTER);
        filterLeft.add(clearFilterButton, BorderLayout.EAST);
        filterRow.add(filterLeft, BorderLayout.CENTER);
        JPanel listArea = new JPanel(new BorderLayout(0, 4));
        listArea.setOpaque(false);
        listArea.add(filterRow, BorderLayout.NORTH);
        listArea.add(bscroll, BorderLayout.CENTER);

        JLabel hint = new JLabel("<html>選一個分支，按「" + SWITCH_LABEL + "」切換過去（也可以雙擊）。<br>"
                + "「" + REMOTE_PREFIX + "」開頭的是遠端分支：本機已有同名分支就切到本機分支，沒有就建立追蹤遠端的本機分支。<br>"
                + "「" + FETCH_REMOTE_LABEL + "」會連到遠端更新遠端分支清單；「" + REFRESH_BRANCHES_LABEL + "」只重讀本機已知的清單。<br>"
                + "「" + PULL_LABEL + "」把目前分支的上游更新拉下來（只允許快轉）；「" + PUSH_LABEL + "」把目前分支推到遠端，新分支會自動設定上游。<br>"
                + "「" + DELETE_BRANCH_LABEL + "」會先確認；目前所在的分支與遠端分支不能刪除。<br>"
                + "分支有尚未合併的 commit 時，會再問一次要不要強制刪除。</html>");
        hint.setFont(main);
        hint.setForeground(CandyTheme.MUTED);
        hint.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 2));

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(top, BorderLayout.NORTH);
        panel.add(listArea, BorderLayout.CENTER);
        panel.add(hint, BorderLayout.SOUTH);
        updateButtons();
        return panel;
    }

    /** 可捲動的容器：空間足夠時填滿，太矮時維持最小高度。 */
    private static final class ScrollHolder extends JPanel implements javax.swing.Scrollable {
        private final JPanel content;

        ScrollHolder(JPanel content) {
            super(new BorderLayout());
            this.content = content;
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = content.getPreferredSize();
            Dimension m = content.getMinimumSize();
            java.awt.Insets in = getInsets();
            return new Dimension(Math.max(d.width, m.width) + in.left + in.right,
                    Math.max(d.height, m.height) + in.top + in.bottom);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return Math.max(16, r.height - 16);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            java.awt.Container vp = getParent();
            return vp instanceof javax.swing.JViewport && vp.getHeight() >= content.getMinimumSize().height;
        }
    }

    static javax.swing.JComponent scrollWhenShort(JPanel content) {
        JPanel holder = new ScrollHolder(content);
        holder.setOpaque(false);
        holder.add(content, BorderLayout.CENTER);
        JScrollPane outer = new JScrollPane(holder);
        outer.setBorder(BorderFactory.createEmptyBorder());
        outer.setOpaque(false);
        outer.getViewport().setOpaque(false);
        outer.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        outer.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        outer.getVerticalScrollBar().setUnitIncrement(16);
        return outer;
    }


    /** 過濾關鍵字（去頭尾空白、轉小寫）；沒有輸入時空字串。 */
    private String branchFilterText() {
        if (branchFilter == null || branchFilter.getText() == null) {
            return "";
        }
        return branchFilter.getText().trim().toLowerCase(java.util.Locale.ROOT);
    }

    private void onBranchFilterChanged() {
        refillBranchList(branchList.getSelectedValue());
    }

    private void clearBranchFilter() {
        if (branchFilter != null && !branchFilter.getText().isEmpty()) {
            branchFilter.setText("");
        }
    }

    /** 依「顯示遠端分支」與過濾關鍵字重新填清單（只在記憶體處理，不呼叫 git）。原本選取的項目還在就保留；不在（例如取消顯示的遠端分支）就改選目前分支。 */
    private void refillBranchList(GitBranch keep) {
        String q = branchFilterText();
        branchModel.clear();
        int allowed = 0;
        for (GitBranch b : loadedLocalBranches) {
            allowed++;
            if (q.isEmpty() || b.name.toLowerCase(java.util.Locale.ROOT).contains(q)) {
                branchModel.addElement(b);
            }
        }
        if (showRemoteBox != null && showRemoteBox.isSelected()) {
            for (GitBranch b : loadedRemoteBranches) {
                allowed++;
                if (q.isEmpty() || b.name.toLowerCase(java.util.Locale.ROOT).contains(q)) {
                    branchModel.addElement(b);
                }
            }
        }
        if (branchFilterStatus != null) {
            if (!q.isEmpty() && branchModel.isEmpty() && allowed > 0) {
                branchFilterStatus.setText("沒有符合「" + branchFilter.getText().trim() + "」的分支");
            } else if (!q.isEmpty()) {
                branchFilterStatus.setText("符合 " + branchModel.size() + " / " + allowed + " 個分支");
            } else {
                branchFilterStatus.setText(" ");
            }
        }
        if (branchList != null) {
            branchList.repaint();
        }
        if (clearFilterButton != null) {
            clearFilterButton.setEnabled(!branchFilter.getText().isEmpty());
        }
        if (keep != null && branchModel.contains(keep)) {
            branchList.setSelectedValue(keep, true);
        } else {
            branchList.clearSelection();
            for (int i = 0; i < branchModel.size(); i++) {
                if (isCurrentBranch(branchModel.get(i))) {
                    branchList.setSelectedIndex(i);
                    break;
                }
            }
        }
        updateButtons();
    }

    /** 清單顯示文字：遠端分支加「［遠端］」，目前所在的本機分支加「（目前）」。 */
    static String branchLabel(GitBranch b, boolean current) {
        if (b.remote) {
            return REMOTE_PREFIX + b.name;
        }
        return current ? b.name + CURRENT_SUFFIX : b.name;
    }

    private boolean isCurrentBranch(GitBranch b) {
        return b != null && !detachedHead && currentBranch != null && b.name.equals(currentBranch);
    }

    /** 讀取目前專案的本機與遠端分支清單與目前分支（背景，不連線）。 */
    void loadBranches(boolean reset) {
        Path dir = projectList.getSelectedValue();
        final int seq = ++branchesSeq;
        if (dir == null) {
            branchModel.clear();
            loadedLocalBranches = new java.util.ArrayList<>();
            loadedRemoteBranches = new java.util.ArrayList<>();
            currentBranch = null;
            detachedHead = false;
            branchesLoaded = false;
            branchCurrent.setText("請先在左邊選擇專案");
            updateButtons();
            return;
        }
        submit(() -> {
            List<GitBranch> local = git.listLocalBranches(dir);
            List<GitBranch> remote;
            try {
                remote = git.listRemoteBranches(dir);
            } catch (java.io.IOException ex) {
                remote = new java.util.ArrayList<>(); // 讀不到遠端清單時仍顯示本機分支
            }
            return new BranchSnapshot(local, remote, git.parsedStatus(dir));
        }, (snap, streamed) -> {
            if (seq != branchesSeq || !dir.equals(projectList.getSelectedValue())) {
                return;
            }
            GitBranch keep = reset ? null : branchList.getSelectedValue();
            currentBranch = snap.status.detached ? null : snap.status.branch;
            detachedHead = snap.status.detached;
            branchesLoaded = true;
            loadedLocalBranches = new java.util.ArrayList<>(snap.local);
            loadedRemoteBranches = new java.util.ArrayList<>(snap.remote);
            refillBranchList(keep);
            if (snap.status.detached) {
                branchCurrent.setText("目前不在分支上（分離 HEAD）");
            } else {
                branchCurrent.setText("目前分支：" + snap.status.branch);
            }
            updateButtons();
        }, true, false, false);
    }

    private static final class BranchSnapshot {
        final List<GitBranch> local;
        final List<GitBranch> remote;
        final GitStatus status;

        BranchSnapshot(List<GitBranch> local, List<GitBranch> remote, GitStatus status) {
            this.local = local;
            this.remote = remote;
            this.status = status;
        }
    }

    // ---- 切換分支 ----

    private void startSwitchBranch() {
        Path dir = projectList.getSelectedValue();
        GitBranch dest = branchList.getSelectedValue();
        if (dir == null || dest == null) {
            return;
        }
        if (isCurrentBranch(dest)) {
            appendLog("目前已在 " + dest.name);
            return;
        }
        if (dest.remote) {
            boolean hasLocal = false;
            for (int i = 0; i < branchModel.size(); i++) {
                GitBranch b = branchModel.get(i);
                if (!b.remote && b.name.equals(dest.localName)) {
                    hasLocal = true;
                    break;
                }
            }
            appendLog(hasLocal ? "$ git switch " + dest.localName + "（" + dest.name + " 在本機已有同名分支）"
                    : "$ git switch --track " + dest.name);
        } else {
            appendLog("$ git switch " + dest.name);
        }
        submit(() -> git.switchTo(dir, dest, GitService.SwitchMode.DIRECT), (r, streamed) -> {
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog("切換分支失敗（代碼 " + r.exit + "），仍停在原本的分支");
            }
            refresh();
        }, true, true, false);
    }

    /** 「抓取遠端」：背景執行 git fetch --prune，完成後重新整理分支清單。 */
    private void fetchRemote() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        appendLog("$ git fetch --prune");
        submit(() -> git.fetchPrune(dir), (r, streamed) -> {
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog("抓取遠端失敗（代碼 " + r.exit + "）");
            }
            refresh();
        }, true, true, false);
    }

    /** 「Pull 拉取」／「Push 推送」：背景執行，結果寫進輸出區，完成後重新整理分支清單與 Patch 變更清單。 */
    private void syncRemote(String kind) {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        boolean pull = "pull".equals(kind);
        submit(() -> {
            String cmd = pull ? "pull --ff-only" : git.pushCommandLabel(dir);
            SwingUtilities.invokeLater(() -> appendLog("$ git " + cmd));
            return pull ? git.pullCurrent(dir) : git.pushCurrent(dir);
        }, (r, streamed) -> {
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog((pull ? "Pull" : "Push") + " 沒有完成（代碼 " + r.exit + "）");
            }
            refresh();
        }, true, true, false);
    }

    // ---- 刪除分支 ----

    private void startDeleteBranch() {
        Path dir = projectList.getSelectedValue();
        GitBranch sel = branchList.getSelectedValue();
        if (dir == null || sel == null) {
            return;
        }
        if (sel.remote) {
            appendLog("「" + sel.name + "」是遠端分支，這裡只能刪除本機分支");
            return;
        }
        if (isCurrentBranch(sel)) {
            appendLog("不能刪除目前所在的分支「" + sel.name + "」，請先切換到別的分支");
            return;
        }
        if (!asker.confirmDeleteBranch(this, sel.name)) {
            appendLog("已取消刪除分支，保留 " + sel.name);
            return;
        }
        runDelete(dir, sel.name, false);
    }

    /** force＝false 先用 branch -d；因為沒合併而失敗時，再確認一次才用 -D 重來（不會自動強制）。 */
    private void runDelete(Path dir, String name, boolean force) {
        appendLog("$ git branch " + (force ? "-D " : "-d ") + name);
        submit(() -> git.deleteBranch(dir, name, null, force), (r, streamed) -> {
            if (!force && GitService.isNotFullyMerged(r)) {
                appendLog("分支 " + name + " 有尚未合併的 commit，還沒有刪除");
                if (asker.confirmForceDelete(this, name)) {
                    runDelete(dir, name, true);
                } else {
                    appendLog("已取消強制刪除，保留 " + name);
                    refresh();
                }
                return;
            }
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog("刪除分支失敗（代碼 " + r.exit + "）");
            }
            refresh();
        }, true, true, false);
    }

    /** 「清理瘦身」分頁：說明會做什麼、不會動什麼、救不回來的是什麼，加一顆「清理瘦身…」（按下仍先確認）。 */
    private JPanel buildCleanupTab(Font main, Font bold) {
        JPanel group = PanelFactory.createGroupPanel(CLEANUP_TAB, bold);
        group.setLayout(new BorderLayout(0, 6));
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new javax.swing.BoxLayout(text, javax.swing.BoxLayout.Y_AXIS));
        addCleanupLine(text, "這個動作會：", GitCleanupDialog.DOES_TEXT, main, bold);
        addCleanupLine(text, "不會動到：", GitCleanupDialog.SAFE_TEXT, main, bold);
        addCleanupLine(text, "請先想清楚：", GitCleanupDialog.WARN_TEXT, main, bold);
        group.add(text, BorderLayout.CENTER);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row.setOpaque(false);
        row.add(cleanupButton);
        JLabel note = new JLabel("按下後會先確認，也可以勾選「" + GitCleanupDialog.AGGRESSIVE_LABEL + "」。");
        note.setFont(main);
        note.setForeground(CandyTheme.MUTED);
        row.add(note);
        group.add(row, BorderLayout.SOUTH);
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(group, BorderLayout.NORTH);
        return panel;
    }

    private static void addCleanupLine(JPanel box, String title, String body, Font main, Font bold) {
        JLabel head = new JLabel(title);
        head.setFont(bold);
        head.setForeground(CandyTheme.INK);
        head.setAlignmentX(LEFT_ALIGNMENT);
        // 手動在標點後換行，不用 HTML 或文字區（深色主題會替文字區畫框）。
        String text = escapeHtml(body).replace("；", "；<br>&nbsp;&nbsp;").replace("。", "。<br>&nbsp;&nbsp;");
        if (text.endsWith("<br>&nbsp;&nbsp;")) {
            text = text.substring(0, text.length() - "<br>&nbsp;&nbsp;".length());
        }
        JLabel line = new JLabel("<html>• " + text + "</html>");
        line.setFont(main);
        line.setForeground(CandyTheme.INK);
        line.setBorder(BorderFactory.createEmptyBorder(2, 0, 8, 0));
        line.setAlignmentX(LEFT_ALIGNMENT);
        box.add(head);
        box.add(line);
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
        for (CandyButton b : fileButtons) {
            b.setEnabled(on);
        }
        if (viewDiffButton != null) {
            viewDiffButton.setEnabled(on && changeList.getSelectedValue() != null);
        }
        if (switchBranchButton != null) {
            GitBranch sel = branchList.getSelectedValue();
            boolean ready = on && branchesLoaded && sel != null;
            switchBranchButton.setEnabled(ready && !isCurrentBranch(sel));
            deleteBranchButton.setEnabled(ready && !sel.remote && !isCurrentBranch(sel));
            refreshBranchesButton.setEnabled(on);
            fetchRemoteButton.setEnabled(on);
            pullButton.setEnabled(on);
            pushButton.setEnabled(on);
            branchList.setEnabled(on);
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
        setPathText(null);
        reloadProjects();
        if (projectModel.isEmpty()) {
            setRepoActionsEnabled(false);
            setPathText(null);
        }
    }

    /** 換專案時更新目錄列，並在背景確認 git 可用（找不到 git 時把原因寫進輸出）。 */
    void refresh() {
        Path dir = projectList.getSelectedValue();
        if (renameButton != null) {
            renameButton.setEnabled(dir != null);
        }
        if (dir == null) {
            setRepoActionsEnabled(false);
            setPathText(null);
            loadChanges(true);
            loadBranches(true);
            updateChangeCount();
            return;
        }
        setPathText(dir);
        setRepoActionsEnabled(true);
        loadChanges(false);
        loadBranches(false);
        submit(() -> {
            git.parsedStatus(dir);
            return Boolean.TRUE;
        }, (ok, streamed) -> { }, false, false, false);
    }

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

    private void runAction(String title, java.util.function.Function<Path, GitRunner.Result> action, boolean refreshAfter) {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        appendLog("$ git " + title);
        submit(() -> action.apply(dir), (r, streamed) -> {
            String t = r.text();
            appendLog(t.isEmpty() ? (r.ok() ? "完成" : "失敗（代碼 " + r.exit + "）") : t);
            if (!r.ok()) {
                appendLog("失敗（代碼 " + r.exit + "）");
            }
            if (refreshAfter) {
                refresh();
            }
        }, true, true, false);
    }

    // ---- Patch ----

    private void exportWorkingTree() {
        Path dir = projectList.getSelectedValue();
        if (dir == null) {
            return;
        }
        final List<GitStatus.Change> chosen = changeList.checkedChanges();
        if (chosen.isEmpty()) {
            appendLog(changeList.changeCount() == 0 ? "目前沒有未提交變更，沒有可匯出的內容"
                    : "沒有勾選任何檔案，請先在變更檔案清單勾選要匯出的檔案");
            return;
        }
        backgroundBusy(() -> git.exportSelected(dir, chosen), wp -> {
            if (wp.patch == null) {
                appendLog("勾選的檔案沒有可匯出的變更");
                return;
            }
            appendLog("匯出 " + chosen.size() + " 個勾選的檔案" + (wp.untracked > 0 ? "（含 " + wp.untracked + " 個未追蹤檔）" : ""));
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

    /** 輸出區最多保留的行數（與主程式系統日誌相同）。 */
    static final int MAX_LOG_LINES = 500;

    private void appendLog(String text) {
        log.append(text + "\n");
        trimLogToMaxLines();
        log.setCaretPosition(log.getDocument().getLength());
        if (outputPane != null) {
            outputPane.refreshLastLine();
        }
    }

    /** 超過 {@link #MAX_LOG_LINES} 行時，從最前面刪掉多出來的舊行。 */
    private void trimLogToMaxLines() {
        String text = log.getText();
        int lineCount = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lineCount++;
            }
        }
        if (lineCount <= MAX_LOG_LINES) {
            return;
        }
        int toRemove = lineCount - MAX_LOG_LINES;
        int cut = 0;
        for (int removed = 0; removed < toRemove && cut < text.length(); cut++) {
            if (text.charAt(cut) == '\n') {
                removed++;
            }
        }
        // 迴圈結束時 cut 已停在被刪掉的最後一個換行之後。
        log.setText(text.substring(cut));
    }

    void appendLogForTest(String text) {
        appendLog(text);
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
        worker.submit(() -> {
            try {
                T v = job.call();
                SwingUtilities.invokeLater(() -> {
                    if (busyMode) {
                        endBusy();
                    }
                    onDone.accept(v, streamed0);
                });
            } catch (Exception ex) {
                String msg = ex.getMessage() == null || ex.getMessage().isEmpty() ? ex.toString() : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    if (busyMode) {
                        endBusy();
                    }
                    appendLog("失敗：" + msg);
                });
            }
        });
    }

    private static final int streamed0 = 0;

    // ---- 測試用 ----

    MiddleEllipsisLabel pathLabelForTest() {
        return pathLabel;
    }

    CandyButton copyPathButtonForTest() {
        return copyPathButton;
    }

    CandyButton openButtonForTest() {
        return openButton;
    }

    JList<Path> projectListForTest() {
        return projectList;
    }

    int projectCountForTest() {
        return projectModel.size();
    }

    OutputPane outputForTest() {
        return outputPane;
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

    public void stop() {
        worker.shutdownNow();
        if (diffDialog != null) {
            diffDialog.disposeWorker();
            diffDialog = null;
        }
    }

    FileDiffDialog diffDialogForTest() {
        return diffDialog;
    }

    CandyButton viewDiffButtonForTest() {
        return viewDiffButton;
    }

    javax.swing.JTabbedPane tabsForTest() {
        return tabs;
    }

    javax.swing.JSplitPane splitForTest() {
        return split;
    }


    CandyButton cleanupButtonForTest() {
        return cleanupButton;
    }

    JList<GitBranch> branchListForTest() {
        return branchList;
    }

    JLabel branchCurrentForTest() {
        return branchCurrent;
    }

    CandyButton switchBranchButtonForTest() {
        return switchBranchButton;
    }

    CandyButton deleteBranchButtonForTest() {
        return deleteBranchButton;
    }

    List<String> branchNamesForTest() {
        List<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < branchModel.size(); i++) {
            out.add(branchModel.get(i).name);
        }
        return out;
    }

    CandyButton fetchRemoteButtonForTest() {
        return fetchRemoteButton;
    }

    CandyButton pullButtonForTest() {
        return pullButton;
    }

    HintField branchFilterForTest() {
        return branchFilter;
    }

    JLabel branchFilterStatusForTest() {
        return branchFilterStatus;
    }

    CandyButton clearFilterButtonForTest() {
        return clearFilterButton;
    }

    javax.swing.JCheckBox showRemoteBoxForTest() {
        return showRemoteBox;
    }

    CandyButton pushButtonForTest() {
        return pushButton;
    }

    void deleteSelectedBranchForTest() {
        startDeleteBranch();
    }

    boolean isCurrentBranchForTest(String name) {
        return isCurrentBranch(GitBranch.local(name));
    }
}
