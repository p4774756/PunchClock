package com.example.service;

import com.example.BuildInfo;
import com.example.PeerFileRules;
import com.example.ui.BrowserChoices;
import com.example.ui.hud.CharacterTheme;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * 雲端連線與打卡槽位設定持久化（~/.punchclock/config.json）
 */
public class ConfigPersistenceService {

    private static final String SAVE_DIR = ".punchclock";
    private static final String SAVE_FILE = "config.json";
    public static final int MAX_RECENT_VALUES = 10;

    public static class SlotSettings {
        public boolean enabled = true;
        public int hour = 9;
        public int minute = 0;
        public boolean useRandomOffset = true;
    }

    public static class CloudConfig {
        public String serverUrl = "http://localhost:3000";
        public String clientId = "";
        public String heartbeatToken = "punchclock-dev-secret";
        public boolean enableServer = false;
        /** 信任所有 SSL 憑證（僅本機除錯；預設關閉） */
        public boolean trustAllSsl = false;

        /** 共用打卡設定 */
        public String targetUrl = "https://www.msn.com/zh-tw";
        public String buttonId = "finance";
        public List<String> recentTargetUrls = new ArrayList<>();
        public List<String> recentButtonIds = new ArrayList<>();
        public List<String> recentServerUrls = new ArrayList<>();
        public List<String> recentClientIds = new ArrayList<>();
        public String browserChoice = BrowserChoices.BROWSER_OPTIONS[0];
        public boolean weekdaysOnly = true;
        /**
         * 不上班打卡的日期（yyyy-MM-dd）。這些日子不排程，時分維持原設定。
         * 早於今天的日期會在載入或重算時清掉。
         */
        public List<String> skipDates = new ArrayList<>();
        /**
         * 跳過日期是否已經帶入過台灣國定假日，或使用者已經自己確認過跳過日期。
         * 為 false 且跳過日期是空的時候，定時工作會先帶入今天以後的台灣國定假日一次；
         * 之後即使清單是空的（例如使用者清除全部、或日期都過期了）也不會再自動帶入。
         */
        public boolean skipDatesHolidayPrefillDone = false;

        public SlotSettings workIn = defaultWorkIn();
        /** 舊版下班排程。介面已移除，載入時會關掉，避免背景繼續打卡。 */
        public SlotSettings workOut = defaultWorkOut();

        /** 視窗位置與大小（0 或負值表示使用預設） */
        public int windowWidth = 0;
        public int windowHeight = 0;
        public int windowX = -1;
        public int windowY = -1;
        /** 舊版主視窗上下分割線；系統日誌改為分頁後不再使用，保留以免舊 config 遺失欄位。 */
        public int splitDividerLocation = -1;
        /** 上次開啟的主分頁 index（負值表示使用預設） */
        public int selectedTabIndex = -1;
        // #1640 已移除收合指針桌鐘：舊設定檔的 miniMode、miniAlwaysOnTop、miniWindowWidth、miniWindowHeight
        // 不再有對應欄位，Gson 讀取時安靜忽略，一律正常顯示主視窗；下次存檔就不會再寫出。
        /** 標為最愛的好友裝置 ID；好友列表會排在最上面。 */
        public List<String> favoritePeers = new ArrayList<>();

        /** 自訂好友列表狀態（最多 20 字）；隨心跳上傳。 */
        public String statusText = "";

        /** 上次選檔的資料夾。下次開啟選檔面板時從這裡開始。 */
        public String lastOpenDirectory = "";

        /** 是否使用 ~/.punchclock/avatar.jpg 作為訊息大頭照 */
        public boolean customAvatar = false;

        /** 中繼 Proxy：讓同事透過你連到 Server */
        public boolean relayEnabled = false;
        public int relayPort = 8888;

        /** #1297 內網迷你伺服器：預設關閉；Token 第一次啟用時產生 */
        public boolean lanHubEnabled = false;
        public int lanHubPort = 17380;
        public String lanHubToken = "";

        /** 舊版按「否」會寫入。現在不再拿來擋更新，只為了舊設定檔還讀得回來。 */
        public String ignoredUpdateDigest = "";
        /** 已停用。以前代表心跳時在背景檢查新版。設定檔仍保留這個欄位，舊檔讀得回來。 */
        public boolean checkForUpdates = true;
        /** 上次成功向伺服器確認版本的時間（ISO-8601 本地時間）。尚未檢查為空字串。 */
        public String lastUpdateCheckAt = "";
        /** 已停用。以前代表閒置時自動安裝。設定檔仍保留這個欄位。 */
        public boolean autoApplyUpdate = true;

