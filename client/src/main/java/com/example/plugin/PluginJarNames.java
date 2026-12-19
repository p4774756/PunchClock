package com.example.plugin;

import com.example.ClientUpdatePolicy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 外掛 id 與發版／資料夾檔名的對應（#1389）。設定與紀錄仍用 {@link PluginDescriptor#id()}；
 * 只有 jar 檔名改為中性名稱。
 */
public final class PluginJarNames {

    /** #1420 合併前獨立的網頁操作外掛 id（官方清單不再發佈）。 */
    public static final String LEGACY_WEB_ACTION_ID = "punch-in";

    /** #1420 起定時工作 jar 內含網頁操作引擎的最低版本。 */
    public static final String MERGED_SCHEDULE_VERSION = "1.1.0";

    private static final Map<String, String> FILE_SUFFIX_BY_ID = Map.of(
            "schedule", "timer");

    private static final Map<String, String> LEGACY_FILE_BY_ID;

    /** 合併後應從外掛資料夾刪除的舊 jar（含新檔名與最舊檔名）。 */
    private static final List<String> ORPHAN_WEB_ACTION_JARS = List.of(
            ClientUpdatePolicy.PLUGIN_JAR_PREFIX + "web-action.jar",
            ClientUpdatePolicy.PLUGIN_JAR_PREFIX + "punch-in.jar");

    static final Set<String> OBSOLETE_OFFICIAL_IDS = Set.of(LEGACY_WEB_ACTION_ID);

    /**
     * #1695 已從官方目錄徹底下架的外掛 id（例如 GB 模擬器、GZDoom、暗黑破壞神）：殘留的移除紀錄不再顯示，並自動清理。
     * 獨立的毀滅戰士（doom）已移除，回到此名單；經典 DOS（dosbox）亦已移除，一併列入此名單。
     */
    public static final Set<String> RETIRED_OFFICIAL_IDS = Set.of("gb", "gbc", "doom", "dosbox", "gzdoom", "diablo1");

    static {
        Map<String, String> legacy = new LinkedHashMap<>();
        legacy.put("schedule", "syshelper-plugin-schedule.jar");
        LEGACY_FILE_BY_ID = Collections.unmodifiableMap(legacy);
    }

    private PluginJarNames() {
    }

    public static String jarFileName(String id) {
        return ClientUpdatePolicy.PLUGIN_JAR_PREFIX + fileSuffix(id) + ".jar";
    }

    static String fileSuffix(String id) {
        return FILE_SUFFIX_BY_ID.getOrDefault(id, id);
    }

    /** 舊版發版檔名（id → 檔名）；新版啟動時遷移並刪除，避免資料夾內兩份 jar。 */
    public static Map<String, String> legacyJarFileById() {
        return LEGACY_FILE_BY_ID;
    }

    static List<String> orphanWebActionJarNames() {
        return ORPHAN_WEB_ACTION_JARS;
    }

    static String legacyJarFileName(String id) {
        return LEGACY_FILE_BY_ID.get(id);
    }
}