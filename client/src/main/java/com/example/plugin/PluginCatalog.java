package com.example.plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 外掛清單分類（#1410）：官方／自製／新發現／已移除。純邏輯，供設定頁與載入器使用。
 */
public final class PluginCatalog {

    public enum RowKind {
        /** 已載入或 jar 在資料夾且已核准。 */
        ACTIVE,
        /** 官方外掛，使用者已移除 jar。 */
        OFFICIAL_REMOVED,
        /** 官方清單有、但本機從未安裝（精簡版、舊版升級上來）：外掛頁列出並提供「下載安裝」。 */
        OFFICIAL_AVAILABLE,
        /** 自製 jar，尚未核准。 */
        DISCOVERED_NEW,
        /** 自製 jar，使用者選過略過。 */
        DISCOVERED_SKIPPED
    }

    public static final class Row {
        public final String id;
        public final String name;
        public final String description;
        public final RowKind kind;
        public final boolean official;
        public final String version;
        public final Long jarSize;
        public final String jarFileName;
        public final SysHelperPlugin loadedPlugin;
        /** #1728 所屬分類（工具／社群／遊戲）；清單沒宣告時依已知外掛 id 預設，其餘歸工具。 */
        public final PluginCategory category;

        public Row(String id, String name, String description, RowKind kind, boolean official, String version,
            Long jarSize, String jarFileName, SysHelperPlugin loadedPlugin) {
            this(id, name, description, kind, official, version, jarSize, jarFileName, loadedPlugin,
                    PluginCategory.fallbackForId(id));
        }

        public Row(String id, String name, String description, RowKind kind, boolean official, String version,
            Long jarSize, String jarFileName, SysHelperPlugin loadedPlugin, PluginCategory category) {
            this.id = id;
            this.name = name;
            this.description = description == null ? "" : description;
            this.kind = kind;
            this.official = official;
            this.version = version == null ? "" : version;
            this.jarSize = jarSize;
            this.jarFileName = jarFileName == null ? "" : jarFileName;
            this.loadedPlugin = loadedPlugin;
            this.category = category == null ? PluginCategory.fallbackForId(id) : category;
        }
    }

    public static final class ScanInput {
        public final PluginsManifest manifest;
        public final Map<String, Path> jarsById;
        public final PluginFolderState state;
        public final Map<String, SysHelperPlugin> loadedById;
        public final Set<String> bundledOfficialIds;
        public final Map<String, PluginDescriptor> bundledDescriptors;

        public ScanInput(PluginsManifest manifest, Map<String, Path> jarsById, PluginFolderState state,
                         Map<String, SysHelperPlugin> loadedById) {
            this(manifest, jarsById, state, loadedById, Set.of(), Map.of());
        }

        public ScanInput(PluginsManifest manifest, Map<String, Path> jarsById, PluginFolderState state,
                         Map<String, SysHelperPlugin> loadedById, Set<String> bundledOfficialIds) {
            this(manifest, jarsById, state, loadedById, bundledOfficialIds, Map.of());
        }

        public ScanInput(PluginsManifest manifest, Map<String, Path> jarsById, PluginFolderState state,
                         Map<String, SysHelperPlugin> loadedById, Set<String> bundledOfficialIds,
                         Map<String, PluginDescriptor> bundledDescriptors) {
            this.manifest = manifest;
            this.jarsById = jarsById == null ? Map.of() : Map.copyOf(jarsById);
            this.state = Objects.requireNonNull(state, "state");
            this.loadedById = loadedById == null ? Map.of() : Map.copyOf(loadedById);
            this.bundledOfficialIds = bundledOfficialIds == null ? Set.of() : Set.copyOf(bundledOfficialIds);
            this.bundledDescriptors = bundledDescriptors == null ? Map.of() : Map.copyOf(bundledDescriptors);
        }
    }

    private PluginCatalog() {
    }