        /**
         * 舊版角色主題 id（已移除選單；讀取時正規化成 {@code sweater}，儲存時不再寫出）。
         */
        public String characterTheme = CharacterTheme.SWEATER.id();

        /** 是否顯示打卡相關介面（排程分頁、首頁摘要等）；隱藏時背景排程仍會執行。 */
        public boolean checkInUiVisible = true;

        // #1715 已移除「泳裝角色 Dock 圖示」：舊設定檔的 dockIconSwimsuit 不再有對應欄位，
        // Gson 讀取時安靜忽略，一律使用預設 SysHelper 圖示；下次存檔就不會再寫出。

        /** 按視窗 ✕ 的行為：ask（每次詢問，預設）、exit、minimize（最小化；舊版的 mini 讀取時轉成 minimize）。 */
        public String closeAction = "ask";
        /** #1809 外觀主題：bbs（BBS 深黑，預設）或 classic（經典灰底）；舊設定檔沒有這欄就是預設。 */
        public String uiTheme = com.example.ui.UiTheme.Mode.defaultMode().id();

        /**
         * 已停用（#1621）：以前是首頁插圖自動輪播間隔（秒）。現在只有按「換圖」才換，
         * 讀取時一律正規化成 0（舊設定檔的 15／30／60 也視為關閉）。設定檔仍保留這個欄位。
         */
        public int homeAlbumRotateSeconds = 0;
        /** 按「換圖」時是否隨機挑下一張（否則照順序）。 */
        public boolean homeAlbumRotateRandom = false;
        /** #1621 上次首頁顯示的插圖 id；打開 App 時顯示同一張，不在圖庫了才退回第一張。空字串表示第一張。 */
        public String homeAlbumLastId = "";
        /** 使用者在「設定 → 外掛」關閉的外掛 id（隱藏分頁入口）；空清單表示全部顯示。 */
        public List<String> disabledPlugins = new ArrayList<>();
        /** #1676 使用者在「設定 → 外掛」按「釘選」的外掛 id；空清單（舊設定檔也一樣）表示全部收在「工具」頁。 */
        public List<String> pinnedNavPluginIds = new ArrayList<>();
        /** 「設定 → 外掛」列表的顯示過濾：all（預設）、installed、not-installed、updates；舊設定檔沒有這欄就是全部。 */
        public String pluginListFilter = com.example.ui.PluginStateFilter.ALL.id();
    }

    private static SlotSettings defaultWorkIn() {
        SlotSettings slot = new SlotSettings();
        slot.hour = 9;
        slot.minute = 0;
        return slot;
    }

    private static SlotSettings defaultWorkOut() {
        SlotSettings slot = new SlotSettings();
        slot.hour = 18;
        slot.minute = 0;
        return slot;
    }

    private final Gson gson;
    private final Path savePath;
    /** 啟動時設定檔是否已經存在（舊使用者）；首頁插圖升級轉移用（#1368）。 */
    private final boolean existedAtStartup;

    public ConfigPersistenceService() {
        this(defaultConfigPath());
    }

    /** 供單元測試注入自訂路徑 */
    public ConfigPersistenceService(Path savePath) {
        this.gson = new GsonBuilder().setPrettyPrinting().create();
        this.savePath = savePath;
        this.existedAtStartup = savePath != null && Files.exists(savePath);
        try {
            Path parent = savePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            System.err.println("[警告] 無法建立設定目錄: " + savePath.getParent());
        }
    }

    public boolean existedAtStartup() {
        return existedAtStartup;
    }

