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
 * 「Git 快捷與 Patch」外掛面板：左邊專案清單，右邊上方是目前專案目錄與「複製」「開啟資料夾」「Git 路徑…」，
 * 中間兩個分頁「Patch」（匯出未提交變更、套用 patch、匯出 commit）與「清理瘦身」，底部是可收合的輸出區。
 * 只呼叫本機 git CLI。
 */
public final class GitPanel extends JPanel {

    static final String ADD_LABEL = "新增專案…";
    static final String REMOVE_LABEL = "移除";
    static final String OPEN_LABEL = "開啟資料夾";
    static final String EXPORT_WORK_LABEL = "匯出未提交變更";
    static final String INCLUDE_UNTRACKED_LABEL = "包含未追蹤檔";
    static final String GIT_PATH_LABEL = "Git 路徑…";
    static final String INCLUDE_UNTRACKED_KEY = "patchIncludeUntracked";
    static final String EXPORT_COMMIT_LABEL = "匯出 commit";
    static final String APPLY_LABEL = "套用 patch…";
    static final String CLEANUP_LABEL = "清理瘦身…";
    static final String COPY_PATH_LABEL = "複製";
    static final String COPY_PATH_MENU = "複製路徑";
    static final String PATH_PREFIX = "目錄：";
    static final String RUNNING_TEXT = "執行中…";
    static final String PATCH_GROUP = "Patch 搬移";
    static final String PATCH_TAB = "Patch";
    static final String CLEANUP_TAB = "清理瘦身";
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
    /** 目前專案的實際目錄（#1915）；唯讀，可複製。 */
    private final MiddleEllipsisLabel pathLabel = new MiddleEllipsisLabel();
    private CandyButton copyPathButton;
    private CandyButton openButton;
    private final JTextArea log = new JTextArea();
    private final CandyTextField commitField = new HintField(COMMIT_HINT, 14);
    /** 可收合的輸出區（#1596），Patch 與清理瘦身共用。 */
    private OutputPane outputPane;
    private final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
    private CandyButton[] repoButtons;
    private CandyButton cleanupButton;
    /** 進行中的背景工作數（只在 EDT 讀寫）；大於 0 時所有按鈕停用，避免重複觸發。 */
    private int busy;
    private final GitToolsPrefs prefs;
    private javax.swing.JCheckBox includeUntracked;
    private CandyButton gitPathButton;
    /** 左側專案清單與右側之間的可拖曳分隔線（#1569）。 */
    private final javax.swing.JSplitPane split;

    javax.swing.JCheckBox includeUntrackedForTest() {
        return includeUntracked;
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
        CandyButton exportWork = button(EXPORT_WORK_LABEL, CandyButton.Variant.SECONDARY, bold, "把目前未提交的變更（含已暫存）存成 .patch");
        CandyButton exportCommit = button(EXPORT_COMMIT_LABEL, CandyButton.Variant.SECONDARY, bold, "把右邊輸入的 commit 存成 .patch（format-patch）；留空＝HEAD");
        CandyButton apply = button(APPLY_LABEL, CandyButton.Variant.PRIMARY, bold, "選 .patch，先檢查有無衝突，確認後才套用");
        exportWork.addActionListener(e -> exportWorkingTree());
        exportCommit.addActionListener(e -> exportCommit());
        apply.addActionListener(e -> applyPatch());
        commitField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        commitField.setToolTipText("要匯出的 commit：HEAD、HEAD~1、分支名或 hash；留空＝HEAD");
        sameSize(exportWork, apply, exportCommit);

        // ---- 清理瘦身分頁 ----
        cleanupButton = button(CLEANUP_LABEL, CandyButton.Variant.SECONDARY, bold,
                "清掉遠端已刪除的追蹤分支與 reflog，再回收沒用的物件，讓 .git 變小；清完刪掉的分支和舊 commit 就救不回來");
        cleanupButton.addActionListener(e -> startCleanup());

        repoButtons = new CandyButton[] {openButton, exportWork, exportCommit, apply, cleanupButton};
        setRepoActionsEnabled(false);

        log.setEditable(false);
        log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        log.setBackground(CandyTheme.FIELD);
        log.setLineWrap(true);
        outputPane = new OutputPane(log, main, this.prefs);

        tabs.setFont(bold);
        tabs.setUI(new javax.swing.plaf.basic.BasicTabbedPaneUI());
        tabs.setOpaque(false);
        tabs.addTab(PATCH_TAB, buildPatchTab(exportWork, apply, exportCommit, main, bold));
        tabs.setToolTipTextAt(0, "匯出未提交變更、套用 patch、匯出 commit");
        tabs.addTab(CLEANUP_TAB, buildCleanupTab(main, bold));
        tabs.setToolTipTextAt(1, "清掉遠端已刪除的追蹤分支與 reflog，回收沒用的物件，讓 .git 變小");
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

    /** 「Patch」分頁（#1596）：匯出未提交變更、套用 patch、匯出 commit。輸出寫在底部共用的輸出區。 */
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
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(top, BorderLayout.NORTH);
        return panel;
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
        if (dir == null) {
            setRepoActionsEnabled(false);
            setPathText(null);
            return;
        }
        setPathText(dir);
        setRepoActionsEnabled(true);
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

    CandyButton cleanupButtonForTest() {
        return cleanupButton;
    }
}
