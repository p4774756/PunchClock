package com.example.plugin;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * 外掛資料夾狀態（#1410）：移除紀錄、自製外掛核准／略過、快取清單。可單元測試，不依賴真實使用者目錄。
 */
public final class PluginFolderState {

    static final String STATE_FILE = PluginFolder.STATE_FILE;
    static final String KEY_KNOWN = "known";
    static final String KEY_REMOVED_OFFICIAL = "removedOfficial";
    static final String KEY_APPROVED = "approved";
    static final String KEY_SKIPPED = "skipped";
    static final String KEY_CACHED_MANIFEST = "cachedManifest";
    static final String KEY_APPROVAL_BASELINE = "approvalBaseline";

    private final Path dir;

    public PluginFolderState(Path pluginDir) {
        this.dir = pluginDir;
    }

    public Path stateFile() {
        return dir.resolve(STATE_FILE);
    }

    public Set<String> knownIds() {
        return readIdSet(KEY_KNOWN);
    }

    public Set<String> removedOfficialIds() {
        return readIdSet(KEY_REMOVED_OFFICIAL);
    }

    public Set<String> approvedIds() {
        return readIdSet(KEY_APPROVED);
    }

    public Set<String> skippedIds() {
        return readIdSet(KEY_SKIPPED);
    }

    public boolean hasApprovalBaseline() {
        return readProps().containsKey(KEY_APPROVAL_BASELINE);
    }

    public String cachedManifestJson() {
        String raw = readProps().getProperty(KEY_CACHED_MANIFEST, "");
        return raw == null ? "" : raw.trim();
    }

    public void markKnown(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Set<String> all = new TreeSet<>(knownIds());
        if (all.containsAll(ids)) {
            return;
        }
        all.addAll(ids);
        writeIdSet(KEY_KNOWN, all);
    }

    public void markOfficialRemoved(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        Set<String> removed = new TreeSet<>(removedOfficialIds());
        if (!removed.add(id)) {
            return;
        }
        writeIdSet(KEY_REMOVED_OFFICIAL, removed);
        markKnown(Set.of(id));
    }

    public void clearOfficialRemoved(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        Set<String> removed = new TreeSet<>(removedOfficialIds());
        if (!removed.remove(id)) {
            return;
        }
        writeIdSet(KEY_REMOVED_OFFICIAL, removed);
    }

    /**
     * #1695 清理已不在官方目錄的殘留紀錄：從 removedOfficial 與 known 拿掉這些 id。
     * 回傳實際清掉的 id。
     */
    public Set<String> forgetRetiredOfficial(Set<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        Set<String> removed = new TreeSet<>(removedOfficialIds());
        Set<String> known = new TreeSet<>(knownIds());
        Set<String> pruned = new TreeSet<>();
        for (String id : ids) {
            boolean a = removed.remove(id);
            boolean b = known.remove(id);
            if (a || b) {
                pruned.add(id);
            }
        }
        if (pruned.isEmpty()) {
            return Set.of();
        }
        writeIdSet(KEY_REMOVED_OFFICIAL, removed);
        writeIdSet(KEY_KNOWN, known);
        return Collections.unmodifiableSet(pruned);
    }

    public void approve(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        Set<String> approved = new TreeSet<>(approvedIds());
        approved.add(id);
        writeIdSet(KEY_APPROVED, approved);
        Set<String> skipped = new TreeSet<>(skippedIds());
        if (skipped.remove(id)) {
            writeIdSet(KEY_SKIPPED, skipped);
        }
    }

    public void skip(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        Set<String> skipped = new TreeSet<>(skippedIds());
        skipped.add(id);
        writeIdSet(KEY_SKIPPED, skipped);
    }

    public void forgetCustom(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        Set<String> known = new TreeSet<>(knownIds());
        known.remove(id);
        writeIdSet(KEY_KNOWN, known);
        Set<String> approved = new TreeSet<>(approvedIds());
        approved.remove(id);
        writeIdSet(KEY_APPROVED, approved);
        Set<String> skipped = new TreeSet<>(skippedIds());
        skipped.remove(id);
        writeIdSet(KEY_SKIPPED, skipped);
        Set<String> removed = new TreeSet<>(removedOfficialIds());
        removed.remove(id);
        writeIdSet(KEY_REMOVED_OFFICIAL, removed);
    }

    public void saveCachedManifest(String json) {
        Properties props = readProps();
        if (json == null || json.isBlank()) {
            props.remove(KEY_CACHED_MANIFEST);
        } else {
            props.setProperty(KEY_CACHED_MANIFEST, json.trim());
        }
        writeProps(props);
    }

    /** 第一次升級（尚無核准基準）：把資料夾內既有 jar 的 id 全部視為已核准。 */
    public void ensureApprovalBaseline(Set<String> installedIds) {
        if (hasApprovalBaseline()) {
            return;
        }
        Properties props = readProps();
        Set<String> approved = new TreeSet<>(approvedIds());
        if (installedIds != null) {
            approved.addAll(installedIds);
        }
        props.setProperty(KEY_APPROVED, join(approved));
        props.setProperty(KEY_APPROVAL_BASELINE, "1");
        writeProps(props);
    }

    /** 使用者移除過的官方外掛（jar 不在資料夾）。 */
    public boolean officialRemoved(String id, boolean jarPresent) {
        return !jarPresent && removedOfficialIds().contains(id);
    }

    /** 舊版相容：裝過、現在沒 jar，且不在新的 removedOfficial 時仍視為使用者移除（種子不再裝回）。 */
    public boolean legacyUserRemoved(String id, boolean jarPresent) {
        return !jarPresent && knownIds().contains(id) && !removedOfficialIds().contains(id);
    }

    public boolean shouldBlockSeed(String id, boolean jarPresent) {
        if (jarPresent) {
            return false;
        }
        if (removedOfficialIds().contains(id)) {
            return true;
        }
        return legacyUserRemoved(id, jarPresent);
    }

    public boolean shouldLoadCustom(String id) {
        return approvedIds().contains(id);
    }

    private Set<String> readIdSet(String key) {
        String raw = readProps().getProperty(key, "");
        Set<String> ids = new TreeSet<>();
        if (raw == null || raw.isBlank()) {
            return Collections.unmodifiableSet(ids);
        }
        for (String part : raw.split(",")) {
            String id = part.trim();
            if (PluginDescriptor.isValidId(id)) {
                ids.add(id);
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    private void writeIdSet(String key, Set<String> ids) {
        Properties props = readProps();
        if (ids == null || ids.isEmpty()) {
            props.remove(key);
        } else {
            props.setProperty(key, join(ids));
        }
        writeProps(props);
    }

    private static String join(Set<String> ids) {
        return String.join(",", new TreeSet<>(ids));
    }

    Properties readProps() {
        Properties props = new Properties();
        Path file = stateFile();
        if (!Files.isRegularFile(file)) {
            return props;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException | IllegalArgumentException ignored) {
            // 壞檔視為空
        }
        return props;
    }

    void writeProps(Properties props) {
        try {
            Files.createDirectories(dir);
            Path temp = Files.createTempFile(dir, ".state-", ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                props.store(writer, "SysHelper plugins state");
            }
            PluginFolder.move(temp, stateFile());
        } catch (IOException ignored) {
            // 由上層記錄
        }
    }
}