package com.example.plugin;

import com.example.ClientUpdatePolicy;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 外掛 id 與發版／資料夾檔名的對應（#1389）。設定與紀錄仍用 {@link PluginDescriptor#id()}；
 * 只有 jar 檔名改為中性名稱。
 */
public final class PluginJarNames {

    private static final Map<String, String> FILE_SUFFIX_BY_ID = Map.of(
            "punch-in", "web-action",
            "schedule", "timer");

    private static final Map<String, String> LEGACY_FILE_BY_ID;

    static {
        Map<String, String> legacy = new LinkedHashMap<>();
        legacy.put("punch-in", "syshelper-plugin-punch-in.jar");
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

    static String legacyJarFileName(String id) {
        return LEGACY_FILE_BY_ID.get(id);
    }
}