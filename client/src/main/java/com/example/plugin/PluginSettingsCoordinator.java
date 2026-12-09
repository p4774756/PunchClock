package com.example.plugin;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 設定頁外掛清單邏輯（#1410）：掃描、官方 id、載入閘門。
 */
public final class PluginSettingsCoordinator {

    public static final class Snapshot {
        public final List<PluginCatalog.Row> rows;
        public final PluginsManifest manifest;

        Snapshot(List<PluginCatalog.Row> rows, PluginsManifest manifest) {
            this.rows = rows;
            this.manifest = manifest;
        }
    }

    private final PluginFolder folder;
    private final PluginManager pluginManager;
    private final ClassLoader seedSource;
    private volatile PluginsManifest manifest;

    public PluginSettingsCoordinator(PluginFolder folder, PluginManager pluginManager) {
        this(folder, pluginManager, null);
    }

    public PluginSettingsCoordinator(PluginFolder folder, PluginManager pluginManager, ClassLoader seedSource) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.pluginManager = Objects.requireNonNull(pluginManager, "pluginManager");
        this.seedSource = seedSource;
    }

    public void setManifest(PluginsManifest manifest, String rawJson) {
        this.manifest = manifest;
        if (rawJson != null && !rawJson.isBlank()) {
            folder.saveCachedManifest(rawJson);
        }
    }

    /** #1606 已下載、重新啟動後才套用的外掛更新（以資料夾裡的 .new 檔為準）。 */
    public List<PluginFolder.StagedUpdate> pendingUpdates() {
        return folder.stagedUpdates();
    }

    public PluginsManifest manifest() {
        return manifest;
    }

    public PluginsManifest effectiveManifest() {
        return PluginCatalog.manifestOrCached(manifest, folder.state());
    }

    public Snapshot scan() {
        Map<String, SysHelperPlugin> loaded = new LinkedHashMap<>();
        for (SysHelperPlugin plugin : pluginManager.plugins()) {
            loaded.putIfAbsent(plugin.id(), plugin);
        }
        Map<String, Path> jars;
        try {
            jars = PluginCatalog.jarsOnDisk(folder.dir());
        } catch (java.io.IOException e) {
            jars = folder.installedById();
        }
        PluginsManifest effective = effectiveManifest();
        java.util.Map<String, PluginDescriptor> bundled = PluginFolder.bundledSeedDescriptors(seedSource);
        List<PluginCatalog.Row> rows = PluginCatalog.scan(new PluginCatalog.ScanInput(
                effective, jars, folder.state(), loaded, bundled.keySet(), bundled));
        return new Snapshot(rows, effective);
    }

    public Set<String> officialIds() {
        return effectiveOfficialIds();
    }

    public ExternalPluginLoader.LoadGate loadGate() {
        Set<String> official = effectiveOfficialIds();
        PluginFolderState state = folder.state();
        return descriptor -> PluginCatalog.shouldLoadJar(descriptor.id(), official.contains(descriptor.id()), state);
    }

    public boolean isOfficial(String id, List<PluginCatalog.Row> rows) {
        for (PluginCatalog.Row row : rows) {
            if (row.id.equals(id)) {
                return row.official;
            }
        }
        return effectiveOfficialIds().contains(id);
    }

    private Set<String> effectiveOfficialIds() {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(PluginCatalog.officialIds(effectiveManifest()));
        ids.addAll(PluginFolder.bundledSeedPluginIds(seedSource));
        return ids;
    }

    public PluginsManifest.Entry manifestEntry(String id) {
        PluginsManifest effective = effectiveManifest();
        if (effective == null) {
            return null;
        }
        for (PluginsManifest.Entry entry : effective.plugins()) {
            if (entry.descriptor.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }
}