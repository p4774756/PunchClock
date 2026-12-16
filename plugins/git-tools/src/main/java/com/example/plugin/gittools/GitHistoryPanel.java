package com.example.plugin.gittools;

import com.example.plugin.ui.StateColors;

import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * 「歷史」分頁（#1545）：分支線圖（類似 {@code git log --graph}），一次 200 筆、捲到底再載更多，
 * 點 commit 看完整訊息與變更檔案，可把 hash 填到「匯出 commit」。
 * 「切到這個 commit」可切到選取的 commit（分離 HEAD，由 GitPanel 確認與檢查）。
 */
public final class GitHistoryPanel extends JPanel {

    static final int PAGE = 200;
    static final String ONLY_CURRENT_LABEL = "只看目前分支";
    static final String RELOAD_LABEL = "重新整理";
    static final String FILL_LABEL = "填入匯出 commit";
    static final String LOADING_TEXT = "讀取中…";
    static final int ROW_H = 22;
    /** #1921：右鍵選單的複製項目。 */
    static final String COPY_MESSAGE_LABEL = "複製訊息";
    static final String COPY_HASH_LABEL = "複製 hash";
    static final int LANE_W = 14;

    /** 線圖顏色（Win95 調色盤裡較好分辨的幾色）。 */
    static final Color[] LANE_COLORS = {
            new Color(0, 0, 192), new Color(192, 0, 0), new Color(0, 128, 0), new Color(160, 0, 160),
            new Color(0, 128, 128), new Color(176, 112, 0), new Color(64, 64, 64), new Color(0, 96, 192)};

