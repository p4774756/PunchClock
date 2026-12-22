package com.example.plugin;

import com.example.ClientUpdatePolicy;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 逐一比對外掛並只下載有變動的 jar（#1361）。
 *
 * <p>判斷規則（{@link #plan}）：
 * <ul>
 *   <li>外掛 API 太新、或需要的主程式比目標主程式新 → 不動。</li>
 *   <li>沒安裝、也沒裝過 → 新外掛，下載。</li>
 *   <li>裝過但被使用者刪掉 → 不動。</li>
 *   <li>已安裝：遠端版本不比本機舊、且 sha256 不同 → 下載。外掛 jar 是可重現建置（固定時間戳），
 *   沒改過的外掛 sha256 不變，不會重抓。</li>
 * </ul>
 * 下載後校驗大小與 sha256，存成 {@code <檔名>.new}，下次啟動由 {@link PluginFolder#applyStaged()} 換上。
 */
public final class PluginUpdater {

    /** 下載介面，測試可替換。 */
    public interface Downloader {
        InputStream open(URI uri) throws IOException, InterruptedException;
    }

    /** 更新失敗，帶一句給使用者看的簡短原因（#1559）。 */
    public static class UpdateFailedException extends IOException {
        private final String reason;

        public UpdateFailedException(String reason) {
            super(reason);
            this.reason = reason;
        }

        public UpdateFailedException(String reason, Throwable cause) {
            super(reason, cause);
            this.reason = reason;
        }

        public String reason() {
            return reason;
        }
    }

    /** 下載後的大小或 sha256 對不上；會自動重試一次（#1559）。 */
    public static final class ChecksumFailedException extends UpdateFailedException {
        public ChecksumFailedException() {
            super("檔案校驗失敗");
        }
    }

    /** 下載到一半連線中斷（例如被截斷）；會自動重試一次（#1559）。 */
    public static final class TransferInterruptedException extends UpdateFailedException {
        public TransferInterruptedException(Throwable cause) {
            super("下載中斷", cause);
        }
    }

    /** 失敗時顯示在狀態文字裡的簡短原因（#1559）。 */
    public static String shortReason(Throwable error) {
        if (error instanceof UpdateFailedException) {
            return ((UpdateFailedException) error).reason();
        }
        if (error instanceof IOException) {
            return "下載失敗";
        }
        return "發生錯誤";
    }

    /** 本機已安裝外掛的版本與 sha256。 */
    public static final class Installed {
        final String version;
        final String sha256;

        public Installed(String version, String sha256) {
            this.version = version;
            this.sha256 = sha256 == null ? "" : sha256.toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** 一次檢查的結果。 */
    public static final class Outcome {
        public final List<String> updated;
        public final List<String> failed;

        Outcome(List<String> updated, List<String> failed) {
            this.updated = Collections.unmodifiableList(updated);
            this.failed = Collections.unmodifiableList(failed);
        }

        public boolean hasUpdates() {
            return !updated.isEmpty();
        }
    }

    private final PluginFolder folder;
    private final Downloader downloader;
    private final Consumer<String> log;

    public PluginUpdater(PluginFolder folder, Downloader downloader, Consumer<String> log) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.downloader = Objects.requireNonNull(downloader, "downloader");
        this.log = log == null ? s -> { } : log;
    }

    public static List<PluginsManifest.Entry> plan(PluginsManifest manifest, Map<String, Installed> installed,
                                                   Set<String> knownIds, Set<String> removedOfficialIds,
                                                   String targetCoreVersion, int hostApiVersion) {
        List<PluginsManifest.Entry> todo = new ArrayList<>();
        if (manifest == null) {
            return todo;
        }
        Set<String> removed = removedOfficialIds == null ? Set.of() : removedOfficialIds;
        for (PluginsManifest.Entry entry : manifest.plugins()) {
            PluginDescriptor remote = entry.descriptor;
            if (remote.apiVersion() > hostApiVersion
                    || !ExternalPluginLoader.isCoreNewEnough(targetCoreVersion, remote.minCoreVersion(), false)) {
                continue;
            }
            Installed local = installed.get(remote.id());
            if (local == null) {
                if (removed.contains(remote.id())) {
                    continue;
                }
                if (!knownIds.contains(remote.id())) {
                    todo.add(entry);
                }
                continue;
            }
            boolean notOlder = !PluginDescriptor.isValidVersion(local.version)
                    || ClientUpdatePolicy.compareSemver(remote.version(), local.version) >= 0;
            if (notOlder && !entry.sha256.equals(local.sha256)) {
                todo.add(entry);
            }
        }
        return todo;
    }

    /** 本機外掛資料夾目前的版本與 sha256（已下載待套用的 .new 優先，避免重複下載）。 */
    public Map<String, Installed> installed() {
        Map<String, Installed> map = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Path> e : folder.installedById().entrySet()) {
            Path jar = e.getValue();
            Path stagedCanonical = folder.dir().resolve(PluginFolder.jarFileName(e.getKey()) + PluginFolder.STAGED_SUFFIX);
            Path stagedByJar = jar.resolveSibling(jar.getFileName() + PluginFolder.STAGED_SUFFIX);
            Path effective = Files.isRegularFile(stagedCanonical) ? stagedCanonical
                    : (Files.isRegularFile(stagedByJar) ? stagedByJar : jar);
            try {
                PluginDescriptor d = PluginDescriptor.read(effective);
                map.put(e.getKey(), new Installed(d.version(), ClientUpdatePolicy.sha256(effective)));
            } catch (IOException ignored) {
                // 壞掉的視為沒安裝
            }
        }
        return map;
    }

    /**
     * 依清單下載需要更新的外掛。
     *
     * @param targetCoreVersion 準備要跑的主程式版本（主程式也要更新時傳新版號）
     */
    public Outcome sync(PluginsManifest manifest, String targetCoreVersion) {
        Map<String, Installed> installed = stagedAwareInstalled(manifest);
        List<PluginsManifest.Entry> todo = plan(manifest, installed, folder.knownIds(),
                folder.state().removedOfficialIds(), targetCoreVersion, PluginManager.HOST_API_VERSION);
        List<String> updated = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (PluginsManifest.Entry entry : todo) {
            String label = entry.descriptor.name() + " v" + entry.descriptor.version();
            try {
                download(entry);
                updated.add(label);
                log.accept("[外掛] 已下載 " + label + "，下次啟動套用");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failed.add(label);
                break;
            } catch (IOException | RuntimeException e) {
                failed.add(label);
                log.accept("[警告] [外掛] 下載 " + label + " 失敗：" + e.getMessage());
            }
        }
        return new Outcome(updated, failed);
    }

    /**
     * #1512 外掛頁「檢查更新」：本機已安裝、且清單裡有新版的外掛（不含沒裝的新外掛）。
     * 已下載成 {@code .new} 待套用的不會再列出；只看、不下載。
     */
    public List<PluginsManifest.Entry> availableUpdates(PluginsManifest manifest, String targetCoreVersion) {
        List<PluginsManifest.Entry> out = new ArrayList<>();
        if (manifest == null) {
            return out;
        }
        Map<String, Installed> installed = installed();
        for (PluginsManifest.Entry entry : plan(manifest, installed, folder.knownIds(),
                folder.state().removedOfficialIds(), targetCoreVersion, PluginManager.HOST_API_VERSION)) {
            if (installed.containsKey(entry.descriptor.id())) {
                out.add(entry);
            }
        }
        return out;
    }

    /**
     * #1581 已安裝、清單裡有更新的版本，但新版需要較新的外掛 API 或主程式（例如 API v5 外掛遇到舊主程式）。
     * 這些不會被下載（目前版本照常使用），外掛頁只提示「需先更新主程式」。
     */
    public static List<PluginsManifest.Entry> needsNewerCore(PluginsManifest manifest, Map<String, Installed> installed,
                                                            String targetCoreVersion, int hostApiVersion) {
        List<PluginsManifest.Entry> out = new ArrayList<>();
        if (manifest == null) {
            return out;
        }
        for (PluginsManifest.Entry entry : manifest.plugins()) {
            PluginDescriptor remote = entry.descriptor;
            Installed local = installed.get(remote.id());
            if (local == null || !PluginDescriptor.isValidVersion(local.version)
                    || ClientUpdatePolicy.compareSemver(remote.version(), local.version) <= 0) {
                continue;
            }
            if (remote.apiVersion() > hostApiVersion
                    || !ExternalPluginLoader.isCoreNewEnough(targetCoreVersion, remote.minCoreVersion(), false)) {
                out.add(entry);
            }
        }
        return out;
    }

    /** 本機已安裝外掛中，新版需先更新主程式的那些（只看、不下載）。 */
    public List<PluginsManifest.Entry> needsNewerCore(PluginsManifest manifest, String targetCoreVersion) {
        return needsNewerCore(manifest, installed(), targetCoreVersion, PluginManager.HOST_API_VERSION);
    }

    /** #1512 使用者按「更新」：下載單一外掛成 {@code .new}（下次啟動套用），不動官方移除紀錄。 */
    public void update(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        download(entry, false);
    }

    /**
     * 下載單一外掛到獨立的帶版號 jar 檔（校驗大小、sha256 與 id），不覆蓋執行中（可能被 Windows 鎖住）的舊 jar。
     * 若後續無法熱更新，可呼叫 {@link PluginFolder#stageJar(String, Path)} 改排重啟後套用。
     */
    public Path downloadForHotReload(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(entry.url)) {
            throw new UpdateFailedException("下載位址不在允許清單");
        }
        try {
            return downloadToVersionedJar(entry);
        } catch (ChecksumFailedException | TransferInterruptedException first) {
            log.accept("[警告] [外掛] " + entry.descriptor.name() + " " + first.reason() + "，重試一次");
            return downloadToVersionedJar(entry);
        }
    }

    private Path downloadToVersionedJar(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        Path dir = folder.dir();
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, ".download-", ".tmp");
        try {
            try (InputStream in = downloader.open(URI.create(entry.url))) {
                try {
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new TransferInterruptedException(e);
                }
            }
            if (Files.size(temp) != entry.size || !ClientUpdatePolicy.sha256Matches(temp, entry.sha256)) {
                throw new ChecksumFailedException();
            }
            PluginDescriptor got = PluginDescriptor.read(temp);
            if (!got.id().equals(entry.descriptor.id())) {
                throw new UpdateFailedException("下載的外掛 id 不符");
            }
            Path target = folder.nextJarPathFor(got.id(), got.version(), entry.sha256);
            PluginFolder.move(temp, target);
            temp = null;
            return target;
        } finally {
            if (temp != null) {
                Files.deleteIfExists(temp);
            }
        }
    }

    private Map<String, Installed> stagedAwareInstalled(PluginsManifest manifest) {
        Map<String, Installed> installed = installed();
        // 新外掛已經下載成 .new 但還沒套用：當作已安裝
        for (PluginsManifest.Entry entry : manifest.plugins()) {
            String id = entry.descriptor.id();
            Path staged = folder.dir().resolve(PluginFolder.jarFileName(id) + PluginFolder.STAGED_SUFFIX);
            if (!installed.containsKey(id) && Files.isRegularFile(staged)) {
                try {
                    installed.put(id, new Installed(PluginDescriptor.read(staged).version(),
                            ClientUpdatePolicy.sha256(staged)));
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
        return installed;
    }

    /**
     * 下載單一外掛（例如設定頁「下載安裝」）；成功後清官方移除紀錄。
     *
     * <p>資料夾裡還沒有這個外掛時直接放成正式 jar，App 馬上就能熱載入（#1419、#1430）；
     * 已經有同 id 的 jar（可能正在執行）才存成 {@code .new}，下次啟動再換。
     */
    public void downloadOfficial(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        boolean direct = !folder.installedById().containsKey(entry.descriptor.id());
        download(entry, direct);
        folder.clearOfficialRemoved(entry.descriptor.id());
        folder.markKnown(Set.of(entry.descriptor.id()));
    }

    void download(PluginsManifest.Entry entry) throws IOException, InterruptedException {
        download(entry, false);
    }

    void download(PluginsManifest.Entry entry, boolean direct) throws IOException, InterruptedException {
        if (!ClientUpdatePolicy.isAllowedClientUpdateUrl(entry.url)) {
            throw new UpdateFailedException("下載位址不在允許清單");
        }
        try {
            downloadOnce(entry, direct);
        } catch (ChecksumFailedException | TransferInterruptedException first) {
            // 下載被截斷或損毀時，多半重抓一次就好（#1559）。
            log.accept("[警告] [外掛] " + entry.descriptor.name() + " " + first.reason() + "，重試一次");
            downloadOnce(entry, direct);
        }
    }

    private void downloadOnce(PluginsManifest.Entry entry, boolean direct) throws IOException, InterruptedException {
        Path dir = folder.dir();
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, ".download-", ".tmp");
        try {
            try (InputStream in = downloader.open(URI.create(entry.url))) {
                try {
                    Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new TransferInterruptedException(e);
                }
            }
            if (Files.size(temp) != entry.size || !ClientUpdatePolicy.sha256Matches(temp, entry.sha256)) {
                throw new ChecksumFailedException();
            }
            PluginDescriptor got = PluginDescriptor.read(temp);
            if (!got.id().equals(entry.descriptor.id())) {
                throw new UpdateFailedException("下載的外掛 id 不符");
            }
            Path staged = folder.dir().resolve(PluginFolder.jarFileName(got.id()) + PluginFolder.STAGED_SUFFIX);
            if (direct) {
                PluginFolder.move(temp, folder.jarFor(got.id()));
                temp = null;
                Files.deleteIfExists(staged);
            } else {
                PluginFolder.move(temp, staged);
                temp = null;
            }
        } finally {
            if (temp != null) {
                Files.deleteIfExists(temp);
            }
        }
    }
}
