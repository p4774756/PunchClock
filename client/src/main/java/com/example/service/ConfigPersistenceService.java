package com.example.service;

import com.example.BuildInfo;
import com.example.PeerFileRules;
import com.example.ui.TaskEditDialog;
import com.example.ui.hud.CharacterTheme;
import com.example.ui.hud.HomeIllustration;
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
    /** 視窗透明度上限（再高會點不到控制項）；0 表示完全不透明。 */
    public static final int MAX_WINDOW_TRANSPARENCY_PERCENT = 60;

    public static class SlotSettings {
        public boolean enabled = true;
        public int hour = 9;
        public int minute = 0;
        public boolean useRandomOffset = true;
    }

    public static class CloudConfig {
        public String serverUrl = "http://localhost:3000";
        public String clientId = "company-worker";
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
        public String browserChoice = TaskEditDialog.BROWSER_OPTIONS[0];
        public boolean weekdaysOnly = true;
        /**
         * 不上班打卡的日期（yyyy-MM-dd）。這些日子不排程，時分維持原設定。
         * 早於今天的日期會在載入或重算時清掉。
         */
        public List<String> skipDates = new ArrayList<>();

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
        /** 迷你橫條／指針桌鐘模式（#274、#1207） */
        public boolean miniMode = false;
        /** 收合指針桌鐘是否置頂（#1207） */
        public boolean miniAlwaysOnTop = false;
        /**
         * 使用者拉過的收合指針桌鐘尺寸（0 表示用預設 268×300）。
         * 與展開視窗的 windowWidth／windowHeight 分開記，互不覆蓋。
         */
        public int miniWindowWidth = 0;
        public int miniWindowHeight = 0;
        /**
         * 視窗透明度百分比：0 為不透明，最高 {@link #MAX_WINDOW_TRANSPARENCY_PERCENT}。
         * 實際不透明度為 100% 減去此值（最透明仍保留 40%）。
         */
        public int windowTransparencyPercent = 0;

        /** 標為最愛的好友裝置 ID；好友列表會排在最上面。 */
        public List<String> favoritePeers = new ArrayList<>();

        /** 自訂好友列表狀態（最多 20 字）；隨心跳上傳。 */
        public String statusText = "";

        /** 上次選檔的資料夾。下次開啟選檔面板時從這裡開始。 */
        public String lastOpenDirectory = "";

        /** 是否使用 ~/.punchclock/avatar.jpg 作為訊息大頭照 */
        public boolean customAvatar = false;

        /** 是否使用 ~/.punchclock/background.jpg 作為程式視窗背景 */
        public boolean customBackground = false;
        /** 背景圖模糊 0–100（0 為清晰） */
        public int backgroundBlurPercent = 0;
        /** 背景圖不透明度 0–100（100 為最清楚） */
        public int backgroundOpacityPercent = WindowBackground.DEFAULT_OPACITY_PERCENT;

        /** 中繼 Proxy：讓同事透過你連到 Server */
        public boolean relayEnabled = false;
        public int relayPort = 8888;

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

        /** 首頁全幅插畫：{@code b} 夜晚房間、{@code c} 頂樓泳池。 */
        public String homeIllustration = HomeIllustration.DEFAULT.id();

        /** 是否顯示打卡相關介面（排程分頁、首頁摘要等）；隱藏時背景排程仍會執行。 */
        public boolean checkInUiVisible = true;

        /** 外觀：Dock／工作列圖示改用泳裝角色（B 款）；預設關閉。 */
        public boolean dockIconSwimsuit = false;

        /** 是否顯示私房相簿分頁；預設關閉。 */
        public boolean privateAlbumVisible = false;
        /** 私房相簿圖片資料夾；空白表示 {@code ~/.sklbaby/album/}。 */
        public String privateAlbumDirectory = "";
        /** 首頁相簿輪播間隔（秒）；0 表示僅開啟 App 或按換圖時換圖。 */
        public int homeAlbumRotateSeconds = 30;
        /** 首頁相簿輪播是否隨機順序。 */
        public boolean homeAlbumRotateRandom = false;
        /** 使用者在「設定 → 外掛」關閉的外掛 id（隱藏分頁入口）；空清單表示全部顯示。 */
        public List<String> disabledPlugins = new ArrayList<>();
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

    public ConfigPersistenceService() {
        this(defaultConfigPath());
    }

    /** 供單元測試注入自訂路徑 */
    public ConfigPersistenceService(Path savePath) {
        this.gson = new GsonBuilder().setPrettyPrinting().create();
        this.savePath = savePath;
        try {
            Path parent = savePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException e) {
            System.err.println("[警告] 無法建立設定目錄: " + savePath.getParent());
        }
    }

    private static Path defaultConfigPath() {
        String userHome = System.getProperty("user.home", ".");
        return Paths.get(userHome, SAVE_DIR, SAVE_FILE);
    }

    public void saveConfig(CloudConfig config, Consumer<String> logger) {
        if (config == null) return;
        try {
            com.google.gson.JsonObject json = com.google.gson.JsonParser.parseString(gson.toJson(config))
                    .getAsJsonObject();
            json.remove("characterTheme");
            // 自訂程式背景已移除。舊檔仍讀得進來，但新版存檔不再把它寫成啟用。
            json.addProperty("customBackground", false);
            Files.writeString(savePath, gson.toJson(json));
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
        if (config.serverUrl == null || config.serverUrl.isBlank()) {
            config.serverUrl = "http://localhost:3000";
        }
        if (config.clientId == null || config.clientId.isBlank()) {
            config.clientId = "company-worker";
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
        if (config.browserChoice == null || config.browserChoice.isBlank()) {
            config.browserChoice = TaskEditDialog.BROWSER_OPTIONS[0];
        } else {
            config.browserChoice = TaskEditDialog.normalizeBrowserChoice(config.browserChoice);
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
        config.windowTransparencyPercent = clampWindowTransparencyPercent(config.windowTransparencyPercent);
        config.backgroundBlurPercent = WindowBackground.clampBlurPercent(config.backgroundBlurPercent);
        config.backgroundOpacityPercent = WindowBackground.clampOpacityPercent(config.backgroundOpacityPercent);
        config.relayPort = RelayProxyService.clampPort(config.relayPort);
        config.ignoredUpdateDigest = BuildInfo.normalizeDigest(config.ignoredUpdateDigest);
        config.characterTheme = CharacterTheme.fromId(config.characterTheme).id();
        config.homeIllustration = HomeIllustration.fromId(config.homeIllustration).id();
        config.lastUpdateCheckAt = normalizeUpdateCheckAt(config.lastUpdateCheckAt);
        config.statusText = PeerFileRules.sanitizeStatusText(config.statusText);
        if (config.privateAlbumDirectory == null) {
            config.privateAlbumDirectory = "";
        } else {
            config.privateAlbumDirectory = config.privateAlbumDirectory.trim();
        }
        config.homeAlbumRotateSeconds = normalizeHomeAlbumRotateSeconds(config.homeAlbumRotateSeconds);
        config.disabledPlugins = normalizePluginIds(config.disabledPlugins);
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

    public static int normalizeHomeAlbumRotateSeconds(int seconds) {
        if (seconds == 0 || seconds == 15 || seconds == 30 || seconds == 60) {
            return seconds;
        }
        return 30;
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

    public static int clampWindowTransparencyPercent(int percent) {
        if (percent < 0) {
            return 0;
        }
        if (percent > MAX_WINDOW_TRANSPARENCY_PERCENT) {
            return MAX_WINDOW_TRANSPARENCY_PERCENT;
        }
        return percent;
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