    private final GitService git;
    private final Consumer<String> fillCommit;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "git-tools-history");
        t.setDaemon(true);
        return t;
    });
    private final JCheckBox onlyCurrent = new JCheckBox(ONLY_CURRENT_LABEL);
    private volatile boolean stopped;
    private final CandyButton reload;
    private final JLabel status = new JLabel(" ");
    private final HistoryModel model = new HistoryModel();
    private final JTable table = new JTable(model);
    private final JScrollPane tableScroll;
    private final JTextArea detail = new JTextArea();
    private final CandyButton fill;
    private final JSplitPane split;
    /** #1570：選中 commit 的變更檔案與差異。 */
    private final javax.swing.DefaultListModel<String[]> fileModel = new javax.swing.DefaultListModel<>();
    private final javax.swing.JList<String[]> fileList = new javax.swing.JList<>(fileModel);
    private final DiffView diffView = new DiffView();
    /** 「切到這個 commit」：由 GitPanel 處理確認、檢查與切換。 */
    interface CheckoutHandler {
        void checkoutCommit(GitCommit commit);
    }

    static final String CHECKOUT_LABEL = "切到這個 commit";
    private CheckoutHandler checkoutHandler;
    private CandyButton checkoutButton;
    private JPopupMenu popup;
    private JMenuItem checkoutItem;
    private JMenuItem copyMessageItem;
    private JMenuItem copyHashItem;
    /** 測試可換掉剪貼簿寫入（無頭環境沒有系統剪貼簿）。 */
    private java.util.function.Consumer<String> clipboard = GitHistoryPanel::systemClipboard;
    /** 最近一次讀到的完整訊息（hash → 訊息），複製時可直接用，不必再跑 git。只在 EDT 讀寫。 */
    private String cachedMessageHash;
    private String cachedMessage;
    private String detailHash;
    private int fileDiffGeneration;

    private Path dir;
    /** 每次換專案／重新整理加一；舊的背景結果回來時比對，過期就丟掉。只在 EDT 讀寫。 */
    private int generation;
    private GitGraph graph = new GitGraph();
    private boolean loading;
    private boolean hasMore;
    private int detailGeneration;

    GitHistoryPanel(GitService git, Consumer<String> fillCommit) {
        super(new BorderLayout(0, 6));
        this.git = git;
        this.fillCommit = fillCommit;
        setOpaque(false);
        Font main = UiFonts.chinesePlain(13);
        Font bold = UiFonts.chineseBold(13);

        onlyCurrent.setFont(main);
        onlyCurrent.setOpaque(false);
        onlyCurrent.setFocusable(false);
        onlyCurrent.setToolTipText("勾選：只看目前分支的歷史（有追蹤的遠端上游時一併顯示，看得到落後的提交）；不勾：含所有本機與遠端分支（--all）");
        onlyCurrent.addActionListener(e -> reload());
        reload = new CandyButton(RELOAD_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        reload.setFont(bold);
        reload.setToolTipText("重新讀取提交歷史");
        reload.addActionListener(e -> reload());
        status.setFont(main);
        status.setForeground(CandyTheme.MUTED);
        JPanel bar = new JPanel(new BorderLayout(8, 0));
        bar.setOpaque(false);
        JPanel barLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        barLeft.setOpaque(false);
        barLeft.add(reload);
        barLeft.add(onlyCurrent);
        bar.add(barLeft, BorderLayout.WEST);
        bar.add(status, BorderLayout.EAST);

        table.setRowHeight(ROW_H);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setBackground(CandyTheme.FIELD);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFont(main);
        table.getTableHeader().setFont(bold);
        table.getTableHeader().setReorderingAllowed(false);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        table.getColumnModel().getColumn(0).setCellRenderer(new GraphRenderer());
        table.getColumnModel().getColumn(1).setCellRenderer(new TextRenderer(new Font(Font.MONOSPACED, Font.PLAIN, 12)));
        table.getColumnModel().getColumn(2).setCellRenderer(new MessageRenderer(main));
        table.getColumnModel().getColumn(3).setCellRenderer(new TextRenderer(main));
        table.getColumnModel().getColumn(4).setCellRenderer(new TextRenderer(main));
        setColumnWidth(0, LANE_W * 2 + 8);
        setColumnWidth(1, 70);
        table.getColumnModel().getColumn(2).setPreferredWidth(320);
        table.getColumnModel().getColumn(3).setPreferredWidth(90);
        table.getColumnModel().getColumn(4).setPreferredWidth(80);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showDetail();
            }
        });
        tableScroll = new JScrollPane(table);
        tableScroll.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        tableScroll.getViewport().setBackground(CandyTheme.FIELD);
        tableScroll.getVerticalScrollBar().addAdjustmentListener(e -> maybeLoadMore());

        detail.setEditable(false);
        detail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        detail.setBackground(CandyTheme.FIELD);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setText("點一個 commit 查看完整訊息與變更檔案");
        JScrollPane ds = new JScrollPane(detail);
        ds.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        fill = new CandyButton(FILL_LABEL, CandyButton.Variant.PRIMARY, CandyButton.Size.COMPACT);
        fill.setFont(bold);
        fill.setToolTipText("把這個 commit 的 hash 填到「Patch」分頁的匯出 commit 欄位");
        fill.setEnabled(false);
        fill.addActionListener(e -> {
            GitCommit c = selected();
            if (c != null && this.fillCommit != null) {
                this.fillCommit.accept(c.shortHash());
            }
        });
        fileList.setFont(main);
        fileList.setBackground(CandyTheme.FIELD);
        fileList.setForeground(CandyTheme.INK);
        fileList.setSelectionBackground(CandyTheme.ROW_SELECT);
        fileList.setSelectionForeground(CandyTheme.PINK_INK);
        fileList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        fileList.setCellRenderer(new FileRenderer(main));
        fileList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showFileDiff();
            }
        });
        JScrollPane fs = new JScrollPane(fileList);
        fs.setBorder(BorderFactory.createLineBorder(CandyTheme.EDGE));
        fs.getViewport().setBackground(CandyTheme.FIELD);
        JSplitPane infoSplit = GitPanel.gripSplit(JSplitPane.VERTICAL_SPLIT, ds, fs, 0.45);
        ds.setMinimumSize(new Dimension(80, 40));
        fs.setMinimumSize(new Dimension(80, 40));
        diffView.setMinimumSize(new Dimension(120, 60));
        JSplitPane detailSplit = GitPanel.gripSplit(JSplitPane.HORIZONTAL_SPLIT, infoSplit, diffView, 0.38);
        JPanel detailPane = new JPanel(new BorderLayout(0, 4));
        detailPane.setOpaque(false);
        detailPane.add(detailSplit, BorderLayout.CENTER);
        JPanel fillRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        fillRow.setOpaque(false);
        checkoutButton = new CandyButton(CHECKOUT_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        checkoutButton.setFont(bold);
        checkoutButton.setToolTipText("把工作區切到選取的 commit 當時的樣子（不在分支上）；分支不會移動，之後可用「回到分支」切回");
        checkoutButton.setEnabled(false);
        checkoutButton.addActionListener(e -> requestCheckout());
        fillRow.add(checkoutButton);
        fillRow.add(fill);
        popup = new JPopupMenu();
        checkoutItem = new JMenuItem(CHECKOUT_LABEL);
        checkoutItem.setFont(main);
        checkoutItem.addActionListener(e -> requestCheckout());
        copyMessageItem = new JMenuItem(COPY_MESSAGE_LABEL);
        copyMessageItem.setFont(main);
        copyMessageItem.setToolTipText("複製這個 commit 的完整訊息（標題與內文）");
        copyMessageItem.addActionListener(e -> copySelectedMessage());
        copyHashItem = new JMenuItem(COPY_HASH_LABEL);
        copyHashItem.setFont(main);
        copyHashItem.setToolTipText("複製這個 commit 的完整 hash");
        copyHashItem.addActionListener(e -> copySelectedHash());
        popup.add(copyMessageItem);
        popup.add(copyHashItem);
        popup.addSeparator();
        popup.add(checkoutItem);
        // 選取列後按 Ctrl+C（macOS 為 Cmd+C）＝複製訊息
        int menuMask = menuShortcutMask();
        table.getInputMap(JComponent.WHEN_FOCUSED).put(
                javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, menuMask), "gitHistoryCopyMessage");
        table.getActionMap().put("gitHistoryCopyMessage", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                copySelectedMessage();
            }
        });
        detail.setToolTipText("可反白選取文字後複製");
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }
        });
        detailPane.add(fillRow, BorderLayout.SOUTH);

        split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableScroll, detailPane);
        split.setResizeWeight(0.5);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        split.setContinuousLayout(true);
        split.setDividerSize(6);
        tableScroll.setMinimumSize(new Dimension(100, 80));
        detailPane.setMinimumSize(new Dimension(100, 60));

        add(bar, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
    }

    void setCheckoutHandler(CheckoutHandler h) {
        this.checkoutHandler = h;
    }

    private void maybePopup(java.awt.event.MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int row = table.rowAtPoint(e.getPoint());
        if (row < 0) {
            return;
        }
        table.setRowSelectionInterval(row, row);
        checkoutItem.setEnabled(checkoutButton.isEnabled());
        copyMessageItem.setEnabled(true);
        copyHashItem.setEnabled(true);
        popup.show(table, e.getX(), e.getY());
    }

    /** 選單快捷鍵修飾鍵：macOS 為 Cmd，其他為 Ctrl。不用 Toolkit.getMenuShortcutKeyMaskEx()，無頭環境會丟 HeadlessException。 */
    static int menuShortcutMask() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        return os.contains("mac") ? java.awt.event.InputEvent.META_DOWN_MASK : java.awt.event.InputEvent.CTRL_DOWN_MASK;
    }

    private static void systemClipboard(String text) {
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(text), null);
    }

    private void putClipboard(String text, String okText) {
        try {
            clipboard.accept(text);
            status.setText(okText);
        } catch (RuntimeException ex) {
            status.setText("複製失敗：" + ex.getMessage());
        }
    }

    /** 複製選取 commit 的完整 hash。 */
    void copySelectedHash() {
        GitCommit c = selected();
        if (c != null) {
            putClipboard(c.hash, "已複製 hash：" + c.shortHash());
        }
    }

    /**
     * 複製選取 commit 的完整訊息（標題＋內文，不含分支／tag 標籤）。
     * 詳細資訊已讀過就直接用；否則背景讀一次再寫入剪貼簿，讀不到時退回標題。
     */
    void copySelectedMessage() {
        GitCommit c = selected();
        final Path d = dir;
        if (c == null || d == null) {
            return;
        }
        if (c.hash.equals(cachedMessageHash) && cachedMessage != null) {
            putClipboard(cachedMessage, "已複製訊息：" + c.shortHash());
            return;
        }
        runBackground(() -> {
            String msg;
            boolean full = true;
            try {
                msg = git.commitDetail(d, c.hash).message;
            } catch (Exception ex) {
                msg = c.subject;
                full = false;
            }
            final String m = msg == null ? "" : msg;
            final boolean ok = full;
            SwingUtilities.invokeLater(() -> {
                if (ok) {
                    cachedMessageHash = c.hash;
                    cachedMessage = m;
                }
                putClipboard(m, "已複製訊息：" + c.shortHash());
            });
        });
    }

    private void requestCheckout() {
        GitCommit c = selected();
        if (c != null && checkoutHandler != null) {
            checkoutHandler.checkoutCommit(c);
        }
    }

    /** 切換進行中時停用「切到這個 commit」。 */
    void setCheckoutBusy(boolean busy) {
        checkoutBusy = busy;
        updateCheckoutEnabled();
    }

    private boolean checkoutBusy;

    private void updateCheckoutEnabled() {
        if (checkoutButton != null) {
            checkoutButton.setEnabled(!checkoutBusy && selected() != null && dir != null);
        }
    }

    /** 目前 HEAD 的完整 hash（依 commit 上的 HEAD 標籤判斷）；沒有就 null。 */
    String headHash() {
        for (GitGraph.Row r : model.rows) {
            for (GitCommit.Ref ref : r.commit.refs) {
                if (ref.kind == GitCommit.RefKind.HEAD) {
                    return r.commit.hash;
                }
            }
        }
        return null;
    }

    static boolean isHead(GitCommit c) {
        for (GitCommit.Ref ref : c.refs) {
            if (ref.kind == GitCommit.RefKind.HEAD) {
                return true;
            }
        }
        return false;
    }

    private void setColumnWidth(int col, int w) {
        javax.swing.table.TableColumn c = table.getColumnModel().getColumn(col);
        c.setMinWidth(w);
        c.setMaxWidth(w);
        c.setPreferredWidth(w);
    }

    /** 換專案（null＝沒有專案）並重新讀取。 */
    void setProject(Path dir) {
        this.dir = dir;
        reload();
    }

    Path project() {
        return dir;
    }

    /** 重新整理：清空後讀第一頁。 */
    void reload() {
        generation++;
        graph = new GitGraph();
        model.clear();
        detail.setText("點一個 commit 查看完整訊息與變更檔案");
        fileModel.clear();
        detailHash = null;
        cachedMessageHash = null;
        cachedMessage = null;
        diffView.setMessage(DiffView.EMPTY_TEXT);
        fill.setEnabled(false);
        updateCheckoutEnabled();
        hasMore = false;
        loading = false;
        setColumnWidth(0, LANE_W * 2 + 8);
        if (dir == null) {
            status.setText("請先選一個專案");
            return;
        }
        loadPage();
    }

    private void maybeLoadMore() {
        if (loading || !hasMore || dir == null) {
            return;
        }
        javax.swing.JScrollBar sb = tableScroll.getVerticalScrollBar();
        if (sb.getValue() + sb.getVisibleAmount() >= sb.getMaximum() - ROW_H * 5) {
            loadPage();
        }
    }

    private void loadPage() {
        if (stopped) {
            return;
        }
        final int gen = generation;
        final Path d = dir;
        final boolean all = !onlyCurrent.isSelected();
        final int skip = model.getRowCount();
        final GitGraph g = graph;
        loading = true;
        status.setText(LOADING_TEXT);
        runBackground(() -> {
            try {
                List<GitCommit> page = git.log(d, all, skip, PAGE);
                List<GitGraph.Row> rows = g.addAll(page);
                SwingUtilities.invokeLater(() -> {
                    if (gen != generation) {
                        return;
                    }
                    loading = false;
                    hasMore = page.size() >= PAGE;
                    model.addRows(rows);
                    int lanes = 2;
                    for (GitGraph.Row r : model.rows) {
                        lanes = Math.max(lanes, r.width);
                    }
                    setColumnWidth(0, Math.min(lanes, 16) * LANE_W + 8);
                    status.setText(model.getRowCount() == 0 ? "還沒有任何 commit"
                            : "已載入 " + model.getRowCount() + " 筆" + (hasMore ? "（捲到底載入更多）" : ""));
                    if (skip == 0 && model.getRowCount() > 0 && table.getSelectedRow() < 0) {
                        table.setRowSelectionInterval(0, 0);
                    }
                });
            } catch (Exception ex) {
                String msg = ex.getMessage() == null ? ex.toString() : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    if (gen != generation) {
                        return;
                    }
                    loading = false;
                    status.setText("讀取失敗");
                    detail.setText("讀取歷史失敗：" + msg);
                });
            }
        });
    }

    private GitCommit selected() {
        int i = table.getSelectedRow();
        return i < 0 || i >= model.rows.size() ? null : model.rows.get(i).commit;
    }

    private void showDetail() {
        GitCommit c = selected();
        fill.setEnabled(c != null);
        updateCheckoutEnabled();
        if (c == null || dir == null || stopped) {
            return;
        }
        final int dg = ++detailGeneration;
        final Path d = dir;
        detail.setText(c.shortHash() + "  " + c.subject + "\n\n" + LOADING_TEXT);
        fileModel.clear();
        detailHash = null;
        diffView.setMessage(LOADING_TEXT);
        runBackground(() -> {
            String text;
            GitService.CommitDetail det = null;
            try {
                det = git.commitDetail(d, c.hash);
                text = formatDetail(c, det);
            } catch (Exception ex) {
                text = "讀取失敗：" + ex.getMessage();
            }
            String t = text;
            GitService.CommitDetail fdet = det;
            SwingUtilities.invokeLater(() -> {
                if (dg == detailGeneration) {
                    detail.setText(t);
                    detail.setCaretPosition(0);
                    if (fdet != null) {
                        cachedMessageHash = c.hash;
                        cachedMessage = fdet.message;
                        detailHash = fdet.hash;
                        for (String[] f : fdet.files) {
                            fileModel.addElement(f);
                        }
                        if (fileModel.isEmpty()) {
                            diffView.setMessage("這個 commit 沒有檔案變更");
                        } else {
                            fileList.setSelectedIndex(0);
                        }
                    } else {
                        diffView.setMessage(t);
                    }
                }
            });
        });
    }

    /** 背景讀這個 commit 裡選取檔案的差異（merge 對第一個 parent）。 */
    private void showFileDiff() {
        String[] f = fileList.getSelectedValue();
        final int gen = ++fileDiffGeneration;
        final String hash = detailHash;
        final Path d = dir;
        if (f == null || hash == null || d == null || stopped) {
            return;
        }
        String oldPath = f.length >= 4 ? f[2] : f[1];
        String newPath = f.length >= 4 ? f[3] : f[1];
        diffView.setMessage(newPath + "　" + LOADING_TEXT);
        runBackground(() -> {
            GitDiff diff = null;
            String err = null;
            try {
                diff = git.commitFileDiff(d, hash, oldPath, newPath);
            } catch (Exception ex) {
                err = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            }
            GitDiff fd = diff;
            String fe = err;
            SwingUtilities.invokeLater(() -> {
                if (gen != fileDiffGeneration) {
                    return;
                }
                if (fd != null) {
                    diffView.setDiff(new GitDiff(f[0] + "　" + fd.title, fd.lines, fd.binary, fd.truncated));
                } else {
                    diffView.setMessage("讀取差異失敗：" + fe);
                }
            });
        });
    }

    /** 歷史檔案清單：狀態字上色（對比檢查，選取列也清楚）＋路徑。 */
    private static final class FileRenderer extends JPanel implements javax.swing.ListCellRenderer<String[]> {
        private final JLabel tag = new JLabel();
        private final JLabel path = new JLabel();

        FileRenderer(Font font) {
            super(new BorderLayout(6, 0));
            tag.setFont(UiFonts.chineseBold(12));
            tag.setPreferredSize(new Dimension(34, 18));
            path.setFont(font);
            add(tag, BorderLayout.WEST);
            add(path, BorderLayout.CENTER);
            setBorder(BorderFactory.createEmptyBorder(1, 6, 1, 4));
        }

        @Override
        public Component getListCellRendererComponent(javax.swing.JList<? extends String[]> list, String[] value,
                                                      int index, boolean selected, boolean focus) {
            Color bg = selected ? list.getSelectionBackground() : list.getBackground();
            Color fg = selected ? list.getSelectionForeground() : list.getForeground();
            setOpaque(true);
            setBackground(bg);
            tag.setText(value[0]);
            tag.setForeground(StateColors.ensureContrast(tagColor(value[0]), bg, StateColors.MIN_CONTRAST));
            path.setText(value[1]);
            path.setForeground(StateColors.ensureContrast(fg, bg, StateColors.MIN_CONTRAST));
            return this;
        }

        static Color tagColor(String label) {
            switch (label) {
                case "新增":
                    return ChangeList.ADDED;
                case "刪除":
                    return ChangeList.DELETED;
                case "改名":
                case "複製":
                    return ChangeList.RENAMED;
                default:
                    return ChangeList.MODIFIED;
            }
        }
    }

    static String formatDetail(GitCommit c, GitService.CommitDetail det) {
        StringBuilder sb = new StringBuilder();
        sb.append("commit ").append(det.hash).append('\n');
        if (c.isMerge()) {
            StringBuilder ps = new StringBuilder();
            for (String p : c.parents) {
                ps.append(p, 0, Math.min(7, p.length())).append(' ');
            }
            sb.append("合併：").append(ps.toString().trim()).append('\n');
        }
        sb.append("作者：").append(det.author).append('\n');
        sb.append("時間：").append(fullTime(det.time)).append("\n\n");
        sb.append(det.message).append("\n\n");
        if (det.files.isEmpty()) {
            sb.append("（沒有檔案變更）");
        } else {
            sb.append("變更檔案（").append(det.files.size()).append("）").append(c.isMerge() ? "，相對於第一個父 commit" : "")
                    .append("：點下方清單查看差異");
        }
        return sb.toString();
    }

    static String fullTime(long sec) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(sec * 1000L));
    }

    /**
     * 關閉背景執行緒。之後才被觸發的載入（UI 事件、背景任務尾端排的後續工作）一律安靜略過，
     * 不會因為 executor 已關而拋 RejectedExecutionException。
     */
    public void stop() {
        stopped = true;
        worker.shutdownNow();
    }

    /** 提交背景工作；已 stop() 或 executor 已關閉就略過（關閉競態不該丟例外）。 */
    private void runBackground(Runnable task) {
        if (stopped) {
            return;
        }
        try {
            worker.submit(task);
        } catch (RejectedExecutionException closed) {
            // stop() 剛好在檢查之後執行：視同已關閉，什麼都不做
        }
    }

    // ---- 測試用 ----

    int rowCountForTest() {
        return model.getRowCount();
    }

    boolean loadingForTest() {
        return loading;
    }

    boolean hasMoreForTest() {
        return hasMore;
    }

    GitGraph.Row rowForTest(int i) {
        return model.rows.get(i);
    }

    void selectRowForTest(int i) {
        table.setRowSelectionInterval(i, i);
    }

    DiffView diffForTest() {
        return diffView;
    }

    javax.swing.JList<String[]> fileListForTest() {
        return fileList;
    }

    String detailForTest() {
        return detail.getText();
    }

    CandyButton checkoutButtonForTest() {
        return checkoutButton;
    }

    void setClipboardForTest(java.util.function.Consumer<String> sink) {
        clipboard = sink;
    }

    String statusForTest() {
        return status.getText();
    }

    javax.swing.text.JTextComponent detailAreaForTest() {
        return detail;
    }

    JPopupMenu popupForTest() {
        return popup;
    }

    JTable tableForTest() {
        return table;
    }

    CandyButton fillButtonForTest() {
        return fill;
    }

    JCheckBox onlyCurrentForTest() {
        return onlyCurrent;
    }

    void scrollToBottomForTest() {
        layoutTree(this);
        javax.swing.JScrollBar sb = tableScroll.getVerticalScrollBar();
        sb.setValue(sb.getMaximum());
        maybeLoadMore();
    }

    private static void layoutTree(java.awt.Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof java.awt.Container) {
                layoutTree((java.awt.Container) child);
            }
        }
    }

    // ---- 表格 ----

    private static final class HistoryModel extends AbstractTableModel {
        private static final String[] COLS = {"", "hash", "訊息", "作者", "時間"};
        final List<GitGraph.Row> rows = new ArrayList<>();

        void clear() {
            rows.clear();
            fireTableDataChanged();
        }

        void addRows(List<GitGraph.Row> more) {
            if (more.isEmpty()) {
                return;
            }
            int first = rows.size();
            rows.addAll(more);
            fireTableRowsInserted(first, rows.size() - 1);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLS.length;
        }

        @Override
        public String getColumnName(int c) {
            return COLS[c];
        }

        @Override
        public Object getValueAt(int r, int c) {
            GitGraph.Row row = rows.get(r);
            switch (c) {
                case 0: return row;
                case 1: return row.commit.shortHash();
                case 2: return row.commit;
                case 3: return row.commit.author;
                default: return GitCommit.relativeTime(row.commit.time, System.currentTimeMillis() / 1000L);
            }
        }
    }

    private static Color laneColor(int i) {
        return LANE_COLORS[Math.floorMod(i, LANE_COLORS.length)];
    }

    /** 線圖顏色對目前底色至少 3:1（圖形元素的 WCAG 門檻），深色主題下深藍、深灰線條才看得到（#1817）。 */
    static Color laneColor(int i, Color bg) {
        return StateColors.ensureContrast(laneColor(i), bg, 3.0);
    }

    /** hash 欄淺色主題的深藍字、深色主題的亮青字（#1817）。 */
    static final Color HASH_LIGHT = new Color(0, 0, 160);
    static final Color HASH_DARK = new Color(0x22, 0xD3, 0xEE);

    /** hash 欄字色：未選取列依底色深淺用亮青／深藍，選取列用選取字色；一律確保對比 ≥ 4.5。 */
    static Color hashForeground(boolean selected, Color bg) {
        Color want = selected ? CandyTheme.PINK_INK
                : (StateColors.luminance(bg) < 0.179 ? HASH_DARK : HASH_LIGHT);
        return StateColors.ensureContrast(want, bg, StateColors.MIN_CONTRAST);
    }

    /** 其他文字欄字色（確保對比 ≥ 4.5）。 */
    static Color textForeground(boolean selected, Color bg) {
        return StateColors.ensureContrast(selected ? CandyTheme.PINK_INK : CandyTheme.INK, bg, StateColors.MIN_CONTRAST);
    }

    /** 線圖欄。 */
    private static final class GraphRenderer extends JComponent implements TableCellRenderer {
        private GitGraph.Row row;
        private Color bg;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            row = (GitGraph.Row) v;
            // #1817：選取列與其他欄同一個深藍選取底（原本固定淡紫，深色主題下和旁邊欄位不搭）
            bg = sel ? CandyTheme.ROW_SELECT : (r % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT);
            setToolTipText(null);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(bg);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (row == null) {
                g.dispose();
                return;
            }
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int h = getHeight();
            for (GitGraph.Segment s : row.segments) {
                g.setColor(laneColor(s.color, bg));
                int x1 = x(s.fromCol);
                int y1 = y(s.fromY, h);
                int x2 = x(s.toCol);
                int y2 = y(s.toY, h);
                if (x1 == x2) {
                    g.drawLine(x1, y1, x2, y2);
                } else {
                    // 斜線用平滑曲線，分岔／匯合比較好看
                    java.awt.geom.CubicCurve2D curve = new java.awt.geom.CubicCurve2D.Float(
                            x1, y1, x1, (y1 + y2) / 2f, x2, (y1 + y2) / 2f, x2, y2);
                    g.draw(curve);
                }
            }
            int cx = x(row.col);
            int cy = h / 2;
            int rad = row.commit.isMerge() ? 4 : 5;
            g.setColor(laneColor(row.color, bg));
            if (row.commit.isMerge()) {
                g.fillRect(cx - rad, cy - rad, rad * 2, rad * 2);
                g.setColor(Color.WHITE);
                g.fillRect(cx - rad + 2, cy - rad + 2, rad * 2 - 4, rad * 2 - 4);
            } else {
                g.fillOval(cx - rad, cy - rad, rad * 2, rad * 2);
                g.setColor(Color.WHITE);
                g.fillOval(cx - 2, cy - 2, 4, 4);
            }
            g.dispose();
        }

        private static int x(int col) {
            return 4 + col * LANE_W + LANE_W / 2;
        }

        private static int y(GitGraph.Y y, int h) {
            switch (y) {
                case TOP: return 0;
                case MID: return h / 2;
                default: return h;
            }
        }
    }

    private static final class TextRenderer extends DefaultTableCellRenderer {
        private final Font font;

        TextRenderer(Font font) {
            this.font = font;
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            boolean head = t.getModel() instanceof HistoryModel && isHead(((HistoryModel) t.getModel()).rows.get(r).commit);
            setFont(head ? font.deriveFont(Font.BOLD) : font);
            setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
            Color bg = sel ? CandyTheme.ROW_SELECT : (r % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT);
            setBackground(bg);
            setForeground(c == 1 ? hashForeground(sel, bg) : textForeground(sel, bg));
            if (c == 4 && t.getModel() instanceof HistoryModel) {
                setToolTipText(fullTime(((HistoryModel) t.getModel()).rows.get(r).commit.time));
            } else if (c == 3) {
                setToolTipText(String.valueOf(v));
            } else {
                setToolTipText(null);
            }
            return this;
        }
    }

    /** 訊息欄：先畫分支／tag／HEAD／遠端小標籤，再畫訊息首行。 */
    private static final class MessageRenderer extends JComponent implements TableCellRenderer {
        private final Font font;
        private final Font badgeFont = UiFonts.latinBold(11);
        private GitCommit commit;
        private boolean sel;
        private Color bg;

        MessageRenderer(Font font) {
            this.font = font;
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean selected, boolean focus, int r, int c) {
            commit = (GitCommit) v;
            sel = selected;
            bg = selected ? CandyTheme.ROW_SELECT : (r % 2 == 0 ? CandyTheme.ROW : CandyTheme.ROW_ALT);
            StringBuilder tip = new StringBuilder();
            for (GitCommit.Ref ref : commit.refs) {
                tip.append(tip.length() == 0 ? "" : "、").append(ref.name);
            }
            setToolTipText(tip.length() == 0 ? commit.subject : "[" + tip + "] " + commit.subject);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(bg);
            g.fillRect(0, 0, getWidth(), getHeight());
            if (commit == null) {
                g.dispose();
                return;
            }
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int x = 4;
            int h = getHeight();
            g.setFont(badgeFont);
            FontMetrics bm = g.getFontMetrics();
            for (GitCommit.Ref ref : commit.refs) {
                String label = ref.name;
                int w = bm.stringWidth(label) + 8;
                int bh = 15;
                int by = (h - bh) / 2;
                g.setColor(badgeFill(ref.kind));
                g.fillRect(x, by, w, bh);
                g.setColor(badgeEdge(ref.kind));
                g.drawRect(x, by, w - 1, bh - 1);
                g.setColor(ref.kind == GitCommit.RefKind.HEAD ? Color.WHITE : Color.BLACK);
                g.drawString(label, x + 4, by + (bh + bm.getAscent() - bm.getDescent()) / 2);
                x += w + 3;
            }
            g.setFont(isHead(commit) ? font.deriveFont(Font.BOLD) : font);
            FontMetrics fm = g.getFontMetrics();
            g.setColor(textForeground(sel, bg));
            String s = commit.subject;
            int avail = getWidth() - x - 4;
            if (fm.stringWidth(s) > avail) {
                while (s.length() > 1 && fm.stringWidth(s + "…") > avail) {
                    s = s.substring(0, s.length() - 1);
                }
                s = s + "…";
            }
            g.drawString(s, x + 2, (h + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }

        private static Color badgeFill(GitCommit.RefKind k) {
            switch (k) {
                case HEAD: return new Color(192, 0, 0);
                case BRANCH: return new Color(176, 232, 176);
                case REMOTE: return new Color(200, 216, 248);
                default: return new Color(255, 240, 150);
            }
        }

        private static Color badgeEdge(GitCommit.RefKind k) {
            switch (k) {
                case HEAD: return new Color(128, 0, 0);
                case BRANCH: return new Color(0, 112, 0);
                case REMOTE: return new Color(0, 64, 160);
                default: return new Color(160, 128, 0);
            }
        }
    }
}
