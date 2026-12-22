package com.example.plugin;

import com.example.ClientUpdatePolicy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 外掛資料夾（預設 {@code ~/.punchclock/plugins}）的檔案管理（#1361）：
 * <ul>
 *   <li><b>套用下載好的更新</b>：更新器把新版存成 {@code <id>.jar.new}，下次啟動、載入外掛前才換上
 *   （Windows 執行中的 jar 換不掉）。</li>
 *   <li><b>種子外掛</b>：完整版 {@code SysHelper.jar} 內附 {@code seed-plugins/*.jar}。
 *   沒裝過的外掛第一次啟動時解出來；舊版升級上來因此所有功能都在，不必連網。</li>
 *   <li><b>尊重使用者刪除</b>：{@code .state.properties} 記錄裝過的外掛 id；
 *   裝過又被刪掉的不會再自動解出來（要停用外掛請用「設定 → 外掛」開關）。</li>
 * </ul>
 */
public final class PluginFolder {

    /** 覆寫外掛資料夾位置（測試、無頭驗證用）。 */
    public static final String DIR_PROPERTY = "syshelper.plugins.dir";
    public static final String SEED_PREFIX = "/seed-plugins/";
    public static final String SEED_INDEX = SEED_PREFIX + "index.txt";
    static final String STATE_FILE = ".state.properties";
    static final String STAGED_SUFFIX = ".new";
    /** #1368 使用者在「設定 → 外掛」按「移除」：先留一個標記，下次啟動、載入外掛前才刪 jar（執行中的 jar 刪不掉）。 */
    static final String REMOVE_SUFFIX = ".remove";

    private final Path dir;
    private final PluginFolderState state;
    private final Consumer<String> log;

    public PluginFolder(Path dir, Consumer<String> log) {
        this.dir = Objects.requireNonNull(dir, "dir");
        this.state = new PluginFolderState(dir);
        this.log = log == null ? s -> { } : log;
    }

    public PluginFolderState state() {
        return state;
    }

    public static Path defaultDir() {
        String override = System.getProperty(DIR_PROPERTY, "").trim();
        if (!override.isEmpty()) {
            return Path.of(override);
        }
        return Path.of(System.getProperty("user.home", "."), ".punchclock", "plugins");
    }

    public Path dir() {
        return dir;
    }

    /** 外掛 id 對應的正式檔名（#1389：檔名可與 id 不同）。 */
    public static String jarFileName(String id) {
        return PluginJarNames.jarFileName(id);
    }

    public Path jarFor(String id) {
        return dir.resolve(jarFileName(id));
    }

    /**
     * 帶版號的 jar 檔名（例如 {@code syshelper-plugin-git-tools-1.13.1.jar}），
     * 用於免重啟熱更新時避開 Windows 鎖住舊 jar 檔。
     */
    public static String versionedJarFileName(String id, String version) {
        String base = jarFileName(id);
        String stem = base.endsWith(".jar") ? base.substring(0, base.length() - 4) : base;
        String ver = sanitizeFileToken(version);
        if (ver.startsWith("v") || ver.startsWith("V")) {
            ver = ver.substring(1);
        }
        return ver.isEmpty() ? base : stem + "-" + ver + ".jar";
    }

    private static String sanitizeFileToken(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /**
     * 為熱更新挑選一個目前磁碟上不存在的新 jar 路徑，確保不會覆蓋執行中（可能被 Windows 鎖住）的舊檔。
     */
    public Path nextJarPathFor(String id, String version, String sha256) {
        String preferred = versionedJarFileName(id, version);
        Path candidate = dir.resolve(preferred);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        String stem = preferred.endsWith(".jar") ? preferred.substring(0, preferred.length() - 4) : preferred;
        String sha = sanitizeFileToken(sha256);
        if (sha.length() > 8) {
            sha = sha.substring(0, 8);
        }
        if (!sha.isEmpty()) {
            candidate = dir.resolve(stem + "-" + sha + ".jar");
            if (!Files.exists(candidate)) {
                return candidate;
            }
            stem = stem + "-" + sha;
        }
        for (int i = 2; i < 1000; i++) {
            candidate = dir.resolve(stem + "-" + i + ".jar");
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return dir.resolve(stem + "-" + System.nanoTime() + ".jar");
    }

    /** 把已驗證下載好的 jar 改存成 {@code <正式檔名>.new}（無法熱更新時退回重啟套用）。 */
    public Path stageJar(String id, Path downloadedJar) throws IOException {
        Objects.requireNonNull(downloadedJar, "downloadedJar");
        Files.createDirectories(dir);
        Path staged = dir.resolve(jarFileName(id) + STAGED_SUFFIX);
        move(downloadedJar, staged);
        return staged;
    }

    /** 刪除指定外掛待套用的 {@code .new} 暫存檔（熱更新成功後呼叫）。 */
    public void clearStaged(String id, Path activeJar) {
        try {
            Files.deleteIfExists(dir.resolve(jarFileName(id) + STAGED_SUFFIX));
            if (activeJar != null) {
                Files.deleteIfExists(dir.resolve(activeJar.getFileName().toString() + STAGED_SUFFIX));
            }
        } catch (IOException ignored) {
            // 下次啟動會再處理
        }
    }

    /**
     * 排定移除外掛：下次啟動時刪 jar。外掛 id 記在狀態檔裡，所以種子與更新器都不會再裝回來。
     *
     * @return 有沒有成功排定（沒裝這個外掛或寫不進資料夾時為 {@code false}）
     */
    public boolean scheduleRemoval(String id) {
        return scheduleRemoval(id, true);
    }

    /**
     * 排定移除外掛：下次啟動時刪 jar。
     *
     * @param official {@code true} 為官方外掛（清單保留、可下載裝回）；{@code false} 為自製（刪 jar 後移出清單）
     */
    public boolean scheduleRemoval(String id, boolean official) {
        if (!PluginDescriptor.isValidId(id) || !installedById().containsKey(id)) {
            return false;
        }
        try {
            Files.createDirectories(dir);
            Files.writeString(removalMarker(id), official ? "official" : "custom", StandardCharsets.UTF_8);
            markKnown(Set.of(id));
            if (official) {
                state.markOfficialRemoved(id);
            }
            log.accept("[外掛] 已排定移除 " + id + "，重新開啟後生效");
            return true;
        } catch (IOException e) {
            log.accept("[警告] [外掛] 無法排定移除 " + id + "：" + e.getMessage());
            return false;
        }
    }

    /** 取消排定的移除。 */
    public void cancelRemoval(String id) {
        if (!PluginDescriptor.isValidId(id)) {
            return;
        }
        try {
            if (Files.deleteIfExists(removalMarker(id))) {
                log.accept("[外掛] 已取消移除 " + id);
            }
        } catch (IOException ignored) {
            // ignore
        }
    }

    public boolean isRemovalScheduled(String id) {
        return PluginDescriptor.isValidId(id) && Files.isRegularFile(removalMarker(id));
    }

    /** 使用者自己移除過官方外掛（裝過、現在資料夾裡沒有）。 */
    public boolean userRemoved(String id) {
        boolean present = installedById().containsKey(id);
        return state.officialRemoved(id, present)
                || state.removedOfficialIds().contains(id) && !present;
    }

    public void clearOfficialRemoved(String id) {
        state.clearOfficialRemoved(id);
    }

    public void approveCustom(String id) {
        state.approve(id);
        markKnown(Set.of(id));
    }

    public void skipCustom(String id) {
        state.skip(id);
        markKnown(Set.of(id));
    }

    public void saveCachedManifest(String json) {
        state.saveCachedManifest(json);
    }

    public void ensureApprovalBaseline() {
        state.ensureApprovalBaseline(installedById().keySet());
    }

    private Path removalMarker(String id) {
        return dir.resolve(id + REMOVE_SUFFIX);
    }

    /** 啟動時、載入外掛前呼叫：刪掉排定移除的外掛（含已下載待換上的新版）。回傳刪掉的數量。 */
    public int applyRemovals() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        List<Path> markers;
        try (Stream<Path> stream = Files.list(dir)) {
            markers = stream.filter(p -> p.getFileName().toString().endsWith(REMOVE_SUFFIX))
                    .sorted().collect(Collectors.toList());
        } catch (IOException e) {
            return 0;
        }
        int count = 0;
        Map<String, List<Path>> allById = markers.isEmpty() ? Map.of() : jarsByIdAll(dir);
        for (Path marker : markers) {
            String name = marker.getFileName().toString();
            String id = name.substring(0, name.length() - REMOVE_SUFFIX.length());
            boolean official = true;
            try {
                if (Files.isRegularFile(marker)) {
                    String flag = Files.readString(marker, StandardCharsets.UTF_8).trim();
                    official = !"custom".equalsIgnoreCase(flag);
                }
            } catch (IOException ignored) {
                // 舊版標記只有 id，視為官方
            }
            try {
                if (PluginDescriptor.isValidId(id)) {
                    List<Path> jars = allById.getOrDefault(id, List.of());
                    for (Path jar : jars) {
                        if (Files.deleteIfExists(jar)) {
                            count++;
                        }
                        Files.deleteIfExists(dir.resolve(jar.getFileName().toString() + STAGED_SUFFIX));
                    }
                    Files.deleteIfExists(dir.resolve(jarFileName(id) + STAGED_SUFFIX));
                    if (official) {
                        state.markOfficialRemoved(id);
                        markKnown(Set.of(id));
                    } else {
                        state.forgetCustom(id);
                    }
                    log.accept("[外掛] 已移除 " + id);
                }
                Files.deleteIfExists(marker);
            } catch (IOException e) {
                log.accept("[警告] [外掛] 無法移除 " + id + "：" + e.getMessage());
            }
        }
        return count;
    }

    /**
     * 舊版 jar 檔名改為現行檔名；若新檔已存在則刪除舊檔（含 {@code .new}），避免同一外掛兩顆 jar。
     */
    public int migrateLegacyJarNames() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int count = 0;
        for (Map.Entry<String, String> e : PluginJarNames.legacyJarFileById().entrySet()) {
            String id = e.getKey();
            if (!PluginDescriptor.isValidId(id)) {
                continue;
            }
            Path legacy = dir.resolve(e.getValue());
            Path legacyStaged = dir.resolve(e.getValue() + STAGED_SUFFIX);
            Path canonical = jarFor(id);
            Path canonicalStaged = dir.resolve(jarFileName(id) + STAGED_SUFFIX);
            boolean legacyPresent = Files.isRegularFile(legacy) || Files.isRegularFile(legacyStaged);
            if (!legacyPresent) {
                continue;
            }
            try {
                if (Files.isRegularFile(canonical) || Files.isRegularFile(canonicalStaged)) {
                    if (Files.deleteIfExists(legacy)) {
                        count++;
                    }
                    Files.deleteIfExists(legacyStaged);
                    markKnown(Set.of(id));
                    log.accept("[外掛] 已移除舊檔名 " + legacy.getFileName());
                } else {
                    if (Files.isRegularFile(legacyStaged) && !Files.isRegularFile(canonicalStaged)) {
                        move(legacyStaged, canonicalStaged);
                    }
                    if (Files.isRegularFile(legacy)) {
                        move(legacy, canonical);
                        count++;
                    } else {
                        Files.deleteIfExists(legacyStaged);
                    }
                    markKnown(Set.of(id));
                    log.accept("[外掛] 已改用新檔名：" + canonical.getFileName());
                }
            } catch (IOException ex) {
                log.accept("[警告] [外掛] 無法遷移 " + id + " 的 jar 檔名：" + ex.getMessage());
            }
        }
        return count;
    }

    /**
     * #1420 定時工作與網頁操作合併：刪除舊 web-action jar、整理移除紀錄（punch-in 不再出現在官方清單）。
     */
    public int migrateMergedSchedulePlugin() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int count = 0;
        // 已裝的定時工作還是合併前的舊版（沒有網頁操作引擎）時，先留著舊 web-action jar，
        // 等合併版下載套用後的下次啟動再刪，避免中間有一段時間排程沒有引擎可用。
        boolean mergedInstalled = mergedScheduleInstalled();
        for (String jarName : mergedInstalled ? PluginJarNames.orphanWebActionJarNames() : List.<String>of()) {
            try {
                if (Files.deleteIfExists(dir.resolve(jarName))) {
                    count++;
                    log.accept("[外掛] 已移除合併前的舊 jar：" + jarName);
                }
                Files.deleteIfExists(dir.resolve(jarName + STAGED_SUFFIX));
            } catch (IOException ex) {
                log.accept("[警告] [外掛] 無法刪除舊 jar " + jarName + "：" + ex.getMessage());
            }
        }
        String legacyId = PluginJarNames.LEGACY_WEB_ACTION_ID;
        try {
            Files.deleteIfExists(removalMarker(legacyId));
        } catch (IOException ignored) {
            // ignore
        }
        Set<String> removed = new TreeSet<>(state.removedOfficialIds());
        boolean legacyRemoved = removed.contains(legacyId);
        boolean scheduleRemoved = removed.contains("schedule");
        if (legacyRemoved || scheduleRemoved) {
            if (legacyRemoved && scheduleRemoved) {
                if (!removed.contains("schedule")) {
                    state.markOfficialRemoved("schedule");
                }
            } else {
                state.clearOfficialRemoved("schedule");
            }
            if (legacyRemoved) {
                state.clearOfficialRemoved(legacyId);
                count++;
            }
        }
        return count;
    }

    /** 本機的定時工作 jar 是否已是合併網頁操作後的版本（{@link PluginJarNames#MERGED_SCHEDULE_VERSION} 以上）。 */
    boolean mergedScheduleInstalled() {
        Path jar = installedById().get("schedule");
        if (jar == null) {
            return false;
        }
        try {
            String version = PluginDescriptor.read(jar).version();
            return ClientUpdatePolicy.compareSemver(version, PluginJarNames.MERGED_SCHEDULE_VERSION) >= 0;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** #1606 已下載、重新啟動後才套用的外掛更新（資料夾裡的 {@code *.jar.new}）。 */
    public static final class StagedUpdate {
        public final String id;
        public final String name;
        /** 待套用的新版版號（不含 v）。 */
        public final String newVersion;
        /** 目前資料夾裡正式 jar 的版號（不含 v）；還沒有正式 jar 時為空字串。 */
        public final String oldVersion;

        StagedUpdate(String id, String name, String newVersion, String oldVersion) {
            this.id = id;
            this.name = name;
            this.newVersion = newVersion;
            this.oldVersion = oldVersion;
        }
    }

    /**
     * #1606 以資料夾裡實際存在的待套用檔（{@code *.jar.new}）為準，列出待重啟套用的外掛更新，
     * 依下載先後排序。讀不到清單的壞檔略過；同一個外掛只會有一個 .new，所以重複更新不會重複計。
     */
    public List<StagedUpdate> stagedUpdates() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> staged;
        try (Stream<Path> stream = Files.list(dir)) {
            staged = stream.filter(p -> Files.isRegularFile(p)
                            && p.getFileName().toString().endsWith(".jar" + STAGED_SUFFIX))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            return List.of();
        }
        Map<String, Path> installed = installedById();
        List<Object[]> found = new ArrayList<>();
        for (Path file : staged) {
            try {
                PluginDescriptor descriptor = PluginDescriptor.read(file);
                String oldVersion = "";
                Path current = installed.get(descriptor.id());
                if (current != null) {
                    try {
                        oldVersion = PluginDescriptor.read(current).version();
                    } catch (IOException ignored) {
                        // 舊的壞掉就不顯示舊版號
                    }
                }
                long modified = 0L;
                try {
                    modified = Files.getLastModifiedTime(file).toMillis();
                } catch (IOException ignored) {
                    // 時間讀不到就排在前面
                }
                String name = descriptor.name().isBlank() ? descriptor.id() : descriptor.name();
                found.add(new Object[] {modified, new StagedUpdate(descriptor.id(), name, descriptor.version(), oldVersion)});
            } catch (IOException ignored) {
                // 壞掉的待套用檔啟動時會被丟掉，不算數
            }
        }
        found.sort(java.util.Comparator.<Object[], Long>comparing(o -> (Long) o[0])
                .thenComparing(o -> ((StagedUpdate) o[1]).id));
        List<StagedUpdate> out = new ArrayList<>();
        for (Object[] o : found) {
            out.add((StagedUpdate) o[1]);
        }
        return out;
    }

    /** 啟動時、載入外掛前呼叫：把 {@code *.jar.new} 換成正式 jar。回傳換上的數量。 */
    public int applyStaged() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int count = 0;
        List<Path> staged;
        try (Stream<Path> stream = Files.list(dir)) {
            staged = stream.filter(p -> p.getFileName().toString().endsWith(".jar" + STAGED_SUFFIX))
                    .sorted().collect(Collectors.toList());
        } catch (IOException e) {
            return 0;
        }
        for (Path file : staged) {
            String name = file.getFileName().toString();
            Path target = dir.resolve(name.substring(0, name.length() - STAGED_SUFFIX.length()));
            try {
                PluginDescriptor descriptor = PluginDescriptor.read(file);
                move(file, target);
                // 啟動前尚無外掛 jar 被載入，順手清掉同 id 的其他版本 jar，確保剛套用的這版生效（含同版號覆寫）
                deleteOtherJarsForId(descriptor.id(), target);
                markKnown(Set.of(descriptor.id()));
                count++;
                log.accept("[外掛] 已套用更新：" + descriptor.name() + " v" + descriptor.version());
            } catch (IOException e) {
                log.accept("[警告] [外掛] 無法套用更新 " + name + "：" + e.getMessage());
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
        return count;
    }

    /**
     * 從主程式 jar 內的 {@code seed-plugins/} 解出預設外掛（只有完整版 SysHelper.jar 有種子）。
     * <ul>
     *   <li>沒裝過（不在狀態檔）且資料夾沒有 → 解出來。</li>
     *   <li>已安裝但種子版本較新 → 換成種子版（例如手動下載了較新的完整版）。</li>
     *   <li>裝過但被刪掉 → 不動。</li>
     * </ul>
     *
     * @return 解出（含更新）的外掛數
     */
    public int installSeeds(ClassLoader source) {
        List<String> names = seedNames(source);
        if (names.isEmpty()) {
            return 0;
        }
        Set<String> known = knownIds();
        Map<String, Path> installed = installedById();
        Set<String> seen = new TreeSet<>();
        int count = 0;
        for (String name : names) {
            Path temp = null;
            try (InputStream in = source.getResourceAsStream(SEED_PREFIX.substring(1) + name)) {
                if (in == null) {
                    continue;
                }
                Files.createDirectories(dir);
                temp = Files.createTempFile(dir, ".seed-", ".tmp");
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                PluginDescriptor seed = PluginDescriptor.read(temp);
                seen.add(seed.id());
                Path current = installed.get(seed.id());
                if (current == null) {
                    if (state.shouldBlockSeed(seed.id(), false)) {
                        continue; // 使用者刪掉的，不再解出
                    }
                    move(temp, jarFor(seed.id()));
                    temp = null;
                    count++;
                    log.accept("[外掛] 已安裝內建外掛：" + seed.name() + " v" + seed.version());
                } else if (isNewer(seed, current)) {
                    move(temp, current);
                    temp = null;
                    count++;
                    log.accept("[外掛] 已更新內建外掛：" + seed.name() + " v" + seed.version());
                }
            } catch (IOException e) {
                log.accept("[警告] [外掛] 無法解出內建外掛 " + name + "：" + e.getMessage());
            } finally {
                if (temp != null) {
                    try {
                        Files.deleteIfExists(temp);
                    } catch (IOException ignored) {
                        // ignore
                    }
                }
            }
        }
        seen.addAll(installedById().keySet());
        markKnown(seen);
        return count;
    }

    private static boolean isNewer(PluginDescriptor seed, Path current) {
        try {
            PluginDescriptor installed = PluginDescriptor.read(current);
            return ClientUpdatePolicy.compareSemver(seed.version(), installed.version()) > 0;
        } catch (IOException e) {
            return true; // 已安裝的壞掉了，換成種子版
        }
    }

    /** 本版 {@code seed-plugins/} 內建的官方外掛 id（無網路、無快取時仍用來判斷官方）。 */
    public static Set<String> bundledSeedPluginIds(ClassLoader source) {
        return bundledSeedDescriptors(source).keySet();
    }

    /** 種子 jar 內的清單（id → descriptor）；開發版沒有種子時為空。 */
    public static Map<String, PluginDescriptor> bundledSeedDescriptors(ClassLoader source) {
        List<String> names = seedNames(source);
        if (names.isEmpty()) {
            return Map.of();
        }
        Map<String, PluginDescriptor> map = new LinkedHashMap<>();
        for (String name : names) {
            Path temp = null;
            try (InputStream in = source == null ? null : source.getResourceAsStream(SEED_PREFIX.substring(1) + name)) {
                if (in == null) {
                    continue;
                }
                temp = Files.createTempFile("seed-desc-", ".tmp");
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                PluginDescriptor descriptor = PluginDescriptor.read(temp);
                map.putIfAbsent(descriptor.id(), descriptor);
            } catch (IOException ignored) {
                // 略過壞種子
            } finally {
                if (temp != null) {
                    try {
                        Files.deleteIfExists(temp);
                    } catch (IOException ignored) {
                        // ignore
                    }
                }
            }
        }
        return map.isEmpty() ? Map.of() : Collections.unmodifiableMap(map);
    }

    static List<String> seedNames(ClassLoader source) {
        if (source == null) {
            return List.of();
        }
        try (InputStream in = source.getResourceAsStream(SEED_INDEX.substring(1))) {
            if (in == null) {
                return List.of();
            }
            List<String> names = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String name = line.trim();
                    if (name.endsWith(".jar") && !name.contains("/") && !name.contains("\\") && !name.startsWith(".")) {
                        names.add(name);
                    }
                }
            }
            return names;
        } catch (IOException e) {
            return List.of();
        }
    }

    /** 目前資料夾裡各外掛 id → 最新／作用中的 jar 路徑（讀不到清單的 jar 不列入；同 id 依版號與修改時間去重）。 */
    public Map<String, Path> installedById() {
        return installedById(dir);
    }

    /** 指定資料夾裡各外掛 id → 最新／作用中的 jar 路徑（同 id 依版號與修改時間去重）。 */
    public static Map<String, Path> installedById(Path dir) {
        Map<String, Path> chosen = new LinkedHashMap<>();
        Map<String, PluginDescriptor> chosenDesc = new LinkedHashMap<>();
        for (Path jar : ExternalPluginLoader.listJars(dir)) {
            try {
                PluginDescriptor descriptor = PluginDescriptor.read(jar);
                String id = descriptor.id();
                Path existing = chosen.get(id);
                if (existing == null || isBetterCandidate(descriptor, jar, chosenDesc.get(id), existing)) {
                    chosen.put(id, jar);
                    chosenDesc.put(id, descriptor);
                }
            } catch (IOException ignored) {
                // 壞掉的 jar 由載入器回報
            }
        }
        return chosen;
    }

    static Map<String, List<Path>> jarsByIdAll(Path dir) {
        Map<String, List<Path>> grouped = new LinkedHashMap<>();
        for (Path jar : ExternalPluginLoader.listJars(dir)) {
            try {
                PluginDescriptor descriptor = PluginDescriptor.read(jar);
                grouped.computeIfAbsent(descriptor.id(), k -> new ArrayList<>()).add(jar);
            } catch (IOException ignored) {
                // 壞掉的 jar 略過
            }
        }
        return grouped;
    }

    /** 判斷 candidate 是否比 existing 更適合做為該外掛的作用中 jar（版號高者優先；同版號比修改時間）。 */
    static boolean isBetterCandidate(PluginDescriptor candidate, Path candidatePath,
                                     PluginDescriptor existing, Path existingPath) {
        String cv = candidate.version() == null ? "" : candidate.version().trim();
        String ev = existing.version() == null ? "" : existing.version().trim();
        boolean cValid = PluginDescriptor.isValidVersion(cv);
        boolean eValid = PluginDescriptor.isValidVersion(ev);
        if (cValid && eValid) {
            int cmp = ClientUpdatePolicy.compareSemver(cv, ev);
            if (cmp != 0) {
                return cmp > 0;
            }
        } else if (cValid != eValid) {
            return cValid;
        }
        long cm = lastModifiedMillis(candidatePath);
        long em = lastModifiedMillis(existingPath);
        if (cm != em) {
            return cm > em;
        }
        return candidatePath.compareTo(existingPath) > 0;
    }

    private static long lastModifiedMillis(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private void deleteOtherJarsForId(String id, Path keep) {
        Path keepNormalized = keep.toAbsolutePath().normalize();
        for (Path jar : jarsByIdAll(dir).getOrDefault(id, List.of())) {
            if (jar.toAbsolutePath().normalize().equals(keepNormalized)) {
                continue;
            }
            try {
                if (Files.deleteIfExists(jar)) {
                    log.accept("[外掛] 已清理舊版 jar：" + jar.getFileName());
                }
            } catch (IOException e) {
                log.accept("[警告] [外掛] 無法清理舊版 jar " + jar.getFileName() + "：" + e.getMessage());
            }
        }
    }

    /**
     * 啟動時、載入外掛前呼叫：同 id 若殘留多個 jar（例如 Windows 熱更新時舊檔仍被鎖住），
     * 保留最新的一份並刪除其餘舊檔。回傳刪除的數量。
     */
    public int cleanupSupersededJars() {
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        Map<String, Path> winners = installedById();
        Map<String, List<Path>> all = jarsByIdAll(dir);
        int deleted = 0;
        for (Map.Entry<String, List<Path>> entry : all.entrySet()) {
            List<Path> jars = entry.getValue();
            if (jars.size() <= 1) {
                continue;
            }
            Path keep = winners.get(entry.getKey());
            if (keep == null) {
                continue;
            }
            Path keepNormalized = keep.toAbsolutePath().normalize();
            for (Path jar : jars) {
                if (jar.toAbsolutePath().normalize().equals(keepNormalized)) {
                    continue;
                }
                try {
                    if (Files.deleteIfExists(jar)) {
                        deleted++;
                        log.accept("[外掛] 已清理舊版 jar：" + jar.getFileName());
                    }
                } catch (IOException e) {
                    log.accept("[警告] [外掛] 無法清理舊版 jar " + jar.getFileName() + "：" + e.getMessage());
                }
            }
        }
        return deleted;
    }

    /** 裝過的外掛 id（含之後被使用者刪掉的）。 */
    public Set<String> knownIds() {
        return state.knownIds();
    }

    public void markKnown(Set<String> ids) {
        state.markKnown(ids);
    }

    static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 測試用：列出狀態檔內容。 */
    List<String> knownIdList() {
        return Arrays.asList(knownIds().toArray(new String[0]));
    }
}
