package com.example.ui;

import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginCategory;
import com.example.plugin.SysHelperPlugin;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 「設定 → 外掛」：每個已登記的外掛一列（開關＋名稱＋一行說明）。
 *
 * <p>只負責畫面。開關由使用者按下時才呼叫 {@code onToggle}；程式端用
 * {@link #setPluginEnabled} 同步狀態不會觸發回呼，所以載入設定檔不會又存一次檔。
 */
public final class PluginSettingsPanel extends JPanel {

    private final Font mainFont;
    private final Font boldFont;
    private final Map<String, CandyCheckBox> switches = new LinkedHashMap<>();
    private final Map<String, JLabel> versionLabels = new LinkedHashMap<>();
    private final Map<String, String> externalVersions = new LinkedHashMap<>();
    private final Map<String, Long> externalSizes = new LinkedHashMap<>();
    private final Map<String, CandyButton> removeButtons = new LinkedHashMap<>();
    private final Map<String, CandyButton> relaunchButtons = new LinkedHashMap<>();
    private final Map<String, CandyButton> moreButtons = new LinkedHashMap<>();
    private final CandyButton noteRelaunch = new CandyButton(RELAUNCH_LABEL, CandyButton.Variant.SECONDARY,
            CandyButton.Size.COMPACT);
    private Runnable onRelaunch = () -> { };
    /** 已移除／新發現等固定標籤；{@link #refreshVersionLabels} 不會蓋成「內建」。 */
    private final Map<String, String> statusTexts = new LinkedHashMap<>();
    private final java.util.Set<String> officialPluginIds = new java.util.HashSet<>();
    private final java.util.Set<String> backgroundIds = new java.util.HashSet<>();
    private final java.util.Set<String> pendingRemoval = new java.util.HashSet<>();
    /** 回傳 true 代表成功排定（或取消）移除。 */
    private java.util.function.BiPredicate<String, Boolean> onRemove = (id, remove) -> false;
    /** 原頁尾說明（#1368）；#1750 起拆成下面三段，放在對應控制項的 tooltip，頁面不再常駐整段文字。 */
    static final String FOOTER = "取消勾選只隱藏分頁，背景功能照常；官方外掛按「移除」只刪 jar，可「下載安裝」裝回；自製外掛需先「安裝」後才會載入。";
    static final String TOGGLE_TIP = "取消勾選只隱藏分頁，背景功能照常";
    static final String REMOVE_TIP = "重新啟動後刪掉這個外掛；官方外掛之後可再「下載安裝」裝回";
    static final String INSTALL_TIP = "自製外掛需先「安裝」後才會載入";
    static final String DOWNLOAD_TIP = "下載官方外掛並立即載入";
    /** #1750 每列較少用的動作（移除／復原）收進這個「⋯」選單。 */
    /** 「更多」：用文字不用符號。以前的 U+22EF（⋯）不在 Windows 的「微軟正黑體」裡，Swing 不會替實體字型補字，顯示成豆腐。 */
    static final String MORE_LABEL = "更多";
    static final String MORE_TIP = "更多動作";
    /** #1750 每列統一的狀態標籤。 */
    static final String STATUS_INSTALLED = "已安裝";
    static final String STATUS_STAGED = "已下載，重啟後生效";
    static final String RELAUNCH_LABEL = "立即重啟";
    /** 列上「重啟生效」：這一列已下載更新或排定移除時，原本「更新」的位置就地出現（外掛頁重啟操作 B 版）。 */
    static final String ROW_RELAUNCH_LABEL = "重啟生效";
    static final String ROW_RELAUNCH_TIP = "重新啟動 SysHelper，套用待生效的外掛變更。設定會保留。";
    static final String REMOVE_LABEL = "移除";
    static final String UNDO_REMOVE_LABEL = "復原";
    static final String REMOVE_PENDING = "重啟後移除";
    static final String STATUS_REMOVED = "已移除";
    static final String STATUS_DISCOVERED = "發現新外掛";
    static final String DOWNLOAD_LABEL = "下載安裝";
    /** #1658 按下「下載安裝」後立刻顯示的忙碌文字（下載中），下載完成進入載入階段改顯示 {@link #INSTALLING_LABEL}。 */
    public static final String DOWNLOADING_LABEL = "下載中…";
    public static final String INSTALLING_LABEL = "安裝中…";
    static final String INSTALL_LABEL = "安裝";
    static final String SKIP_LABEL = "略過";
    static final String CHECK_UPDATE_LABEL = "檢查更新";
    static final String UPDATE_LABEL = "更新";
    static final String UPDATE_ALL_LABEL = "全部更新";
    static final String INSTALL_ALL_LABEL = "全部安裝";
    static final String STATUS_AVAILABLE = "尚未安裝";
    static final String EMPTY_NONE = "目前沒有已安裝的外掛。請連上網路後按上方「檢查更新」，取得可安裝的官方外掛清單。";
    static final String EMPTY_HINT = "目前沒有已安裝的外掛。可安裝的官方外掛會列在下方；"
            + "沒有看到時，請連上網路後按上方「檢查更新」。";
    private final JLabel notes = new CompactShellPanels.WrappingLabel("").trackWidth();
    private final JLabel catalogStatus = new JLabel();
    private final JPanel rows = new JPanel();
    /** #1728 分類篩選列（全部｜工具｜社群｜遊戲）：只收合列，不動各列的狀態與控制項。 */
    private final JPanel filterBar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
    private final Map<PluginCategory, CandyButton> filterButtons = new LinkedHashMap<>();
    private final CandyButton filterAllButton = new CandyButton(FILTER_ALL_LABEL, CandyButton.Variant.SECONDARY,
            CandyButton.Size.COMPACT);
    /** 目前篩選的分類；null 表示「全部」。重建清單後仍沿用。 */
    private PluginCategory categoryFilter;
    private final Map<String, PluginCategory> rowCategories = new LinkedHashMap<>();
    private final Map<String, JComponent> rowPanels = new LinkedHashMap<>();
    private final Map<PluginCategory, java.awt.Component> filterStruts = new LinkedHashMap<>();
    /** #1804 表格：欄位表頭（啟用｜外掛｜操作）與外框；各列左欄（勾選）／右欄（操作）寬度與表頭對齊。 */
    private final JPanel tableFrame = new JPanel(new BorderLayout());
    private final JPanel tableHeader = new JPanel(new BorderLayout());
    private final JLabel headerEnable = new JLabel(HEADER_ENABLE, JLabel.CENTER);
    private final JLabel headerPlugin = new JLabel(HEADER_PLUGIN, JLabel.LEFT);
    private final JLabel headerActions = new JLabel(HEADER_ACTIONS, JLabel.CENTER);
    private final JPanel hintSlot = new JPanel(new BorderLayout());
    private JPanel north;
    /** 整合進底部「工具」頁：已安裝且啟用的列改由上方卡片呈現，這裡只列未啟用或未安裝的外掛。 */
    private boolean unifiedToolsMode;
    private Runnable unifiedChangeListener = () -> { };
    private final Map<String, JComponent> checkCells = new LinkedHashMap<>();
    private final JLabel filterEmpty = new JLabel(FILTER_EMPTY_TEXT);
    /** 狀態過濾（全部／已安裝／未安裝／有更新）；跟分類篩選一起生效（兩者都符合才顯示）。 */
    private final javax.swing.JComboBox<String> stateFilterCombo = new javax.swing.JComboBox<>();
    private final JLabel stateFilterLabel = new JLabel(STATE_FILTER_TITLE);
    private PluginStateFilter stateFilter = PluginStateFilter.ALL;
    private boolean stateFilterSilent;
    private Runnable onStateFilterChanged = () -> { };
    private final Map<String, PluginCatalog.RowKind> rowKinds = new LinkedHashMap<>();
    private final CandyButton checkUpdateButton = new CandyButton(CHECK_UPDATE_LABEL, CandyButton.Variant.SECONDARY,
            CandyButton.Size.COMPACT);
    private final CandyButton updateAllButton = new CandyButton(UPDATE_ALL_LABEL, CandyButton.Variant.SECONDARY,
            CandyButton.Size.COMPACT);
    /** #1512 有新版的外掛：id → 新版版號（例如 {@code v1.2.0}）。 */
    private final Map<String, String> pluginUpdates = new LinkedHashMap<>();
    private final Map<String, CandyButton> updateButtons = new LinkedHashMap<>();
    /** #1602 有新版的外掛各自的更新說明（清單 notes 欄位，換行分隔的條列）。 */
    private final Map<String, String> pluginUpdateNotes = new LinkedHashMap<>();
    private final Map<String, JLabel> updateNoteLabels = new LinkedHashMap<>();
    /** 更新說明預設收合：每列一個可點的「▸ vX.Y.Z 更新內容」切換列，點了才展開條列。 */
    private static final int TRIANGLE_INDENT = 14;
    private final Map<String, UpdateNotesToggle> updateNoteToggles = new LinkedHashMap<>();
    private final Map<String, JPanel> updateNoteBlocks = new LinkedHashMap<>();
    /** 使用者展開過的外掛 id；清單重建（重新掃描）後仍保留，更新完成或不再有新版時清掉。 */
    private final java.util.Set<String> expandedUpdateNotes = new java.util.LinkedHashSet<>();
    /** #1606 已下載、重啟後套用的外掛：id → 列標示（例如 {@code v1.5.0 → v1.6.0，重啟後套用}）。 */
    private final Map<String, String> pendingRestartRows = new LinkedHashMap<>();
    private final Map<String, JLabel> pendingRowLabels = new LinkedHashMap<>();
    private String baseNote = "";
    private String pendingNote = "";
    private final CandyButton installAllButton = new CandyButton(INSTALL_ALL_LABEL, CandyButton.Variant.SECONDARY,
            CandyButton.Size.COMPACT);
    private final List<String> availableIds = new ArrayList<>();
    private Runnable onInstallAll = () -> { };
    private boolean updatesBusy;
    private final List<String> catalogRowIds = new ArrayList<>();
    private final Map<String, JComponent> nameCells = new LinkedHashMap<>();
    private final Map<String, JComponent> statusCells = new LinkedHashMap<>();
    private final Map<String, JComponent> buttonCells = new LinkedHashMap<>();
    private final Map<String, JLabel> nameLabels = new LinkedHashMap<>();
    private static final int COL_GAP = 8;
    private static final int COL_PAD = 8;
    private int lastNameCol = -1;
    private int lastStatusCol = -1;
    private int lastButtonCol = -1;
    private BiConsumer<String, Boolean> onToggle = (id, enabled) -> { };
    private Runnable onCheckUpdate = () -> { };
    private Consumer<String> onUpdate = id -> { };
    private Runnable onUpdateAll = () -> { };
    private Consumer<String> onInstall = id -> { };
    private Consumer<String> onSkip = id -> { };
    private Consumer<String> onDownload = id -> { };
    /** #1658 各外掛列的「下載安裝」按鈕，以及正在下載／安裝中的外掛（id → 按鈕顯示的忙碌文字）。 */
    private final Map<String, CandyButton> downloadButtons = new LinkedHashMap<>();
    private final Map<String, String> downloadBusy = new LinkedHashMap<>();

    /** #1804 表格表頭。 */
    static final String HEADER_ENABLE = "啟用";
    static final String HEADER_PLUGIN = "外掛";
    static final String HEADER_ACTIONS = "操作";
    /** #1804 取消勾選（停用）時，狀態行的標籤；跟「重啟後移除」分開。 */
    static final String STATUS_DISABLED = "已停用";

    /** #1728 分類篩選列。 */
    public static final String FILTER_ALL_LABEL = "全部";
    static final String FILTER_EMPTY_TEXT = "這個分類目前沒有外掛";
    static final String STATE_FILTER_TITLE = "顯示";
    static final String STATE_FILTER_EMPTY_TEXT = "目前沒有符合條件的外掛";

    public PluginSettingsPanel(Font mainFont, Font boldFont) {
        super(new BorderLayout(0, 8));
        this.mainFont = mainFont;
        this.boldFont = boldFont;
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);

        rows.setOpaque(false);
        rows.setBackground(NightTheme.FIELD);
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        rows.setAlignmentX(LEFT_ALIGNMENT);
        rows.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                alignColumnSizes(true);
            }
        });
        checkUpdateButton.setFont(UiFonts.chinesePlain(11));
        checkUpdateButton.setFocusable(false);
        checkUpdateButton.setVisible(false);
        checkUpdateButton.setName("pluginCheckUpdate");
        checkUpdateButton.addActionListener(e -> onCheckUpdate.run());
        updateAllButton.setFont(UiFonts.chinesePlain(11));
        updateAllButton.setFocusable(false);
        updateAllButton.setVisible(false);
        updateAllButton.setName("pluginUpdateAll");
        updateAllButton.addActionListener(e -> onUpdateAll.run());
        installAllButton.setFont(UiFonts.chinesePlain(11));
        installAllButton.setFocusable(false);
        installAllButton.setVisible(false);
        installAllButton.setName("pluginInstallAll");
        installAllButton.addActionListener(e -> onInstallAll.run());
        catalogStatus.setFont(mainFont);
        catalogStatus.setForeground(NightTheme.MUTED);
        catalogStatus.setVisible(false);
        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.setOpaque(false);
        JPanel tools = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        tools.setOpaque(false);
        tools.add(checkUpdateButton);
        tools.add(Box.createHorizontalStrut(8));
        // #1512 有 2 個以上外掛有新版時才出現
        tools.add(updateAllButton);
        tools.add(Box.createHorizontalStrut(8));
        // 有 2 個以上官方外掛還沒安裝時才出現
        tools.add(installAllButton);
        tools.add(Box.createHorizontalStrut(8));
        tools.add(catalogStatus);
        // #1430 需要重新啟動時，「立即重啟」緊貼在狀態文字旁（頁面最上方），不要藏在頁尾
        tools.add(Box.createHorizontalStrut(8));
        tools.add(noteRelaunch);
        buildFilterBar();
        north = new JPanel();
        north.setOpaque(false);
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        tools.setAlignmentX(LEFT_ALIGNMENT);
        filterBar.setAlignmentX(LEFT_ALIGNMENT);
        north.add(tools);
        north.add(Box.createVerticalStrut(6));
        north.add(filterBar);
        hintSlot.setOpaque(false);
        hintSlot.setAlignmentX(LEFT_ALIGNMENT);
        north.add(hintSlot);
        center.add(north, BorderLayout.NORTH);
        buildTableFrame();
        center.add(tableFrame, BorderLayout.CENTER);
        add(center, BorderLayout.CENTER);

        // #1361 外掛載入略過、外掛更新已下載等安靜提示；沒有時整列隱藏。
        notes.setFont(mainFont);
        notes.setForeground(NightTheme.MUTED);
        notes.setVisible(false);
        noteRelaunch.setFont(UiFonts.chinesePlain(11));
        noteRelaunch.setFocusable(false);
        noteRelaunch.setVisible(false);
        noteRelaunch.setName("pluginRelaunchNote");
        noteRelaunch.setToolTipText("有待套用的外掛更新或移除，重新啟動 SysHelper 後生效");
        noteRelaunch.addActionListener(e -> onRelaunch.run());
        JPanel noteRow = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
        noteRow.setOpaque(false);
        noteRow.setAlignmentX(LEFT_ALIGNMENT);
        noteRow.add(notes);
        JPanel south = new JPanel();
        south.setOpaque(false);
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        noteRow.setAlignmentX(LEFT_ALIGNMENT);
        south.add(noteRow);
        add(south, BorderLayout.SOUTH);
        showEmpty();
    }

    @Override
    public void doLayout() {
        super.doLayout();
        if (alignColumnSizes(false)) {
            super.doLayout();
        }
    }

    public void setUnifiedToolsMode(boolean on) {
        unifiedToolsMode = on;
        applyCategoryFilter();
    }

    /** 把「檢查更新」、狀態文字與分類篩選列整塊交給「工具」頁標題下方。 */
    public JComponent controlsForToolsHeader() {
        return north;
    }

    public void setUnifiedChangeListener(Runnable listener) {
        unifiedChangeListener = listener == null ? () -> { } : listener;
    }

    /** 整合模式下，下方清單是否還有未啟用或未安裝的外掛列（不含被分類篩選藏起來的）。 */
    public boolean hasInactiveRowsForTools() {
        for (Map.Entry<String, JComponent> e : rowPanels.entrySet()) {
            if (!shownAsToolsCard(e.getKey()) && e.getValue().isVisible()) {
                return true;
            }
        }
        return false;
    }

    /** 已安裝、已啟用、而且有分頁可以從卡片開啟的外掛，在整合模式下由卡片代表。 */
    private boolean shownAsToolsCard(String id) {
        if (!unifiedToolsMode || rowKinds.get(id) != PluginCatalog.RowKind.ACTIVE) {
            return false;
        }
        if (backgroundIds.contains(id) || isDisabled(id)) {
            return false;
        }
        return switches.containsKey(id);
    }

    public boolean hasUpdateFor(String id) {
        return pluginUpdates.containsKey(id);
    }

    public boolean hasMoreMenuFor(String id) {
        CandyButton more = moreButtons.get(id);
        return more != null && more.isVisible();
    }

    public void showMoreMenuFor(String id, java.awt.Component anchor) {
        if (anchor == null || java.awt.GraphicsEnvironment.isHeadless() || !anchor.isShowing()) {
            return;
        }
        moreMenuFor(id).show(anchor, 0, anchor.getHeight());
    }

    public void triggerUpdateFor(String id) {
        CandyButton update = updateButtons.get(id);
        if (update != null && update.isEnabled()) {
            onUpdate.accept(id);
        }
    }

    /**
     * 依傳入順序列出外掛，全部先設為開啟（之後用 {@link #setPluginEnabled} 套用設定檔）。
     * 可重複呼叫，會整個重建。
     */
    public void setPlugins(List<SysHelperPlugin> plugins, BiConsumer<String, Boolean> onToggle) {
        List<PluginCatalog.Row> rows = new ArrayList<>();
        if (plugins != null) {
            for (SysHelperPlugin plugin : plugins) {
                rows.add(new PluginCatalog.Row(plugin.id(), plugin.displayName(), plugin.tooltip(),
                        PluginCatalog.RowKind.ACTIVE, false, "", null, "", plugin));
            }
        }
        setCatalog(rows, onToggle);
    }

    /**
     * #1410 依清單分類顯示外掛（含已移除官方、新發現自製）。
     * #1658 重建列表前記下捲動位置、重建後還原，背景重掃後套用結果不會把使用者捲回最上面。
     */
    public void setCatalog(List<PluginCatalog.Row> catalog, BiConsumer<String, Boolean> onToggle) {
        javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) SwingUtilities.getAncestorOfClass(
                javax.swing.JScrollPane.class, this);
        int keepY = scroll == null ? 0 : scroll.getVerticalScrollBar().getValue();
        int keepX = scroll == null ? 0 : scroll.getHorizontalScrollBar().getValue();
        long now = System.currentTimeMillis();
        // 下載安裝後常連續重建好幾次（安裝中 → 載入完成 → 背景重掃）；前一次重建的版面還沒排好時，
        // 捲軸可能暫時被夾回最上面，這時不能把那個暫時的 0 當成使用者的位置，沿用上一次要還原的位置。
        if (keepY <= 0 && pendingScrollY > 0 && now - pendingScrollAt < SCROLL_RESTORE_WINDOW_MS) {
            keepY = pendingScrollY;
        }
        rebuildCatalog(catalog, onToggle);
        if (scroll != null && keepY > 0) {
            pendingScrollY = keepY;
            pendingScrollAt = now;
            CompactShellPanels.restoreVerticalScroll(scroll, keepX, keepY);
        }
    }

    /** 最近一次重建清單時要還原的垂直捲動位置與時間（見 {@link #setCatalog}）。 */
    private int pendingScrollY;
    private long pendingScrollAt;
    private static final long SCROLL_RESTORE_WINDOW_MS = 3000;

    private void rebuildCatalog(List<PluginCatalog.Row> catalog, BiConsumer<String, Boolean> onToggle) {
        this.onToggle = onToggle == null ? (id, enabled) -> { } : onToggle;
        switches.clear();
        versionLabels.clear();
        removeButtons.clear();
        relaunchButtons.clear();
        moreButtons.clear();
        updateButtons.clear();
        downloadButtons.clear();
        updateNoteLabels.clear();
        updateNoteToggles.clear();
        updateNoteBlocks.clear();
        pendingRowLabels.clear();
        statusTexts.clear();
        officialPluginIds.clear();
        backgroundIds.clear();
        catalogRowIds.clear();
        nameCells.clear();
        statusCells.clear();
        buttonCells.clear();
        checkCells.clear();
        nameLabels.clear();
        lastNameCol = lastStatusCol = lastButtonCol = -1;
        rowCategories.clear();
        rowKinds.clear();
        rowPanels.clear();
        rows.removeAll();
        hintSlot.removeAll();
        availableIds.clear();
        if (catalog == null || catalog.isEmpty()) {
            showEmpty();
            downloadBusy.clear();
            refreshInstallAll();
            return;
        }
        boolean anyInstalled = false;
        for (PluginCatalog.Row row : catalog) {
            if (row.kind == PluginCatalog.RowKind.ACTIVE) {
                anyInstalled = true;
            }
        }
        if (!anyInstalled) {
            JLabel hint = new CompactShellPanels.WrappingLabel(EMPTY_HINT).trackWidth();
            hint.setFont(mainFont);
            hint.setForeground(NightTheme.MUTED);
            hint.setName("pluginEmptyHint");
            hint.setAlignmentX(LEFT_ALIGNMENT);
            hintSlot.add(hint, BorderLayout.CENTER);
            hintSlot.setBorder(new javax.swing.border.EmptyBorder(0, 0, 6, 0));
        } else {
            hintSlot.setBorder(null);
        }
        setTableChrome(true);
        for (PluginCatalog.Row row : catalog) {
            catalogRowIds.add(row.id);
            if (row.kind == PluginCatalog.RowKind.OFFICIAL_AVAILABLE) {
                availableIds.add(row.id);
            }
            if (row.official) {
                officialPluginIds.add(row.id);
            }
            if (row.kind == PluginCatalog.RowKind.ACTIVE && row.loadedPlugin != null) {
                if (row.official || row.jarSize != null) {
                    externalVersions.put(row.id, row.version.isEmpty() ? "v?" : row.version);
                    if (row.jarSize != null) {
                        externalSizes.put(row.id, row.jarSize);
                    }
                }
            } else if (row.kind == PluginCatalog.RowKind.ACTIVE && row.official) {
                externalVersions.put(row.id, row.version);
                if (row.jarSize != null) {
                    externalSizes.put(row.id, row.jarSize);
                }
            } else {
                statusTexts.put(row.id, catalogVersionText(row));
            }
            JPanel built = buildCatalogRow(row);
            rowCategories.put(row.id, row.category);
            rowKinds.put(row.id, row.kind);
            rowPanels.put(row.id, built);
            rows.add(built);
        }
        rows.add(filterEmpty);
        // #1804 目前篩選的分類已經沒有外掛（例如遊戲外掛都移除了）：切回「全部」，不要停在看不到按鈕的空分類。
        if (categoryFilter != null && !rowCategories.containsValue(categoryFilter)) {
            categoryFilter = null;
        }
        refreshFilterButtons();
        applyCategoryFilter();
        refreshVersionLabels();
        // 已經不是「下載安裝」列的（裝好了）就不再算忙碌
        downloadBusy.keySet().retainAll(downloadButtons.keySet());
        refreshInstallAll();
        alignColumnSizes(true);
        rows.revalidate();
        rows.repaint();
    }

    private void buildFilterBar() {
        filterBar.setOpaque(false);
        filterBar.setName("pluginCategoryFilter");
        buildStateFilter();
        filterAllButton.setName("pluginFilter-all");
        styleFilterButton(filterAllButton);
        filterAllButton.addActionListener(e -> setCategoryFilter(null));
        filterBar.add(filterAllButton);
        for (PluginCategory category : PluginCategory.values()) {
            CandyButton button = new CandyButton(category.label(), CandyButton.Variant.SECONDARY,
                    CandyButton.Size.COMPACT);
            button.setName("pluginFilter-" + category.key());
            styleFilterButton(button);
            button.addActionListener(e -> setCategoryFilter(category));
            filterButtons.put(category, button);
            java.awt.Component gap = Box.createHorizontalStrut(4);
            filterStruts.put(category, gap);
            filterBar.add(gap);
            filterBar.add(button);
        }
        filterEmpty.setFont(mainFont);
        filterEmpty.setForeground(NightTheme.MUTED);
        filterEmpty.setAlignmentX(LEFT_ALIGNMENT);
        filterEmpty.setName("pluginFilterEmpty");
        filterEmpty.setVisible(false);
        filterBar.setVisible(false);
        refreshFilterButtons();
    }

    private void buildStateFilter() {
        for (PluginStateFilter f : PluginStateFilter.values()) {
            stateFilterCombo.addItem(f.label());
        }
        stateFilterCombo.setSelectedItem(stateFilter.label());
        stateFilterCombo.setFont(UiFonts.chinesePlain(12));
        stateFilterCombo.setName("pluginStateFilter");
        stateFilterCombo.setToolTipText("依狀態過濾外掛列表");
        stateFilterCombo.getAccessibleContext().setAccessibleName(STATE_FILTER_TITLE);
        stateFilterCombo.setPrototypeDisplayValue("未安裝");
        CandyComboBox.install(stateFilterCombo);
        Dimension size = new Dimension(104, 26);
        stateFilterCombo.setPreferredSize(size);
        stateFilterCombo.setMinimumSize(size);
        stateFilterCombo.setMaximumSize(size);
        stateFilterCombo.addActionListener(e -> {
            if (stateFilterSilent) {
                return;
            }
            PluginStateFilter next = PluginStateFilter.fromId(String.valueOf(stateFilterCombo.getSelectedItem()));
            if (next == stateFilter) {
                return;
            }
            stateFilter = next;
            applyCategoryFilter();
            onStateFilterChanged.run();
        });
        stateFilterLabel.setFont(UiFonts.chinesePlain(12));
        stateFilterLabel.setForeground(NightTheme.INK);
        stateFilterLabel.setBorder(new javax.swing.border.EmptyBorder(0, 0, 0, 6));
        filterBar.add(stateFilterLabel);
        filterBar.add(stateFilterCombo);
        filterBar.add(Box.createHorizontalStrut(12));
    }

    /** 目前的狀態過濾（預設「全部」）。 */
    public PluginStateFilter stateFilter() {
        return stateFilter;
    }

    /** 套用已存的選擇（啟動時；不觸發存檔回呼）。 */
    public void setStateFilter(PluginStateFilter filter) {
        PluginStateFilter next = filter == null ? PluginStateFilter.ALL : filter;
        stateFilter = next;
        stateFilterSilent = true;
        try {
            stateFilterCombo.setSelectedItem(next.label());
        } finally {
            stateFilterSilent = false;
        }
        applyCategoryFilter();
    }

    /** 使用者改選過濾後要做的事（App 用它把選擇存進設定檔）。 */
    public void setStateFilterChangedHandler(Runnable handler) {
        this.onStateFilterChanged = handler == null ? () -> { } : handler;
    }

    public javax.swing.JComboBox<String> stateFilterCombo() {
        return stateFilterCombo;
    }

    /** 測試用：目前顯示的空狀態文字（有列顯示時為空字串）。 */
    public String filterEmptyText() {
        return filterEmpty.isVisible() ? filterEmpty.getText() : "";
    }

    private static void styleFilterButton(CandyButton button) {
        button.setFont(UiFonts.chinesePlain(11));
        button.setFocusable(false);
    }

    /** 測試用：分類按鈕目前是否看得到（{@code null} 為「全部」，永遠看得到）。 */
    public boolean isFilterButtonVisible(PluginCategory category) {
        CandyButton button = filterButtonFor(category);
        return button != null && button.isVisible();
    }

    private void refreshFilterButtons() {
        filterAllButton.setSunken(categoryFilter == null);
        for (Map.Entry<PluginCategory, CandyButton> e : filterButtons.entrySet()) {
            e.getValue().setSunken(e.getKey() == categoryFilter);
        }
        filterBar.repaint();
    }

    /** #1728 依分類篩選已列出的外掛；{@code null} 為「全部」。只是收合列，各列的開關與按鈕狀態不變。 */
    public void setCategoryFilter(PluginCategory category) {
        this.categoryFilter = category;
        refreshFilterButtons();
        applyCategoryFilter();
    }

    /** 目前篩選的分類；{@code null} 為全部。 */
    public PluginCategory categoryFilter() {
        return categoryFilter;
    }

    /** 目前篩選下看得到的外掛 id（依列出順序）。 */
    public List<String> visibleCatalogIds() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, JComponent> e : rowPanels.entrySet()) {
            if (e.getValue().isVisible()) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public CandyButton filterButtonFor(PluginCategory category) {
        return category == null ? filterAllButton : filterButtons.get(category);
    }

    public PluginCategory categoryOf(String id) {
        return rowCategories.get(id);
    }

    private void applyCategoryFilter() {
        if (rowPanels.isEmpty()) {
            filterBar.setVisible(false);
            return;
        }
        filterBar.setVisible(true);
        boolean anyVisible = false;
        for (Map.Entry<String, JComponent> e : rowPanels.entrySet()) {
            String id = e.getKey();
            boolean show = (categoryFilter == null || rowCategories.get(id) == categoryFilter)
                    && stateFilter.matches(rowKinds.get(id), pluginUpdates.containsKey(id))
                    && !shownAsToolsCard(id);
            e.getValue().setVisible(show);
            anyVisible |= show;
        }
        // #1804 沒有任何外掛（已安裝＋可下載）的分類按鈕直接隱藏；「全部」永遠在。
        for (Map.Entry<PluginCategory, CandyButton> e : filterButtons.entrySet()) {
            boolean has = rowCategories.containsValue(e.getKey());
            e.getValue().setVisible(has);
            java.awt.Component gap = filterStruts.get(e.getKey());
            if (gap != null) {
                gap.setVisible(has);
            }
        }
        filterEmpty.setText(stateFilter == PluginStateFilter.ALL ? FILTER_EMPTY_TEXT : STATE_FILTER_EMPTY_TEXT);
        filterEmpty.setVisible(!anyVisible);
        if (unifiedToolsMode) {
            boolean anyRow = false;
            for (JComponent row : rowPanels.values()) {
                anyRow |= row.isVisible();
            }
            tableFrame.setVisible(anyRow || filterEmpty.isVisible());
        }
        rows.revalidate();
        rows.repaint();
        unifiedChangeListener.run();
    }

    private void refreshInstallAll() {
        installAllButton.setVisible(availableIds.size() >= 2);
        installAllButton.setEnabled(installAllEnabled());
    }

    /** 還有沒在下載的官方外掛才能按「全部安裝」（全部都在下載中就停用，防連點）。 */
    private boolean installAllEnabled() {
        if (updatesBusy) {
            return false;
        }
        for (String id : availableIds) {
            if (!downloadBusy.containsKey(id)) {
                return true;
            }
        }
        return availableIds.isEmpty();
    }

    /** 尚未安裝的官方外掛 id（外掛頁「全部安裝」用）。 */
    public List<String> availableIds() {
        return java.util.Collections.unmodifiableList(new ArrayList<>(availableIds));
    }

    public CandyButton installAllButton() {
        return installAllButton;
    }

    public void setInstallAllHandler(Runnable handler) {
        this.onInstallAll = handler == null ? () -> { } : handler;
    }

    /** 「檢查更新」：重掃本機資料夾並檢查線上外掛清單（#1512）。 */
    public void setCheckUpdateHandler(Runnable handler) {
        this.onCheckUpdate = handler == null ? () -> { } : handler;
        checkUpdateButton.setVisible(handler != null);
    }

    /** 某個外掛列的「更新」按鈕（#1512）。 */
    public void setUpdateHandler(Consumer<String> handler) {
        this.onUpdate = handler == null ? id -> { } : handler;
    }

    /** 「全部更新」按鈕（#1512）。 */
    public void setUpdateAllHandler(Runnable handler) {
        this.onUpdateAll = handler == null ? () -> { } : handler;
    }

    /**
     * 設定有新版的外掛（id → 新版版號，不含 v）。這些列會標「有新版 vX.Y.Z」並出現「更新」；
     * 2 個以上時上方出現「全部更新」。傳空就是全部清掉。
     */
    public void setPluginUpdates(Map<String, String> versions) {
        setPluginUpdates(versions, Map.of());
    }

    /**
     * #1602 同上，另外帶每個外掛自己的更新說明（id → 繁中條列，換行分隔）。有說明的列在下方多一段安靜的小字，
     * 只顯示「該外掛」這個新版的重點；沒有說明的列照舊。
     */
    public void setPluginUpdates(Map<String, String> versions, Map<String, String> notes) {
        pluginUpdateNotes.clear();
        if (notes != null) {
            notes.forEach((id, text) -> {
                if (text != null && !text.isBlank()) {
                    pluginUpdateNotes.put(id, text.strip());
                }
            });
        }
        pluginUpdates.clear();
        if (versions != null) {
            for (Map.Entry<String, String> e : versions.entrySet()) {
                String v = e.getValue() == null ? "" : e.getValue().trim();
                pluginUpdates.put(e.getKey(), v.isEmpty() || v.startsWith("v") ? v : "v" + v);
            }
        }
        refreshUpdateControls();
    }

    /** 這些外掛已下載更新：不再標新版。 */
    public void clearPluginUpdates(java.util.Collection<String> ids) {
        if (ids != null) {
            ids.forEach(pluginUpdates::remove);
            ids.forEach(pluginUpdateNotes::remove);
            ids.forEach(expandedUpdateNotes::remove);
        }
        refreshUpdateControls();
    }

    public java.util.Set<String> pluginUpdateIds() {
        return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(pluginUpdates.keySet()));
    }

    /** 檢查或更新進行中：暫時停用相關按鈕，避免連按。 */
    public void setUpdatesBusy(boolean busy) {
        this.updatesBusy = busy;
        refreshUpdateControls();
    }

    private void refreshUpdateControls() {
        updateAllButton.setVisible(pluginUpdates.size() >= 2);
        updateAllButton.setEnabled(!updatesBusy);
        installAllButton.setEnabled(installAllEnabled());
        checkUpdateButton.setEnabled(!updatesBusy);
        for (Map.Entry<String, CandyButton> e : updateButtons.entrySet()) {
            e.getValue().setVisible(pluginUpdates.containsKey(e.getKey()));
            e.getValue().setEnabled(!updatesBusy);
        }
        refreshUpdateNotes();
        refreshRowRelaunchButtons();
        refreshVersionLabels();
        if (stateFilter == PluginStateFilter.UPDATABLE || unifiedToolsMode) {
            applyCategoryFilter();
        }
        unifiedChangeListener.run();
    }

    private void refreshUpdateNotes() {
        expandedUpdateNotes.retainAll(pluginUpdates.keySet());
        expandedUpdateNotes.retainAll(pluginUpdateNotes.keySet());
        for (Map.Entry<String, JLabel> e : updateNoteLabels.entrySet()) {
            String id = e.getKey();
            String text = pluginUpdates.containsKey(id) ? pluginUpdateNotes.get(id) : null;
            JLabel label = e.getValue();
            UpdateNotesToggle toggle = updateNoteToggles.get(id);
            JPanel block = updateNoteBlocks.get(id);
            boolean expanded = text != null && expandedUpdateNotes.contains(id);
            if (text == null) {
                label.setText("");
                label.setVisible(false);
                if (toggle != null) {
                    toggle.setVisible(false);
                }
                if (block != null) {
                    block.setVisible(false);
                }
            } else {
                label.setText(updateNotesBodyHtml(text));
                label.setVisible(expanded);
                if (toggle != null) {
                    toggle.setNotes(pluginUpdates.get(id), expanded);
                    toggle.setVisible(true);
                }
                if (block != null) {
                    block.setVisible(true);
                }
            }
        }
        // 明確 invalidate：元件還沒掛上視窗（離線截圖）時 revalidate 不會讓 BoxLayout 丟掉快取的高度。
        for (JPanel block : updateNoteBlocks.values()) {
            block.invalidate();
            if (block.getParent() != null) {
                block.getParent().invalidate();
            }
        }
        invalidate();
        revalidate();
        repaint();
    }

    private void toggleUpdateNotes(String id) {
        if (!expandedUpdateNotes.remove(id)) {
            expandedUpdateNotes.add(id);
        }
        refreshUpdateNotes();
        Container parent = getParent();
        if (parent != null) {
            parent.revalidate();
            parent.repaint();
        }
    }

    /** 測試用：點這一列的「vX.Y.Z 更新內容」切換列。 */
    public void clickUpdateNotesToggle(String id) {
        UpdateNotesToggle toggle = updateNoteToggles.get(id);
        if (toggle != null && toggle.isVisible()) {
            toggleUpdateNotes(id);
        }
    }

    /** 測試用：這一列的更新說明切換列目前顯示的文字（沒顯示回空字串）。 */
    public String updateNotesToggleTextFor(String id) {
        UpdateNotesToggle toggle = updateNoteToggles.get(id);
        JPanel block = updateNoteBlocks.get(id);
        return toggle != null && toggle.isVisible() && block != null && block.isVisible() ? toggle.label() : "";
    }

    /** 測試用：這一列的更新說明條列目前是否展開顯示。 */
    public boolean updateNotesExpandedFor(String id) {
        JLabel label = updateNoteLabels.get(id);
        return label != null && label.isVisible();
    }

    /** 「vX.Y.Z 更新內容」加條列；條列前的 - 或 • 去掉改用統一的圓點縮排。 */
    static String updateNotesHtml(String version, String notes) {
        StringBuilder html = new StringBuilder("<html>");
        String v = version == null || version.isBlank() ? "新版" : version.trim();
        html.append(escapeHtml(v)).append(" 更新內容");
        for (String line : notes.split("\\R")) {
            String t = line.strip();
            if (t.isEmpty()) {
                continue;
            }
            if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("\u2022")) {
                t = t.substring(t.startsWith("\u2022") ? 1 : 2).strip();
            }
            html.append("<br>\u00b7 ").append(escapeHtml(t));
        }
        return html.append("</html>").toString();
    }

    /** 展開後的條列（不含標題，標題在切換列上）；條列前的 - 或 • 去掉改用統一的圓點縮排。 */
    static String updateNotesBodyHtml(String notes) {
        StringBuilder html = new StringBuilder("<html>");
        boolean first = true;
        for (String line : notes.split("\\R")) {
            String t = line.strip();
            if (t.isEmpty()) {
                continue;
            }
            if (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("\u2022")) {
                t = t.substring(t.startsWith("\u2022") ? 1 : 2).strip();
            }
            if (!first) {
                html.append("<br>");
            }
            html.append("\u00b7 ").append(escapeHtml(t));
            first = false;
        }
        return html.append("</html>").toString();
    }

    /**
     * 可點的「▸ vX.Y.Z 更新內容」切換列。三角形自己畫，不用字型符號（Windows 的中文字型不一定有 ▸ ▾，
     * 會變豆腐）。
     */
    private final class UpdateNotesToggle extends JComponent {
        private static final int TRIANGLE = 9;
        private static final int GAP = 5;
        private String version = "";
        private boolean expanded;
        private boolean hover;

        UpdateNotesToggle(String id) {
            setName("pluginUpdateNotesToggle-" + id);
            setFont(UiFonts.chinesePlain(12));
            setAlignmentX(LEFT_ALIGNMENT);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
            setFocusable(true);
            setToolTipText("點一下展開或收合這個新版的更新內容");
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        requestFocusInWindow();
                        toggleUpdateNotes(id);
                    }
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }
            });
            addKeyListener(new java.awt.event.KeyAdapter() {
                @Override
                public void keyPressed(java.awt.event.KeyEvent e) {
                    if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER
                            || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE) {
                        toggleUpdateNotes(id);
                    }
                }
            });
        }

        void setNotes(String version, boolean expanded) {
            this.version = version == null || version.isBlank() ? "新版" : version.trim();
            this.expanded = expanded;
            revalidate();
            repaint();
        }

        String label() {
            return version + " 更新內容";
        }

        private Color ink() {
            // 深黑主題用亮青、經典淺色主題用深藍，跟一般小字區隔，看得出可以點。
            return UiTheme.pick(UiTheme.BBS_CYAN, new Color(0, 0, 128));
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            try {
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                java.awt.Insets in = getInsets();
                FontMetrics fm = g2.getFontMetrics(getFont());
                int textY = in.top + 2 + fm.getAscent();
                int cy = in.top + 2 + (fm.getAscent() + fm.getDescent()) / 2;
                int x = in.left;
                g2.setColor(ink());
                java.awt.Polygon tri = new java.awt.Polygon();
                int t = TRIANGLE;
                if (expanded) {
                    tri.addPoint(x, cy - t / 3);
                    tri.addPoint(x + t, cy - t / 3);
                    tri.addPoint(x + t / 2, cy + t / 2);
                } else {
                    tri.addPoint(x + 1, cy - t / 2);
                    tri.addPoint(x + 1, cy + t / 2);
                    tri.addPoint(x + t, cy);
                }
                g2.fillPolygon(tri);
                int tx = x + TRIANGLE + GAP;
                g2.setFont(getFont());
                String text = label();
                g2.drawString(text, tx, textY);
                int tw = fm.stringWidth(text);
                // 平時加底線，滑過或取得焦點時再加淡底色，明確表示可以點。
                if (hover || isFocusOwner()) {
                    Color c = ink();
                    g2.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 40));
                    g2.fillRect(x - 2, in.top, TRIANGLE + GAP + tw + 6, getHeight() - in.top - in.bottom);
                    g2.setColor(ink());
                    g2.drawString(text, tx, textY);
                }
                g2.drawLine(tx, textY + 2, tx + tw - 1, textY + 2);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            java.awt.Insets in = getInsets();
            return new Dimension(in.left + TRIANGLE + GAP + fm.stringWidth(label()) + 6 + in.right,
                    in.top + fm.getHeight() + 4 + in.bottom);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private static String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 測試用：這個外掛列目前展開顯示的更新說明條列（收合或沒有說明回空字串）。 */
    public String updateNoteTextFor(String id) {
        JLabel label = updateNoteLabels.get(id);
        return label != null && label.isVisible() ? label.getText() : "";
    }

    public CandyButton updateButtonFor(String id) {
        return updateButtons.get(id);
    }

    public CandyButton updateAllButton() {
        return updateAllButton;
    }

    public void setInstallHandler(Consumer<String> handler) {
        this.onInstall = handler == null ? id -> { } : handler;
    }

    public void setSkipHandler(Consumer<String> handler) {
        this.onSkip = handler == null ? id -> { } : handler;
    }

    public void setDownloadHandler(Consumer<String> handler) {
        this.onDownload = handler == null ? id -> { } : handler;
    }

    /** 按下「下載安裝」：先在畫面上立刻停用並改成「下載中…」（防連點、馬上有回應），再交給處理器。 */
    private void beginDownload(String id) {
        if (downloadBusy.containsKey(id)) {
            return;
        }
        setDownloadBusy(id, DOWNLOADING_LABEL);
        onDownload.accept(id);
    }

    /**
     * #1658 這個外掛列的「下載安裝」忙碌狀態：{@code label} 非空時按鈕停用並顯示該文字（例如「下載中…」「安裝中…」），
     * 傳 null 或空字串則還原成「下載安裝」並可再按（下載失敗時用）。須在 EDT 呼叫。
     */
    public void setDownloadBusy(String id, String label) {
        if (label == null || label.isEmpty()) {
            downloadBusy.remove(id);
        } else {
            downloadBusy.put(id, label);
        }
        applyDownloadState(id);
        refreshInstallAll();
    }

    public boolean isDownloadBusy(String id) {
        return downloadBusy.containsKey(id);
    }

    /** 某個官方外掛列的「下載安裝」按鈕；不是下載列時為 null。 */
    public CandyButton downloadButtonFor(String id) {
        return downloadButtons.get(id);
    }

    /** 這個外掛是否為官方外掛（依目前顯示的清單）。 */
    public boolean isOfficialPlugin(String id) {
        return officialPluginIds.contains(id);
    }

    private void applyDownloadState(String id) {
        CandyButton button = downloadButtons.get(id);
        if (button == null) {
            return;
        }
        String busy = downloadBusy.get(id);
        button.setText(busy == null ? DOWNLOAD_LABEL : busy);
        button.setEnabled(busy == null);
    }

    public void setRelaunchHandler(Runnable handler) {
        this.onRelaunch = handler == null ? () -> { } : handler;
    }

    /** 頁尾提示旁是否顯示「立即重啟」（例如外掛更新已下載）。 */
    public void setNoteRelaunchVisible(boolean visible) {
        noteRelaunch.setVisible(visible);
        revalidate();
        repaint();
    }

    /** 下載／掃描狀態（安靜一行，在按鈕旁）。 */
    public void setCatalogStatus(String text) {
        String value = text == null ? "" : text.trim();
        catalogStatus.setText(value);
        catalogStatus.setVisible(!value.isEmpty());
        revalidate();
        repaint();
    }

    /** 同步開關狀態（不觸發回呼）。找不到 id 時不動作。 */
    public void setPluginEnabled(String id, boolean enabled) {
        CandyCheckBox toggle = switches.get(id);
        if (toggle != null && toggle.isSelected() != enabled) {
            toggle.setSelected(enabled); // ItemListener 會更新「已停用」標示
        }
    }

    /**
     * 已安裝 jar 外掛的版本標示，例如 {@code v1.0.0}；名稱旁會顯示「官方」或「自製」加版本。
     * 沒列在這裡且沒有固定狀態文字時不顯示版本列。
     */
    public void setExternalVersions(Map<String, String> versions) {
        externalVersions.clear();
        if (versions != null) {
            externalVersions.putAll(versions);
        }
        refreshVersionLabels();
    }

    /** jar 外掛大小（位元組），名稱旁顯示「官方 v1.0.0 · 69 KB」。讀不到的不寫大小。 */
    public void setExternalSizes(Map<String, Long> sizes) {
        externalSizes.clear();
        if (sizes != null) {
            externalSizes.putAll(sizes);
        }
        refreshVersionLabels();
    }

    /** 「移除」按鈕的處理：{@code (id, true)} 排定移除、{@code (id, false)} 取消。回傳是否成功。 */
    public void setRemoveHandler(java.util.function.BiPredicate<String, Boolean> handler) {
        this.onRemove = handler == null ? (id, remove) -> false : handler;
    }

    /** 啟動時同步「已排定移除」的外掛（不觸發回呼）。 */
    public void setPendingRemoval(java.util.Collection<String> ids) {
        pendingRemoval.clear();
        if (ids != null) {
            pendingRemoval.addAll(ids);
        }
        refreshVersionLabels();
    }

    public boolean isRemovalPending(String id) {
        return pendingRemoval.contains(id);
    }

    public CandyButton removeButtonFor(String id) {
        return removeButtons.get(id);
    }

    /**
     * 列上「重啟生效」：這一列已下載更新（{@link #pendingRestartRows}）或排定移除（{@link #pendingRemoval}）時顯示；
     * 同一列若還標著「更新」，先收起「更新」，避免兩顆並排擠在一起。上方總「立即重啟」（noteRelaunch）照舊保留。
     */
    private void refreshRowRelaunchButtons() {
        for (Map.Entry<String, CandyButton> e : relaunchButtons.entrySet()) {
            String id = e.getKey();
            boolean pending = pendingRemoval.contains(id) || pendingRestartRows.containsKey(id);
            e.getValue().setVisible(pending);
            CandyButton update = updateButtons.get(id);
            if (pending && update != null) {
                update.setVisible(false);
            } else if (!pending && update != null) {
                update.setVisible(pluginUpdates.containsKey(id));
            }
        }
    }

    /** 測試用：這一列的「重啟生效」按鈕（沒有這顆回 null）。 */
    public CandyButton rowRelaunchButtonFor(String id) {
        return relaunchButtons.get(id);
    }

    private void refreshVersionLabels() {
        for (Map.Entry<String, JLabel> e : versionLabels.entrySet()) {
            String text = versionText(e.getKey());
            setStatusText(e.getValue(), text);
            JComponent cell = statusCells.get(e.getKey());
            if (cell != null) {
                cell.setVisible(text != null && !text.isBlank());
            }
        }
        // #1804 停用的外掛名稱淡化（跟「重啟後移除」的狀態標籤分開）
        for (Map.Entry<String, JLabel> e : nameLabels.entrySet()) {
            e.getValue().setForeground(isDisabled(e.getKey()) ? CandyTheme.DISABLED : NightTheme.INK);
        }
        for (Map.Entry<String, CandyButton> e : removeButtons.entrySet()) {
            boolean external = externalVersions.containsKey(e.getKey());
            e.getValue().setVisible(external);
            e.getValue().setText(pendingRemoval.contains(e.getKey()) ? UNDO_REMOVE_LABEL : REMOVE_LABEL);
            CandyButton more = moreButtons.get(e.getKey());
            if (more != null) {
                // 「移除」直接放在操作欄，不再收進「更多」選單
                more.setVisible(false);
            }
        }
        refreshRowRelaunchButtons();
        if (unifiedToolsMode) {
            applyCategoryFilter();
        }
        lastNameCol = lastStatusCol = lastButtonCol = -1;
        alignColumnSizes(true);
        revalidate();
        repaint();
    }

    String versionText(String id) {
        String fixed = statusTexts.get(id);
        if (fixed != null) {
            if (pendingRemoval.contains(id)) {
                return fixed + " · " + REMOVE_PENDING;
            }
            return fixed;
        }
        String version = externalVersions.get(id);
        if (version == null) {
            // 內建（沒有 jar 版本）的外掛：取消勾選時仍要有「已停用」標示
            return isDisabled(id) ? STATUS_DISABLED : "";
        }
        Long size = externalSizes.get(id);
        String prefix = officialPluginIds.contains(id) ? "官方" : "自製";
        StringBuilder text = new StringBuilder(prefix).append(' ').append(version);
        // #1512 新版標示緊接在版本後面，視窗窄、後面被截斷時仍看得到
        String newer = pluginUpdates.get(id);
        if (newer != null) {
            text.append(" · 有新版 ").append(newer);
        }
        if (size != null && size >= 0) {
            text.append(" · ").append(FileSizes.format(size));
        }
        if (backgroundIds.contains(id)) {
            text.append(" · 背景執行");
        }
        text.append(" · ").append(stateTag(id));
        return text.toString();
    }

    /** #1750 每列統一的狀態：重啟後移除 ＞ 已下載，重啟後生效 ＞ 已安裝。 */
    String stateTag(String id) {
        if (pendingRemoval.contains(id)) {
            return REMOVE_PENDING;
        }
        if (isDisabled(id)) {
            return STATUS_DISABLED;
        }
        if (pendingRestartRows.containsKey(id)) {
            return STATUS_STAGED;
        }
        return STATUS_INSTALLED;
    }

    /** #1804 已安裝、但勾選框被取消（停用）。尚未安裝的列沒有勾選框，一律不算。 */
    boolean isDisabled(String id) {
        CandyCheckBox box = switches.get(id);
        return box != null && !box.isSelected();
    }

    private void toggleRemoval(String id) {
        boolean remove = !pendingRemoval.contains(id);
        if (!onRemove.test(id, remove)) {
            return;
        }
        if (remove) {
            pendingRemoval.add(id);
        } else {
            pendingRemoval.remove(id);
        }
        refreshVersionLabels();
    }

    /** 外掛載入時被略過的 jar（一行一顆）。空清單時隱藏。 */
    public void setLoadNotes(List<String> skipped) {
        if (skipped == null || skipped.isEmpty()) {
            setNote("");
            return;
        }
        setNote("已略過 " + skipped.size() + " 個外掛：" + String.join("；", skipped));
    }

    /** 安靜的一行提示（例如「已下載 2 個外掛更新，重新啟動後套用」）；空字串隱藏。 */
    public void setNote(String text) {
        baseNote = text == null ? "" : text.trim();
        showNote();
    }

    /**
     * #1606 已下載、重新啟動後才套用的外掛更新：每列標示（id → 文字），加下方一行累計提示（空字串＝沒有待套用）。
     * 這行提示獨立保存，不會被載入略過的提示蓋掉，也不會蓋掉它。
     */
    public void setPendingRestart(Map<String, String> rowTexts, String summary) {
        pendingRestartRows.clear();
        if (rowTexts != null) {
            rowTexts.forEach((id, text) -> {
                if (text != null && !text.isBlank()) {
                    pendingRestartRows.put(id, text.trim());
                }
            });
        }
        pendingNote = summary == null ? "" : summary.trim();
        showNote();
        refreshPendingRows();
        refreshVersionLabels();
        revalidate();
        repaint();
    }

    private void refreshPendingRows() {
        for (Map.Entry<String, JLabel> e : pendingRowLabels.entrySet()) {
            String text = pendingRestartRows.get(e.getKey());
            e.getValue().setText(text == null ? "" : text);
            e.getValue().setVisible(text != null);
        }
    }

    /** 測試用：這個外掛列目前顯示的「待重啟套用」標示（沒有回空字串）。 */
    public String pendingRestartTextFor(String id) {
        JLabel label = pendingRowLabels.get(id);
        return label != null && label.isVisible() ? label.getText() : "";
    }

    private void showNote() {
        String value = baseNote.isEmpty() ? pendingNote
                : pendingNote.isEmpty() ? baseNote : baseNote + " " + pendingNote;
        notes.setText(value.isEmpty() ? value : noteHtml(value));
        notes.setVisible(!value.isEmpty());
        revalidate();
        repaint();
    }

    /** 版號（v1.6.0）不要在數字中間斷行；其餘照一般折行。 */
    static String noteHtml(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<html>" + escaped.replaceAll("v\\d+(?:\\.\\d+)+", "<span style=\"white-space:nowrap\">$0</span>")
                + "</html>";
    }

    public String noteText() {
        return notes.isVisible() ? notes.getText() : "";
    }

    public String versionTextFor(String id) {
        JLabel label = versionLabels.get(id);
        if (label instanceof TruncatingLabel) {
            return ((TruncatingLabel) label).fullText();
        }
        return label == null ? "" : label.getText();
    }

    JComponent nameCellFor(String id) {
        return nameCells.get(id);
    }

    JComponent statusCellFor(String id) {
        return statusCells.get(id);
    }

    JComponent buttonCellFor(String id) {
        return buttonCells.get(id);
    }

    JLabel nameLabelFor(String id) {
        return nameLabels.get(id);
    }

    public JToggleButton switchFor(String id) {
        return switches.get(id);
    }

    public List<String> pluginIds() {
        if (!catalogRowIds.isEmpty()) {
            return List.copyOf(catalogRowIds);
        }
        return List.copyOf(switches.keySet());
    }

    public String catalogStatusText() {
        return catalogStatus.isVisible() ? catalogStatus.getText() : "";
    }

    /** 「立即重啟」按鈕（與「檢查更新」、狀態文字同一列）。 */
    public CandyButton noteRelaunchButton() {
        return noteRelaunch;
    }

    public CandyButton checkUpdateButton() {
        return checkUpdateButton;
    }

    private void showEmpty() {
        nameCells.clear();
        statusCells.clear();
        buttonCells.clear();
        checkCells.clear();
        nameLabels.clear();
        lastNameCol = lastStatusCol = lastButtonCol = -1;
        rowCategories.clear();
        rowKinds.clear();
        rowPanels.clear();
        rows.removeAll();
        hintSlot.removeAll();
        hintSlot.setBorder(null);
        setTableChrome(false);
        filterBar.setVisible(false);
        JLabel empty = new JLabel(EMPTY_NONE);
        empty.setFont(mainFont);
        empty.setForeground(NightTheme.MUTED);
        empty.setAlignmentX(LEFT_ALIGNMENT);
        rows.add(empty);
    }

    private JPanel buildRow(SysHelperPlugin plugin) {
        String id = plugin.id();
        String name = plugin.displayName();
        String description = plugin.tooltip();

        // #1368 一般勾選框，點名稱也能切換；旁邊灰色小字是版本與大小。
        // 背景外掛（沒有分頁，例如網頁操作）沒有可隱藏的分頁，只列名稱，縮排與有勾選框的列對齊。
        boolean background = !com.example.plugin.PluginManager.hasTab(plugin);
        CandyCheckBox toggle = null;
        if (background) {
            backgroundIds.add(id);
        } else {
            CandyCheckBox box = new CandyCheckBox("", true);
            box.setFont(boldFont);
            box.setOpaque(false);
            box.getAccessibleContext().setAccessibleName("啟用外掛 " + name);
            box.setToolTipText((description == null || description.isBlank() ? name : description)
                    + "（" + TOGGLE_TIP + "）");
            box.addActionListener(e -> {
                onToggle.accept(id, box.isSelected());
            });
            // #1804 勾選狀態一變（使用者或程式同步）就更新「已停用」標示與名稱的淡化
            box.addItemListener(e -> refreshVersionLabels());
            switches.put(id, box);
            toggle = box;
        }
        JComponent nameCell = buildNameCell(id, name, description, toggle);

        CandyButton remove = new CandyButton(REMOVE_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        remove.setFont(UiFonts.chinesePlain(11));
        remove.setFocusable(false);
        remove.setName("pluginRemove-" + id);
        remove.setToolTipText(REMOVE_TIP);
        remove.addActionListener(e -> toggleRemoval(id));
        remove.setVisible(externalVersions.containsKey(id));
        removeButtons.put(id, remove);
        moreButton(id, name);
        JPanel buttonCell = buildButtonCell(id, updateButton(id), relaunchButton(id), remove);

        return finishRow(id, nameCell, versionText(id), buttonCell, description);
    }

    private JPanel buildCatalogRow(PluginCatalog.Row row) {
        SysHelperPlugin plugin = row.loadedPlugin;
        if (plugin != null && row.kind == PluginCatalog.RowKind.ACTIVE) {
            return buildRow(plugin);
        }
        String id = row.id;
        String name = row.name.isEmpty() ? id : row.name;
        String description = row.description;

        JComponent nameCell = buildNameCell(id, name, description, null);
        JPanel buttonCell;
        if (row.kind == PluginCatalog.RowKind.OFFICIAL_REMOVED
                || row.kind == PluginCatalog.RowKind.OFFICIAL_AVAILABLE) {
            CandyButton download = actionButton(DOWNLOAD_LABEL, () -> beginDownload(id));
            download.setName("pluginDownload-" + id);
            download.setToolTipText(DOWNLOAD_TIP);
            downloadButtons.put(id, download);
            applyDownloadState(id);
            buttonCell = buildButtonCell(id, download);
        } else if (row.kind == PluginCatalog.RowKind.DISCOVERED_NEW
                || row.kind == PluginCatalog.RowKind.DISCOVERED_SKIPPED) {
            CandyButton install = actionButton(INSTALL_LABEL, () -> onInstall.accept(id));
            install.setToolTipText(INSTALL_TIP);
            buttonCell = buildButtonCell(id, install, actionButton(SKIP_LABEL, () -> onSkip.accept(id)));
        } else if (row.kind == PluginCatalog.RowKind.ACTIVE && plugin == null && row.jarSize != null) {
            CandyButton remove = new CandyButton(REMOVE_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
            remove.setFont(UiFonts.chinesePlain(11));
            remove.setFocusable(false);
            remove.setName("pluginRemove-" + id);
            remove.setToolTipText(REMOVE_TIP);
            remove.addActionListener(e -> toggleRemoval(id));
            removeButtons.put(id, remove);
            externalVersions.put(id, row.version);
            externalSizes.put(id, row.jarSize);
            moreButton(id, name);
            buttonCell = buildButtonCell(id, updateButton(id), relaunchButton(id), remove);
        } else {
            buttonCell = buildButtonCell(id);
        }
        return finishRow(id, nameCell, catalogVersionText(row), buttonCell, description);
    }

    private JComponent buildNameCell(String id, String name, String description, CandyCheckBox toggle) {
        JPanel cell = new JPanel(new BorderLayout());
        cell.setOpaque(false);
        cell.setName("pluginName-" + id);
        // #1804 第 1 欄「啟用」：勾選框置中；沒有勾選框的列（尚未安裝等）留空格，欄線照樣畫。
        JPanel slot = new JPanel(new java.awt.GridBagLayout());
        slot.setOpaque(false);
        slot.setName("pluginCheckSlot-" + id);
        slot.setBorder(new javax.swing.border.MatteBorder(0, 0, 0, 1, NightTheme.EDGE));
        if (toggle != null) {
            java.awt.GridBagConstraints gc = new java.awt.GridBagConstraints();
            gc.anchor = java.awt.GridBagConstraints.NORTH;
            gc.insets = new java.awt.Insets(3, 0, 0, 0);
            gc.weightx = 1;
            slot.add(toggle, gc);
        }
        checkCells.put(id, slot);
        TruncatingLabel title = new TruncatingLabel(name, boldFont);
        title.setName("pluginNameLabel-" + id);
        String tip = description == null || description.isBlank() ? name : name;
        title.setToolTipText(tip);
        cell.add(title, BorderLayout.CENTER);
        nameCells.put(id, cell);
        nameLabels.put(id, title);
        return cell;
    }

    /** #1512 「更新」按鈕：只有檢查後確認有新版的外掛才看得到。 */
    private CandyButton updateButton(String id) {
        CandyButton button = new CandyButton(UPDATE_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        button.setFont(UiFonts.chinesePlain(11));
        button.setFocusable(false);
        button.setName("pluginUpdate-" + id);
        button.setToolTipText("下載這個外掛的新版，重新啟動後套用");
        button.setVisible(pluginUpdates.containsKey(id));
        button.setEnabled(!updatesBusy);
        button.addActionListener(e -> onUpdate.accept(id));
        updateButtons.put(id, button);
        return button;
    }

    private JPanel buildButtonCell(String id, CandyButton... buttons) {
        // #1804 第 3 欄「操作」：按鈕置中，左側欄線。
        JPanel cell = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.CENTER, 4, 3));
        cell.setOpaque(false);
        cell.setBorder(new javax.swing.border.MatteBorder(0, 1, 0, 0, NightTheme.EDGE));
        cell.setName("pluginActions-" + id);
        for (CandyButton button : buttons) {
            if (button != null) {
                cell.add(button);
            }
        }
        buttonCells.put(id, cell);
        return cell;
    }

    private JPanel finishRow(String id, JComponent nameCell, String status, JPanel buttonCell, String description) {
        Font statusFont = mainFont.deriveFont(Math.max(10f, mainFont.getSize2D() - 1f));
        TruncatingLabel versionLabel = new TruncatingLabel(status == null ? "" : status, statusFont);
        versionLabel.setForeground(NightTheme.MUTED);
        versionLabel.setName("pluginStatus-" + id);
        versionLabels.put(id, versionLabel);
        JPanel statusCell = new JPanel(new BorderLayout());
        statusCell.setOpaque(false);
        statusCell.setName("pluginStatusCell-" + id);
        statusCell.add(versionLabel, BorderLayout.CENTER);
        statusCells.put(id, statusCell);

        // #1706 版本／大小在名稱下方的小字行；#1804 都放在中間的「外掛」欄。
        statusCell.setAlignmentX(LEFT_ALIGNMENT);
        statusCell.setVisible(status != null && !status.isBlank());
        nameCell.setAlignmentX(LEFT_ALIGNMENT);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setName("pluginTextCell-" + id);
        text.setBorder(new javax.swing.border.EmptyBorder(3, COL_PAD, 4, COL_PAD));
        text.add(nameCell);
        text.add(statusCell);
        if (description != null && !description.isBlank()) {
            JLabel hint = new CompactShellPanels.WrappingLabel(description).trackWidth();
            hint.setFont(UiFonts.chinesePlain(12));
            hint.setForeground(NightTheme.MUTED);
            hint.setAlignmentX(LEFT_ALIGNMENT);
            text.add(hint);
        }
        // #1602 有新版時，在這一列下方顯示該外掛自己的更新說明（平常隱藏）；預設只顯示可點的切換列，點了才展開條列。
        JPanel noteBlock = new JPanel();
        noteBlock.setOpaque(false);
        noteBlock.setLayout(new BoxLayout(noteBlock, BoxLayout.Y_AXIS));
        noteBlock.setAlignmentX(LEFT_ALIGNMENT);
        noteBlock.setName("pluginUpdateNotesBlock-" + id);
        UpdateNotesToggle toggle = new UpdateNotesToggle(id);
        toggle.setBorder(new javax.swing.border.EmptyBorder(3, 0, 1, 0));
        toggle.setVisible(false);
        updateNoteToggles.put(id, toggle);
        noteBlock.add(toggle);
        JLabel updateNote = new CompactShellPanels.WrappingLabel("").trackWidth();
        updateNote.setName("pluginUpdateNote-" + id);
        updateNote.setFont(UiFonts.chinesePlain(12));
        updateNote.setForeground(NightTheme.MUTED);
        updateNote.setAlignmentX(LEFT_ALIGNMENT);
        updateNote.setBorder(new javax.swing.border.EmptyBorder(1, TRIANGLE_INDENT, 2, 0));
        updateNote.setVisible(false);
        updateNoteLabels.put(id, updateNote);
        noteBlock.add(updateNote);
        noteBlock.setVisible(false);
        updateNoteBlocks.put(id, noteBlock);
        text.add(noteBlock);
        String pendingNotes = pluginUpdates.containsKey(id) ? pluginUpdateNotes.get(id) : null;
        if (pendingNotes != null) {
            boolean expanded = expandedUpdateNotes.contains(id);
            toggle.setNotes(pluginUpdates.get(id), expanded);
            toggle.setVisible(true);
            updateNote.setText(updateNotesBodyHtml(pendingNotes));
            updateNote.setVisible(expanded);
            noteBlock.setVisible(true);
        }
        // #1606 已下載、重啟後才套用的外掛：這一列下方標「v1.5.0 → v1.6.0，重啟後套用」（安靜小字，平常隱藏）。
        JLabel pendingRow = new JLabel("");
        pendingRow.setName("pluginPendingRestart-" + id);
        pendingRow.setFont(UiFonts.chinesePlain(12));
        pendingRow.setForeground(NightTheme.MUTED);
        pendingRow.setAlignmentX(LEFT_ALIGNMENT);
        pendingRowLabels.put(id, pendingRow);
        String pendingText = pendingRestartRows.get(id);
        pendingRow.setText(pendingText == null ? "" : pendingText);
        pendingRow.setVisible(pendingText != null);
        text.add(pendingRow);

        TableRow row = new TableRow();
        row.setName("pluginRow-" + id);
        row.setAlignmentX(LEFT_ALIGNMENT);
        // 外掛管理不再有「啟用」欄：勾選框只保留在記憶體（舊的 setPluginEnabled／switchFor 仍可用），不放進版面。
        row.add(text, BorderLayout.CENTER);
        row.add(buttonCell, BorderLayout.EAST);
        return row;
    }

    /** #1804 表格的一列：白底、底線；三欄（啟用｜外掛｜操作）的欄線由各欄自己的邊線畫，貫穿整列高度。 */
    private static final class TableRow extends JPanel {
        TableRow() {
            super(new BorderLayout());
            setOpaque(true);
            setBackground(NightTheme.FIELD);
            setBorder(new javax.swing.border.MatteBorder(0, 0, 1, 0, CandyTheme.GRID));
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    /** #1804 表格外框＋表頭（啟用｜外掛｜操作）。外框在有列表時才畫。 */
    private void buildTableFrame() {
        tableFrame.setOpaque(false);
        tableFrame.setName("pluginTable");
        Font headFont = UiFonts.chineseBold(12);
        for (JLabel label : new JLabel[] {headerEnable, headerPlugin, headerActions}) {
            label.setFont(headFont);
            label.setForeground(NightTheme.INK);
            label.setOpaque(false);
        }
        headerPlugin.setName("pluginHeader-plugin");
        headerActions.setName("pluginHeader-actions");
        headerEnable.setBorder(new javax.swing.border.CompoundBorder(
                new javax.swing.border.MatteBorder(0, 0, 0, 1, NightTheme.EDGE),
                new javax.swing.border.EmptyBorder(3, 0, 3, 0)));
        headerPlugin.setBorder(new javax.swing.border.EmptyBorder(3, COL_PAD, 3, COL_PAD));
        headerActions.setBorder(new javax.swing.border.CompoundBorder(
                new javax.swing.border.MatteBorder(0, 1, 0, 0, NightTheme.EDGE),
                new javax.swing.border.EmptyBorder(3, 0, 3, 0)));
        tableHeader.setName("pluginTableHeader");
        tableHeader.setOpaque(true);
        tableHeader.setBackground(UiTheme.pick(UiTheme.BBS_BLUE, NightTheme.HEADER));
        if (UiTheme.bbs()) {
            for (JLabel h : new JLabel[] {headerEnable, headerPlugin, headerActions}) {
                h.setForeground(UiTheme.BBS_BRIGHT_YELLOW);
            }
        }
        tableHeader.setBorder(new javax.swing.border.MatteBorder(0, 0, 1, 0, NightTheme.EDGE));
        tableHeader.add(headerPlugin, BorderLayout.CENTER);
        tableHeader.add(headerActions, BorderLayout.EAST);
        tableFrame.add(tableHeader, BorderLayout.NORTH);
        tableFrame.add(rows, BorderLayout.CENTER);
        setTableChrome(false);
    }

    private void setTableChrome(boolean on) {
        tableHeader.setVisible(on);
        rows.setOpaque(on);
        tableFrame.setOpaque(on);
        tableFrame.setBackground(NightTheme.FIELD);
        tableFrame.setBorder(on ? ClassicBevel.sunkenBorder(0) : null);
    }

    JComponent checkCellFor(String id) {
        return checkCells.get(id);
    }

    JComponent tableHeaderCell(String which) {
        switch (which) {
            case "enable":
                return headerEnable;
            case "plugin":
                return headerPlugin;
            default:
                return headerActions;
        }
    }

    JComponent tableHeaderPanel() {
        return tableHeader;
    }

    private int checkboxSlotWidth() {
        CandyCheckBox probe = new CandyCheckBox("", true);
        probe.setFont(boldFont);
        return Math.max(22, probe.getPreferredSize().width);
    }

    private void setStatusText(JLabel label, String text) {
        if (label instanceof TruncatingLabel) {
            ((TruncatingLabel) label).setFullText(text == null ? "" : text);
        } else {
            label.setText(text);
        }
    }

    /**
     * #1804 三欄寬度：左欄「啟用」與右欄「操作」固定寬（表頭與每一列同寬，欄線才會連成直線），
     * 中間「外掛」欄吃掉剩下的寬度。名稱／狀態過長由各自的 {@link TruncatingLabel} 截斷，不會把欄線擠歪。
     */
    private boolean alignColumnSizes(boolean revalidateIfChanged) {
        if (nameCells.isEmpty()) {
            return false;
        }
        for (JComponent cell : checkCells.values()) {
            clearForcedSize(cell);
        }
        for (JComponent cell : buttonCells.values()) {
            clearForcedSize(cell);
            for (CandyButton button : visibleButtons(cell)) {
                clearForcedSize(button);
            }
        }
        clearForcedSize(headerActions);

        int singleWidth = 0;
        java.util.List<CandyButton> singles = new ArrayList<>();
        for (JComponent cell : buttonCells.values()) {
            java.util.List<CandyButton> visible = visibleButtons(cell);
            if (visible.size() == 1) {
                CandyButton button = visible.get(0);
                singleWidth = Math.max(singleWidth, button.getPreferredSize().width);
                singles.add(button);
            }
        }
        for (CandyButton button : singles) {
            Dimension current = button.getPreferredSize();
            Dimension fixed = new Dimension(singleWidth, current.height);
            button.setPreferredSize(fixed);
            button.setMinimumSize(fixed);
            button.setMaximumSize(fixed);
        }

        int buttonW = headerActions.getPreferredSize().width;
        for (JComponent cell : buttonCells.values()) {
            buttonW = Math.max(buttonW, cell.getPreferredSize().width);
        }
        int checkW = 0;
        applyForcedWidths(checkW, buttonW);
        if (checkW == lastNameCol && buttonW == lastButtonCol) {
            return false;
        }
        lastNameCol = checkW;
        lastStatusCol = 0;
        lastButtonCol = buttonW;
        if (revalidateIfChanged) {
            revalidate();
            repaint();
        }
        return true;
    }

    private void applyForcedWidths(int checkW, int buttonW) {
        for (String id : nameCells.keySet()) {
            JComponent check = checkCells.get(id);
            if (check != null) {
                forceWidth(check, checkW);
                // 勾選欄固定寬度，高度跟著整列（BorderLayout 的 WEST 會撐滿列高）
            }
            forceWidth(buttonCells.get(id), buttonW);
        }
        forceWidth(headerEnable, checkW);
        forceWidth(headerActions, buttonW);
    }

    private static void clearForcedSize(javax.swing.JComponent c) {
        c.setPreferredSize(null);
        c.setMinimumSize(null);
        c.setMaximumSize(null);
    }

    private static void forceWidth(javax.swing.JComponent c, int width) {
        int height = Math.max(c.getPreferredSize().height, 16);
        Dimension d = new Dimension(Math.max(0, width), height);
        c.setPreferredSize(d);
        c.setMinimumSize(d);
        c.setMaximumSize(new Dimension(Math.max(0, width), Integer.MAX_VALUE));
    }

    private static java.util.List<CandyButton> visibleButtons(JComponent cell) {
        java.util.List<CandyButton> out = new ArrayList<>();
        for (java.awt.Component child : cell.getComponents()) {
            if (child instanceof CandyButton && child.isVisible()) {
                out.add((CandyButton) child);
            }
        }
        return out;
    }

    /**
     * #1750 列上的「⋯」：點開小選單放「移除」或「復原」。真正的動作仍由 {@link #removeButtonFor} 那顆按鈕執行
     * （不放進版面，只當動作與狀態的來源），選單項目文字跟它同步。
     */
    private CandyButton moreButton(String id, String name) {
        CandyButton more = new CandyButton(MORE_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        more.setFont(UiFonts.chinesePlain(11));
        more.setFocusable(false);
        more.setName("pluginMore-" + id);
        more.setToolTipText(MORE_TIP);
        more.getAccessibleContext().setAccessibleName(MORE_TIP + " " + name);
        more.setVisible(externalVersions.containsKey(id));
        more.addActionListener(e -> {
            if (java.awt.GraphicsEnvironment.isHeadless() || !more.isShowing()) {
                return;
            }
            moreMenuFor(id).show(more, 0, more.getHeight());
        });
        moreButtons.put(id, more);
        return more;
    }

    /** 這一列「⋯」選單的內容（測試也用它驗證文字）。 */
    javax.swing.JPopupMenu moreMenuFor(String id) {
        javax.swing.JPopupMenu menu = PluginMenuStyle.popup();
        boolean pending = pendingRemoval.contains(id);
        javax.swing.JMenuItem item = PluginMenuStyle.item(pending ? UNDO_REMOVE_LABEL : REMOVE_LABEL);
        item.setFont(UiFonts.chinesePlain(12));
        item.setName("pluginMoreRemove-" + id);
        item.setToolTipText(pending ? "取消排定的移除" : REMOVE_TIP);
        item.addActionListener(e -> {
            CandyButton remove = removeButtons.get(id);
            if (remove != null) {
                remove.doClick();
            } else {
                toggleRemoval(id);
            }
        });
        menu.add(item);
        return menu;
    }

    public CandyButton moreButtonFor(String id) {
        return moreButtons.get(id);
    }

    private CandyButton relaunchButton(String id) {
        CandyButton relaunch = new CandyButton(ROW_RELAUNCH_LABEL, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        relaunch.setFont(UiFonts.chinesePlain(11));
        relaunch.setFocusable(false);
        relaunch.setName("pluginRelaunch-" + id);
        relaunch.setToolTipText(ROW_RELAUNCH_TIP);
        relaunch.setVisible(pendingRemoval.contains(id) || pendingRestartRows.containsKey(id));
        relaunch.addActionListener(e -> onRelaunch.run());
        relaunchButtons.put(id, relaunch);
        return relaunch;
    }

    private String catalogVersionText(PluginCatalog.Row row) {
        if (row.kind == PluginCatalog.RowKind.OFFICIAL_AVAILABLE) {
            StringBuilder text = new StringBuilder("官方 · ").append(STATUS_AVAILABLE);
            if (!row.version.isEmpty()) {
                text.append(" · ").append(row.version);
            }
            return text.toString();
        }
        if (row.kind == PluginCatalog.RowKind.OFFICIAL_REMOVED) {
            StringBuilder text = new StringBuilder("官方 · ").append(STATUS_REMOVED);
            if (!row.version.isEmpty()) {
                text.append(" · ").append(row.version);
            }
            return text.toString();
        }
        if (row.kind == PluginCatalog.RowKind.DISCOVERED_NEW) {
            return STATUS_DISCOVERED;
        }
        if (row.kind == PluginCatalog.RowKind.DISCOVERED_SKIPPED) {
            return STATUS_DISCOVERED + " · 已略過";
        }
        String prefix = row.official ? "官方" : "自製";
        StringBuilder text = new StringBuilder(prefix).append(' ').append(row.version);
        if (row.jarSize != null) {
            text.append(" · ").append(FileSizes.format(row.jarSize));
        }
        return text.toString();
    }

    private CandyButton actionButton(String label, Runnable action) {
        CandyButton button = new CandyButton(label, CandyButton.Variant.SECONDARY, CandyButton.Size.COMPACT);
        button.setFont(UiFonts.chinesePlain(11));
        button.setFocusable(false);
        button.addActionListener(e -> action.run());
        return button;
    }

    /** 單行名稱／狀態：寬度不夠時截斷並加「…」，滑鼠提示仍是全文。 */
    static final class TruncatingLabel extends JLabel {
        private String fullText = "";

        TruncatingLabel(String text, Font font) {
            setFullText(text);
            if (font != null) {
                setFont(font);
            }
        }

        String fullText() {
            return fullText;
        }

        void setFullText(String text) {
            fullText = text == null ? "" : text;
            super.setText(fullText);
            setToolTipText(fullText.isEmpty() ? null : fullText);
            applyEllipsis(getWidth());
        }

        @Override
        public Dimension getPreferredSize() {
            Font font = getFont();
            FontMetrics metrics = font == null ? getFontMetrics(getFont()) : getFontMetrics(font);
            int width = metrics.stringWidth(fullText);
            int height = Math.max(16, metrics.getHeight() + 4);
            return new Dimension(width, height);
        }

        @Override
        public Dimension getMinimumSize() {
            FontMetrics metrics = getFontMetrics(getFont());
            return new Dimension(metrics.stringWidth("…"), Math.max(16, metrics.getHeight() + 4));
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension preferred = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, preferred.height);
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            applyEllipsis(w);
        }

        private void applyEllipsis(int width) {
            if (width <= 0 || fullText.isEmpty()) {
                if (!fullText.equals(getText())) {
                    super.setText(fullText);
                }
                return;
            }
            FontMetrics metrics = getFontMetrics(getFont());
            if (metrics.stringWidth(fullText) <= width) {
                if (!fullText.equals(getText())) {
                    super.setText(fullText);
                }
                return;
            }
            String ellipsis = "…";
            String shown = ellipsis;
            for (int i = fullText.length(); i >= 1; i--) {
                String candidate = fullText.substring(0, i) + ellipsis;
                if (metrics.stringWidth(candidate) <= width) {
                    shown = candidate;
                    break;
                }
            }
            if (!shown.equals(getText())) {
                super.setText(shown);
            }
        }
    }

}