    private static Path defaultConfigPath() {
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, SAVE_DIR, SAVE_FILE);
    }

    public void saveConfig(CloudConfig config, Consumer<String> logger) {
        if (config == null) return;
        write(snapshot(config), logger);
    }

    /** #1751 要寫入設定檔的內容（已序列化）與先後序號；可在 EDT 取得、交給背景執行緒寫。 */
    public static final class Snapshot {
        final String json;
        final long seq;

        Snapshot(String json, long seq) {
            this.json = json;
            this.seq = seq;
        }
    }

    private final java.util.concurrent.atomic.AtomicLong snapshotSeq = new java.util.concurrent.atomic.AtomicLong();
    private long writtenSeq;

    /** 把設定序列化成要寫的內容（不碰磁碟）；config 為 null 時回 null。 */
    public Snapshot snapshot(CloudConfig config) {
        if (config == null) return null;
        com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(gson.toJson(config))
                .getAsJsonObject();
        json.remove("characterTheme");
        // #1368 私房相簿與「選一張內建插圖」已移除；舊欄位讀進來就忽略，下次存檔即清掉
        // （只是不再讀 ~/.sklbaby/album，那個資料夾裡的檔案不會被動到）。
        // 視窗透明度與自訂背景（#1303）已移除；舊設定檔的這些欄位讀進來就忽略，下次存檔即清掉。
        return new Snapshot(gson.toJson(json), snapshotSeq.incrementAndGet());
    }

    /** 寫入設定檔；比已寫入的更舊的快照直接略過（背景寫不會蓋掉之後同步寫的新內容）。可在任何執行緒呼叫。 */
    public synchronized void write(Snapshot snapshot, Consumer<String> logger) {
        if (snapshot == null || snapshot.seq <= writtenSeq) return;
        try {
            Files.writeString(savePath, snapshot.json);
            writtenSeq = snapshot.seq;
        } catch (IOException e) {
            if (logger != null) {
                logger.accept("[警告] 儲存設定失敗: " + e.getMessage());
            }
        }
    }

    public CloudConfig loadConfig(Consumer<String> logger) {
        if (!Files.exists(savePath)) {
            CloudConfig config = new CloudConfig();
            normalize(config);
            return config;
        }
        try {
            String json = Files.readString(savePath);
            if (json == null || json.isBlank()) {
                CloudConfig config = new CloudConfig();
                normalize(config);
                return config;
            }
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            CloudConfig config = gson.fromJson(root, CloudConfig.class);
            if (config == null) {
                return new CloudConfig();
            }
            if (!root.has("checkInUiVisible")) {
                config.checkInUiVisible = true;
            }
            normalize(config);
            if (logger != null) {
                logger.accept("[設定] 已載入本地設定");
            }
            return config;
        } catch (Exception e) {
            if (logger != null) {
                logger.accept("[警告] 載入設定失敗: " + e.getMessage());
            }
            return new CloudConfig();
        }
    }

    static void normalize(CloudConfig config) {
        if (config.closeAction != null && config.closeAction.trim().equalsIgnoreCase("mini")) {
            // #1640 舊版「收成桌鐘」改成「最小化」，記住的選擇照樣保留
            config.closeAction = "minimize";
        }
        if (config.closeAction == null
                || !(config.closeAction.equals("exit") || config.closeAction.equals("minimize"))) {
            config.closeAction = "ask";
        }
        if (config.serverUrl == null || config.serverUrl.isBlank()) {
            config.serverUrl = "http://localhost:3000";
        }
        if (config.clientId == null) {
            config.clientId = "";
        } else {
            config.clientId = config.clientId.trim();
        }
        if (config.heartbeatToken == null || config.heartbeatToken.isBlank()) {
            config.heartbeatToken = "punchclock-dev-secret";
        }
        if (config.targetUrl == null || config.targetUrl.isBlank()) {
            config.targetUrl = "https://www.msn.com/zh-tw";
        }
        if (config.buttonId == null || config.buttonId.isBlank()) {
            config.buttonId = "finance";
        }
        if (config.recentTargetUrls == null) {
            config.recentTargetUrls = new ArrayList<>();
        }
        if (config.recentButtonIds == null) {
            config.recentButtonIds = new ArrayList<>();
        }
        if (config.recentServerUrls == null) {
            config.recentServerUrls = new ArrayList<>();
        }
        if (config.recentClientIds == null) {
            config.recentClientIds = new ArrayList<>();
        }
        if (config.favoritePeers == null) {
            config.favoritePeers = new ArrayList<>();
        }
        if (config.lastOpenDirectory == null) {
            config.lastOpenDirectory = "";
        } else {
            config.lastOpenDirectory = config.lastOpenDirectory.trim();
        }
        seedRecentIfMissing(config.recentTargetUrls, config.targetUrl);
        seedRecentIfMissing(config.recentButtonIds, config.buttonId);
        seedRecentIfMissing(config.recentServerUrls, config.serverUrl);
        if (!config.clientId.isBlank()) {
            seedRecentIfMissing(config.recentClientIds, config.clientId);
        }
        if (config.browserChoice == null || config.browserChoice.isBlank()) {
            config.browserChoice = BrowserChoices.BROWSER_OPTIONS[0];
        } else {
            config.browserChoice = BrowserChoices.normalizeBrowserChoice(config.browserChoice);
        }
        config.weekdaysOnly = true; // 上班工具固定週一至週五排程
        normalizeSkipDates(config, LocalDate.now());
        if (config.workIn == null) {
            config.workIn = defaultWorkIn();
        }
        if (config.workOut == null) {
            config.workOut = defaultWorkOut();
        }
        normalizeSlot(config.workIn, defaultWorkIn());
        normalizeSlot(config.workOut, defaultWorkOut());
        config.workOut.enabled = false;
        config.relayPort = RelayProxyService.clampPort(config.relayPort);
        config.lanHubPort = LanHubSettings.clampPort(config.lanHubPort);
        if (config.lanHubToken == null || !LanHubSettings.isValidToken(config.lanHubToken)) {
            config.lanHubToken = "";
        }
        config.ignoredUpdateDigest = BuildInfo.normalizeDigest(config.ignoredUpdateDigest);
        config.characterTheme = CharacterTheme.fromId(config.characterTheme).id();
        config.lastUpdateCheckAt = normalizeUpdateCheckAt(config.lastUpdateCheckAt);
        config.statusText = PeerFileRules.sanitizeStatusText(config.statusText);
        config.homeAlbumRotateSeconds = normalizeHomeAlbumRotateSeconds(config.homeAlbumRotateSeconds);
        config.homeAlbumLastId = config.homeAlbumLastId == null ? "" : config.homeAlbumLastId.trim();
        config.disabledPlugins = normalizePluginIds(config.disabledPlugins);
        config.pinnedNavPluginIds = normalizePluginIds(config.pinnedNavPluginIds);
        config.pluginListFilter = com.example.ui.PluginStateFilter.fromId(config.pluginListFilter).id();
    }

    /** 去掉 null、空白與重複，排序後回傳新清單，讓設定檔內容穩定。 */
    static List<String> normalizePluginIds(List<String> ids) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    out.add(id.trim());
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** #1621 不再自動輪播：任何舊值（含以前預設的 30）都視為關閉。 */
    public static int normalizeHomeAlbumRotateSeconds(int seconds) {
        return 0;
    }

    /** 讀不回來的時間清成空字串，避免畫面顯示壞掉的紀錄。 */
    static String normalizeUpdateCheckAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        try {
            return LocalDateTime.parse(raw.trim()).withNano(0).toString();
        } catch (DateTimeParseException e) {
            return "";
        }
    }

    /**
     * 跳過日期正規化：去掉空白與無法解析的值、去掉今天以前的日期、去重並由舊到新排序。
     */
    public static void normalizeSkipDates(CloudConfig config, LocalDate today) {
        TreeSet<LocalDate> kept = new TreeSet<>();
        if (config.skipDates != null) {
            for (String value : config.skipDates) {
                LocalDate date = parseSkipDate(value);
                if (date != null && !date.isBefore(today)) {
                    kept.add(date);
                }
            }
        }
        config.skipDates = new ArrayList<>();
        for (LocalDate date : kept) {
            config.skipDates.add(date.toString());
        }
    }

    public static List<LocalDate> skipDates(CloudConfig config) {
        List<LocalDate> dates = new ArrayList<>();
        if (config == null || config.skipDates == null) {
            return dates;
        }
        for (String value : config.skipDates) {
            LocalDate date = parseSkipDate(value);
            if (date != null) {
                dates.add(date);
            }
        }
        return dates;
    }

    private static LocalDate parseSkipDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static void normalizeSlot(SlotSettings slot, SlotSettings defaults) {
        if (slot.hour < 0 || slot.hour > 23) {
            slot.hour = defaults.hour;
        }
        if (slot.minute < 0 || slot.minute > 59) {
            slot.minute = defaults.minute;
        }
    }

    public static void pushRecent(List<String> list, String value) {
        pushRecent(list, value, MAX_RECENT_VALUES);
    }

    public static void pushRecent(List<String> list, String value, int max) {
        if (list == null || value == null || value.isBlank()) {
            return;
        }
        String trimmed = value.trim();
        list.removeIf(trimmed::equals);
        list.add(0, trimmed);
        while (list.size() > max) {
            list.remove(list.size() - 1);
        }
    }

    private static void seedRecentIfMissing(List<String> list, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String trimmed = value.trim();
        if (!list.contains(trimmed)) {
            list.add(0, trimmed);
        }
        while (list.size() > MAX_RECENT_VALUES) {
            list.remove(list.size() - 1);
        }
    }

    public Path getSavePath() {
        return savePath;
    }
}
