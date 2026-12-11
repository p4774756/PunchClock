package com.example.plugin;

import java.util.Locale;
import java.util.Map;

/**
 * 外掛分類（#1728）：工具／社群／遊戲。外掛清單（{@code syshelper-plugin.properties}）與線上
 * {@code plugins.json} 的選填欄位 {@code category} 用 {@link #key()}（{@code tools}／{@code social}／{@code games}）。
 *
 * <p>向下相容：沒填、填錯的外掛先看已知既有外掛 id 的預設分類（舊 jar 在更新前也能正確分組），
 * 其餘一律歸「工具」。
 */
public enum PluginCategory {
    TOOLS("tools", "工具"),
    SOCIAL("social", "社群"),
    GAMES("games", "遊戲");

    /** 已知既有外掛 id 的預設分類；沒列在這裡的歸 {@link #TOOLS}。 */
    private static final Map<String, PluginCategory> KNOWN_IDS = Map.ofEntries(
            Map.entry("peer-transfer", SOCIAL),
            Map.entry("friend", SOCIAL),
            Map.entry("bbs", SOCIAL),
            Map.entry("classicgames", GAMES),
            Map.entry("gzdoom", GAMES),
            Map.entry("diablo1", GAMES));

    private final String key;
    private final String label;

    PluginCategory(String key, String label) {
        this.key = key;
        this.label = label;
    }

    /** 清單裡的英文代號。 */
    public String key() {
        return key;
    }

    /** 畫面上的中文名稱。 */
    public String label() {
        return label;
    }

    /** 解析清單裡的 {@code category}；空白、未知值回傳 {@code null}（呼叫端改用 {@link #resolve}）。 */
    public static PluginCategory fromKey(String raw) {
        if (raw == null) {
            return null;
        }
        String k = raw.trim().toLowerCase(Locale.ROOT);
        for (PluginCategory c : values()) {
            if (c.key.equals(k)) {
                return c;
            }
        }
        return null;
    }

    /** 已知既有外掛 id 的預設分類，其餘為「工具」。 */
    public static PluginCategory fallbackForId(String pluginId) {
        PluginCategory known = pluginId == null ? null : KNOWN_IDS.get(pluginId);
        return known == null ? TOOLS : known;
    }

    /** 清單有宣告合法的 {@code category} 就用它；否則依 id 的預設分類。 */
    public static PluginCategory resolve(String declared, String pluginId) {
        PluginCategory parsed = fromKey(declared);
        return parsed != null ? parsed : fallbackForId(pluginId);
    }
}
