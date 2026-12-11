package com.example.plugin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Release 附的 {@code plugins.json}（#1361）：
 * <pre>
 * {
 *   "schema": 1,
 *   "core": {"version": "4.5.0", "sourceDigest": "…", "file": "SysHelper-core.jar", "sha256": "…", "size": 123},
 *   "plugins": [
 *     {"id": "pdf-tagger", "name": "PDF 標籤", "version": "1.0.0", "minCoreVersion": "4.0.0",
 *      "apiVersion": 2, "category": "tools",   // category 選填：tools／social／games（#1728）
 *      "file": "syshelper-plugin-pdf-tagger.jar",
 *      "url": "https://github.com/…/releases/download/v4.5.0/syshelper-plugin-pdf-tagger.jar",
 *      "sha256": "…", "size": 4567890, "notes": "- 這一版的繁中重點\n- …"}   // notes 選填（#1602）
 *   ]
 * }
 * </pre>
 */
public final class PluginsManifest {

    public static final String FILE_NAME = "plugins.json";

    /** 清單裡的一顆外掛。 */
    public static final class Entry {
        public final PluginDescriptor descriptor;
        public final String url;
        public final String sha256;
        public final long size;
        /** #1602 這個外掛這一版的更新說明（繁中條列，換行分隔）；清單沒寫就是空字串。 */
        public final String notes;

        public Entry(PluginDescriptor descriptor, String url, String sha256, long size) {
            this(descriptor, url, sha256, size, "");
        }

        public Entry(PluginDescriptor descriptor, String url, String sha256, long size, String notes) {
            this.descriptor = descriptor;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
            this.notes = notes == null ? "" : notes;
        }
    }

    private final String coreVersion;
    private final String coreSourceDigest;
    private final List<Entry> plugins;

    PluginsManifest(String coreVersion, String coreSourceDigest, List<Entry> plugins) {
        this.coreVersion = coreVersion == null ? "" : coreVersion;
        this.coreSourceDigest = coreSourceDigest == null ? "" : coreSourceDigest;
        this.plugins = Collections.unmodifiableList(plugins);
    }

    public String coreVersion() {
        return coreVersion;
    }

    /** 主程式原始碼摘要；和本機相同代表這次發版主程式沒變，只需要更新外掛。 */
    public String coreSourceDigest() {
        return coreSourceDigest;
    }

    public List<Entry> plugins() {
        return plugins;
    }

    /** 解析失敗或格式不對時丟 {@link IllegalArgumentException}；個別壞掉的外掛項目略過。 */
    public static PluginsManifest parse(String json) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("plugins.json 無法解析", e);
        }
        if (root == null || !root.isJsonObject()) {
            throw new IllegalArgumentException("plugins.json 格式不對");
        }
        JsonObject obj = root.getAsJsonObject();
        String coreVersion = "";
        String coreDigest = "";
        if (obj.has("core") && obj.get("core").isJsonObject()) {
            JsonObject core = obj.getAsJsonObject("core");
            coreVersion = text(core, "version");
            coreDigest = text(core, "sourceDigest");
        }
        List<Entry> entries = new ArrayList<>();
        if (obj.has("plugins") && obj.get("plugins").isJsonArray()) {
            JsonArray array = obj.getAsJsonArray("plugins");
            for (JsonElement el : array) {
                if (el == null || !el.isJsonObject()) {
                    continue;
                }
                JsonObject p = el.getAsJsonObject();
                String id = text(p, "id");
                String version = text(p, "version");
                String sha = text(p, "sha256").toLowerCase(java.util.Locale.ROOT);
                long size = longValue(p, "size");
                String url = text(p, "url");
                if (!PluginDescriptor.isValidId(id) || !PluginDescriptor.isValidVersion(version)
                        || !sha.matches("[0-9a-f]{64}") || size <= 0 || url.isEmpty()) {
                    continue;
                }
                String minCore = text(p, "minCoreVersion");
                int api = (int) longValue(p, "apiVersion");
                entries.add(new Entry(new PluginDescriptor(id, text(p, "name"), version,
                        PluginDescriptor.isValidVersion(minCore) ? minCore : "", api <= 0 ? 1 : api,
                        text(p, "category")), url, sha, size,
                        text(p, "notes")));
            }
        }
        return new PluginsManifest(coreVersion, coreDigest, entries);
    }

    private static String text(JsonObject obj, String key) {
        try {
            return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString().trim() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static long longValue(JsonObject obj, String key) {
        try {
            return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsLong() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }
}
