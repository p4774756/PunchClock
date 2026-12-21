package com.example.ui.hud;

import com.example.PluginNavBinder;
import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.plugin.host.PluginIds;
import com.example.service.SchedulerService;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.CompactShellPanels;
import com.example.ui.UiFonts;
import com.example.ui.WindowChrome;

import javax.imageio.ImageIO;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 小方塊外框：底部分頁圖示、首頁角色與實用泡泡（#274）。
 */
public final class AnimeShell extends JPanel {

    private static final Color NAV_INK = com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_TEXT, new Color(32, 32, 32));
    /** #1809 作用中分頁：BBS 深黑為深藍底亮黃字。 */
    private static final Color NAV_ACTIVE_INK = com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_BRIGHT_YELLOW, new Color(32, 32, 32));
    private static final Color NAV_HOVER = com.example.ui.UiTheme.pick(new Color(0x1A, 0x22, 0x30), new Color(208, 208, 208));
    private static final Color NAV_INK_MUTED = com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_MUTED, new Color(64, 64, 64));
    private static final String[] NAV = {"首頁", "定時", "好友傳檔", "日誌", "設定"};
    private static final String[] NAV_TIPS = {
            "首頁：狀態與今日概況",
            "定時工作與執行紀錄",
            "好友、聊天與傳檔",
            "系統日誌",
            "外觀、外掛、連線與版本"
    };
    /** 分頁：首頁、排程0、好友2、日誌3、設定1 */
    private static final int[] NAV_TO_TAB = {-1, 0, 2, 3, 1};
    private static final int SCHEDULE_NAV_ID = 1;
    private static final int PEER_NAV_ID = 2;
    public static final int CHARACTER_HIT = 20;
    /** 沒下載插圖時的首頁底色。 */
    static final Color EMPTY_HOME_BACKGROUND = new Color(112, 116, 124);

    private final JTabbedPane tabs;
    private final SchedulerService scheduler;
    private final HomeBoard board = new HomeBoard();
    private final Timer timer;
    private volatile boolean reducedMotion;
    private final Map<String, TaskStatus> seenTasks = new HashMap<>();
    private HomeActions homeActions;
    private boolean holdingHome = true;
    private boolean useRoom = true;
    private int hot = -1;
    private String eventFlash = "";
    private long eventUntil;
    private java.awt.Rectangle figureBox = new java.awt.Rectangle();
    private long paintedSecond = -1;
    private String paintedHomeKey;
    private int friendNavUnread;
    private List<ExtraNavItem> extraNav = List.of();
    /** #1281 外掛不再逐顆擠在底部列，統一收進「工具」頁籤。 */
    private static final int TOOLS_BAR_H = 26;
    private static final int TOOLS_BACK = -5;
    private final ToolsLauncherPanel toolsPanel = new ToolsLauncherPanel();
    /** 「工具」頁的兩個子分頁：「我的工具」與「外掛管理」。 */
    private final ToolsHubPanel toolsHub = new ToolsHubPanel(toolsPanel);
    private Runnable managePluginsHandler;
    private javax.swing.JComponent toolsHolder;
    private int toolsTabIndex = -1;
    private boolean checkInUiVisible = true;
    /** 使用者在「設定 → 外掛」關閉的外掛 id；只影響底部分頁列入口，分頁本身仍在 {@link #tabs} 裡。 */
    private Set<String> hiddenPluginIds = Set.of();
    /** #1676 使用者在「工具」頁卡片按小釘選鈕的外掛 id（#1785）；預設空，釘選的才多一個底部列入口，所有外掛一律列在「工具」頁。 */
    private Set<String> pinnedPluginIds = Set.of();
    private final JButton swapIllustrationButton;
    private Runnable swapIllustrationHandler;
    private final HomeAlbumSlideshow homeAlbum;

    public AnimeShell(SchedulerService scheduler, JTabbedPane tabs) {
        super(null);
        this.scheduler = scheduler;
        this.tabs = tabs;
        setOpaque(true);
        Boolean cachedMotion = REDUCED_MOTION_CACHE.get();
        reducedMotion = Boolean.TRUE.equals(cachedMotion);
        board.setReducedMotion(reducedMotion);
        tabs.setVisible(false);
        add(tabs);
        swapIllustrationButton = new CandyButton("換圖", CandyButton.Variant.SECONDARY, CandyButton.Size.SMALL);
        swapIllustrationButton.setFont(UiFonts.chinesePlain(12));
        swapIllustrationButton.setToolTipText("輪換首頁插畫");
        swapIllustrationButton.addActionListener(e -> {
            if (swapIllustrationHandler != null) {
                swapIllustrationHandler.run();
            }
        });
        add(swapIllustrationButton);
        homeAlbum = new HomeAlbumSlideshow(
                this::onHomeIllustrationsChanged,
                () -> 40,
                reducedMotion);
        if (cachedMotion == null) {
            // 尚未查到 macOS「減少動態效果」設定：背景查詢，查到前先當作沒開啟，不擋住 EDT 啟動。
            queryReducedMotionAsync(value -> SwingUtilities.invokeLater(() -> applyReducedMotion(value)));
        }
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int id = hit(e.getX(), e.getY());
                if (hot != id) {
                    int previous = hot;
                    hot = id;
                    setCursor(id >= 0 || id == TOOLS_BACK ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
                    repaintHot(previous, id);
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (hot < 0) {
                    return;
                }
                int previous = hot;
                hot = -1;
                setCursor(Cursor.getDefaultCursor());
                repaintHot(previous, -1);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                activate(hit(e.getX(), e.getY()));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        setToolTipText(navTooltip(0));
        timer = new Timer(40, e -> {
            noticeStatus();
            long second = System.currentTimeMillis() / 1000L;
            if (holdingHome) {
                if (second != paintedSecond) {
                    paintedSecond = second;
                    String key = homeActions == null ? "" : homeActions.paintKey();
                    if (!key.equals(paintedHomeKey)) {
                        paintedHomeKey = key;
                        refreshBubble();
                        repaint(contentBounds());
                    }
                }
                if (board.animating()) {
                    repaint(board.bubbleArea());
                }
                if (homeAlbum.tickCrossfade()) {
                    // repaint 已由回呼觸發
                }
            }
        });
    }

    private void repaintHot(int previous, int next) {
        repaint(hotArea(previous));
        repaint(hotArea(next));
    }

    private java.awt.Rectangle hotArea(int id) {
        if (id == TOOLS_BACK) {
            return toolsBackBounds();
        }
        if (id >= 0 && id < navIdCount() && navIdVisible(id)) {
            int slot = navSlotForId(id);
            if (slot >= 0) {
                return tabHitBox(slot);
            }
        }
        if (id == CHARACTER_HIT || id == HomeBoard.BUBBLE) {
            java.awt.Rectangle box = board.hotArea(id);
            if (box.width > 0) {
                box.grow(4, 4);
                return box;
            }
            if (figureBox.width > 0) {
                return new java.awt.Rectangle(figureBox);
            }
        }
        return new java.awt.Rectangle();
    }

    /**
     * 額外的底部分頁列項目（接在首頁／排程／好友傳檔／日誌／設定之後）。
     * 內建五個項目的索引、捷徑與徽章行為維持不變。
     */
    public static final class ExtraNavItem {
        private final String id;
        private final String label;
        private final String tooltip;
        private final String iconId;
        private final int tabIndex;
        private final com.example.plugin.PluginCategory category;

        public ExtraNavItem(String id, String label, String tooltip, String iconId, int tabIndex) {
            this(id, label, tooltip, iconId, tabIndex, null);
        }

        /** #1728 {@code category} 為 null 時依已知外掛 id 的預設分類（其餘歸「工具」）。 */
        public ExtraNavItem(String id, String label, String tooltip, String iconId, int tabIndex,
                            com.example.plugin.PluginCategory category) {
            this.category = category != null ? category : com.example.plugin.PluginCategory.fallbackForId(id);
            this.id = id == null ? "" : id;
            this.label = label == null || label.isBlank() ? id : label;
            this.tooltip = tooltip == null ? "" : tooltip;
            this.iconId = iconId == null || iconId.isBlank() ? "plugin" : iconId;
            this.tabIndex = tabIndex;
        }

        public String id() {
            return id;
        }

        public String label() {
            return label;
        }

        public String tooltip() {
            return tooltip;
        }

        public String iconId() {
            return iconId;
        }

        public int tabIndex() {
            return tabIndex;
        }

        public com.example.plugin.PluginCategory category() {
            return category;
        }
    }

    /**
     * 設定要顯示在底部分頁列的額外外掛項目。傳入空清單則回到內建五個項目。
     */
    public void setExtraNavItems(List<ExtraNavItem> items) {
        this.extraNav = items == null ? List.of() : List.copyOf(items);
        if (hot >= navIdCount()) {
            hot = -1;
        }
        syncToolsTab();
        revalidate();
        repaint();
    }

    /**
     * 執行中載入外掛後，重排主分頁並更新底部分頁列。保留「工具」虛擬分頁（若有）。
     */
    public void applyPluginTabLayout(com.example.plugin.PluginTabs pluginTabs,
                                     com.example.plugin.PluginManager manager,
                                     Set<String> hiddenPluginIds,
                                     String keepSelectedTabId) {
        if (pluginTabs == null) {
            return;
        }
        int contentCountBefore = contentTabCount();
        // 重排會把每個分頁重新包進新的捲動窗格；先記下各分頁（用標題）的捲動位置，重排後還原，
        // 不然在「設定 → 外掛」下載安裝完成、外掛熱載入後，清單會自動跳回最上面。
        java.util.Map<String, Integer> scrollByTitle = new java.util.HashMap<>();
        for (int i = 0; i < contentCountBefore; i++) {
            java.awt.Component page = tabs.getComponentAt(i);
            if (page instanceof javax.swing.JScrollPane) {
                int value = ((javax.swing.JScrollPane) page).getVerticalScrollBar().getValue();
                if (value > 0) {
                    scrollByTitle.put(tabs.getTitleAt(i), value);
                }
            }
        }
        for (int i = contentCountBefore - 1; i >= 0; i--) {
            tabs.remove(i);
        }
        pluginTabs.installInto(tabs, 0);
        for (int i = 0; i < tabs.getTabCount(); i++) {
            Integer saved = scrollByTitle.get(tabs.getTitleAt(i));
            if (saved != null && tabs.getComponentAt(i) instanceof javax.swing.JScrollPane) {
                CompactShellPanels.restoreVerticalScroll((javax.swing.JScrollPane) tabs.getComponentAt(i), 0, saved);
            }
        }
        if (toolsTabIndex >= 0) {
            toolsTabIndex = tabs.getTabCount() - 1;
        }
        this.hiddenPluginIds = hiddenPluginIds == null ? Set.of() : Set.copyOf(hiddenPluginIds);
        setExtraNavItems(PluginNavBinder.bind(pluginTabs, manager));
        if (keepSelectedTabId != null && !keepSelectedTabId.isBlank()) {
            int targetIndex = pluginTabs.indexOf(keepSelectedTabId);
            if (targetIndex >= 0) {
                tabs.setSelectedIndex(targetIndex);
            }
        }
        followTab();
        revalidate();
        repaint();
    }

    private int contentTabCount() {
        if (toolsTabIndex >= 0 && toolsTabIndex < tabs.getTabCount()) {
            return toolsTabIndex;
        }
        return tabs.getTabCount();
    }

    public String selectedContentTabId(com.example.plugin.PluginTabs pluginTabs) {
        int idx = tabs.getSelectedIndex();
        if (toolsTabIndex >= 0 && idx == toolsTabIndex) {
            return "";
        }
        if (pluginTabs == null || idx < 0 || idx >= pluginTabs.entries().size()) {
            return "";
        }
        return pluginTabs.entries().get(idx).id();
    }

    int extraNavCountForTests() {
        return extraNav.size();
    }

    private int navIdCount() {
        return NAV.length + extraNav.size() + 1;
    }

    /** 「工具」虛擬項目的 nav id（排在所有外掛 id 之後）。 */
    private int toolsNavId() {
        return NAV.length + extraNav.size();
    }

    int toolsNavIdForTests() {
        return toolsNavId();
    }

    int toolsTabIndexForTests() {
        return toolsTabIndex;
    }

    /** #1298 「工具」頁籤右上角「管理外掛…」要做的事（由 App 切到設定 → 外掛）。 */
    public void setManagePluginsHandler(Runnable handler) {
        this.managePluginsHandler = handler;
    }

    ToolsLauncherPanel toolsPanelForTests() {
        return toolsPanel;
    }

    /** 沒被「設定 → 外掛」關掉的外掛。 */
    private List<ExtraNavItem> enabledExtras() {
        List<ExtraNavItem> out = new ArrayList<>();
        for (ExtraNavItem item : extraNav) {
            if (!hiddenPluginIds.contains(item.id())) {
                out.add(item);
            }
        }
        return out;
    }

    /**
     * #1676 設定要直接放在底部列的外掛 id（對應 {@code SysHelperPlugin#id()}，含定時與好友傳檔）。
     * 沒列在這裡的外掛都收在「工具」頁；立即生效，不需重開。外掛被停用時入口隱藏，但勾選記錄保留。
     */
    public void setPinnedPluginIds(java.util.Collection<String> ids) {
        Set<String> next = ids == null ? Set.of() : Set.copyOf(ids);
        if (next.equals(pinnedPluginIds)) {
            return;
        }
        pinnedPluginIds = next;
        hot = -1;
        syncToolsTab();
        revalidate();
        repaint();
        refreshChrome();
    }

    /** #1785 「工具」頁卡片上的小釘選鈕被按下（外掛 id、是否釘選到底部列）；由 App 存設定並套用。 */
    public void setPinToggleHandler(java.util.function.BiConsumer<String, Boolean> handler) {
        toolsPanel.setOnPinToggled(handler);
    }

    public Set<String> pinnedPluginIds() {
        return pinnedPluginIds;
    }

    /** nav id 對應的外掛 id；首頁、日誌、設定與「工具」不是外掛，回傳 null。 */
    private String pluginIdForNavId(int id) {
        if (id == SCHEDULE_NAV_ID) {
            return PluginIds.SCHEDULE;
        }
        if (id == PEER_NAV_ID) {
            return PluginIds.PEER_TRANSFER;
        }
        ExtraNavItem extra = extraByNavId(id);
        return extra == null ? null : extra.id();
    }

    private boolean isPluginNavId(int id) {
        return pluginIdForNavId(id) != null;
    }

    private boolean isPinnedNavId(int id) {
        String pluginId = pluginIdForNavId(id);
        return pluginId != null && pinnedPluginIds.contains(pluginId);
    }

    /** 「工具」頁裡的卡片：所有沒被關掉的外掛（含定時、好友傳檔），不論有沒有釘到底部列（#1785）。 */
    private List<ExtraNavItem> launcherItems() {
        List<ExtraNavItem> out = new ArrayList<>();
        for (int id : new int[]{SCHEDULE_NAV_ID, PEER_NAV_ID}) {
            if (navIdEnabled(id)) {
                out.add(new ExtraNavItem(pluginIdForNavId(id), NAV[id], NAV_TIPS[id],
                        TabNavIcon.navIconId(id), NAV_TO_TAB[id]));
            }
        }
        out.addAll(enabledExtras());
        return out;
    }

    /** 這個分頁是「工具」裡某個外掛的畫面（沒被釘到底部列）。 */
    private boolean isLauncherTab(int tabIndex) {
        if (tabIndex < 0) {
            return false;
        }
        for (int id = 1; id < toolsNavId(); id++) {
            if (id != 3 && id != 4 && tabForNavId(id) == tabIndex) {
                return isPluginNavId(id) && !isPinnedNavId(id);
            }
        }
        return false;
    }

    /** 從「工具」進入外掛後，內容上方留一條「← 工具」返回列；釘在底部列的外掛不用。 */
    private boolean backBarVisible() {
        return !holdingHome && isLauncherTab(tabs.getSelectedIndex());
    }

    /** 把「工具」清單頁裝進（或移出）分頁，並更新卡片。 */
    private void syncToolsTab() {
        List<ExtraNavItem> launcher = launcherItems();
        // 外掛管理整合在「工具」頁：就算沒有啟用中的外掛，「工具」也一直在底部列，方便下載安裝。
        if (true) {
            if (toolsHolder == null || toolsTabIndex < 0 || toolsTabIndex >= tabs.getTabCount()
                    || tabs.getComponentAt(toolsTabIndex) != toolsHolder) {
                if (toolsHolder == null) {
                    toolsHolder = toolsHub;
                }
                tabs.addTab("工具", toolsHolder);
                toolsTabIndex = tabs.getTabCount() - 1;
            }
        } else if (toolsHolder != null && toolsTabIndex >= 0) {
            tabs.remove(toolsHolder);
            toolsTabIndex = -1;
        }
        toolsPanel.setItems(launcher, item -> openTab(item.tabIndex()));
        toolsPanel.setPinnedIds(pinnedPluginIds);
        toolsPanel.setUnreadFor(PluginIds.PEER_TRANSFER, friendNavUnread);
    }

    private ExtraNavItem extraByNavId(int id) {
        int index = id - NAV.length;
        if (index < 0 || index >= extraNav.size()) {
            return null;
        }
        return extraNav.get(index);
    }

    private String navLabelAt(int id) {
        if (id >= 0 && id < NAV.length) {
            return NAV[id];
        }
        if (id == toolsNavId()) {
            return "工具";
        }
        ExtraNavItem extra = extraByNavId(id);
        return extra == null ? "" : extra.label();
    }

    private String navTooltipAt(int id) {
        if (id >= 0 && id < NAV.length) {
            return navTooltip(id);
        }
        if (id == toolsNavId()) {
            StringBuilder sb = new StringBuilder("工具：");
            int n = 0;
            for (ExtraNavItem item : launcherItems()) {
                sb.append(n++ == 0 ? "" : "、").append(item.label());
            }
            return sb.toString();
        }
        ExtraNavItem extra = extraByNavId(id);
        return extra == null ? "" : extra.tooltip();
    }

    private int tabForNavId(int id) {
        if (id >= 0 && id < NAV.length) {
            return NAV_TO_TAB[id];
        }
        if (id == toolsNavId()) {
            return toolsTabIndex;
        }
        ExtraNavItem extra = extraByNavId(id);
        return extra == null ? -1 : extra.tabIndex();
    }

    private String navIconIdAt(int id) {
        if (id >= 0 && id < NAV.length) {
            return TabNavIcon.navIconId(id);
        }
        if (id == toolsNavId()) {
            return "plugin";
        }
        ExtraNavItem extra = extraByNavId(id);
        // 跟「工具」頁卡片同一套：外掛沒指定圖示時用內建的專屬像素圖示
        return extra == null ? "plugin" : TabNavIcon.iconForPlugin(extra.id(), extra.iconId());
    }

    public boolean isHoldingHome() {
        return holdingHome;
    }

    public void setCharacterTheme(CharacterTheme theme) {
        revalidate();
        repaint();
        if (holdingHome) {
            refreshChrome();
        }
    }

    public void setFriendNavUnread(int count) {
        int next = Math.max(0, count);
        if (next > friendNavUnread) {
            board.sayUnread(HomeMoodPool.pickUnread(-1));
            repaint(board.bubbleArea());
        }
        if (friendNavUnread == next) {
            return;
        }
        friendNavUnread = next;
        toolsPanel.setUnreadFor(PluginIds.PEER_TRANSFER, next);
        // 好友傳檔釘在底部列就畫在它自己的格子，否則畫在「工具」格子上
        int slot = navSlotForId(PEER_NAV_ID);
        if (slot < 0 && navIdEnabled(PEER_NAV_ID)) {
            slot = navSlotForId(toolsNavId());
        }
        if (slot >= 0) {
            repaint(tabHitBox(slot));
        }
    }

    public void flashEvent(String text, long millis) {
        eventFlash = text == null ? "" : text;
        eventUntil = System.currentTimeMillis() + Math.max(1200L, millis);
        refreshBubble();
        repaint(contentBounds());
    }

    public void showHome() {
        holdingHome = true;
        tabs.setVisible(false);
        swapIllustrationButton.setVisible(homeAlbum.size() > 1);
        layoutSwapIllustrationButton();
        revalidate();
        repaint();
        refreshChrome();
    }

    /** 切到底部「工具」頁（外掛的開啟與管理都在這一頁）。 */
    public void showTools() {
        syncToolsTab();
        if (toolsTabIndex >= 0) {
            openTab(toolsTabIndex);
        }
    }

    /** 切到底部「工具」頁，並停在「外掛管理」子分頁（首頁「還沒有安裝外掛」提示等入口）。 */
    public void showPluginManagement() {
        showTools();
        toolsHub.showManage();
    }

    ToolsHubPanel toolsHubForTests() {
        return toolsHub;
    }

    /** 把外掛管理清單放進「工具」頁（卡片下方）。 */
    public void setToolsManagement(com.example.ui.PluginSettingsPanel panel) {
        toolsHub.setManagement(panel);
        syncToolsTab();
    }

    public void openTab(int index) {
        if (!checkInUiVisible && index == 0) {
            showHome();
            return;
        }
        if (isTabHidden(index)) {
            showHome();
            return;
        }
        holdingHome = false;
        if (index >= 0 && index < tabs.getTabCount() && tabs.getSelectedIndex() != index) {
            tabs.setSelectedIndex(index);
        }
        tabs.setVisible(true);
        swapIllustrationButton.setVisible(false);
        revalidate();
        repaint();
        refreshChrome();
    }

    void releaseHomeFigure() {
        figureBox = new java.awt.Rectangle();
    }

    public void prepareHomeLayout() {
        if (holdingHome) {
            board.layout(contentBounds());
            figureBox = new java.awt.Rectangle();
        }
    }

    public void greet() {
        board.sayClick();
        repaint(board.bubbleArea());
    }

    private void refreshChrome() {
        java.awt.Window window = SwingUtilities.getWindowAncestor(this);
        if (window instanceof JFrame) {
            WindowChrome.relayout((JFrame) window);
        }
    }

    private int navIndexForTab(int tab) {
        for (int i = 0; i < navIdCount(); i++) {
            if (tabForNavId(i) == tab) {
                // 沒釘到底部列的外掛分頁都歸在「工具」這一格底下
                return navSlotForId(isPluginNavId(i) && !isPinnedNavId(i) ? toolsNavId() : i);
            }
        }
        return 0;
    }

    public void setCheckInUiVisible(boolean visible) {
        if (checkInUiVisible == visible) {
            return;
        }
        checkInUiVisible = visible;
        syncToolsTab();
        if (!visible && !holdingHome && tabs.getSelectedIndex() == 0) {
            showHome();
        }
        refreshBubble();
        revalidate();
        repaint();
        refreshChrome();
    }

    /**
     * 設定哪些外掛的底部分頁列入口要隱藏（對應 {@code SysHelperPlugin#id()}）。
     * 首頁、日誌、設定不是外掛，永遠不會被隱藏；傳入未知 id 會被忽略。
     * 分頁索引不變（分頁仍在 {@link JTabbedPane} 裡），所以其他項目的索引不受影響。
     * 如果目前正停在被隱藏的分頁，會回到首頁。
     */
    public void setHiddenPluginIds(java.util.Collection<String> ids) {
        Set<String> next = ids == null ? Set.of() : Set.copyOf(ids);
        if (next.equals(hiddenPluginIds)) {
            return;
        }
        hiddenPluginIds = next;
        hot = -1;
        syncToolsTab();
        if (!holdingHome && isTabHidden(tabs.getSelectedIndex())) {
            showHome();
            return;
        }
        revalidate();
        repaint();
        refreshChrome();
    }

    private boolean isPluginNavHidden(int id) {
        if (hiddenPluginIds.isEmpty()) {
            return false;
        }
        if (id == SCHEDULE_NAV_ID) {
            return hiddenPluginIds.contains(PluginIds.SCHEDULE);
        }
        if (id == PEER_NAV_ID) {
            return hiddenPluginIds.contains(PluginIds.PEER_TRANSFER);
        }
        ExtraNavItem extra = extraByNavId(id);
        return extra != null && hiddenPluginIds.contains(extra.id());
    }

    /** 這個分頁索引對應的底部入口是否被隱藏（含「隱藏打卡介面」）。 */
    private boolean isTabHidden(int tabIndex) {
        if (tabIndex < 0) {
            return false;
        }
        for (int id = 1; id < navIdCount(); id++) {
            if (tabForNavId(id) == tabIndex) {
                return !navIdAccessible(id);
            }
        }
        return false;
    }

    boolean checkInUiVisibleForTests() {
        return checkInUiVisible;
    }

    int visibleNavSlotCountForTests() {
        return navSlotCount();
    }

    int navIdForSlotForTests(int slot) {
        return navIdForSlot(slot);
    }

    String navLabelForSlotForTests(int slot) {
        return navLabelAt(navIdForSlot(slot));
    }

    /** 底部列由左到右的標籤，例如「首頁,工具,日誌,設定」。 */
    String navLabelsForTests() {
        StringBuilder sb = new StringBuilder();
        for (int slot = 0; slot < navSlotCount(); slot++) {
            sb.append(slot == 0 ? "" : ",").append(navLabelForSlotForTests(slot));
        }
        return sb.toString();
    }

    boolean isBackBarVisibleForTests() {
        return backBarVisible();
    }

    java.util.List<String> launcherItemIdsForTests() {
        List<String> ids = new ArrayList<>();
        for (ExtraNavItem item : launcherItems()) {
            ids.add(item.id());
        }
        return ids;
    }

    /** 這個入口沒被設定關掉（排程可被「隱藏打卡介面」關掉）。 */
    private boolean navIdEnabled(int id) {
        if (id < 0 || id >= navIdCount()) {
            return false;
        }
        if (id == SCHEDULE_NAV_ID && !checkInUiVisible) {
            return false;
        }
        return !isPluginNavHidden(id);
    }

    /** 能不能被打開（含「工具」裡的外掛，即使它們不在底部列）。 */
    private boolean navIdAccessible(int id) {
        if (id == toolsNavId()) {
            return true;
        }
        return navIdEnabled(id);
    }

    /**
     * 是否畫在底部列：首頁、日誌、設定固定在列上；外掛預設收進「工具」，
     * 只有在「工具」頁卡片釘選了的外掛才直接出現（#1676／#1785）。
     */
    private boolean navIdVisible(int id) {
        if (id < 0 || id >= navIdCount()) {
            return false;
        }
        if (id == toolsNavId()) {
            return true;
        }
        if (isPluginNavId(id) && !isPinnedNavId(id)) {
            return false;
        }
        return navIdEnabled(id);
    }

    /** 底部列由左到右：首頁、已釘選的外掛（定時、好友傳檔、其他依清單順序）、工具、日誌、設定。 */
    private List<Integer> displayIds() {
        List<Integer> out = new ArrayList<>();
        if (navIdVisible(0)) {
            out.add(0);
        }
        for (int id = 1; id < toolsNavId(); id++) {
            if (id != 3 && id != 4 && navIdVisible(id)) {
                out.add(id);
            }
        }
        if (navIdVisible(toolsNavId())) {
            out.add(toolsNavId());
        }
        for (int id : new int[]{3, 4}) {
            if (navIdVisible(id)) {
                out.add(id);
            }
        }
        return out;
    }

    private int navSlotCount() {
        return displayIds().size();
    }

    private int navIdForSlot(int slot) {
        List<Integer> ids = displayIds();
        return slot >= 0 && slot < ids.size() ? ids.get(slot) : 0;
    }

    private int navSlotForId(int id) {
        return displayIds().indexOf(id);
    }

    public void followTab() {
        if (holdingHome) {
            return;
        }
        tabs.setVisible(true);
        revalidate();
        repaint();
        refreshChrome();
    }

    public void setHomeActions(HomeActions actions) {
        this.homeActions = actions;
        wireMoodPickers();
        refreshBubble();
        repaint();
    }

    private void wireMoodPickers() {
        if (homeActions == null) {
            board.setMoodPicker(i -> "", () -> HomeMoodPool.Band.MORNING);
            board.setClickPicker(HomeMoodPool::pickClick);
            return;
        }
        board.setMoodPicker(
                i -> HomeMoodPool.moodAt(homeActions.moodBand(), i),
                homeActions::moodBand);
        board.setClickPicker(i -> HomeMoodPool.clickAt(i));
    }

    public interface HomeActions {
        HomeBrief read();

        String moodLine();

        HomeMoodPool.Band moodBand();

        List<CheckInTask> tasks();

        void openLog();

        void runTask();

        void openChat();

        void openRecentFriend();

        void sendFile();

        String paintKey();

        /** #1430 一個外掛都沒裝時首頁泡泡顯示下載提示。 */
        default boolean noPluginsInstalled() {
            return false;
        }
    }

    public static void hideTabStrip(JTabbedPane tabs) {
        tabs.setUI(new BasicTabbedPaneUI() {
            @Override
            protected int calculateTabAreaHeight(int tabPlacement, int horizRunCount, int maxTabHeight) {
                return 0;
            }

            @Override
            protected void paintTabArea(Graphics g, int tabPlacement, int selectedIndex) {
            }

            @Override
            public int tabForCoordinate(JTabbedPane pane, int x, int y) {
                return pane.getSelectedIndex();
            }

            @Override
            protected Insets getContentBorderInsets(int tabPlacement) {
                Insets insets = super.getContentBorderInsets(tabPlacement);
                if (insets == null) {
                    return new Insets(1, 1, 1, 1);
                }
                int top = Math.max(insets.top, 1);
                return new Insets(top, insets.left, insets.bottom, insets.right);
            }

            @Override
            protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) {
                // selectedIndex = -1：畫完整頂邊，不要留下選中分頁造成的缺口。
                super.paintContentBorder(g, tabPlacement, -1);
            }
        });
        tabs.setFocusable(false);
        tabs.setRequestFocusEnabled(false);
        disableTabPaneKeyboard(tabs);
    }

    static void disableTabPaneKeyboard(JTabbedPane tabs) {
        for (int condition : new int[]{
                JComponent.WHEN_FOCUSED,
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,
                JComponent.WHEN_IN_FOCUSED_WINDOW
        }) {
            InputMap map = tabs.getInputMap(condition);
            if (map != null) {
                map.clear();
            }
            ActionMap actions = tabs.getActionMap();
            if (actions != null && condition == JComponent.WHEN_FOCUSED) {
                actions.clear();
            }
        }
    }

    public void setSwapIllustrationHandler(Runnable handler) {
        swapIllustrationHandler = handler;
    }

    /**
     * 首頁插圖：顯示從伺服器圖庫下載到本機的插圖（#1368）；一張都沒有就是純色背景。
     * #1621 不自動換圖，只有按「換圖」才換；randomOrder 決定換圖時照順序或隨機。
     */
    public void configureHomeIllustrations(
            com.example.service.HomeIllustrationLibrary library, boolean randomOrder) {
        homeAlbum.configure(true, library, randomOrder);
        homeAlbum.reload();
        repaint(contentBounds());
    }

    private void onHomeIllustrationsChanged() {
        boolean show = holdingHome && homeAlbum != null && homeAlbum.size() > 1;
        if (swapIllustrationButton.isVisible() != show) {
            swapIllustrationButton.setVisible(show);
            layoutSwapIllustrationButton();
        }
        repaint(contentBounds());
    }

    void awaitHomeAlbumForTests() {
        homeAlbum.awaitReloadForTests(4000);
    }

    /** @return true 若有下載的插圖可換 */
    public boolean cycleHomeDisplay() {
        return homeAlbum.cycleNext();
    }

    /** #1621 下次載入時要顯示的插圖 id（設定檔記住的上次那張）；須在 {@link #configureHomeIllustrations} 前設定。 */
    public void setPreferredHomeIllustration(String id) {
        homeAlbum.setPreferredId(id);
    }

    /** 目前首頁顯示的插圖 id；沒有插圖時為 null。 */
    public String currentHomeIllustrationId() {
        return homeAlbum.currentId();
    }

    int lowFiMissesForTests() {
        return homeAlbum.lowFiCache().misses();
    }

    int lowFiStaleServedForTests() {
        return homeAlbum.lowFiCache().staleServed();
    }

    int homeIllustrationCountForTests() {
        return homeAlbum.size();
    }

    boolean homeAlbumActiveForTests() {
        return homeAlbum.active();
    }

    void settleHomeAlbumForTests() {
        homeAlbum.settleDisplayForTests();
    }

    HomeBubbleAnchor.Spec homeAlbumAnchorForTests() {
        return homeAlbum.currentAnchor();
    }

    java.awt.Rectangle homeBubbleBoxForTests() {
        return board.bubbleBoxForTests();
    }

    void showHomeBubbleImmediatelyForTests(String text) {
        board.setReducedMotion(true);
        board.setBubble(new HomeBubbleFormat.BubbleLine(text == null ? "" : text, false));
    }

    java.awt.Rectangle homeCoverDrawRectInShellCoordsForTests() {
        java.awt.Rectangle content = contentBounds();
        java.awt.Rectangle draw;
        if (homeAlbum.active()) {
            draw = HomeBubbleAnchor.imageDrawRect(
                    content.width, content.height,
                    homeAlbum.currentWidth(), homeAlbum.currentHeight());
        } else {
            return new java.awt.Rectangle(content);
        }
        return new java.awt.Rectangle(content.x + draw.x, content.y + draw.y, draw.width, draw.height);
    }

    BufferedImage paintHomeFrameForTests() {
        int w = Math.max(1, getWidth());
        int h = Math.max(1, getHeight());
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    JButton swapIllustrationButtonForTests() {
        return swapIllustrationButton;
    }

    private void layoutSwapIllustrationButton() {
        if (!swapIllustrationButton.isVisible()) {
            return;
        }
        java.awt.Dimension size = swapIllustrationButton.getPreferredSize();
        int margin = 10;
        int x = Math.max(margin, getWidth() - size.width - margin);
        int y = margin;
        swapIllustrationButton.setBounds(x, y, size.width, size.height);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        timer.start();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        if (event == null) {
            return super.getToolTipText();
        }
        int id = hit(event.getX(), event.getY());
        if (id == TOOLS_BACK) {
            return "返回工具清單";
        }
        if (id >= 0 && id < navIdCount() && navIdVisible(id)) {
            return navTooltipAt(id);
        }
        return null;
    }

    @Override
    public void doLayout() {
        java.awt.Rectangle content = contentBounds();
        int top = backBarVisible() ? Math.min(TOOLS_BAR_H, content.height) : 0;
        tabs.setBounds(content.x, content.y + top, content.width, content.height - top);
        layoutSwapIllustrationButton();
    }

    private void activate(int id) {
        if (id == TOOLS_BACK) {
            if (toolsTabIndex >= 0) {
                openTab(toolsTabIndex);
            }
            return;
        }
        if (id >= 0 && id < navIdCount() && navIdVisible(id)) {
            int tab = tabForNavId(id);
            if (tab < 0) {
                showHome();
            } else {
                openTab(tab);
            }
            return;
        }
        if (id == CHARACTER_HIT) {
            greet();
            return;
        }
        if (id == HomeBoard.BUBBLE) {
            if (board.bubbleOpensLog()) {
                if (homeActions != null) {
                    homeActions.openLog();
                } else {
                    openTab(3);
                }
                greet();
                return;
            }
            if (board.bubbleOpensPlugins() && managePluginsHandler != null) {
                managePluginsHandler.run();
                return;
            }
            greet();
            return;
        }
        if (homeActions == null) {
            return;
        }
    }

    private void noticeStatus() {
        Set<String> live = new HashSet<>();
        for (CheckInTask task : taskList()) {
            if (task.getId() == null || task.getStatus() == null) {
                continue;
            }
            live.add(task.getId());
            TaskStatus status = task.getStatus();
            TaskStatus previous = seenTasks.put(task.getId(), status);
            if (previous == null || previous == status) {
                continue;
            }
            if (!checkInUiVisible) {
                continue;
            }
            if (status == TaskStatus.SUCCESS) {
                board.sayDone();
                repaint(board.bubbleArea());
            } else if (status == TaskStatus.FAILED) {
                board.sayTrouble();
                repaint(board.bubbleArea());
            }
        }
        seenTasks.keySet().retainAll(live);
        if (eventUntil > 0 && System.currentTimeMillis() > eventUntil) {
            eventUntil = 0;
            eventFlash = "";
            refreshBubble();
        }
    }

    private void refreshBubble() {
        HomeBrief brief = homeActions == null ? HomeBrief.empty() : homeActions.read();
        List<CheckInTask> tasks = homeActions == null ? List.of() : homeActions.tasks();
        String mood = homeActions == null ? "" : homeActions.moodLine();
        String flash = eventUntil > System.currentTimeMillis() ? eventFlash : "";
        board.setBubble(HomeBubbleFormat.resolve(brief, tasks, flash, mood, checkInUiVisible,
                homeActions != null && homeActions.noPluginsInstalled()));
    }

    private int hit(int x, int y) {
        for (int slot = 0; slot < navSlotCount(); slot++) {
            if (tabHitBox(slot).contains(x, y)) {
                return navIdForSlot(slot);
            }
        }
        if (backBarVisible() && toolsBackBounds().contains(x, y)) {
            return TOOLS_BACK;
        }
        if (holdingHome) {
            int bubble = board.hit(x, y);
            if (bubble >= 0) {
                return bubble;
            }
            if (figureBox.contains(x, y) || board.stage.contains(x, y)) {
                return CHARACTER_HIT;
            }
        }
        return -1;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (holdingHome) {
            paintRoom(g);
        } else {
            g.setColor(CandyTheme.PANEL);
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        java.awt.Rectangle content = contentBounds();
        if (holdingHome) {
            board.layout(content);
            figureBox = new java.awt.Rectangle();
            paintHome(g, content);
        }
        if (backBarVisible()) {
            paintToolsBack(g);
        }
        paintTabBar(g);
        g.dispose();
    }

    private java.awt.Rectangle toolsBackBounds() {
        return new java.awt.Rectangle(0, 0, getWidth(), TOOLS_BAR_H);
    }

    /** 外掛畫面上方的「← 工具」返回列。 */
    private void paintToolsBack(Graphics2D g) {
        java.awt.Rectangle box = toolsBackBounds();
        ClassicBevel.fillRaised(g, box.x, box.y, box.width, box.height,
                hot == TOOLS_BACK ? NAV_HOVER : CandyTheme.PANEL);
        g.setFont(UiFonts.chinesePlain(12));
        g.setColor(NAV_INK);
        java.awt.FontMetrics fm = g.getFontMetrics();
        g.drawString("← 工具", 12, box.y + (box.height + fm.getAscent() - fm.getDescent()) / 2);
    }

    private void paintHome(Graphics2D g, java.awt.Rectangle area) {
        if (homeAlbum.active()) {
            board.setIllustrationContext(
                    HomeIllustration.DEFAULT,
                    homeAlbum.currentWidth(),
                    homeAlbum.currentHeight(),
                    swapIllustrationButton.getBounds(),
                    homeAlbum.currentAnchor());
        } else {
            java.awt.Rectangle content = contentBounds();
            board.setIllustrationContext(
                    HomeIllustration.DEFAULT,
                    Math.max(1, content.width),
                    Math.max(1, content.height),
                    swapIllustrationButton.getBounds(),
                    HomeBubbleAnchor.safeTopFallback());
        }
        board.paint(g, hot == HomeBoard.BUBBLE ? HomeBoard.BUBBLE : -1);
    }

    private void paintTabBar(Graphics2D g) {
        java.awt.Rectangle bar = tabBarBounds();
        ClassicBevel.fillSunken(g, bar.x, bar.y, bar.width, bar.height, CandyTheme.PANEL);
        int selected = holdingHome ? 0 : navIndexForTab(tabs.getSelectedIndex());
        for (int slot = 0; slot < navSlotCount(); slot++) {
            int id = navIdForSlot(slot);
            paintNavSlot(g, tabHitBox(slot), navIconIdAt(id), navLabelAt(id), selected == slot, hot == id, false);
            if (friendNavUnread > 0 && (id == PEER_NAV_ID
                    || (id == toolsNavId() && navIdEnabled(PEER_NAV_ID) && !isPinnedNavId(PEER_NAV_ID)))) {
                paintNavUnreadBadge(g, tabHitBox(slot));
            }
        }
    }

    private void paintNavUnreadBadge(Graphics2D g, java.awt.Rectangle box) {
        int badge = 8;
        int x = box.x + box.width - badge - 6;
        int y = box.y + 6;
        g.setColor(new Color(180, 40, 40));
        g.fillOval(x, y, badge, badge);
        if (friendNavUnread > 1) {
            g.setColor(Color.WHITE);
            g.setFont(UiFonts.latinBold(8));
            String label = friendNavUnread > 9 ? "9+" : String.valueOf(friendNavUnread);
            java.awt.FontMetrics fm = g.getFontMetrics();
            int tx = x + (badge - fm.stringWidth(label)) / 2;
            int ty = y + (badge + fm.getAscent() - fm.getDescent()) / 2;
            g.drawString(label, tx, ty);
        }
    }

    private void paintNavSlot(
            Graphics2D g,
            java.awt.Rectangle box,
            String iconId,
            String label,
            boolean active,
            boolean hover,
            boolean miniSlot) {
        int slotX = box.x + 2;
        int slotY = box.y + 4;
        int slotW = box.width - 4;
        int slotH = box.height - 8;
        if (active) {
            ClassicBevel.fillRaised(g, slotX, slotY, slotW, slotH,
                    com.example.ui.UiTheme.pick(com.example.ui.UiTheme.BBS_BLUE, CandyTheme.PANEL));
            if (com.example.ui.UiTheme.bbs()) {
                g.setColor(com.example.ui.UiTheme.BBS_CYAN);
                g.fillRect(slotX, slotY, slotW + 1, 2);
            }
        } else if (hover) {
            g.setColor(NAV_HOVER);
            g.fillRect(slotX, slotY, slotW, slotH);
        }
        Color labelInk = active ? NAV_ACTIVE_INK : navLabelColor(iconId);
        int labelRoom = Math.max(8, box.width - 2);
        g.setFont(UiFonts.chinesePlain(11));
        java.awt.FontMetrics labelMetrics = g.getFontMetrics();
        if (labelMetrics.stringWidth(label) > labelRoom) {
            // 底部列塞很多外掛時先縮小字級，還是放不下才用省略號
            g.setFont(UiFonts.chinesePlain(10));
            labelMetrics = g.getFontMetrics();
            if (labelMetrics.stringWidth(label) > labelRoom) {
                label = CandyTheme.fit(label, labelMetrics, labelRoom);
            }
        }
        int iconSize = TabNavIcon.ICON_SIZE;
        int gap = TabNavIcon.ICON_GAP;
        int stack = iconSize + gap + labelMetrics.getHeight();
        int top = box.y + Math.max(6, (box.height - stack) / 2);
        int iconX = box.x + (box.width - iconSize) / 2;
        TabNavIcon.draw(g, iconId, iconX, top, iconSize, active);
        g.setColor(labelInk);
        int labelY = top + iconSize + gap + labelMetrics.getAscent();
        int lw = labelMetrics.stringWidth(label);
        g.drawString(label, box.x + (box.width - lw) / 2, labelY);
    }

    private java.awt.Rectangle tabBarBounds() {
        int h = ShellDimensions.TAB_BAR_HEIGHT;
        return new java.awt.Rectangle(0, Math.max(0, getHeight() - h), getWidth(), h);
    }

    private java.awt.Rectangle contentBounds() {
        java.awt.Rectangle bar = tabBarBounds();
        return new java.awt.Rectangle(0, 0, getWidth(), Math.max(0, bar.y));
    }

    java.awt.Rectangle tabHitBox(int slot) {
        java.awt.Rectangle bar = tabBarBounds();
        int slots = Math.max(1, navSlotCount());
        // 均分整條列（含餘數），釘選很多外掛時格子變窄但不會超出視窗
        int x0 = slot * bar.width / slots;
        int x1 = (slot + 1) * bar.width / slots;
        return new java.awt.Rectangle(bar.x + x0, bar.y, Math.max(1, x1 - x0), bar.height);
    }

    static int navCount() {
        return NAV.length;
    }

    static String navLabel(int index) {
        return NAV[index];
    }

    static Color navLabelColor(String iconId) {
        return iconId == null || iconId.isEmpty() ? NAV_INK_MUTED : NAV_INK_MUTED;
    }

    static String navTooltip(int index) {
        return index >= 0 && index < NAV_TIPS.length ? NAV_TIPS[index] : "";
    }

    static int tabForNav(int index) {
        return NAV_TO_TAB[index];
    }

    public static BufferedImage renderShellPreview(int width, int height) {
        return renderShellPreview(width, height, 0);
    }

    /** headless 預覽；{@code navIndex} 為底欄高亮分頁（0=首頁）。 */
    public static BufferedImage renderShellPreview(int width, int height, int navIndex) {
        JTabbedPane pane = new JTabbedPane();
        for (int i = 0; i < 5; i++) {
            pane.addTab("", new JPanel());
        }
        AnimeShell shell = new AnimeShell(null, pane);
        shell.setSize(width, height);
        shell.doLayout();
        if (navIndex <= 0) {
            shell.showHome();
        } else if (navIndex < NAV.length) {
            shell.openTab(tabForNav(navIndex));
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(28, 20, 48));
            g.fillRect(0, 0, width, height);
            shell.paint(g);
        } finally {
            g.dispose();
        }
        return image;
    }

    private List<CheckInTask> taskList() {
        List<CheckInTask> list = new ArrayList<>();
        if (scheduler == null) {
            return list;
        }
        for (CheckInTask task : scheduler.getAllTasks()) {
            if (task != null) {
                list.add(task);
            }
        }
        list.sort(Comparator.comparing(CheckInTask::getActualTriggerTime, Comparator.nullsLast(Comparator.naturalOrder())));
        return list;
    }

    private void paintRoom(Graphics2D g) {
        if (!useRoom) {
            return;
        }
        java.awt.Rectangle content = contentBounds();
        if (homeAlbum.active()) {
            homeAlbum.paint(g, content);
            g.setColor(new Color(16, 10, 32, 48));
            g.fillRect(0, 0, getWidth(), getHeight());
            return;
        }
        // 沒下載任何插圖：乾淨的灰色純色背景（#1368）。
        g.setColor(EMPTY_HOME_BACKGROUND);
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    private void applyReducedMotion(boolean value) {
        if (reducedMotion == value) {
            return;
        }
        reducedMotion = value;
        board.setReducedMotion(value);
        homeAlbum.setReducedMotion(value);
        repaint();
    }

    private static final java.util.concurrent.atomic.AtomicReference<Boolean> REDUCED_MOTION_CACHE =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** 背景查一次 macOS 設定並快取；之後建立的首頁直接用快取。 */
    private static void queryReducedMotionAsync(java.util.function.Consumer<Boolean> onResult) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("mac")) {
            REDUCED_MOTION_CACHE.set(Boolean.FALSE);
            return;
        }
        Thread thread = new Thread(() -> {
            boolean value = reducedMotion();
            REDUCED_MOTION_CACHE.set(value);
            onResult.accept(value);
        }, "macos-reduced-motion");
        thread.setDaemon(true);
        thread.start();
    }

    private static boolean reducedMotion() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("mac")) {
            return false;
        }
        try {
            Process process = new ProcessBuilder("defaults", "read", "com.apple.universalaccess", "reduceMotion")
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(200, TimeUnit.MILLISECONDS)) {
                process.destroy();
                return false;
            }
            String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return "1".equals(text);
        } catch (Exception ex) {
            return false;
        }
    }

}