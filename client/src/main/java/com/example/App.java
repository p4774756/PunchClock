package com.example;

import com.example.service.CheckInHistoryService;
import com.example.service.ClientUpdateCoordinator;
import com.example.service.ConfigPersistenceService;
import com.example.service.CloudEndpointSettings;
import com.example.service.HeartbeatService;
import com.example.service.UpdateIdlePolicy;
import com.example.service.UpdateNotice;
import com.example.service.RelayProxyService;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;
import com.example.service.TransferCancel;
import com.example.plugin.PluginContext;
import com.example.plugin.PluginManager;
import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginRelaunch;
import com.example.plugin.PluginTabAssembly;
import com.example.plugin.PluginTabs;
import com.example.plugin.PluginsManifest;
import com.example.plugin.host.PluginIds;
import com.example.ui.AppBranding;
import com.example.ui.AppIconImages;
import com.example.ui.CloseAction;
import com.example.ui.CloseChoiceDialog;
import com.example.ui.HeartbeatStatusText;
import com.example.ui.UiFonts;
import com.example.ui.TransferProgressDialog;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;
import com.example.ui.PanelFactory.*;
import com.example.ui.RecentValuesHelper;
import com.example.model.CheckInHistoryEntry;
import com.example.model.CheckInTask;
import com.example.ui.hud.AnimeShell;
import com.example.ui.hud.CharacterTheme;
import com.example.ui.hud.HomeMoodPool;
import com.example.ui.hud.HomeBrief;
import com.example.ui.hud.HomePortrait;
import com.example.ui.hud.ShellDimensions;
import com.example.ui.WindowChrome;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * 圖形介面主視窗 - 上班排程打卡
 */
public class App extends JFrame {

    final ServerConfigRefs serverRefs = new ServerConfigRefs();
    private final LogPanelRefs logRefs = new LogPanelRefs();