    public static Set<String> officialIds(PluginsManifest manifest) {
        if (manifest == null) {
            return Set.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        for (PluginsManifest.Entry entry : manifest.plugins()) {
            ids.add(entry.descriptor.id());
        }
        return ids;
    }

    public static PluginsManifest manifestOrCached(PluginsManifest manifest, PluginFolderState state) {
        if (manifest != null) {
            return manifest;
        }
        String json = state.cachedManifestJson();
        if (json.isEmpty()) {
            return null;
        }
        try {
            return PluginsManifest.parse(json);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static List<Row> scan(ScanInput input) {
        PluginsManifest effective = manifestOrCached(input.manifest, input.state);
        Set<String> official = new LinkedHashSet<>(officialIds(effective));
        official.addAll(input.bundledOfficialIds);
        Map<String, PluginsManifest.Entry> manifestById = new LinkedHashMap<>();
        if (effective != null) {
            for (PluginsManifest.Entry entry : effective.plugins()) {
                manifestById.putIfAbsent(entry.descriptor.id(), entry);
            }
        }

        List<Row> rows = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        if (effective != null) {
            for (PluginsManifest.Entry entry : effective.plugins()) {
                String id = entry.descriptor.id();
                seen.add(id);
                Path jar = input.jarsById.get(id);
                boolean present = jar != null;
                SysHelperPlugin loaded = input.loadedById.get(id);
                if (loaded != null) {
                    rows.add(activeRow(id, loaded, true, jar, entry.descriptor));
                    continue;
                }
                if (!present && PluginJarNames.RETIRED_OFFICIAL_IDS.contains(id)) {
                    // #1695：舊快取清單仍列著已下架外掛時，也不列出已移除的殘留項目
                    continue;
                }
                if (!present && (input.state.removedOfficialIds().contains(id)
                        || input.state.legacyUserRemoved(id, false))) {
                    rows.add(manifestRow(entry, RowKind.OFFICIAL_REMOVED));
                    continue;
                }
                if (present) {
                    rows.add(diskRow(id, jar, true, input.state, entry, RowKind.ACTIVE));
                } else if (entry.descriptor.apiVersion() <= PluginManager.HOST_API_VERSION) {
                    rows.add(manifestRow(entry, RowKind.OFFICIAL_AVAILABLE));
                }
            }
        }

        for (Map.Entry<String, Path> e : input.jarsById.entrySet()) {
            String id = e.getKey();
            if (seen.contains(id)) {
                continue;
            }
            seen.add(id);
            boolean isOfficial = official.contains(id);
            SysHelperPlugin loaded = input.loadedById.get(id);
            if (loaded != null) {
                rows.add(activeRow(id, loaded, isOfficial, e.getValue(), null));
                continue;
            }
            RowKind kind = classifyCustom(id, input.state);
            rows.add(diskRow(id, e.getValue(), isOfficial, input.state, manifestById.get(id), kind));
        }

        for (String id : input.state.knownIds()) {
            if (PluginJarNames.OBSOLETE_OFFICIAL_IDS.contains(id)
                    || PluginJarNames.RETIRED_OFFICIAL_IDS.contains(id)) {
                continue;
            }
            // #1695：已移除的官方外掛只列仍屬於官方目錄的（清單或內建種子）；已下架的幽靈項目不顯示。
            if (outsideOfficialCatalog(id, effective, official, input)) {
                continue;
            }
            if (seen.contains(id) || input.jarsById.containsKey(id)) {
                continue;
            }
            if (!input.state.removedOfficialIds().contains(id) && !input.state.legacyUserRemoved(id, false)) {
                continue;
            }
            seen.add(id);
            PluginsManifest.Entry entry = manifestById.get(id);
            if (entry != null) {
                rows.add(manifestRow(entry, RowKind.OFFICIAL_REMOVED));
            } else {
                rows.add(removedOfficialRow(id, input.bundledDescriptors.get(id)));
            }
        }
        return Collections.unmodifiableList(rows);
    }

    private static boolean outsideOfficialCatalog(String id, PluginsManifest effective, Set<String> official,
                                             ScanInput input) {
        if (official.contains(id)) {
            return false;
        }
        // 沒有清單（線上或快取）時無法確定官方目錄（內建種子可能不完整），維持原本行為；
        // 固定已下架的 id 已在前面排除。
        return effective != null;
    }

    public static RowKind classifyCustom(String id, PluginFolderState state) {
        if (state.approvedIds().contains(id)) {
            return RowKind.ACTIVE;
        }
        if (state.skippedIds().contains(id)) {
            return RowKind.DISCOVERED_SKIPPED;
        }
        return RowKind.DISCOVERED_NEW;
    }

    public static boolean shouldLoadJar(String id, boolean official, PluginFolderState state) {
        if (official) {
            return true;
        }
        return state.shouldLoadCustom(id);
    }

    public static Map<String, Path> jarsOnDisk(Path dir) throws IOException {
        Map<String, Path> map = new LinkedHashMap<>();
        for (Path jar : ExternalPluginLoader.listJars(dir)) {
            try {
                PluginDescriptor descriptor = PluginDescriptor.read(jar);
                map.putIfAbsent(descriptor.id(), jar);
            } catch (IOException ignored) {
                // 壞 jar 由載入器略過
            }
        }
        return map;
    }

    private static Row activeRow(String id, SysHelperPlugin plugin, boolean official, Path jar,
                                 PluginDescriptor manifestHint) {
        // #1559：顯示已安裝 jar 自己的版本；清單版號只在讀不到 jar 時當備用，否則舊版會被誤標成新版。
        String version = "";
        Long size = jarSize(jar);
        String declared = manifestHint != null ? manifestHint.declaredCategory() : "";
        if (jar != null) {
            try {
                PluginDescriptor installed = PluginDescriptor.read(jar);
                version = installed.version();
                if (!installed.declaredCategory().isEmpty()) {
                    declared = installed.declaredCategory();
                }
            } catch (IOException ignored) {
                // ignore
            }
        }
        PluginCategory category = PluginCategory.resolve(declared, id);
        if (version.isEmpty() && manifestHint != null) {
            version = manifestHint.version();
        }
        return new Row(id, plugin.displayName(), plugin.tooltip(), RowKind.ACTIVE, official,
                version.isEmpty() ? "" : "v" + version, size, fileName(jar), plugin, category);
    }

    private static Row diskRow(String id, Path jar, boolean official, PluginFolderState state,
                               PluginsManifest.Entry manifestEntry, RowKind kind) {
        PluginDescriptor descriptor;
        try {
            descriptor = PluginDescriptor.read(jar);
        } catch (IOException e) {
            descriptor = new PluginDescriptor(id, id, "", "", 1);
        }
        if (!official && kind == RowKind.ACTIVE && !state.shouldLoadCustom(id)) {
            kind = classifyCustom(id, state);
        }
        PluginsManifest.Entry entry = manifestEntry;
        String name = entry != null ? entry.descriptor.name() : descriptor.name();
        // #1559：版本一律是已安裝 jar 自己的版本，不是清單上的最新版。
        String version = descriptor.version();
        PluginCategory category = descriptor.category();
        if (descriptor.declaredCategory().isEmpty() && entry != null) {
            category = entry.descriptor.category();
        }
        return new Row(id, name, descriptor.name(), kind, official, version.isEmpty() ? "" : "v" + version,
                jarSize(jar), jar.getFileName().toString(), null, category);
    }

    private static Row manifestRow(PluginsManifest.Entry entry, RowKind kind) {
        PluginDescriptor d = entry.descriptor;
        return new Row(d.id(), d.name(), d.name(), kind, true, "v" + d.version(), null, PluginFolder.jarFileName(d.id()),
                null, d.category());
    }

    private static Row removedOfficialRow(String id, PluginDescriptor bundled) {
        String name = bundled != null ? bundled.name() : id;
        String version = bundled != null && !bundled.version().isEmpty() ? "v" + bundled.version() : "";
        return new Row(id, name, name, RowKind.OFFICIAL_REMOVED, true, version, null, PluginFolder.jarFileName(id),
                null, bundled != null ? bundled.category() : PluginCategory.fallbackForId(id));
    }

    private static Long jarSize(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return null;
        }
        try {
            return Files.size(jar);
        } catch (IOException e) {
            return null;
        }
    }

    private static String fileName(Path jar) {
        return jar == null ? "" : jar.getFileName().toString();
    }
}