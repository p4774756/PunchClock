package com.example.ui.hud;

import com.example.model.CheckInTask;
import com.example.model.TaskStatus;
import com.example.plugin.builtin.PeerTransferPlugin;
import com.example.plugin.builtin.SchedulePlugin;
import com.example.service.SchedulerService;
import com.example.ui.CandyButton;
import com.example.ui.CandyTheme;
import com.example.ui.ClassicBevel;
import com.example.ui.CompactShellPanels;
import com.example.ui.MiniBarDrag;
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
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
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

    private static final Color NAV_INK = new Color(32, 32, 32);
    private static final Color NAV_INK_MUTED = new Color(64, 64, 64);
    private static final String[] NAV = {"首頁", "排程", "好友傳檔", "日誌", "設定"};
    private static final String[] NAV_TIPS = {
            "首頁：狀態與今日概況",
            "排程任務與打卡紀錄",
            "好友、聊天與傳檔",
            "系統日誌",
            "連線、外觀、外掛與關於"
    };
    /** 分頁：首頁、排程0、好友2、日誌3、設定1 */
    private static final int[] NAV_TO_TAB = {-1, 0, 2, 3, 1};
    private static final int SCHEDULE_NAV_ID = 1;
    private static final int PEER_NAV_ID = 2;
    public static final int CHARACTER_HIT = 20;

    private final JTabbedPane tabs;
    private final SchedulerService scheduler;
    private final HomeBoard board = new HomeBoard();
    private final Map<HomeIllustration, BufferedImage> homeIllustrations =
            new java.util.EnumMap<>(HomeIllustration.class);
    private final Object homeIllustrationLock = new Object();
    private volatile boolean homeIllustrationPrefetchStarted;
    private final Timer timer;
    private HomeIllustration homeIllustration = HomeIllustration.DEFAULT;
    private final boolean reducedMotion = reducedMotion();
    private final Map<String, TaskStatus> seenTasks = new HashMap<>();
    private HomeActions homeActions;
    private boolean holdingHome = true;
    private boolean useRoom = true;
    private boolean miniMode;
    private int hot = -1;
    private String eventFlash = "";
    private long eventUntil;
    private java.awt.Rectangle figureBox = new java.awt.Rectangle();
    private long paintedSecond = -1;
    private String paintedHomeKey;
    private Point miniPressScreen;
    private Rectangle miniStartBounds;
    private boolean miniDragging;
    private boolean miniPressOnPin;
    private int miniResizeDir;
    private boolean miniAlwaysOnTop;
    private String miniStatusText = "";
    private Runnable onMiniPinToggle;
    private int friendNavUnread;
    private List<ExtraNavItem> extraNav = List.of();
    /** #1281 外掛不再逐顆擠在底部列，統一收進「工具」頁籤。 */
    private static final int TOOLS_BAR_H = 26;
    private static final int TOOLS_BACK = -5;
    private final ToolsLauncherPanel toolsPanel = new ToolsLauncherPanel();
    private javax.swing.JComponent toolsHolder;
    private int toolsTabIndex = -1;
    private boolean checkInUiVisible = true;
    /** 使用者在「設定 → 外掛」關閉的外掛 id；只影響底部分頁列入口，分頁本身仍在 {@link #tabs} 裡。 */
    private Set<String> hiddenPluginIds = Set.of();
    private final JButton swapIllustrationButton;
    private Runnable swapIllustrationHandler;
    private final HomeAlbumSlideshow homeAlbum;

    public AnimeShell(SchedulerService scheduler, JTabbedPane tabs) {
        super(null);
        this.scheduler = scheduler;
        this.tabs = tabs;
        setOpaque(true);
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
                () -> repaint(contentBounds()),
                () -> holdingHome && !miniMode && useRoom,
                () -> 40,
                reducedMotion);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                if (miniMode) {
                    int dir = CollapsedClockResize.directionAt(e.getX(), e.getY(), getWidth(), getHeight());
                    setCursor(dir != 0
                            ? CollapsedClockResize.cursorFor(dir)
                            : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    return;
                }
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
                if (miniMode) {
                    if (miniResizeDir == 0 && !miniDragging) {
                        setCursor(Cursor.getDefaultCursor());
                    }
                    return;
                }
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
                if (miniMode && SwingUtilities.isLeftMouseButton(e)) {
                    miniDragging = false;
                    miniResizeDir = CollapsedClockResize.directionAt(
                            e.getX(), e.getY(), getWidth(), getHeight());
                    miniPressOnPin = miniResizeDir == 0 && CollapsedDesktopClock.hitPin(
                            e.getX(), e.getY(), getWidth(), getHeight());
                    miniPressScreen = e.getLocationOnScreen();
                    java.awt.Window window = SwingUtilities.getWindowAncestor(AnimeShell.this);
                    miniStartBounds = window == null ? null : window.getBounds();
                    if (miniResizeDir != 0) {
                        setCursor(CollapsedClockResize.cursorFor(miniResizeDir));
                    }
                    return;
                }
                activate(hit(e.getX(), e.getY()));
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!miniMode || !SwingUtilities.isLeftMouseButton(e) || miniPressScreen == null) {
                    return;
                }
                boolean wasResize = miniResizeDir != 0;
                Point now = e.getLocationOnScreen();
                if (!wasResize && !miniDragging && MiniBarDrag.isClick(miniPressScreen, now)) {
                    if (miniPressOnPin && CollapsedDesktopClock.hitPin(
                            e.getX(), e.getY(), getWidth(), getHeight())) {
                        toggleMiniPin();
                    } else if (!miniPressOnPin) {
                        activate(-2);
                    }
                }
                miniDragging = false;
                miniPressOnPin = false;
                miniResizeDir = 0;
                miniPressScreen = null;
                miniStartBounds = null;
                int hover = CollapsedClockResize.directionAt(e.getX(), e.getY(), getWidth(), getHeight());
                setCursor(hover != 0
                        ? CollapsedClockResize.cursorFor(hover)
                        : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!miniMode || miniPressOnPin || miniPressScreen == null || miniStartBounds == null) {
                    return;
                }
                Point now = e.getLocationOnScreen();
                int dx = now.x - miniPressScreen.x;
                int dy = now.y - miniPressScreen.y;
                java.awt.Window window = SwingUtilities.getWindowAncestor(AnimeShell.this);
                if (!(window instanceof JFrame)) {
                    return;
                }
                JFrame frame = (JFrame) window;
                if (miniResizeDir != 0) {
                    if (!miniDragging) {
                        if (MiniBarDrag.isClick(dx, dy)) {
                            return;
                        }
                        miniDragging = true;
                    }
                    Rectangle next = CollapsedClockResize.apply(miniStartBounds, dx, dy, miniResizeDir);
                    Point loc = MiniBarDrag.clampLocation(
                            next.x, next.y, next.width, next.height, screenRects());
                    frame.setBounds(loc.x, loc.y, next.width, next.height);
                    return;
                }
                if (!miniDragging) {
                    if (MiniBarDrag.isClick(dx, dy)) {
                        return;
                    }
                    miniDragging = true;
                }
                int x = miniStartBounds.x + dx;
                int y = miniStartBounds.y + dy;
                Point clamped = MiniBarDrag.clampLocation(
                        x, y, miniStartBounds.width, miniStartBounds.height, screenRects());
                frame.setLocation(clamped);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        setToolTipText(navTooltip(0));
        timer = new Timer(40, e -> {
            noticeStatus();
            long second = System.currentTimeMillis() / 1000L;
            if (holdingHome && !miniMode) {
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
            } else if (miniMode && second != paintedSecond) {
                paintedSecond = second;
                repaint();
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

        public ExtraNavItem(String id, String label, String tooltip, String iconId, int tabIndex) {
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
        toolsPanel.setOnManagePlugins(handler);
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

    private boolean isExtraTab(int tabIndex) {
        if (tabIndex < 0) {
            return false;
        }
        for (ExtraNavItem item : extraNav) {
            if (item.tabIndex() == tabIndex) {
                return true;
            }
        }
        return false;
    }

    /** 進入某個外掛後，內容上方留一條「← 工具」返回列。 */
    private boolean backBarVisible() {
        return !holdingHome && !miniMode && isExtraTab(tabs.getSelectedIndex());
    }

    /** 把「工具」清單頁裝進（或移出）分頁，並更新卡片。 */
    private void syncToolsTab() {
        if (!extraNav.isEmpty()) {
            if (toolsHolder == null || toolsTabIndex < 0 || toolsTabIndex >= tabs.getTabCount()
                    || tabs.getComponentAt(toolsTabIndex) != toolsHolder) {
                if (toolsHolder == null) {
                    toolsHolder = CompactShellPanels.wrap(toolsPanel, true);
                }
                tabs.addTab("工具", toolsHolder);
                toolsTabIndex = tabs.getTabCount() - 1;
            }
        } else if (toolsHolder != null && toolsTabIndex >= 0) {
            tabs.remove(toolsHolder);
            toolsTabIndex = -1;
        }
        toolsPanel.setItems(enabledExtras(), item -> openTab(item.tabIndex()));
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
            for (ExtraNavItem item : enabledExtras()) {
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
        return extra == null ? "plugin" : extra.iconId();
    }

    public boolean isHoldingHome() {
        return holdingHome;
    }

    public boolean isMiniMode() {
        return miniMode;
    }

    public void setMiniMode(boolean miniMode) {
        this.miniMode = miniMode;
        miniResizeDir = 0;
        miniDragging = false;
        miniPressOnPin = false;
        miniPressScreen = null;
        miniStartBounds = null;
        tabs.setVisible(!miniMode && !holdingHome);
        swapIllustrationButton.setVisible(!miniMode && holdingHome);
        layoutSwapIllustrationButton();
        revalidate();
        repaint();
        refreshChrome();
        homeAlbum.syncRotateTimer();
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
        int slot = navSlotForId(2);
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
        swapIllustrationButton.setVisible(!miniMode);
        layoutSwapIllustrationButton();
        revalidate();
        repaint();
        refreshChrome();
        homeAlbum.syncRotateTimer();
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
        tabs.setVisible(!miniMode);
        swapIllustrationButton.setVisible(false);
        revalidate();
        repaint();
        refreshChrome();
        homeAlbum.syncRotateTimer();
    }

    void releaseHomeFigure() {
        figureBox = new java.awt.Rectangle();
    }

    public java.awt.Rectangle homeStageBounds() {
        return new java.awt.Rectangle(board.stage);
    }

    public java.awt.Rectangle homeReminderBounds() {
        return new java.awt.Rectangle();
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
                // 外掛分頁都歸在「工具」這一格底下
                return navSlotForId(extraByNavId(i) != null ? toolsNavId() : i);
            }
        }
        return 0;
    }

    public void setCheckInUiVisible(boolean visible) {
        if (checkInUiVisible == visible) {
            return;
        }
        checkInUiVisible = visible;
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
            return hiddenPluginIds.contains(SchedulePlugin.ID);
        }
        if (id == PEER_NAV_ID) {
            return hiddenPluginIds.contains(PeerTransferPlugin.ID);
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
            return !enabledExtras().isEmpty();
        }
        return navIdEnabled(id);
    }

    /** 是否畫在底部列：外掛一律收進「工具」，只有「工具」自己與內建項目在列上。 */
    private boolean navIdVisible(int id) {
        if (id < 0 || id >= navIdCount()) {
            return false;
        }
        if (id == toolsNavId()) {
            return !enabledExtras().isEmpty();
        }
        if (extraByNavId(id) != null) {
            return false;
        }
        return navIdEnabled(id);
    }

    /** 底部列由左到右：首頁、排程、好友傳檔、工具、日誌、設定。 */
    private List<Integer> displayIds() {
        List<Integer> out = new ArrayList<>();
        for (int id : new int[]{0, 1, 2}) {
            if (navIdVisible(id)) {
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
        tabs.setVisible(!miniMode);
        revalidate();
        repaint();
        refreshChrome();
    }

    public void setUseRoom(boolean useRoom) {
        this.useRoom = useRoom;
        setOpaque(useRoom);
        repaint();
    }

    /** 舊版側欄立繪動畫；小寶貝版為 no-op。 */
    public void play(int frame) {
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

    public void configureHomeAlbum(boolean visible, Path directory, int intervalSeconds, boolean randomOrder) {
        homeAlbum.configure(visible, directory, intervalSeconds, randomOrder);
        homeAlbum.reload();
        repaint(contentBounds());
    }

    void awaitHomeAlbumForTests() {
        homeAlbum.awaitReloadForTests(4000);
    }

    /** @return true 若已處理相簿換圖（否則應輪換內建插畫） */
    public boolean cycleHomeDisplay() {
        if (homeAlbum.cycleNext(true)) {
            return true;
        }
        return false;
    }

    boolean homeAlbumActiveForTests() {
        return homeAlbum.active();
    }

    boolean homeAlbumRotateTimerRunningForTests() {
        return homeAlbum.isRotateTimerRunning();
    }

    void syncHomeAlbumTimerForTests() {
        homeAlbum.syncRotateTimer();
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
            BufferedImage background = homeIllustrationImage(homeIllustration);
            if (background == null) {
                return new java.awt.Rectangle(content);
            }
            int imgW = background.getWidth();
            int imgH = background.getHeight();
            int sourceTop = HomeBubbleAnchor.sourceTopCropPx(homeIllustration, imgH);
            int contentH = imgH - sourceTop;
            draw = HomeBubbleAnchor.imageDrawRect(content.width, content.height, imgW, contentH);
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
        if (miniMode) {
            if (CollapsedClockResize.directionAt(event.getX(), event.getY(), getWidth(), getHeight()) != 0) {
                return "拖曳邊緣，等比例縮放";
            }
            if (CollapsedDesktopClock.hitPin(event.getX(), event.getY(), getWidth(), getHeight())) {
                return CollapsedDesktopClock.pinToolTip(miniAlwaysOnTop);
            }
            return CollapsedDesktopClock.hoverToolTip(miniStatusText);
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
        if (miniMode) {
            setMiniMode(false);
            if (onMiniExpand != null) {
                onMiniExpand.run();
            }
            return;
        }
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
            }
            greet();
            return;
        }
        if (homeActions == null) {
            return;
        }
    }

    private Runnable onMiniExpand;

    public void setMiniModeHandler(Runnable handler) {
        onMiniExpand = handler;
    }

    public void setMiniPinToggleHandler(Runnable handler) {
        onMiniPinToggle = handler;
    }

    public boolean isMiniAlwaysOnTop() {
        return miniAlwaysOnTop;
    }

    public void setMiniAlwaysOnTop(boolean pinned) {
        if (miniAlwaysOnTop == pinned) {
            return;
        }
        miniAlwaysOnTop = pinned;
        if (miniMode) {
            repaint();
        }
    }

    public void setMiniStatusText(String text) {
        String next = CollapsedDesktopClock.plainStatus(text);
        if (next.equals(miniStatusText)) {
            return;
        }
        miniStatusText = next;
        if (miniMode) {
            repaint();
        }
    }

    private void toggleMiniPin() {
        if (onMiniPinToggle != null) {
            onMiniPinToggle.run();
            return;
        }
        miniAlwaysOnTop = !miniAlwaysOnTop;
        repaint();
    }

    boolean miniClockTimerRunningForTests() {
        return timer.isRunning();
    }

    public void setHomeIllustration(HomeIllustration illustration) {
        HomeIllustration next = illustration == null ? HomeIllustration.DEFAULT : illustration;
        if (next == homeIllustration) {
            return;
        }
        homeIllustration = next;
        repaint(contentBounds());
    }

    HomeIllustration homeIllustrationForTests() {
        return homeIllustration;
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
        board.setBubble(HomeBubbleFormat.resolve(brief, tasks, flash, mood, checkInUiVisible));
    }

    private int hit(int x, int y) {
        if (miniMode) {
            return -2;
        }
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
        if (miniMode) {
            paintMini(g);
            g.dispose();
            return;
        }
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
                hot == TOOLS_BACK ? new Color(208, 208, 208) : CandyTheme.PANEL);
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
            BufferedImage background = homeIllustrationImage(homeIllustration);
            int imgW = background == null ? 1 : background.getWidth();
            int imgH = background == null ? 1 : background.getHeight();
            board.setIllustrationContext(
                    homeIllustration, imgW, imgH, swapIllustrationButton.getBounds());
        }
        board.paint(g, hot == HomeBoard.BUBBLE ? HomeBoard.BUBBLE : -1);
    }

    private void paintMini(Graphics2D g) {
        CollapsedDesktopClock.View view = new CollapsedDesktopClock.View();
        view.pinned = miniAlwaysOnTop;
        HomeBrief brief = homeActions == null ? HomeBrief.empty() : homeActions.read();
        // #1240：燈號看真實心跳（cloudOn + cloudLabel），不只看雲端有沒有勾選。
        view.heartbeat = brief == null
                ? CollapsedDesktopClock.Heartbeat.DISABLED
                : CollapsedDesktopClock.Heartbeat.of(brief.cloudOn, brief.cloudLabel);
        CollapsedDesktopClock.paint(g, getWidth(), getHeight(), view);
    }

    private void paintTabBar(Graphics2D g) {
        java.awt.Rectangle bar = tabBarBounds();
        ClassicBevel.fillSunken(g, bar.x, bar.y, bar.width, bar.height, CandyTheme.PANEL);
        int selected = holdingHome ? 0 : navIndexForTab(tabs.getSelectedIndex());
        for (int slot = 0; slot < navSlotCount(); slot++) {
            int id = navIdForSlot(slot);
            paintNavSlot(g, tabHitBox(slot), navIconIdAt(id), navLabelAt(id), selected == slot, hot == id, false);
            if (id == 2 && friendNavUnread > 0) {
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
            ClassicBevel.fillRaised(g, slotX, slotY, slotW, slotH, CandyTheme.PANEL);
        } else if (hover) {
            g.setColor(new Color(208, 208, 208));
            g.fillRect(slotX, slotY, slotW, slotH);
        }
        Color labelInk = active ? NAV_INK : navLabelColor(iconId);
        g.setFont(UiFonts.chinesePlain(11));
        java.awt.FontMetrics labelMetrics = g.getFontMetrics();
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
        int slots = navSlotCount();
        int slotW = Math.max(36, bar.width / slots);
        int x = slot * slotW;
        return new java.awt.Rectangle(bar.x + x, bar.y, slotW, bar.height);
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

    static java.awt.Rectangle navRowBounds(int shellWidth, int shellHeight, int index) {
        AnimeShell shell = new AnimeShell(null, new JTabbedPane());
        shell.setSize(shellWidth, shellHeight);
        return shell.tabHitBox(index);
    }

    public static BufferedImage renderSidebarPreview(int width, int height) {
        return renderShellPreview(width, height, false);
    }

    public static BufferedImage renderShellPreview(int width, int height, boolean mini) {
        return renderShellPreview(width, height, mini, 0);
    }

    /** headless 預覽；{@code navIndex} 為底欄高亮分頁（0=首頁）。 */
    public static BufferedImage renderShellPreview(int width, int height, boolean mini, int navIndex) {
        JTabbedPane pane = new JTabbedPane();
        for (int i = 0; i < 5; i++) {
            pane.addTab("", new JPanel());
        }
        AnimeShell shell = new AnimeShell(null, pane);
        shell.setSize(width, height);
        shell.doLayout();
        shell.setMiniMode(mini);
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
        BufferedImage background = homeIllustrationImage(homeIllustration);
        if (background == null) {
            g.setColor(new Color(28, 20, 48));
            g.fillRect(0, 0, getWidth(), getHeight());
            return;
        }
        int imgW = background.getWidth();
        int imgH = background.getHeight();
        int sourceTop = HomeBubbleAnchor.sourceTopCropPx(homeIllustration, imgH);
        int contentH = imgH - sourceTop;
        BufferedImage slice = sourceTop == 0
                ? background
                : background.getSubimage(0, sourceTop, imgW, contentH);
        java.awt.Rectangle draw = HomeBubbleAnchor.imageDrawRect(
                content.width, content.height, imgW, contentH);
        int x = content.x + draw.x;
        int y = content.y + draw.y;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(slice, x, y, draw.width, draw.height, null);
        g.setColor(new Color(16, 10, 32, 48));
        g.fillRect(0, 0, getWidth(), getHeight());
    }

    private BufferedImage homeIllustrationImage(HomeIllustration illustration) {
        if (illustration == null) {
            return null;
        }
        synchronized (homeIllustrationLock) {
            if (homeIllustrations.containsKey(illustration)) {
                return homeIllustrations.get(illustration);
            }
            BufferedImage image = loadImage(illustration.resourcePath());
            homeIllustrations.put(illustration, image);
        }
        startHomeIllustrationPrefetch();
        synchronized (homeIllustrationLock) {
            return homeIllustrations.get(illustration);
        }
    }

    int loadedHomeIllustrationCountForTests() {
        synchronized (homeIllustrationLock) {
            return homeIllustrations.size();
        }
    }

    private void startHomeIllustrationPrefetch() {
        if (homeIllustrationPrefetchStarted) {
            return;
        }
        homeIllustrationPrefetchStarted = true;
        Thread thread = new Thread(this::prefetchRemainingHomeIllustrations, "home-illustration-prefetch");
        thread.setDaemon(true);
        thread.start();
    }

    private void prefetchRemainingHomeIllustrations() {
        for (HomeIllustration illustration : HomeIllustration.values()) {
            homeIllustrationImage(illustration);
        }
    }

    private static BufferedImage loadImage(String resource) {
        try (InputStream in = AnimeShell.class.getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            return ImageIO.read(in);
        } catch (IOException ex) {
            return null;
        }
    }

    private static Rectangle[] screenRects() {
        GraphicsDevice[] devices = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        Rectangle[] screens = new Rectangle[devices.length];
        for (int i = 0; i < devices.length; i++) {
            GraphicsConfiguration gc = devices[i].getDefaultConfiguration();
            Rectangle bounds = gc.getBounds();
            java.awt.Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            screens[i] = new Rectangle(
                    bounds.x + insets.left,
                    bounds.y + insets.top,
                    Math.max(1, bounds.width - insets.left - insets.right),
                    Math.max(1, bounds.height - insets.top - insets.bottom));
        }
        return screens;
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