    final SchedulerService schedulerService;
    final RelayProxyService relayProxyService;
    private final TaskPersistenceService persistenceService;
    private final CheckInHistoryService historyService;
    private final ConfigPersistenceService configPersistenceService;
    private final AppHomeIllustrationUi homeIllustrationUi;
    private final AppAboutUi aboutUi;
    /** 設定檔（主程式持有；排程外掛透過 {@link com.example.plugin.host.ScheduleHost#config()} 讀寫同一份）。 */
    private ConfigPersistenceService.CloudConfig appConfig = new ConfigPersistenceService.CloudConfig();
    /** 設定檔載入完成前不存檔，免得用空白設定蓋掉使用者的檔案。 */
    private boolean configLoaded;
    AnimeShell shell;
    private HomePortrait homePortrait;
    private boolean suppressConfigSave = false;
    /** 設定檔的外掛停用清單已載入；之前不覆寫，避免啟動途中的存檔把清單清空。 */
    private boolean pluginPreferencesApplied;
    /** 外掛都 onStart 過了；之前不判斷「打卡未運作」。 */
    private boolean pluginsStarted;
    private Timer countdownTimer;
    private JTabbedPane mainTabs;
    private JPanel settingsTabPanel;
    private JPanel logTabPanel;
    private final ExecutorService pluginLoadExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "plugin-load");
        t.setDaemon(true);
        return t;
    });
    /** 內建（與日後的外部）功能外掛；分頁組裝與啟動／停止都經由它。 */
    private final PluginManager pluginManager = new PluginManager(this::appendLog);
    /** #1581 外掛 API v5：外掛資料夾、背景工作、主題通知（initUI 裝好主題後建立）。 */
    private com.example.plugin.PluginHostServices pluginHostServices;
    /** 外掛資料夾 ~/.punchclock/plugins（#1361）；#1368 起也用來排定移除、判斷打卡外掛是不是被使用者移除。 */
    private final PluginFolder pluginFolder = new PluginFolder(PluginFolder.defaultDir(), this::appendLog);
    private final PluginSettingsCoordinator pluginSettingsCoordinator =
            new PluginSettingsCoordinator(pluginFolder, pluginManager, App.class.getClassLoader());
    private PluginTabs pluginTabs;
    /** 該有卻沒有分頁的核心功能外掛（排程、好友與傳檔），底部入口要藏起來。 */
    private final Set<String> missingFeatureTabs = new LinkedHashSet<>();
    /** #1676 使用者釘選了的外掛 id（預設空：全部收在「工具」頁）。 */
    private final Set<String> pinnedNavPluginIds = new LinkedHashSet<>();
    private PluginContext pluginContext;
    /** #1748 「設定 → 外掛」的掃描、更新、安裝、移除與重啟提示（釘選改在「工具」頁卡片，#1785）。 */
    private PluginLifecycleController pluginLifecycle;
    private boolean serverHistoryMenuBound;
    private boolean clientIdHistoryMenuBound;
    /** 視窗標題上的裝置 ID：設定檔的值，好友外掛改了之後會更新。 */
    private String titleClientId = "";
    /** 雲端心跳與即時推送（主程式持有，只看「啟用連線」）。 */
    final HeartbeatService heartbeatService = new HeartbeatService();
    /** #1661 外掛的雲端存檔：沿用心跳的網址、密鑰與 HttpClient；沒開雲端就不能用。 */
    private final com.example.service.CloudSaveClient cloudSaves = new com.example.service.CloudSaveClient(
            this::currentCloudServerUrl, () -> heartbeatService.token(), () -> heartbeatService.client());
    /** #1665 外掛的私人雲端遊戲庫：同樣沿用心跳的網址、密鑰與 HttpClient（含代理）。 */
    private final com.example.service.CloudGameClient cloudGames = new com.example.service.CloudGameClient(
            this::currentCloudServerUrl, () -> heartbeatService.token(), () -> heartbeatService.client());
    /** 最近一次心跳成功的時間；狀態列用來顯示「最後更新」。 */
    private LocalTime lastHeartbeatOk;
    private static final Color ALERT_RED = new Color(0xB0, 0x00, 0x20);
    private Image appIconImage;
    private java.util.List<Image> baseAppIconImages = java.util.Collections.emptyList();
    /** 目前套在主視窗上的圖示（平常是基本圖示；好友外掛有未讀時可能是疊了徽章的圖示）。 */
    private java.util.List<Image> currentFrameIconImages = java.util.Collections.emptyList();
    /** 視窗第一次顯示後是否已重設過圖示。 */
    private boolean frameIconsReappliedAfterShow;
    ClientUpdateCoordinator updateCoordinator;
    /** 舊版按「否」會寫入。現在不再拿來擋更新，只跟著設定檔留著。 */
    private String ignoredUpdateDigest = "";
    /** 畫面上目前這筆可升級的版本。 */
    UpdateNotice offeredUpdate;
    /** 按過「檢查更新」，等這次心跳回應。 */
    boolean pendingManualCheck;
    /** 「現在更新」下載或等待重啟中。 */
    boolean updateApplying;
    /** 已經寫進日誌的新版摘要，避免每次心跳都再記一次。 */
    String announcedUpdateVersion = "";
    /** 上次成功問到伺服器版本的時間。失敗的檢查不覆寫。 */
    LocalDateTime lastUpdateCheckAt;
    /** 已寫進設定檔的「上次檢查」分鐘，避免心跳每 30 秒就重存。 */
    String lastUpdateCheckMinute = "";
    private static final int QUIET_NOTICE_MS = 2500;
    private Timer quietNoticeTimer;
    final AppRelayProxyUi relayProxyUi;
    final AppClientIdUi clientIdUi;
    final AppClientUpdateUi clientUpdateUi;

    public App() {
        this.schedulerService = new SchedulerService();
        this.relayProxyService = new RelayProxyService();
        this.persistenceService = new TaskPersistenceService();
        this.historyService = new CheckInHistoryService();
        this.configPersistenceService = new ConfigPersistenceService();
        this.homeIllustrationUi = new AppHomeIllustrationUi(
                new com.example.service.HomeIllustrationLibrary(
                        com.example.service.HomeIllustrationLibrary.defaultDir()),
                this::currentCloudServerUrl,
                () -> serverRefs.trustAllSslCheckBox != null && serverRefs.trustAllSslCheckBox.isSelected(),
                this::appendLog);
        this.aboutUi = new AppAboutUi(
                this::currentCloudServerUrl,
                () -> serverRefs.trustAllSslCheckBox != null && serverRefs.trustAllSslCheckBox.isSelected(),
                this::appendLog);
        serverRefs.aboutLinkOpener = aboutUi::browse;
        this.relayProxyUi = new AppRelayProxyUi(this);
        this.clientIdUi = new AppClientIdUi(this);
        this.clientUpdateUi = new AppClientUpdateUi(this);
        this.pluginLifecycle = createPluginLifecycle();

        initHeartbeatService();
        applyAppIcon();
        registerScheduleHost();
        registerPeerHost();
        initUI();
        pluginManager.startAll(pluginContext);
        pluginsStarted = true;
        com.example.plugin.host.CoreServices.addListener(() -> SwingUtilities.invokeLater(this::onCoreServicesChanged));
        refreshMainStatusBar();

        loadPersistedConfig();
        startHeartbeatService();
        com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
        if (schedule != null) {
            schedule.initializeFromPersistence();
        }

        countdownTimer = new Timer(1000, e -> {
            com.example.plugin.host.ScheduleFeature feature = scheduleFeature();
            if (feature != null) {
                feature.refreshCountdowns();
            }
        });
        countdownTimer.start();
        appendLog("[資訊] 桌面端版本 " + AppVersion.displayLabel());
    }

    /** 上一次看到的好友外掛實例；換了（執行中停用再啟用）才重新套用設定與連線。 */
    private com.example.plugin.host.PeerFeature lastPeerFeature;

    private void onCoreServicesChanged() {
        com.example.plugin.host.PeerFeature peers = peerFeature();
        if (peers != lastPeerFeature) {
            lastPeerFeature = peers;
            heartbeatService.setRelayCapable(peers != null);
            if (peers != null && pluginsStarted && configLoaded && appConfig != null) {
                // 好友外掛在執行中重新啟用：套回好友設定（雲端連線由主程式管）。
                peers.applyConfig(appConfig);
            }
            if (peers != null) {
                peers.connectionChanged();
            }
            if (heartbeatService.active()) {
                heartbeatService.sendHeartbeat(this::appendLog, null);
            }
            refreshMainStatusBar();
            return;
        }
        refreshMainStatusBar();
    }

    /** 排程任務外掛（#1368 起是獨立 jar）；沒裝或載入失敗時是 null。 */
    static com.example.plugin.host.ScheduleFeature scheduleFeature() {
        return com.example.plugin.host.CoreServices.scheduleFeature();
    }

    static com.example.plugin.host.PeerFeature peerFeature() {
        return com.example.plugin.host.CoreServices.peerFeature();
    }

    /** 外掛啟動前登記：好友與傳檔外掛從這裡拿分頁內容與設定欄位。 */
    private void registerPeerHost() {
        com.example.plugin.host.CoreServices.registerPeerHost(new com.example.plugin.host.PeerHost() {
            @Override
            public PanelFactory.ServerConfigRefs serverRefs() {
                return serverRefs;
            }

            @Override
            public HeartbeatService heartbeatService() {
                return App.this.heartbeatService;
            }

            @Override
            public JFrame window() {
                return App.this;
            }

            @Override
            public ConfigPersistenceService.CloudConfig config() {
                return appConfig;
            }

            @Override
            public void saveConfig() {
                saveCloudConfig();
            }

            @Override
            public boolean suppressConfigSave() {
                return suppressConfigSave;
            }

            @Override
            public void suppressConfigSave(boolean suppress) {
                suppressConfigSave = suppress;
            }

            @Override
            public java.nio.file.Path configPath() {
                return configPersistenceService.getSavePath();
            }

            @Override
            public void showTab(String tabId) {
                pluginContext.showTab(tabId);
            }

            @Override
            public boolean cloudChecked() {
                return isCloudChecked();
            }

            @Override
            public boolean relayActive() {
                return relayProxyService.isRunning()
                        || (serverRefs.relayEnabledCheckBox != null && serverRefs.relayEnabledCheckBox.isSelected());
            }

            @Override
            public void stopRelay() {
                if (serverRefs.relayEnabledCheckBox != null) {
                    serverRefs.relayEnabledCheckBox.setSelected(false);
                }
                relayProxyUi.stopRelayProxy();
            }

            @Override
            public void log(String line) {
                appendLog(line);
            }

            @Override
            public AnimeShell shell() {
                return shell;
            }

            @Override
            public void refreshStatusBar() {
                refreshMainStatusBar();
            }

            @Override
            public void showQuietNotice(String text) {
                App.this.showQuietNotice(text);
            }

            @Override
            public void setTitleClientId(String clientId) {
                titleClientId = clientId == null ? "" : clientId;
                refreshWindowTitle();
            }

            @Override
            public java.util.function.Supplier<List<CheckInTask>> tasks() {
                return schedulerService::getAllTasks;
            }

            @Override
            public void serverUpdateNotice(UpdateNotice notice) {
                clientUpdateUi.onServerUpdateNotice(notice);
            }

            @Override
            public Image appIcon() {
                return appIconImage;
            }

            @Override
            public java.util.List<Image> baseIcons() {
                return baseAppIconImages;
            }

            @Override
            public void setFrameIcons(java.util.List<Image> icons) {
                if (icons == null || icons.isEmpty()) {
                    return;
                }
                applyFrameIconImages(icons);
                appIconImage = icons.get(icons.size() - 1);
            }
        });
    }

    /** 外掛啟動前登記：排程外掛從這裡拿排程引擎、存檔服務與設定。 */
    private void registerScheduleHost() {
        App app = this;
        com.example.plugin.host.CoreServices.registerScheduleHost(new com.example.plugin.host.ScheduleHost() {
            @Override
            public javax.swing.JFrame owner() {
                return app;
            }

            @Override
            public SchedulerService scheduler() {
                return schedulerService;
            }

            @Override
            public com.example.plugin.host.HeartbeatPort heartbeat() {
                return heartbeatPort();
            }

            @Override
            public TaskPersistenceService taskPersistence() {
                return persistenceService;
            }

            @Override
            public CheckInHistoryService checkInHistory() {
                return historyService;
            }

            @Override
            public ConfigPersistenceService configPersistence() {
                return configPersistenceService;
            }

            @Override
            public ConfigPersistenceService.CloudConfig config() {
                return appConfig;
            }

            @Override
            public void log(String line) {
                appendLog(line);
            }

            @Override
            public void onSlotStateChanged() {
                App.this.onSlotStateChanged();
            }
        });
    }

    /** 分頁（外掛或核心）目前在主分頁列的索引。 */
    private int tabIndex(String tabId) {
        return pluginTabs == null ? -1 : pluginTabs.indexOf(tabId);
    }

    private void initHeartbeatService() {
        heartbeatService.setTasksProvider(schedulerService::getAllTasks);
        heartbeatService.setPeersListener(peers -> SwingUtilities.invokeLater(() -> {
            com.example.plugin.host.PeerFeature feature = peerFeature();
            if (feature != null) {
                feature.onPeers(peers);
            }
        }));
        updateCoordinator = new ClientUpdateCoordinator(clientUpdateUi.actions());
        heartbeatService.setUpdateListener(notice ->
                SwingUtilities.invokeLater(() -> clientUpdateUi.onServerUpdateNotice(notice)));
        heartbeatService.setCommandListener(this::onHeartbeatCommand);
    }

    /** 遠端取消排程由主程式處理；好友聊天／檔案交給外掛，沒裝就只寫一行日誌。 */
    private void onHeartbeatCommand(String command) {
        if (command == null || command.isBlank()) {
            return;
        }
        if ("CANCEL_SCHEDULE".equalsIgnoreCase(command)) {
            SwingUtilities.invokeLater(() -> {
                com.example.plugin.host.ScheduleFeature feature = scheduleFeature();
                if (feature != null) {
                    feature.handleRemoteCancelAll();
                }
            });
            return;
        }
        if (command.startsWith("CANCEL_TASK:")) {
            String taskId = command.substring("CANCEL_TASK:".length()).trim();
            SwingUtilities.invokeLater(() -> {
                com.example.plugin.host.ScheduleFeature feature = scheduleFeature();
                if (feature != null) {
                    feature.handleRemoteCancelTask(taskId);
                }
            });
            return;
        }
        if (command.startsWith("MSG|") || command.startsWith("MSGI|") || command.startsWith("RELAY|")) {
            com.example.plugin.host.PeerFeature peers = peerFeature();
            if (peers != null) {
                peers.onPeerCommand(command);
            } else {
                String kind = command.startsWith("RELAY|") ? "檔案" : "訊息";
                String from = peerCommandFrom(command);
                appendLog("[訊息] 好友與傳檔外掛未安裝，已忽略來自"
                        + (from.isEmpty() ? "同事" : "【" + from + "】")
                        + "的" + kind);
            }
        }
    }

    private static String peerCommandFrom(String command) {
        String[] parts = command.split("\\|", 3);
        if (parts.length < 2 || parts[1].isBlank()) {
            return "";
        }
        if (command.startsWith("RELAY|")) {
            return com.example.PeerFileRules.decodeName(parts[1]);
        }
        return parts[1];
    }

    private void applyAppIcon() {
        java.util.List<Image> icons = AppIconImages.loadAll();
        if (icons.isEmpty()) {
            appIconImage = null;
            baseAppIconImages = java.util.Collections.emptyList();
            return;
        }
        baseAppIconImages = icons;
        appIconImage = icons.get(icons.size() - 1);
        // 主程式自己就把圖示套到主視窗，不再只靠好友外掛更新未讀徽章時才套用。
        applyFrameIconImages(icons);
        com.example.plugin.host.PeerFeature peers = peerFeature();
        if (peers != null) {
            peers.refreshUnreadBadge();
        }
    }

    /** 套用主視窗圖示；傳新的清單，確保一定重新送到原生視窗。 */
    private void applyFrameIconImages(java.util.List<Image> icons) {
        if (icons == null || icons.isEmpty()) {
            return;
        }
        currentFrameIconImages = icons;
        setIconImages(new java.util.ArrayList<>(icons));
    }

    /**
     * Windows 用 {@code java -jar} 啟動時，工作列按鈕在視窗顯示前就以 java.exe 的圖示建立，
     * 顯示前設定的視窗圖示不會反映到工作列。視窗顯示後再重設一次目前的圖示，
     * 工作列才會從一開始就顯示 App 圖示。不搶焦點、不彈窗、不發聲；macOS／Linux 只是重設相同圖示，沒有影響。
     */
    void reapplyFrameIconsAfterShown() {
        if (frameIconsReappliedAfterShow) {
            return;
        }
        java.util.List<Image> icons = currentFrameIconImages;
        if (icons == null || icons.isEmpty()) {
            icons = baseAppIconImages;
        }
        if (icons == null || icons.isEmpty() || !isDisplayable()) {
            return;
        }
        frameIconsReappliedAfterShow = true;
        setIconImages(java.util.Collections.emptyList());
        applyFrameIconImages(icons);
    }

    /** 測試用：視窗顯示後是否已重設過圖示。 */
    boolean frameIconsReappliedAfterShowForTests() {
        return frameIconsReappliedAfterShow;
    }

    private static Image loadAppIcon() {
        return AppIconImages.primary();
    }

    /** 自繪標題列用低調 Win95 工具小圖示。 */
    private Image titleBarIconImage() {
        return AppBranding.titleBarIcon();
    }

    /** #1581 外掛 API v5 共用服務；主題換了（含 Look and Feel 變更）就通知外掛。 */
    private void initPluginHostServices() {
        if (pluginHostServices != null) {
            pluginHostServices.themes().publish(NightTheme.pluginTheme());
            return;
        }
        com.example.plugin.PluginThemeHub themes =
                new com.example.plugin.PluginThemeHub(NightTheme.pluginTheme(), this::appendLog);
        pluginHostServices = new com.example.plugin.PluginHostServices(
                com.example.plugin.PluginHostServices.defaultDataRoot(),
                new com.example.plugin.PluginBackground("plugin-bg", 3, this::appendLog), themes, this::appendLog);
        pluginManager.setHostServices(pluginHostServices);
        javax.swing.UIManager.addPropertyChangeListener(e -> {
            if ("lookAndFeel".equals(e.getPropertyName())) {
                themes.publish(NightTheme.pluginTheme());
            }
        });
    }

    private void shutdownPluginHostServices() {
        if (pluginHostServices != null) {
            pluginHostServices.shutdown();
        }
    }

    private void initUI() {
        refreshWindowTitle();
        // ✕ 不直接結束：先問「結束」或「最小化」（#1304；#1640 移除收成桌鐘）。
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);

        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        Font fieldFont = UiFonts.latinPlain(13);
        NightTheme.installLook();
        com.example.ui.MacSwingContrast.install();
        com.example.ui.FileChooserColumns.install();
        initPluginHostServices();

        WindowChrome.install(this, getTitle(), titleBarIconImage(), boldFont, mainFont);
        JPanel content = WindowChrome.bodyOf(this);

        JTabbedPane tabs = new JTabbedPane();
        this.mainTabs = tabs;
        tabs.setFont(UiFonts.latinBold(13));
        tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);
        tabs.setUI(new BasicTabbedPaneUI());
        tabs.setBorder(new EmptyBorder(8, 12, 10, 12));

        JTabbedPane settingsTabs = PanelFactory.createServerConfigBody(serverRefs, mainFont, boldFont, fieldFont);
        this.settingsTabsRef = settingsTabs;
        bindCheckInUiSwitch();
        bindCloseActionCombo();
        bindUiThemeCombo();
        homeIllustrationUi.bindPanel(serverRefs.homeIllustrationGallery);
        aboutUi.bindPanel(serverRefs.aboutPanel);
        settingsTabPanel = new JPanel(new BorderLayout());
        settingsTabPanel.setOpaque(false);
        settingsTabPanel.setBorder(new EmptyBorder(4, 4, 4, 4));
        settingsTabPanel.add(settingsTabs, BorderLayout.CENTER);

        JPanel logPanel = PanelFactory.createLogPanel(logRefs, mainFont, boldFont);
        logTabPanel = new JPanel(new BorderLayout());
        logTabPanel.setOpaque(false);
        logTabPanel.setBorder(new EmptyBorder(8, 4, 8, 4));
        logTabPanel.add(logPanel, BorderLayout.CENTER);

        pluginContext = new PluginContext() {
            @Override
            public Window owner() {
                return App.this;
            }

            @Override
            public void log(String message) {
                appendLog(message);
            }

            @Override
            public void showTab(String tabId) {
                int index = tabIndex(tabId);
                if (index < 0 || !pluginManager.isEnabled(tabId)) {
                    return;
                }
                if (shell != null) {
                    shell.openTab(index);
                } else if (mainTabs != null) {
                    mainTabs.setSelectedIndex(index);
                }
            }

            @Override
            public void showCloudSettings() {
                settingsTabs.setSelectedIndex(PanelFactory.SETTINGS_CONNECTION_TAB);
                showTab(PluginTabs.SETTINGS_ID);
            }

            @Override
            public String cloudServerUrl() {
                return currentCloudServerUrl();
            }

            @Override
            public com.example.plugin.CloudSaves cloudSaves() {
                return cloudSaves;
            }

            @Override
            public com.example.plugin.CloudGames cloudGames() {
                return cloudGames;
            }
        };

        // #1361 工具類外掛是 ~/.punchclock/plugins/ 底下的獨立 jar。
        ExternalPluginLoader.Result external = loadExternalPlugins();
        if (serverRefs.pluginSettingsPanel != null) {
            wirePluginSettingsPanel(external);
        }
        if (!external.skipped().isEmpty()) {
            int skipped = external.skipped().size();
            // 等視窗與連線狀態列第一次刷新完再顯示，免得一出現就被蓋掉。
            Timer notice = new Timer(1500, e -> showQuietNotice("已略過 " + skipped + " 個外掛（詳見底部「工具」分頁）"));
            notice.setRepeats(false);
            notice.start();
        }

        missingFeatureTabs.clear();
        for (String id : new String[] {PluginIds.SCHEDULE, PluginIds.PEER_TRANSFER}) {
            if (pluginManager.find(id) == null) {
                missingFeatureTabs.add(id);
            }
        }
        pluginTabs = PluginTabAssembly.assemble(pluginManager, pluginContext, missingFeatureTabs,
                settingsTabPanel, logTabPanel);
        pluginTabs.installInto(tabs);
        tabs.setOpaque(false);
        tabs.setBackground(new Color(0, 0, 0, 0));
        AnimeShell.hideTabStrip(tabs);
        tabs.setBorder(new EmptyBorder(8, 8, 8, 8));
        shell = new AnimeShell(schedulerService, tabs);
        shell.setExtraNavItems(PluginNavBinder.bind(pluginTabs, pluginManager));
        shell.setHiddenPluginIds(hiddenNavIds());
        shell.setPinnedPluginIds(pinnedNavPluginIds);
        shell.setManagePluginsHandler(this::showPluginSettings);
        shell.setToolsManagement(serverRefs.pluginSettingsPanel);
        shell.setPinToggleHandler(pluginLifecycle::onPinToggled);
        shell.setHomeActions(new AnimeShell.HomeActions() {
            @Override
            public HomeBrief read() {
                return buildHomeBrief();
            }

            @Override
            public String moodLine() {
                return HomeMoodPool.moodAt(moodBand(), 0);
            }

            @Override
            public HomeMoodPool.Band moodBand() {
                return HomeMoodPool.bandForHour(java.time.LocalTime.now().getHour());
            }

            @Override
            public List<CheckInTask> tasks() {
                if (!isCheckInUiVisible()) {
                    return List.of();
                }
                return schedulerService == null ? List.of() : schedulerService.getAllTasks();
            }

            @Override
            public void openLog() {
                shell.openTab(tabIndex(PluginTabs.LOG_ID));
            }

            @Override
            public void runTask() {
                if (scheduleFeature() != null) {
                    scheduleFeature().promptExecuteNow();
                }
            }

            @Override
            public void openChat() {
                shell.openTab(tabIndex(PluginIds.PEER_TRANSFER));
            }

            @Override
            public void openRecentFriend() {
                com.example.plugin.host.PeerFeature peers = peerFeature();
                if (peers != null && !peers.openRecentFriend()) {
                    shell.openTab(tabIndex(PluginIds.PEER_TRANSFER));
                }
            }

            @Override
            public void sendFile() {
                com.example.plugin.host.PeerFeature peers = peerFeature();
                if (peers != null) {
                    peers.openTransferDialog();
                }
            }

            @Override
            public String paintKey() {
                return buildHomeBrief().paintKey() + (noPluginsInstalled() ? "|np" : "");
            }

            @Override
            public boolean noPluginsInstalled() {
                return pluginManager.plugins().isEmpty();
            }
        });
        shell.setSwapIllustrationHandler(this::swapHomeIllustration);
        homeIllustrationUi.bindShell(shell,
                appConfig == null ? null : appConfig.homeAlbumLastId,
                appConfig != null
                        && appConfig.homeAlbumRotateRandom);
        homeIllustrationUi.startupSync(configPersistenceService.existedAtStartup());
        tabs.addChangeListener(e -> {
            if (shell != null) {
                shell.followTab();
            }
            rememberWindowLayout();
        });
        tabs.setSelectedIndex(0);

        content.add(shell, BorderLayout.CENTER);
        homePortrait = new HomePortrait(shell);
        WindowChrome.setFramePortrait(this, homePortrait);

        setMinimumSize(new Dimension(ShellDimensions.MIN_WIDTH, ShellDimensions.MIN_HEIGHT));
        Dimension def = ShellDimensions.defaultSize();
        setSize(def.width, def.height);
        setLocationRelativeTo(null);

        bindWindowLayoutPersistence();
        bindCloudEventListeners();
        refreshMainStatusBar();
    }

    private JTabbedPane settingsTabsRef;

    static final String AUTOMATION_MISSING_NOTE = "頁面操作未運作";

    /**
     * 定時外掛的 jar 在資料夾裡，卻沒登記網頁操作引擎（載入失敗、版本不合）。
     * jar 根本不在（沒裝、使用者移除、精簡版第一次啟動）是正常狀態，不顯示（#1430）。
     */
    boolean scheduleAutomationMissing() {
        if (com.example.plugin.host.CoreServices.checkInEngine() != null || !pluginsStarted) {
            return false;
        }
        if (!java.nio.file.Files.isRegularFile(pluginFolder.jarFor(com.example.plugin.host.PluginIds.SCHEDULE))) {
            return false;
        }
        return !pluginFolder.userRemoved(com.example.plugin.host.PluginIds.SCHEDULE)
                && !pluginFolder.isRemovalScheduled(com.example.plugin.host.PluginIds.SCHEDULE);
    }

    void refreshMainStatusBar() {
        String cloud = "雲端未啟用";
        if (isCloudEnabled() && serverRefs.heartbeatStatusLabel != null) {
            String raw = com.example.ui.CompactShellPanels.plainText(serverRefs.heartbeatStatusLabel.getText());
            cloud = raw.isEmpty() ? "連線中…" : raw.replace("[", "").replace("]", "").trim();
        }
        com.example.plugin.host.PeerFeature peerFeature = peerFeature();
        String peers = peerFeature == null ? "" : peerFeature.statusLine();
        String text = com.example.ui.MainStatusText.compose(cloud, peers);
        if (scheduleAutomationMissing()) {
            text = AUTOMATION_MISSING_NOTE + "  ·  " + text;
        }
        boolean alert = isCloudEnabled() && HeartbeatStatusText.isDisconnected(cloud);
        // 安靜提示顯示期間不要被連線狀態蓋掉（計時結束會再刷新一次）。
        if (quietNoticeTimer == null || !quietNoticeTimer.isRunning()) {
            WindowChrome.setStatusText(this, text, alert);
        }
    }

    /** 「設定 → 外掛」開關：立刻隱藏／恢復分頁入口並存檔，不必重開程式。 */
    /** 外掛用的雲端伺服器網址；沒啟用雲端時為 null。 */
    private String currentCloudServerUrl() {
        return isCloudEnabled() && serverRefs.serverUrlCombo != null
                ? RecentValuesHelper.getValue(serverRefs.serverUrlCombo) : null;
    }

    private ExternalPluginLoader.Result loadExternalPlugins() {
        return pluginLifecycle.loadExternalPlugins();
    }

    PluginManager pluginManagerForTests() {
        return pluginManager;
    }

    PluginFolder pluginFolderForTests() {
        return pluginFolder;
    }

    PluginTabs pluginTabsForTests() {
        return pluginTabs;
    }

    PluginSettingsCoordinator pluginSettingsCoordinator() {
        return pluginSettingsCoordinator;
    }

    private PluginLifecycleController createPluginLifecycle() {
        PluginLifecycleController.Host host = new PluginLifecycleController.Host() {
            @Override
            public com.example.ui.PluginSettingsPanel panel() {
                return serverRefs.pluginSettingsPanel;
            }

            @Override
            public void refreshNavVisibility() {
                if (shell != null) {
                    shell.setHiddenPluginIds(hiddenNavIds());
                }
            }

            @Override
            public void applyPinnedNav(Set<String> pinned) {
                if (shell != null) {
                    shell.setPinnedPluginIds(pinned);
                }
            }

            @Override
            public void saveConfigInBackground() {
                saveCloudConfigInBackground();
            }

            @Override
            public void showQuietNotice(String text) {
                App.this.showQuietNotice(text);
            }

            @Override
            public void onPluginHotLoaded(String id) {
                App.this.onPluginHotLoaded(id);
            }

            @Override
            public boolean onPluginHotReloaded(String id) {
                return App.this.onPluginHotReloaded(id);
            }

            @Override
            public String pluginBusyReason(String id) {
                return App.this.pluginBusyReason(id);
            }

            @Override
            public void requestRelaunch() {
                requestPluginRelaunch();
            }

            @Override
            public void appendLog(String line) {
                App.this.appendLog(line);
            }
        };
        PluginLifecycleController.UpdatesPort updates = new PluginLifecycleController.UpdatesPort() {
            @Override
            public void checkPlugins(Consumer<AppClientUpdateUi.PluginCheck> onEdt) {
                clientUpdateUi.checkPlugins(onEdt);
            }

            @Override
            public void updatePlugins(java.util.Collection<PluginsManifest.Entry> entries,
                                      Consumer<AppClientUpdateUi.PluginUpdateResult> onEdt) {
                clientUpdateUi.updatePlugins(entries, onEdt);
            }

            @Override
            public java.nio.file.Path downloadPluginForHotReload(PluginsManifest.Entry entry)
                    throws java.io.IOException, InterruptedException {
                return clientUpdateUi.downloadPluginForHotReload(entry);
            }

            @Override
            public boolean refreshOfficialManifestQuietly() {
                return clientUpdateUi.refreshOfficialManifestQuietly();
            }

            @Override
            public void downloadOfficialPlugin(PluginsManifest.Entry entry, Consumer<String> onDone) {
                clientUpdateUi.downloadOfficialPlugin(entry, onDone);
            }

            @Override
            public String pluginUpdateNote() {
                return clientUpdateUi.pluginUpdateNote();
            }

            @Override
            public String pluginPendingStatus() {
                return clientUpdateUi.pluginPendingStatus();
            }

            @Override
            public void refreshPendingPluginUpdates(boolean log) {
                clientUpdateUi.refreshPendingPluginUpdates(log);
            }
        };
        return new PluginLifecycleController(pluginFolder, pluginManager, pluginSettingsCoordinator,
                App.class.getClassLoader(), AppVersion.VERSION, pluginLoadExecutor, host, updates,
                pinnedNavPluginIds);
    }

    void wirePluginSettingsPanelForManifestRefresh() {
        wirePluginSettingsPanel(null);
    }

    PluginLifecycleController pluginLifecycleForTests() {
        return pluginLifecycle;
    }

    /** 外掛設定頁的處理器與清單交給 {@link PluginLifecycleController}（#1748）。 */
    private void wirePluginSettingsPanel(ExternalPluginLoader.Result external) {
        pluginLifecycle.wire(external);
    }

    /** 切到「工具 → 外掛管理」（只切分頁，不彈窗）。 */
    void showPluginSettings() {
        if (shell != null) {
            shell.showPluginManagement();
        }
    }

    private void onPluginHotLoaded(String id) {
        missingFeatureTabs.remove(id);
        // 與啟動時相同順序：先建立分頁，再啟動外掛
        refreshPluginTabLayout();
        pluginManager.startIfNeeded(pluginContext, id);
        com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
        if (PluginIds.SCHEDULE.equals(id) && schedule != null && configLoaded) {
            schedule.initializeFromPersistence();
        }
        onCoreServicesChanged();
        refreshPluginRestartPrompt();
    }

    private boolean onPluginHotReloaded(String id) {
        missingFeatureTabs.remove(id);
        // 與啟動時相同順序：先重建分頁（保留使用者目前停留在的分頁），再啟動新外掛
        refreshPluginTabLayout();
        pluginManager.startIfNeeded(pluginContext, id);
        com.example.plugin.SysHelperPlugin loaded = pluginManager.find(id);
        if (loaded == null || pluginManager.hasFailedPanel(id) || !pluginManager.isStarted(id)) {
            return false;
        }
        com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
        if (PluginIds.SCHEDULE.equals(id) && schedule != null && configLoaded) {
            schedule.initializeFromPersistence();
        }
        onCoreServicesChanged();
        refreshPluginRestartPrompt();
        return true;
    }

    /** 判斷指定外掛目前是否忙碌、不適合立即熱更新；回 null 表示可安全熱更新。 */
    private String pluginBusyReason(String id) {
        if (PluginIds.SCHEDULE.equals(id)
                && !com.example.service.UpdateIdlePolicy.isIdle(schedulerService.getAllTasks(), LocalDateTime.now())) {
            return "目前有排程任務執行中或即將開始";
        }
        if (PluginIds.PEER_TRANSFER.equals(id)
                && (TransferProgressDialog.isAnyActive() || peersTransferBusy())) {
            return "目前有檔案傳輸進行中";
        }
        return null;
    }

    private void refreshPluginTabLayout() {
        String keepSelected = shell == null || pluginTabs == null ? "" : shell.selectedContentTabId(pluginTabs);
        pluginTabs = PluginTabAssembly.assemble(pluginManager, pluginContext, missingFeatureTabs,
                settingsTabPanel, logTabPanel);
        if (shell != null) {
            shell.applyPluginTabLayout(pluginTabs, pluginManager, hiddenNavIds(), keepSelected);
        }
    }

    void refreshPluginRestartPrompt() {
        pluginLifecycle.refreshRestartPrompt();
    }

    void requestPluginRelaunch() {
        try {
            String block = PluginRelaunch.tryRelaunch(schedulerService.getAllTasks(), LocalDateTime.now(),
                    () -> TransferProgressDialog.isAnyActive() || peersTransferBusy());
            if (block != null) {
                showQuietNotice(block);
                return;
            }
            restartAfterUpdate();
        } catch (java.io.IOException e) {
            appendLog("[外掛] 重新啟動失敗：" + e.getMessage());
            showQuietNotice("無法重新啟動，請稍後再試");
        }
    }

    /** 底部分頁列要藏的入口：使用者取消勾選的，加上沒裝的排程／好友與傳檔。 */
    private Set<String> hiddenNavIds() {
        Set<String> hidden = new LinkedHashSet<>(pluginManager.disabledIds());
        hidden.addAll(missingFeatureTabs);
        return hidden;
    }

    /** 啟動時套用設定檔裡的停用與底部列清單（不觸發存檔）。 */
    private void applyPluginSelection(ConfigPersistenceService.CloudConfig config) {
        // 「外掛管理」不再提供停用：舊設定裡被停用（隱藏）的外掛一律當作已安裝並顯示，免得裝了卻看不到。
        pluginManager.setDisabledIds(null);
        pinnedNavPluginIds.clear();
        if (config != null && config.pinnedNavPluginIds != null) {
            pinnedNavPluginIds.addAll(config.pinnedNavPluginIds);
        }
        pluginPreferencesApplied = true;
        if (serverRefs.pluginSettingsPanel != null) {
            serverRefs.pluginSettingsPanel.setStateFilter(com.example.ui.PluginStateFilter.fromId(
                    config == null ? null : config.pluginListFilter));
            for (String id : serverRefs.pluginSettingsPanel.pluginIds()) {
                serverRefs.pluginSettingsPanel.setPluginEnabled(id, pluginManager.isEnabled(id));
            }
        }
        if (shell != null) {
            shell.setHiddenPluginIds(hiddenNavIds());
            shell.setPinnedPluginIds(pinnedNavPluginIds);
        }
    }

    private void bindCheckInUiSwitch() {
        if (serverRefs.checkInUiVisibleSwitch == null) {
            return;
        }
        serverRefs.checkInUiVisibleSwitch.addActionListener(e -> {
            if (suppressConfigSave) {
                return;
            }
            applyCheckInUiVisibility(serverRefs.checkInUiVisibleSwitch.isSelected(), true);
        });
    }

    /**
     * #1368 首頁插圖設定；插圖本身由 {@link AppHomeIllustrationUi} 管。
     * #1621 不再定時自動換圖：打開 App 顯示上次那張，只有按「換圖」才換。
     */
    private void applyHomeIllustrationRotation(ConfigPersistenceService.CloudConfig config) {
        boolean random = config != null && config.homeAlbumRotateRandom;
        String lastId = config == null ? "" : config.homeAlbumLastId;
        if (appConfig != null) {
            appConfig.homeAlbumRotateSeconds = 0;
            appConfig.homeAlbumRotateRandom = random;
        }
        homeIllustrationUi.applyDisplay(lastId, random);
    }

    /** #1621 按「換圖」：換下一張並記進設定檔，下次打開 App 顯示同一張。 */
    private void swapHomeIllustration() {
        if (shell == null || !shell.cycleHomeDisplay()) {
            return;
        }
        String id = shell.currentHomeIllustrationId();
        if (appConfig != null && id != null && !id.equals(appConfig.homeAlbumLastId)) {
            appConfig.homeAlbumLastId = id;
            saveCloudConfig();
        }
    }

    private void bindWindowLayoutPersistence() {
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                rememberWindowLayout();
            }

            @Override
            public void componentMoved(java.awt.event.ComponentEvent e) {
                rememberWindowLayout();
            }
        });
    }

    private void rememberWindowLayout() {
        if (suppressConfigSave || !configLoaded || !isDisplayable()) return;
        captureWindowLayoutInto(appConfig);
    }

    private void captureWindowLayoutInto(ConfigPersistenceService.CloudConfig config) {
        if (config == null) return;
        if (getWidth() >= ShellDimensions.MIN_WIDTH
                && getHeight() >= ShellDimensions.MIN_HEIGHT) {
            config.windowWidth = getWidth();
            config.windowHeight = getHeight();
        }
        Point loc = getLocation();
        config.windowX = loc.x;
        config.windowY = loc.y;
        if (mainTabs != null) {
            int tab = mainTabs.getSelectedIndex();
            if (tab >= 0) {
                config.selectedTabIndex = tab;
            }
        }
    }

    private void applyWindowLayout(ConfigPersistenceService.CloudConfig config) {
        // #1640 已移除收合桌鐘：舊設定檔的 miniMode／miniWindow* 等欄位安靜忽略，一律開主視窗。
        int width = config.windowWidth > 0
                ? Math.max(config.windowWidth, ShellDimensions.MIN_WIDTH)
                : ShellDimensions.DEFAULT_WIDTH;
        int height = config.windowHeight > 0
                ? Math.max(config.windowHeight, ShellDimensions.MIN_HEIGHT)
                : ShellDimensions.DEFAULT_HEIGHT;
        setSize(width, height);

        if (config.windowWidth > 0 && config.windowHeight > 0
                && isLocationOnScreen(config.windowX, config.windowY, width, height)) {
            setLocation(config.windowX, config.windowY);
        } else {
            setLocationRelativeTo(null);
        }

        if (mainTabs != null && config.selectedTabIndex >= 0 && mainTabs.getTabCount() > 0) {
            // 舊版在「系統日誌」前面還有 Ping/Pong、瀏覽；超出現有分頁時仍開最後一頁。
            int index = Math.min(config.selectedTabIndex, mainTabs.getTabCount() - 1);
            mainTabs.setSelectedIndex(index);
        }
    }

    private static boolean isLocationOnScreen(int x, int y, int width, int height) {
        Rectangle windowBounds = new Rectangle(x, y, Math.max(width, 1), Math.max(height, 1));
        for (java.awt.GraphicsDevice device : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            Rectangle screen = device.getDefaultConfiguration().getBounds();
            if (screen.intersects(windowBounds)) {
                return true;
            }
        }
        return false;
    }

    private HomeBrief buildHomeBrief() {
        com.example.plugin.host.PeerFeature peerFeature = peerFeature();
        com.example.plugin.host.PeerFeature.HomeFriends friends = peerFeature == null
                ? com.example.plugin.host.PeerFeature.HomeFriends.NONE : peerFeature.homeSummary();
        // 好友外掛沒裝：首頁不放任何好友資訊（雲端連線仍可照常開著）。
        String recentName = peerFeature == null ? "" : friends.recentName;
        boolean cloud = isCloudEnabled();
        String cloudLabel = "未啟用";
        if (cloud) {
            String text = serverRefs.heartbeatStatusLabel == null ? "" : com.example.ui.CompactShellPanels.plainText(serverRefs.heartbeatStatusLabel.getText());
            cloudLabel = HeartbeatStatusText.cloudLabel(text);
        }
        boolean showCheckIn = isCheckInUiVisible();
        List<CheckInTask> tasks = showCheckIn && schedulerService != null
                ? schedulerService.getAllTasks() : List.of();
        List<CheckInHistoryEntry> history = showCheckIn && historyService != null
                ? historyService.getRecent() : List.of();
        return HomeBrief.collect(
                tasks, history, friends.onlineCount, recentName, friends.recentState,
                friends.recentFace, friends.recentKnown, cloud, cloudLabel);
    }

    private boolean isCheckInUiVisible() {
        if (serverRefs.checkInUiVisibleSwitch != null) {
            return serverRefs.checkInUiVisibleSwitch.isSelected();
        }
        if (appConfig != null) {
            return appConfig.checkInUiVisible;
        }
        return true;
    }

    private void applyCheckInUiVisibility(boolean visible, boolean persist) {
        if (appConfig != null) {
            appConfig.checkInUiVisible = visible;
        }
        if (shell != null) {
            shell.setCheckInUiVisible(visible);
        }
        if (persist) {
            saveCloudConfig();
        }
    }


    private void applyCharacterTheme(CharacterTheme theme, boolean persist) {
        CharacterTheme next = theme == null ? CharacterTheme.SWEATER : theme;
        if (homePortrait != null) {
            homePortrait.setTheme(next);
        }
        if (shell != null) {
            shell.setCharacterTheme(next);
        }
        if (persist && !suppressConfigSave) {
            saveCloudConfig();
        }
    }


    private void bindCloudEventListeners() {
        serverRefs.enableServerCheckBox.addActionListener(e -> {
            if (isCloudChecked() && !clientIdUi.canEnableCloudFromUi()) {
                serverRefs.enableServerCheckBox.setSelected(false);
                clientIdUi.showEnableBlockedHint();
                syncCloudConnectionFieldsEnabled();
                return;
            }
            clientIdUi.hideEnableBlockedHint();
            syncCloudConnectionFieldsEnabled();
            if (isCloudChecked()) {
                clientIdUi.applyFromUi(false);
                appendLog("[連線] 已勾選啟用雲端狀態回報，啟動單向心跳中...");
                startHeartbeatService();
            } else {
                appendLog("[離線] 已取消勾選，斷開雲端狀態回報（本機獨立運作模式）。");
                heartbeatService.stopHeartbeat();
                if (serverRefs.heartbeatStatusLabel != null) {
                    serverRefs.heartbeatStatusLabel.setText("[離線] 未連線 (已停用)");
                    serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
                }
            }
            com.example.plugin.host.PeerFeature peers = peerFeature();
            if (peers != null) {
                peers.connectionChanged();
            }
            refreshMainStatusBar();
            saveCloudConfig();
        });
        if (serverRefs.trustAllSslCheckBox != null) {
            serverRefs.trustAllSslCheckBox.addActionListener(e -> {
                boolean trust = serverRefs.trustAllSslCheckBox.isSelected();
                heartbeatService.setTrustAllSsl(trust);
                relayProxyService.setTrustAllSsl(trust);
                CloudEndpointSettings.setTrustAllSsl(trust);
                appendLog(trust
                        ? "[警告] 已啟用「信任所有 SSL」（僅建議本機除錯）"
                        : "[安全] 已關閉「信任所有 SSL」，使用系統憑證驗證");
                saveCloudConfig();
            });
        }
        if (serverRefs.checkUpdateButton != null) {
            serverRefs.checkUpdateButton.addActionListener(e -> clientUpdateUi.checkForUpdateNow());
        }
        if (serverRefs.applyUpdateButton != null) {
            serverRefs.applyUpdateButton.addActionListener(e -> clientUpdateUi.applyOfferedUpdate());
        }
        if (serverRefs.restartForPluginButton != null) {
            serverRefs.restartForPluginButton.addActionListener(e -> requestPluginRelaunch());
        }
        clientUpdateUi.showUpdateUnchecked();
        if (serverRefs.serverUrlCombo != null) {
            RecentValuesHelper.attachTextChangeListener(serverRefs.serverUrlCombo, this::saveCloudConfig);
            java.awt.Component serverEditor = serverRefs.serverUrlCombo.getEditor().getEditorComponent();
            serverEditor.addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    saveCloudConfig();
                }
            });
        }

        relayProxyUi.bindRelayProxyListeners();
        clientIdUi.bindListeners();
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                // 排到事件佇列後面，等原生視窗與工作列按鈕都建立好再重設圖示。
                SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(App.this::reapplyFrameIconsAfterShown));
            }

            @Override
            public void windowClosing(WindowEvent e) {
                handleCloseRequest();
            }
        });
    }

    /** 按 ✕：依「記住的選擇」直接做，否則先問結束還是最小化。 */
    void handleCloseRequest() {
        CloseAction remembered = appConfig == null
                ? CloseAction.ASK
                : CloseAction.fromId(appConfig.closeAction);
        if (remembered == CloseAction.EXIT) {
            exitApplication();
            return;
        }
        if (remembered == CloseAction.MINIMIZE) {
            minimizeWindow();
            return;
        }
        CloseChoiceDialog.Result choice = CloseChoiceDialog.show(this);
        if (choice.action == null) {
            return;
        }
        if (choice.remember) {
            setCloseAction(choice.action);
        }
        if (choice.action == CloseAction.EXIT) {
            exitApplication();
        } else {
            minimizeWindow();
        }
    }

    private void setCloseAction(CloseAction action) {
        if (appConfig != null) {
            appConfig.closeAction = action.id();
        }
        if (serverRefs.closeActionCombo != null) {
            boolean previous = suppressConfigSave;
            suppressConfigSave = true;
            try {
                serverRefs.closeActionCombo.setSelectedItem(action.label());
            } finally {
                suppressConfigSave = previous;
            }
        }
        saveCloudConfig();
    }

    /** ✕ 選「最小化」：縮到工作列／Dock，程式、排程與連線照常執行（#1640 取代收成桌鐘）。 */
    private void minimizeWindow() {
        setExtendedState(getExtendedState() | java.awt.Frame.ICONIFIED);
    }

    /** 真正結束：存檔、停掉排程與心跳、關閉視窗並結束行程。 */
    void exitApplication() {
        saveCloudConfig();
        pluginManager.stopAll();
        shutdownPluginHostServices();
        shutdownPeers();
        relayProxyService.stop();
        if (countdownTimer != null) {
            countdownTimer.stop();
        }
        schedulerService.shutdown();
        dispose();
        System.exit(0);
    }

    /** #1809 「設定 → 外觀」主題選單：存設定檔，下次啟動套用；和目前不同時提示可立即重啟。 */
    private void bindUiThemeCombo() {
        if (serverRefs.uiThemeCombo == null) {
            return;
        }
        serverRefs.uiThemeCombo.addActionListener(e -> {
            if (suppressConfigSave) {
                return;
            }
            Object selected = serverRefs.uiThemeCombo.getSelectedItem();
            com.example.ui.UiTheme.Mode mode = com.example.ui.UiTheme.Mode.fromId(
                    selected == null ? null : selected.toString());
            if (appConfig != null) {
                appConfig.uiTheme = mode.id();
            }
            PanelFactory.showUiThemeRestart(serverRefs, mode != com.example.ui.UiTheme.current());
            saveCloudConfig();
        });
        if (serverRefs.uiThemeRestartButton != null) {
            serverRefs.uiThemeRestartButton.addActionListener(e -> requestPluginRelaunch());
        }
    }

    private void applyUiThemeSelection(ConfigPersistenceService.CloudConfig config) {
        if (serverRefs.uiThemeCombo == null) {
            return;
        }
        boolean previous = suppressConfigSave;
        suppressConfigSave = true;
        try {
            com.example.ui.UiTheme.Mode mode = com.example.ui.UiTheme.Mode.fromId(config == null ? null : config.uiTheme);
            serverRefs.uiThemeCombo.setSelectedItem(mode.label());
            PanelFactory.showUiThemeRestart(serverRefs, mode != com.example.ui.UiTheme.current());
        } finally {
            suppressConfigSave = previous;
        }
    }

    private void bindCloseActionCombo() {
        if (serverRefs.closeActionCombo == null) {
            return;
        }
        serverRefs.closeActionCombo.addActionListener(e -> {
            if (suppressConfigSave) {
                return;
            }
            Object selected = serverRefs.closeActionCombo.getSelectedItem();
            if (appConfig != null) {
                appConfig.closeAction =
                        CloseAction.fromLabel(selected == null ? null : selected.toString()).id();
            }
            saveCloudConfig();
        });
    }

    private void applyCloseActionSelection(ConfigPersistenceService.CloudConfig config) {
        if (serverRefs.closeActionCombo == null) {
            return;
        }
        boolean previous = suppressConfigSave;
        suppressConfigSave = true;
        try {
            serverRefs.closeActionCombo.setSelectedItem(
                    CloseAction.fromId(config == null ? null : config.closeAction).label());
        } finally {
            suppressConfigSave = previous;
        }
    }

    private void loadPersistedConfig() {
        suppressConfigSave = true;
        try {
            ConfigPersistenceService.CloudConfig config = configPersistenceService.loadConfig(this::appendLog);
            applyServerConfig(config);
            appConfig = config;
            com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
            if (schedule != null) {
                schedule.loadConfigToUi(config);
            }
            applyWindowLayout(config);
            applyCheckInUiSelection(config);
            applyPluginSelection(config);
            applyCloseActionSelection(config);
            applyUiThemeSelection(config);
            applyHomeIllustrationRotation(config);
            UiFonts.setRememberedOpenDirectory(config.lastOpenDirectory);
        } finally {
            suppressConfigSave = false;
            configLoaded = true;
        }
        UiFonts.setOpenDirectoryListener(this::rememberOpenDirectory);
        clientUpdateUi.startupFetchPluginManifest();
    }

    private void rememberOpenDirectory(java.nio.file.Path dir) {
        if (appConfig == null || dir == null) {
            return;
        }
        appConfig.lastOpenDirectory = dir.toString();
        saveCloudConfig();
    }

    private void applyServerConfig(ConfigPersistenceService.CloudConfig config) {
        if (serverRefs.serverUrlCombo != null && config.serverUrl != null) {
            CloudEndpointSettings.setServerUrl(config.serverUrl);
            RecentValuesHelper.applyHistory(serverRefs.serverUrlCombo, config.recentServerUrls, config.serverUrl);
            if (!serverHistoryMenuBound) {
                RecentValuesHelper.bindHistoryMenu(
                        serverRefs.serverUrlCombo, config.recentServerUrls, this::saveCloudConfig);
                serverHistoryMenuBound = true;
            }
        }
        String persistedClientId = config.clientId == null ? "" : config.clientId;
        titleClientId = persistedClientId;
        refreshWindowTitle();
        heartbeatService.setClientId(persistedClientId);
        if (serverRefs.clientIdCombo != null) {
            com.example.ui.RecentValuesHelper.applyHistory(
                    serverRefs.clientIdCombo, config.recentClientIds, persistedClientId);
            if (!clientIdHistoryMenuBound) {
                com.example.ui.RecentValuesHelper.bindHistoryMenu(
                        serverRefs.clientIdCombo, config.recentClientIds, this::saveCloudConfig);
                clientIdHistoryMenuBound = true;
            }
        }
        clientIdUi.applyFromConfig(persistedClientId);
        if (serverRefs.heartbeatTokenField != null && config.heartbeatToken != null) {
            serverRefs.heartbeatTokenField.setText(config.heartbeatToken);
            heartbeatService.setHeartbeatToken(config.heartbeatToken);
        }
        if (serverRefs.enableServerCheckBox != null) {
            serverRefs.enableServerCheckBox.setSelected(config.enableServer);
        }
        if (serverRefs.trustAllSslCheckBox != null) {
            serverRefs.trustAllSslCheckBox.setSelected(config.trustAllSsl);
            heartbeatService.setTrustAllSsl(config.trustAllSsl);
            relayProxyService.setTrustAllSsl(config.trustAllSsl);
            CloudEndpointSettings.setTrustAllSsl(config.trustAllSsl);
        }
        heartbeatService.setRelayCapable(peerFeature() != null);
        relayProxyUi.applyRelayConfig(config);
        // 好友與傳檔外掛（有裝才有）套用最愛、大頭照、狀態與內網迷你伺服器設定。
        com.example.plugin.host.PeerFeature peers = peerFeature();
        if (peers != null) {
            peers.applyConfig(config);
        }
        applyCharacterThemeSelection(config);
        ignoredUpdateDigest = config.ignoredUpdateDigest == null ? "" : config.ignoredUpdateDigest;
        lastUpdateCheckAt = AppClientUpdateUi.parseUpdateCheckAt(config.lastUpdateCheckAt);
        lastUpdateCheckMinute = lastUpdateCheckAt == null ? "" : AppClientUpdateUi.formatCheckMinute(lastUpdateCheckAt);
        clientUpdateUi.refreshLastCheckLabel();
        syncCloudConnectionFieldsEnabled();
    }

    private void applyCharacterThemeSelection(ConfigPersistenceService.CloudConfig config) {
        applyCharacterTheme(CharacterTheme.fromId(config == null ? null : config.characterTheme), false);
    }

    private void applyCheckInUiSelection(ConfigPersistenceService.CloudConfig config) {
        boolean visible = config == null || config.checkInUiVisible;
        if (serverRefs.checkInUiVisibleSwitch != null) {
            boolean previous = suppressConfigSave;
            suppressConfigSave = true;
            try {
                serverRefs.checkInUiVisibleSwitch.setSelected(visible);
            } finally {
                suppressConfigSave = previous;
            }
        }
        applyCheckInUiVisibility(visible, false);
    }

    /** 雲端連線中鎖定連線參數，避免執行中誤改（裝置 ID 可隨時改並立即套用心跳） */
    private void syncCloudConnectionFieldsEnabled() {
        if (serverRefs.enableServerCheckBox == null) return;
        boolean cloudOn = serverRefs.enableServerCheckBox.isSelected();
        if (serverRefs.heartbeatTokenField != null) {
            serverRefs.heartbeatTokenField.setEnabled(!cloudOn);
        }
        if (serverRefs.serverUrlCombo != null) {
            RecentValuesHelper.setEnabled(serverRefs.serverUrlCombo, !cloudOn);
        }
        if (serverRefs.trustAllSslCheckBox != null) {
            serverRefs.trustAllSslCheckBox.setEnabled(!cloudOn);
        }
    }


    /** 把目前裝置 ID 寫進主視窗標題列與 {@code JFrame} 標題，變更後立刻更新。 */
    void refreshWindowTitle() {
        String clientId = titleClientId;
        WindowChrome.setWindowTitle(this, AppBranding.windowTitle(AppVersion.displayLabel(), clientId));
    }

    void syncTitleFromHeartbeat() {
        titleClientId = heartbeatService.getClientId() == null ? "" : heartbeatService.getClientId();
        refreshWindowTitle();
    }

    boolean isSuppressConfigSave() {
        return suppressConfigSave;
    }

    void runWithSuppressConfigSave(Runnable action) {
        boolean previous = suppressConfigSave;
        suppressConfigSave = true;
        try {
            action.run();
        } finally {
            suppressConfigSave = previous;
        }
    }





    /** 底部狀態列的安靜提示：不彈窗、不出聲，幾秒後自動換回平常的連線狀態。 */
    void showQuietNotice(String text) {
        WindowChrome.setStatusText(this, text, false);
        if (quietNoticeTimer != null) {
            quietNoticeTimer.stop();
        }
        quietNoticeTimer = new Timer(QUIET_NOTICE_MS, e -> {
            quietNoticeTimer.stop();
            refreshMainStatusBar();
        });
        quietNoticeTimer.setRepeats(false);
        quietNoticeTimer.start();
    }


    void saveCloudConfig() {
        ConfigPersistenceService.Snapshot snapshot = captureCloudConfig();
        if (snapshot != null) {
            configPersistenceService.write(snapshot, null);
        }
    }

    /**
     * #1751 外掛設定頁的勾選與「工具」頁的釘選：在 EDT 擷取設定（讀畫面元件），寫檔丟到外掛背景執行緒。
     * 寫入有序號，比較舊的快照不會蓋掉之後在 EDT 同步寫的新設定。
     */
    void saveCloudConfigInBackground() {
        ConfigPersistenceService.Snapshot snapshot = captureCloudConfig();
        if (snapshot != null) {
            pluginLoadExecutor.execute(() -> configPersistenceService.write(snapshot, null));
        }
    }

    /** EDT：把畫面上的設定收進設定檔物件並轉成要寫的內容；還不能存時回 null。 */
    private ConfigPersistenceService.Snapshot captureCloudConfig() {
        if (suppressConfigSave || serverRefs.serverUrlCombo == null || !configLoaded) return null;

        ConfigPersistenceService.CloudConfig config = appConfig;
        com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
        if (schedule != null) {
            schedule.readConfigFromUi(config);
        }
        config.serverUrl = RecentValuesHelper.getValue(serverRefs.serverUrlCombo);
        CloudEndpointSettings.setServerUrl(config.serverUrl);
        ConfigPersistenceService.pushRecent(config.recentServerUrls, config.serverUrl);
        if (serverRefs.heartbeatTokenField != null) {
            config.heartbeatToken = new String(serverRefs.heartbeatTokenField.getPassword());
        }
        config.enableServer = serverRefs.enableServerCheckBox != null
                && serverRefs.enableServerCheckBox.isSelected();
        config.trustAllSsl = serverRefs.trustAllSslCheckBox != null
                && serverRefs.trustAllSslCheckBox.isSelected();
        clientIdUi.captureInto(config);
        if (config.clientId != null && !config.clientId.isBlank()) {
            ConfigPersistenceService.pushRecent(config.recentClientIds, config.clientId);
        }
        relayProxyUi.captureRelayConfigInto(config);
        com.example.plugin.host.PeerFeature peers = peerFeature();
        if (peers != null) {
            peers.captureConfig(config);
        }
        captureWindowLayoutInto(config);
        config.ignoredUpdateDigest = ignoredUpdateDigest;
        config.lastUpdateCheckAt = lastUpdateCheckAt == null
                ? ""
                : lastUpdateCheckAt.withNano(0).toString();
        if (serverRefs.checkInUiVisibleSwitch != null) {
            config.checkInUiVisible = serverRefs.checkInUiVisibleSwitch.isSelected();
        }
        if (serverRefs.closeActionCombo != null) {
            Object closeSelected = serverRefs.closeActionCombo.getSelectedItem();
            config.closeAction = CloseAction.fromLabel(
                    closeSelected == null ? null : closeSelected.toString()).id();
        }
        if (pluginPreferencesApplied) {
            config.disabledPlugins = new ArrayList<>(pluginManager.disabledIds());
            config.pinnedNavPluginIds = new ArrayList<>(pinnedNavPluginIds);
            if (serverRefs.pluginSettingsPanel != null) {
                config.pluginListFilter = serverRefs.pluginSettingsPanel.stateFilter().id();
            }
        }
        return configPersistenceService.snapshot(config);
    }

    /** 設定頁「啟用雲端連線」是否勾著（設定檔的值，不管好友外掛有沒有裝）。 */
    boolean isCloudChecked() {
        return serverRefs.enableServerCheckBox != null && serverRefs.enableServerCheckBox.isSelected();
    }

    /**
     * 雲端連線是否開啟：只看設定頁「啟用連線」，跟好友外掛無關。
     * 沒勾選時不送心跳、不接即時推送、不取插圖圖庫，也不給外掛雲端網址；
     * 更新檢查改直連 GitHub。
     */
    boolean isCloudEnabled() {
        return isCloudChecked();
    }

    /** 主程式的心跳出入口；尚未連線時 {@link HeartbeatService#active()} 為 false。 */
    com.example.plugin.host.HeartbeatPort heartbeatPort() {
        return heartbeatService;
    }

    private boolean peersTransferBusy() {
        com.example.plugin.host.PeerFeature peers = peerFeature();
        return peers != null && peers.transferBusy();
    }

    private void shutdownPeers() {
        heartbeatService.stopHeartbeat();
        com.example.plugin.host.PeerFeature peers = peerFeature();
        if (peers != null) {
            peers.shutdown();
        }
    }

    /** 下載更新時的連線資訊：有開雲端連線才帶雲端網址（可走中繼代抓），否則只直連 GitHub。 */
    com.example.service.ClientUpdateDownloader.Source updateSource() {
        final boolean trust = serverRefs.trustAllSslCheckBox != null && serverRefs.trustAllSslCheckBox.isSelected();
        final java.net.http.HttpClient client = com.example.service.CloudHttp.buildHttpClient(trust);
        return new com.example.service.ClientUpdateDownloader.Source() {
            @Override
            public java.net.http.HttpClient client() {
                return client;
            }

            @Override
            public String url() {
                String url = currentCloudServerUrl();
                return url == null ? "" : url;
            }

            @Override
            public String workerId() {
                return titleClientId;
            }

            @Override
            public boolean active() {
                return isCloudEnabled() && heartbeatPort().active();
            }
        };
    }

    private void applyHeartbeatTokenFromUI() {
        if (serverRefs.heartbeatTokenField != null) {
            char[] tokenChars = serverRefs.heartbeatTokenField.getPassword();
            if (tokenChars.length > 0) {
                heartbeatService.setHeartbeatToken(new String(tokenChars));
            }
        }
    }

    private void startHeartbeatService() {
        if (!isCloudChecked()) {
            return;
        }
        if (!clientIdUi.canEnableCloudFromUi() && !heartbeatService.hasClientId()) {
            return;
        }
        clientIdUi.applyFromUi(false);
        if (!heartbeatService.hasClientId()) {
            return;
        }
        String serverUrl = serverRefs.serverUrlCombo == null ? "" : RecentValuesHelper.getValue(serverRefs.serverUrlCombo);
        if (serverUrl.isEmpty()) {
            return;
        }
        CloudEndpointSettings.setServerUrl(serverUrl);
        applyHeartbeatTokenFromUI();
        saveCloudConfig();
        heartbeatService.startHeartbeat(serverUrl, this::appendLog, isOk -> {
            SwingUtilities.invokeLater(() -> {
                if (!isCloudChecked()) {
                    if (serverRefs.heartbeatStatusLabel != null) {
                        serverRefs.heartbeatStatusLabel.setText("[離線] 未連線 (已停用)");
                        serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
                    }
                    return;
                }
                LocalTime now = LocalTime.now();
                if (isOk) {
                    lastHeartbeatOk = now;
                    if (serverRefs.heartbeatStatusLabel != null) {
                        serverRefs.heartbeatStatusLabel.setText(HeartbeatStatusText.connected(now));
                        serverRefs.heartbeatStatusLabel.setForeground(NightTheme.MUTED);
                    }
                } else if (serverRefs.heartbeatStatusLabel != null) {
                    serverRefs.heartbeatStatusLabel.setText(heartbeatService.isLocalNetworkOutage()
                            ? HeartbeatStatusText.localNetworkDown()
                            : HeartbeatStatusText.disconnected(lastHeartbeatOk));
                    serverRefs.heartbeatStatusLabel.setForeground(ALERT_RED);
                }
                refreshMainStatusBar();
            });
        });
    }

    /** 沒有打卡執行中、10 分鐘內沒有排程、沒有傳檔進度視窗：才適合自動重啟更新。 */
    boolean isIdleForUpdate() {
        return UpdateIdlePolicy.isIdle(schedulerService.getAllTasks(), LocalDateTime.now())
                && !TransferProgressDialog.isAnyActive()
                && !peersTransferBusy();
    }

    void restartAfterUpdate() {
        Runnable exit = () -> {
            try {
                saveCloudConfig();
                pluginManager.stopAll();
                shutdownPluginHostServices();
                shutdownPeers();
                relayProxyService.stop();
            } catch (Exception ex) {
                appendLog("[更新] 關閉前提示：" + ex.getMessage());
            }
            System.exit(0);
        };
        if (SwingUtilities.isEventDispatchThread()) {
            exit.run();
        } else {
            SwingUtilities.invokeLater(exit);
        }
    }

    private void onSlotStateChanged() {
        com.example.plugin.host.ScheduleFeature schedule = scheduleFeature();
        if (schedule != null) {
            schedule.refreshSlotCards();
            schedule.persistTasks();
        }
    }



    private static final int MAX_SYSTEM_LOG_LINES = 500;

    void appendLog(String message) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        String timestamp = LocalDateTime.now().format(formatter);
        String logMessage = "[" + timestamp + "] " + message;
        SwingUtilities.invokeLater(() -> {
            logRefs.logTextArea.append(logMessage + "\n");
            trimSystemLogToMaxLines();
            logRefs.logTextArea.setCaretPosition(logRefs.logTextArea.getDocument().getLength());
        });
        System.out.println(logMessage);
    }

    private void trimSystemLogToMaxLines() {
        String text = logRefs.logTextArea.getText();
        int lineCount = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lineCount++;
            }
        }
        if (lineCount <= MAX_SYSTEM_LOG_LINES) {
            return;
        }
        int toRemove = lineCount - MAX_SYSTEM_LOG_LINES;
        int cut = 0;
        for (int removed = 0; removed < toRemove && cut < text.length(); cut++) {
            if (text.charAt(cut) == '\n') {
                removed++;
            }
        }
        if (cut < text.length()) {
            logRefs.logTextArea.setText(text.substring(cut + 1));
        }
    }

    public static void main(String[] args) {
        // #1809 外觀主題要在任何視窗／元件類別載入前選好（顏色常數在載入時決定）。
        com.example.ui.UiTheme.select(com.example.ui.UiThemePreference.read(
                com.example.ui.UiThemePreference.defaultConfigPath()));
        // 必須在 Taskbar／第一個視窗建立工具箱之前，選單列與 Dock 才吃得到名稱。
        AppBranding.installPlatformName();
        // macOS：改走 Metal 繪圖管線，避免預設 OpenGL 下字零星消失（必須在 AWT 初始化前）
        com.example.ui.MacGraphicsWorkaround.apply();
        // macOS：盡早設定 Dock icon（需在建立視窗前）
        Image dockIcon = loadAppIcon();
        if (dockIcon != null) {
            try {
                if (Taskbar.isTaskbarSupported()) {
                    Taskbar taskbar = Taskbar.getTaskbar();
                    if (taskbar.isSupported(Taskbar.Feature.ICON_IMAGE)) {
                        taskbar.setIconImage(dockIcon);
                    }
                }
            } catch (Exception ignored) {}
        }
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            App app = new App();
            app.setVisible(true);
            SwingUtilities.invokeLater(app::reapplyFrameIconsAfterShown);
        });
    }
}
