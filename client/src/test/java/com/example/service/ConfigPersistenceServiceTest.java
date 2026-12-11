package com.example.service;

import com.example.ui.BrowserChoices;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class ConfigPersistenceServiceTest {

    private Path tempDir;
    private Path configFile;
    private ConfigPersistenceService configService;

    @Before
    public void setUp() throws Exception {
        tempDir = Files.createTempDirectory("punchclock-config-test");
        configFile = tempDir.resolve("config.json");
        configService = new ConfigPersistenceService(configFile);
    }

    @After
    public void tearDown() throws Exception {
        Files.deleteIfExists(configFile);
        Files.deleteIfExists(tempDir);
    }

    @Test
    public void loadConfig_whenMissing_returnsDefaults() {
        ConfigPersistenceService.CloudConfig config = configService.loadConfig(null);
        assertEquals("http://localhost:3000", config.serverUrl);
        assertEquals("", config.clientId);
        assertEquals("punchclock-dev-secret", config.heartbeatToken);
        assertFalse(config.enableServer);
        assertEquals(9, config.workIn.hour);
        assertEquals(18, config.workOut.hour);
        assertTrue(config.weekdaysOnly);
        assertTrue(config.checkForUpdates);
        assertTrue(config.autoApplyUpdate);
        assertNotNull(config.skipDates);
        assertTrue(config.skipDates.isEmpty());
        assertTrue(config.checkInUiVisible);
    }

    @Test
    public void saveAndLoad_roundTrip() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.serverUrl = "https://example.com";
        config.clientId = "company-worker2";
        config.heartbeatToken = "prod-secret";
        config.enableServer = true;
        config.targetUrl = "https://example.com/checkin";
        config.buttonId = "#btn";
        config.browserChoice = "Google Chrome (本機已安裝)";
        config.weekdaysOnly = false; // 寫入舊值也會在 load 時被正規化為 true
        config.workIn.enabled = true;
        config.workIn.hour = 8;
        config.workIn.minute = 30;
        config.workOut.enabled = false;
        config.workOut.hour = 17;
        config.workOut.minute = 45;
        config.windowWidth = 380;
        config.windowHeight = 520;
        config.windowX = 40;
        config.windowY = 64;

        configService.saveConfig(config, null);
        assertTrue(Files.exists(configFile));

        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("https://example.com", loaded.serverUrl);
        assertEquals("company-worker2", loaded.clientId);
        assertEquals("prod-secret", loaded.heartbeatToken);
        assertTrue(loaded.enableServer);
        assertEquals("https://example.com/checkin", loaded.targetUrl);
        assertEquals("#btn", loaded.buttonId);
        assertEquals(BrowserChoices.BROWSER_OPTIONS[1], loaded.browserChoice);
        assertTrue(loaded.weekdaysOnly);
        assertEquals(8, loaded.workIn.hour);
        assertEquals(30, loaded.workIn.minute);
        assertFalse(loaded.workOut.enabled);
        assertEquals(17, loaded.workOut.hour);
        assertEquals(45, loaded.workOut.minute);
        assertEquals(380, loaded.windowWidth);
        assertEquals(520, loaded.windowHeight);
        assertEquals(40, loaded.windowX);
        assertEquals(64, loaded.windowY);
    }

    /** #1640 舊設定檔還有收合桌鐘欄位：安靜忽略、其他欄位照讀，存檔後不再寫出。 */
    @Test
    public void loadConfig_ignoresLegacyDeskClockFields() throws Exception {
        Files.writeString(configFile, "{\"miniMode\":true,\"miniAlwaysOnTop\":true,"
                + "\"miniWindowWidth\":402,\"miniWindowHeight\":450,"
                + "\"windowWidth\":420,\"windowHeight\":560,\"clientId\":\"company-worker2\"}");
        java.util.List<String> logs = new java.util.ArrayList<>();
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(logs::add);
        assertEquals("company-worker2", loaded.clientId);
        assertEquals(420, loaded.windowWidth);
        assertEquals(560, loaded.windowHeight);
        assertTrue("不該有載入失敗警告：" + logs, logs.stream().noneMatch(l -> l.contains("載入設定失敗")));
        configService.saveConfig(loaded, null);
        String saved = Files.readString(configFile);
        assertFalse(saved, saved.contains("miniMode"));
        assertFalse(saved, saved.contains("miniWindowWidth"));
        assertFalse(saved, saved.contains("miniAlwaysOnTop"));
    }

    @Test
    public void loadConfig_keepsLegacyCompanyWorkerId() throws Exception {
        Files.writeString(configFile, "{\"clientId\":\"company-worker\"}");
        assertEquals("company-worker", configService.loadConfig(null).clientId);
    }

    @Test
    public void loadConfig_fillsBlankFieldsWithDefaults() throws Exception {
        Files.writeString(configFile, "{\"serverUrl\":\"\",\"clientId\":\"\",\"heartbeatToken\":\"\",\"enableServer\":true,\"targetUrl\":\"\",\"buttonId\":\"\",\"browserChoice\":\"\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("http://localhost:3000", loaded.serverUrl);
        assertEquals("", loaded.clientId);
        assertEquals("punchclock-dev-secret", loaded.heartbeatToken);
        assertTrue(loaded.enableServer);
        assertEquals("https://www.msn.com/zh-tw", loaded.targetUrl);
        assertEquals("finance", loaded.buttonId);
        assertEquals(BrowserChoices.BROWSER_OPTIONS[0], loaded.browserChoice);
        assertEquals(9, loaded.workIn.hour);
        assertEquals(18, loaded.workOut.hour);
        assertTrue("舊設定沒有這個欄位時仍讀得到預設值，不會崩", loaded.checkForUpdates);
    }

    @Test
    public void loadConfig_legacyDesktopPetFieldsAreIgnoredHarmlessly() throws Exception {
        Files.writeString(configFile, "{"
                + "\"desktopPet\":true,"
                + "\"desktopPetEnabled\":true,"
                + "\"desktopPetCare\":true,"
                + "\"careEnabled\":false,"
                + "\"dockIconSwimsuit\":true"
                + "}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertTrue("舊欄位不可讓既有設定讀檔崩潰", loaded.checkInUiVisible);
        configService.saveConfig(loaded, null);
        ConfigPersistenceService.CloudConfig saved = configService.loadConfig(null);
        assertTrue(saved.checkInUiVisible);
        assertFalse("已移除的泳裝 Dock 圖示欄位不必再寫出（#1715）", Files.readString(configFile).contains("dockIconSwimsuit"));
        String raw = Files.readString(configFile);
        assertFalse("新存檔不必再寫入桌面寵物欄位", raw.contains("desktopPet"));
        assertFalse(raw.contains("careEnabled"));
    }

    @Test
    public void loadConfig_legacyCheckForUpdatesFieldIsIgnoredHarmlessly() throws Exception {
        Files.writeString(configFile, "{\"checkForUpdates\":false,\"lastUpdateCheckAt\":\"2026-11-07T19:43:12\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertFalse(loaded.checkForUpdates);
        assertEquals("2026-11-07T19:43:12", loaded.lastUpdateCheckAt);
        configService.saveConfig(loaded, null);
        ConfigPersistenceService.CloudConfig saved = configService.loadConfig(null);
        assertFalse(saved.checkForUpdates);
        assertEquals("2026-11-07T19:43:12", saved.lastUpdateCheckAt);
    }

    @Test
    public void saveAndLoad_lastUpdateCheckAt() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.lastUpdateCheckAt = "2026-11-07T19:43:12";
        configService.saveConfig(config, null);
        assertEquals("2026-11-07T19:43:12", configService.loadConfig(null).lastUpdateCheckAt);
    }

    @Test
    public void loadConfig_dropsUnreadableUpdateCheckAt() throws Exception {
        Files.writeString(configFile, "{\"lastUpdateCheckAt\":\"昨天\"}");
        assertEquals("", configService.loadConfig(null).lastUpdateCheckAt);
    }

    @Test
    public void pushRecent_deduplicatesAndCapsSize() {
        java.util.List<String> list = new java.util.ArrayList<>();
        ConfigPersistenceService.pushRecent(list, "a");
        ConfigPersistenceService.pushRecent(list, "b");
        ConfigPersistenceService.pushRecent(list, "a");
        assertEquals(2, list.size());
        assertEquals("a", list.get(0));
        assertEquals("b", list.get(1));

        for (int i = 0; i < 15; i++) {
            ConfigPersistenceService.pushRecent(list, "v" + i);
        }
        assertEquals(ConfigPersistenceService.MAX_RECENT_VALUES, list.size());
        assertEquals("v14", list.get(0));
    }

    @Test
    public void saveAndLoad_persistsRecentLists() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.targetUrl = "https://example.com/checkin";
        config.buttonId = "#btn";
        config.serverUrl = "https://example.com";
        config.recentTargetUrls.add("https://old.example/a");
        config.recentTargetUrls.add("https://example.com/checkin");
        config.recentButtonIds.add("#old");
        config.recentServerUrls.add("http://localhost:3000");

        configService.saveConfig(config, null);
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);

        assertEquals(2, loaded.recentTargetUrls.size());
        assertTrue(loaded.recentTargetUrls.contains("https://example.com/checkin"));
        assertEquals("#btn", loaded.buttonId);
        assertTrue(loaded.recentServerUrls.contains("http://localhost:3000"));
        assertTrue(loaded.recentServerUrls.contains("https://example.com"));
    }

    @Test
    public void saveAndLoad_persistsCustomAvatarFlag() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.customAvatar = true;
        configService.saveConfig(config, null);
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertTrue(loaded.customAvatar);
    }

    @Test
    public void loadConfig_ignoresRemovedWindowAppearanceFields() throws Exception {
        Files.writeString(configFile,
                "{\"windowTransparencyPercent\":40,\"customBackground\":true,"
                        + "\"backgroundBlurPercent\":40,\"backgroundOpacityPercent\":60,\"clientId\":\"keep-me\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("keep-me", loaded.clientId);
        configService.saveConfig(loaded, null);
        String json = Files.readString(configFile);
        assertFalse(json.contains("windowTransparencyPercent"));
        assertFalse(json.contains("customBackground"));
        assertFalse(json.contains("backgroundBlurPercent"));
        assertFalse(json.contains("backgroundOpacityPercent"));
        assertTrue(json.contains("keep-me"));
    }

    @Test
    public void saveAndLoad_persistsLastOpenDirectory() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.lastOpenDirectory = "/tmp/punchclock-downloads";
        configService.saveConfig(config, null);
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("/tmp/punchclock-downloads", loaded.lastOpenDirectory);
    }

    @Test
    public void normalize_blankLastOpenDirectoryWhenMissing() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.lastOpenDirectory = null;
        ConfigPersistenceService.normalize(config);
        assertEquals("", config.lastOpenDirectory);
    }

    @Test
    public void loadConfig_missingCharacterThemeDefaultsToSweater() throws Exception {
        Files.writeString(configFile, "{}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("sweater", loaded.characterTheme);
    }

    @Test
    public void loadConfig_unknownCharacterThemeFallsBackToSweater() throws Exception {
        Files.writeString(configFile, "{\"characterTheme\":\"pilot-v9\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("sweater", loaded.characterTheme);
    }

    @Test
    public void loadConfig_legacyOrbitalFallsBackToSweater() throws Exception {
        Files.writeString(configFile, "{\"characterTheme\":\"orbital\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("sweater", loaded.characterTheme);
    }

    @Test
    public void saveConfig_omitsCharacterTheme() throws Exception {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.characterTheme = "orbital";
        configService.saveConfig(config, null);
        String json = Files.readString(configFile);
        assertFalse(json.contains("characterTheme"));
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("sweater", loaded.characterTheme);
    }

    @Test
    public void homeAlbum_oldDefaultThirtySecondsMigratesToOffAndLastIdRoundTrips() throws Exception {
        Files.writeString(configFile, "{\"homeAlbumRotateSeconds\":30,\"homeAlbumRotateRandom\":true}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals(0, loaded.homeAlbumRotateSeconds);
        assertEquals("", loaded.homeAlbumLastId);
        assertEquals(0, new ConfigPersistenceService.CloudConfig().homeAlbumRotateSeconds);

        loaded.homeAlbumLastId = " home-b ";
        configService.saveConfig(loaded, null);
        ConfigPersistenceService.CloudConfig again = configService.loadConfig(null);
        assertEquals("home-b", again.homeAlbumLastId);
        assertEquals(0, again.homeAlbumRotateSeconds);
        assertEquals(true, again.homeAlbumRotateRandom);
    }

    @Test
    public void saveConfig_dropsRemovedPrivateAlbumAndIllustrationFields() throws Exception {
        Files.writeString(configFile, "{\"privateAlbumVisible\":true,"
                + "\"privateAlbumDirectory\":\"/tmp/album\",\"homeIllustration\":\"r2-4\","
                + "\"homeAlbumRotateSeconds\":15}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("#1621 舊的輪播間隔一律視為關閉", 0, loaded.homeAlbumRotateSeconds);
        configService.saveConfig(loaded, null);
        String json = Files.readString(configFile);
        assertFalse(json.contains("privateAlbum"));
        assertFalse(json.contains("\"homeIllustration\""));
    }

    @Test
    public void existedAtStartup_tracksWhetherConfigFileWasThere() throws Exception {
        assertEquals(Files.exists(configFile), new ConfigPersistenceService(configFile).existedAtStartup());
        Files.writeString(configFile, "{}");
        assertTrue(new ConfigPersistenceService(configFile).existedAtStartup());
    }

    @Test
    public void saveAndLoad_persistsSelectedTabIndex() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.selectedTabIndex = 2;
        configService.saveConfig(config, null);

        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals(2, loaded.selectedTabIndex);
    }

    @Test
    public void loadConfig_seedsRecentFromCurrentValues() {
        ConfigPersistenceService.CloudConfig config = configService.loadConfig(null);
        assertFalse(config.recentTargetUrls.isEmpty());
        assertTrue(config.recentTargetUrls.contains(config.targetUrl));
        assertTrue(config.recentButtonIds.contains(config.buttonId));
        assertTrue(config.recentServerUrls.contains(config.serverUrl));
    }

    @Test
    public void normalizeSkipDates_dropsPastDuplicatesAndInvalid() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.skipDates = new ArrayList<>(List.of(
                "2026-10-07", "2026-10-05", "2026-10-05", "2026-10-01", "bad", " 2026-10-06 "));
        ConfigPersistenceService.normalizeSkipDates(config, LocalDate.of(2026, 10, 5));
        assertEquals(List.of("2026-10-05", "2026-10-06", "2026-10-07"), config.skipDates);
    }

    @Test
    public void loadConfig_missingCheckInUiVisibleDefaultsToShown() throws Exception {
        Files.writeString(configFile, "{\"serverUrl\":\"http://localhost:3000\"}");
        assertTrue(configService.loadConfig(null).checkInUiVisible);
    }

    @Test
    public void loadConfig_legacyDockIconSwimsuitIsIgnoredHarmlessly() throws Exception {
        // #1715 移除泳裝 Dock 圖示後，舊設定檔殘留的 key 要能正常讀取且不報錯。
        Files.writeString(configFile, "{\"dockIconSwimsuit\":true,\"closeAction\":\"minimize\"}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals("minimize", loaded.closeAction);
        configService.saveConfig(loaded, null);
        assertFalse(Files.readString(configFile).contains("dockIconSwimsuit"));
        assertEquals("minimize", configService.loadConfig(null).closeAction);
    }

    @Test
    public void saveAndLoad_persistsCheckInUiVisible() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.checkInUiVisible = false;
        configService.saveConfig(config, null);
        assertFalse(configService.loadConfig(null).checkInUiVisible);

        config.checkInUiVisible = true;
        configService.saveConfig(config, null);
        assertTrue(configService.loadConfig(null).checkInUiVisible);
    }

    @Test
    public void loadConfig_prunesSkipDatesBeforeToday() throws Exception {
        String yesterday = LocalDate.now().minusDays(1).toString();
        Files.writeString(configFile, "{\"skipDates\":[\"" + yesterday + "\",\"2099-01-01\",\"nope\"]}");
        ConfigPersistenceService.CloudConfig loaded = configService.loadConfig(null);
        assertEquals(List.of("2099-01-01"), loaded.skipDates);
    }

    @Test
    public void closeAction_defaultsToAskAndKeepsKnownChoices() throws Exception {
        assertEquals("ask", configService.loadConfig(null).closeAction);
        Files.writeString(configFile, "{\"closeAction\":\"mini\"}");
        assertEquals("舊版收成桌鐘改成最小化", "minimize", configService.loadConfig(null).closeAction);
        Files.writeString(configFile, "{\"closeAction\":\"minimize\"}");
        assertEquals("minimize", configService.loadConfig(null).closeAction);
        Files.writeString(configFile, "{\"closeAction\":\"exit\"}");
        assertEquals("exit", configService.loadConfig(null).closeAction);
        Files.writeString(configFile, "{\"closeAction\":\"bogus\"}");
        assertEquals("ask", configService.loadConfig(null).closeAction);
    }

    @Test
    public void normalize_keepsRelayAndLanHubEnabledTogether() {
        ConfigPersistenceService.CloudConfig config = new ConfigPersistenceService.CloudConfig();
        config.relayEnabled = true;
        config.lanHubEnabled = true;
        ConfigPersistenceService.normalize(config);
        assertTrue(config.relayEnabled);
        assertTrue(config.lanHubEnabled);
    }
}
