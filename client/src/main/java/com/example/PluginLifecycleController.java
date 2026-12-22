package com.example;

import com.example.plugin.ExternalPluginLoader;
import com.example.plugin.PluginCatalog;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginManager;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginUpdater;
import com.example.plugin.PluginsManifest;
import com.example.ui.PluginSettingsPanel;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * #1748 「設定 → 外掛」的生命週期：掃描、檢查更新、下載安裝、熱載入、移除與重啟提示。
 * 從 {@link App} 抽出，App 只負責組裝與分頁版面。
 *
 * <p>#1751 會碰磁碟的動作（排定／取消移除、核准／略過自製外掛、勾選與釘選後存設定檔）一律丟到
 * {@code io}（App 的 {@code plugin-load} 單一背景執行緒）執行，寫完再回 EDT 更新畫面，EDT 不會被防毒掃描卡住。
 * 除特別註明外，公開方法都在 EDT 呼叫。
 */
final class PluginLifecycleController {

    /** App 這一側的畫面與設定（分頁、底部導覽、狀態列、設定檔）。 */
    interface Host {
        /** 「設定 → 外掛」面板；還沒建好時為 null。 */
        PluginSettingsPanel panel();

        /** 依目前停用清單重新隱藏／顯示底部分頁入口。 */
        void refreshNavVisibility();

        /** 把目前的釘選清單套到底部導覽列與「工具」頁。 */
        void applyPinnedNav(Set<String> pinned);

        /** EDT 上擷取設定，背景寫檔（#1751）。 */
        void saveConfigInBackground();

        void showQuietNotice(String text);

        /** 熱載入成功：建立分頁、啟動外掛。 */
        void onPluginHotLoaded(String id);

        /**
         * 免重啟熱更新切換新外掛：重建分頁（保留目前選中的分頁）、啟動新實例並回報是否成功。
         * 失敗時呼叫端會自動卸載並退回重啟後套用。
         */
        default boolean onPluginHotReloaded(String id) {
            onPluginHotLoaded(id);
            return true;
        }

        /** 檢查指定外掛目前是否忙碌；回 null 表示可安全熱更新，否則回簡短原因。 */
        default String pluginBusyReason(String id) {
            return null;
        }

        void requestRelaunch();

        void appendLog(String line);
    }

    /** 外掛清單／下載這些走網路的動作（App 端由 {@link AppClientUpdateUi} 實作）。 */
    interface UpdatesPort {
        void checkPlugins(Consumer<AppClientUpdateUi.PluginCheck> onEdt);

        void updatePlugins(Collection<PluginsManifest.Entry> entries,
                           Consumer<AppClientUpdateUi.PluginUpdateResult> onEdt);

        /**
         * 背景執行緒呼叫：下載單一外掛到獨立的帶版號 jar 檔（避免覆蓋 Windows 鎖住的舊檔）。
         * 未實作時回 null，呼叫端會退回既有 {@link #updatePlugins} 下載成 {@code .new}。
         */
        default Path downloadPluginForHotReload(PluginsManifest.Entry entry)
                throws IOException, InterruptedException {
            return null;
        }

        /** 背景執行緒呼叫。 */
        boolean refreshOfficialManifestQuietly();

        void downloadOfficialPlugin(PluginsManifest.Entry entry, Consumer<String> onDone);

        String pluginUpdateNote();

        String pluginPendingStatus();

        void refreshPendingPluginUpdates(boolean log);
    }

    private final PluginFolder pluginFolder;
    private final PluginManager pluginManager;
    private final PluginSettingsCoordinator coordinator;
    private final ClassLoader parentLoader;
    private final String coreVersion;
    private final Executor io;
    private final Host host;
    private final UpdatesPort updates;
    /** 釘選清單與 App 共用同一份（App 存檔、套用設定時讀寫）。 */
    private final Set<String> pinnedNavPluginIds;

    /** 只有最新一次排程的背景重掃結果會套用到畫面，比較舊的（已被取代的）直接丟掉。 */
    private final AtomicLong wireSeq = new AtomicLong();
    /** 有外掛已下載但這次無法熱載入，要重新啟動才會生效（#1430）；重啟前一直保持提示。 */
    private boolean restartPending;
    /** 最近一次接線傳入的啟動載入結果（熱更新後重掃時保留略過提示）。 */
    private ExternalPluginLoader.Result lastExternal;

    PluginLifecycleController(PluginFolder pluginFolder, PluginManager pluginManager,
                              PluginSettingsCoordinator coordinator, ClassLoader parentLoader, String coreVersion,
                              Executor io, Host host, UpdatesPort updates, Set<String> pinnedNavPluginIds) {
        this.pluginFolder = pluginFolder;
        this.pluginManager = pluginManager;
        this.coordinator = coordinator;
        this.parentLoader = parentLoader;
        this.coreVersion = coreVersion;
        this.io = io;
        this.host = host;
        this.updates = updates;
        this.pinnedNavPluginIds = pinnedNavPluginIds;
    }

    boolean restartPending() {
        return restartPending;
    }

    /**
     * 啟動時（背景外的啟動流程）：套用已下載的外掛更新、解出還沒裝過的內建外掛（完整版 jar 才有種子），再載入外掛資料夾。
     * 任何錯誤都只寫日誌與「設定 → 外掛」的提示，不跳視窗。
     */
    ExternalPluginLoader.Result loadExternalPlugins() {
        PluginFolder folder = pluginFolder;
        try {
            folder.applyRemovals();
            folder.applyStaged();
            folder.migrateLegacyJarNames();
            folder.migrateMergedSchedulePlugin();
            folder.installSeeds(parentLoader);
            // 種子可能剛換上合併版定時工作；再跑一次以清掉舊 web-action jar
            folder.migrateMergedSchedulePlugin();
            // 清理先前免重啟熱更新殘留的舊版 jar（Windows 執行中可能鎖檔，下次啟動載入前刪最乾淨）
            folder.cleanupSupersededJars();
            folder.ensureApprovalBaseline();
        } catch (RuntimeException e) {
            host.appendLog("[警告] [外掛] 準備外掛資料夾失敗：" + e);
        }
        return new ExternalPluginLoader(folder.dir(), coreVersion, parentLoader, host::appendLog)
                .loadAll(pluginManager, coordinator.loadGate());
    }

    /**
     * 把外掛設定頁接上處理器並重建清單。處理器馬上接好（不碰磁碟）；掃外掛資料夾、讀官方清單與種子 jar
     * 這些磁碟 I/O 放到背景（#1658），掃完再回 EDT 套用，EDT 不會卡住。
     */
    void wire(ExternalPluginLoader.Result external) {
        PluginSettingsPanel panel = host.panel();
        if (panel == null) {
            return;
        }
        if (external != null) {
            this.lastExternal = external;
        }
        panel.setCheckUpdateHandler(() -> checkUpdates(panel, external));
        panel.setUpdateHandler(id -> updatePlugins(panel, List.of(id)));
        panel.setUpdateAllHandler(() -> updatePlugins(panel, panel.pluginUpdateIds()));
        panel.setRelaunchHandler(host::requestRelaunch);
        panel.setStateFilterChangedHandler(host::saveConfigInBackground);
        rewireHandlers(panel, external);
        long seq = wireSeq.incrementAndGet();
        io.execute(() -> {
            PluginSettingsCoordinator.Snapshot snapshot = coordinator.scan();
            List<String> pending = pendingRemovals(snapshot.rows);
            SwingUtilities.invokeLater(() -> {
                if (seq == wireSeq.get()) {
                    applySnapshot(panel, external, snapshot, pending);
                }
            });
        });
    }

    /** 背景執行緒：清單裡已排定移除的外掛。 */
    private List<String> pendingRemovals(List<PluginCatalog.Row> rows) {
        List<String> pending = new ArrayList<>();
        for (PluginCatalog.Row row : rows) {
            if (pluginFolder.isRemovalScheduled(row.id)) {
                pending.add(row.id);
            }
        }
        return pending;
    }

    private void applySnapshot(PluginSettingsPanel panel, ExternalPluginLoader.Result external,
                               PluginSettingsCoordinator.Snapshot snapshot, List<String> pending) {
        panel.setCatalog(snapshot.rows, this::onToggled);
        panel.setPendingRemoval(pending);
        panel.setLoadNotes(loadNotes(external == null ? List.of() : external.skipped()));
        updates.refreshPendingPluginUpdates(false);
        refreshRestartPrompt();
        syncEnabled(panel);
    }

    private void syncEnabled(PluginSettingsPanel panel) {
        for (String id : panel.pluginIds()) {
            panel.setPluginEnabled(id, pluginManager.isEnabled(id));
        }
    }

    /** #1512 外掛頁「檢查更新」：重掃本機資料夾並檢查線上清單；有新版只標示，不自動下載。 */
    private void checkUpdates(PluginSettingsPanel panel, ExternalPluginLoader.Result external) {
        panel.setUpdatesBusy(true);
        panel.setCatalogStatus("正在檢查…");
        updates.checkPlugins(check -> {
            Map<String, String> versions = new LinkedHashMap<>();
            Map<String, String> notes = new LinkedHashMap<>();
            check.updates.forEach((id, entry) -> {
                versions.put(id, entry.descriptor.version());
                if (!entry.notes.isBlank()) {
                    notes.put(id, entry.notes);
                }
            });
            panel.setUpdatesBusy(false);
            panel.setCatalog(check.snapshot.rows, this::onToggled);
            rewireHandlers(panel, external);
            // 排定移除的記號已由背景掃描讀進 snapshot 前寫好；這裡沿用畫面上的狀態，不在 EDT 讀磁碟
            List<String> pending = new ArrayList<>();
            for (PluginCatalog.Row row : check.snapshot.rows) {
                if (panel.isRemovalPending(row.id) || pluginFolder.isRemovalScheduled(row.id)) {
                    pending.add(row.id);
                }
            }
            panel.setPendingRemoval(pending);
            panel.setPluginUpdates(versions, notes);
            String pendingStatus = updates.pluginPendingStatus();
            panel.setCatalogStatus(pendingStatus.isEmpty() ? check.statusText()
                    : check.statusText() + "；" + pendingStatus);
            updates.refreshPendingPluginUpdates(false);
            syncEnabled(panel);
        });
    }

    /** 一次「更新」／「全部更新」的累計結果（免重啟熱更新／退回重啟／失敗）。 */
    static final class HotUpdateBatch {
        final List<String> hotReloadedIds = new ArrayList<>();
        final List<String> hotReloadedVersions = new ArrayList<>();
        final List<String> stagedIds = new ArrayList<>();
        final List<String> failedLabels = new ArrayList<>();

        List<String> handledIds() {
            List<String> all = new ArrayList<>(hotReloadedIds);
            all.addAll(stagedIds);
            return all;
        }

        String statusText(int pendingTotal) {
            if (hotReloadedIds.isEmpty() && stagedIds.isEmpty()) {
                return failedLabels.isEmpty() ? "沒有需要更新的外掛"
                        : "更新失敗：" + String.join("、", failedLabels);
            }
            List<String> parts = new ArrayList<>();
            if (!hotReloadedIds.isEmpty()) {
                if (hotReloadedIds.size() == 1 && stagedIds.isEmpty() && failedLabels.isEmpty()) {
                    parts.add("已更新至 v" + hotReloadedVersions.get(0) + "（免重啟生效）");
                } else {
                    parts.add("已更新 " + hotReloadedIds.size() + " 個外掛（免重啟生效）");
                }
            }
            if (!stagedIds.isEmpty()) {
                if (hotReloadedIds.isEmpty()) {
                    parts.add("已下載 " + Math.max(pendingTotal, stagedIds.size()) + " 個外掛更新，重新啟動後套用");
                } else {
                    parts.add(stagedIds.size() + " 個需重啟後套用");
                }
            }
            if (!failedLabels.isEmpty()) {
                parts.add("失敗：" + String.join("、", failedLabels));
            }
            return String.join("；", parts);
        }
    }

    /**
     * #1512／免重啟熱更新：使用者按「更新」／「全部更新」時，先下載到獨立的帶版號 jar（避免 Windows 鎖檔），
     * 再預先驗證相容性與載入類別；一切安全且外掛未忙碌時，卸載舊版、關閉舊 ClassLoader、即時載入新版並重建分頁。
     * 若忙碌、不相容（需要較新 API／主程式）或切換失敗，則自動退回 {@code .new} 重啟套用流程並保持舊版運作。
     */
    void updatePlugins(PluginSettingsPanel panel, Collection<String> ids) {
        List<String> wanted = new ArrayList<>(ids);
        // 先停用按鈕、顯示狀態；找清單項目（可能讀磁碟快取）放到背景，EDT 不卡
        panel.setUpdatesBusy(true);
        panel.setCatalogStatus("正在更新…");
        io.execute(() -> {
            List<PluginsManifest.Entry> entries = new ArrayList<>();
            for (String id : wanted) {
                PluginsManifest.Entry entry = coordinator.manifestEntry(id);
                if (entry != null) {
                    entries.add(entry);
                }
            }
            SwingUtilities.invokeLater(() -> {
                if (entries.isEmpty()) {
                    panel.setUpdatesBusy(false);
                    panel.setCatalogStatus("找不到外掛清單，請先按「檢查更新」");
                    return;
                }
                HotUpdateBatch batch = new HotUpdateBatch();
                processNextUpdate(panel, entries, 0, batch);
            });
        });
    }

    private void processNextUpdate(PluginSettingsPanel panel, List<PluginsManifest.Entry> entries,
                                   int index, HotUpdateBatch batch) {
        if (index >= entries.size()) {
            finishHotUpdateBatch(panel, batch);
            return;
        }
        PluginsManifest.Entry entry = entries.get(index);
        String id = entry.descriptor.id();
        String label = entry.descriptor.name() + " v" + entry.descriptor.version();
        io.execute(() -> {
            Path downloaded;
            try {
                downloaded = updates.downloadPluginForHotReload(entry);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                batch.failedLabels.add(entry.descriptor.name());
                SwingUtilities.invokeLater(() -> finishHotUpdateBatch(panel, batch));
                return;
            } catch (IOException | RuntimeException e) {
                batch.failedLabels.add(entry.descriptor.name() + "（" + PluginUpdater.shortReason(e) + "）");
                host.appendLog("[警告] [外掛] 更新 " + label + " 失敗：" + e.getMessage());
                SwingUtilities.invokeLater(() -> processNextUpdate(panel, entries, index + 1, batch));
                return;
            }
            if (downloaded == null) {
                // 舊測試 stub 或未啟用熱更新下載：退回既有 updatePlugins 路徑
                SwingUtilities.invokeLater(() -> {
                    List<PluginsManifest.Entry> rest = entries.subList(index, entries.size());
                    updates.updatePlugins(rest, result -> {
                        batch.stagedIds.addAll(result.updatedIds);
                        batch.failedLabels.addAll(result.failedLabels);
                        finishHotUpdateBatch(panel, batch);
                    });
                });
                return;
            }
            ExternalPluginLoader loader = new ExternalPluginLoader(pluginFolder.dir(), coreVersion, parentLoader,
                    host::appendLog);
            ExternalPluginLoader.PrepareResult prep = loader.prepareJar(downloaded, coordinator.loadGate());
            if (!prep.success()) {
                // 新版無法立即載入（例如需要較新 API／主程式版本）：改存成 .new 退回重啟套用，舊版不動
                stageAndLogFallback(entry, downloaded, prep.skipReason(), batch,
                        () -> processNextUpdate(panel, entries, index + 1, batch));
                return;
            }
            SwingUtilities.invokeLater(() -> swapPluginOnEdt(panel, entries, index, batch, entry, downloaded, loader,
                    prep.prepared()));
        });
    }

    private void swapPluginOnEdt(PluginSettingsPanel panel, List<PluginsManifest.Entry> entries, int index,
                                 HotUpdateBatch batch, PluginsManifest.Entry entry, Path downloaded,
                                 ExternalPluginLoader loader, ExternalPluginLoader.PreparedPlugin prepared) {
        String id = entry.descriptor.id();
        String label = entry.descriptor.name() + " v" + entry.descriptor.version();
        boolean wasLoaded = pluginManager.find(id) != null;
        if (wasLoaded) {
            String busy = host.pluginBusyReason(id);
            if (busy != null && !busy.isBlank()) {
                prepared.close();
                io.execute(() -> stageAndLogFallback(entry, downloaded, busy, batch,
                        () -> processNextUpdate(panel, entries, index + 1, batch)));
                return;
            }
        }
        Path oldJar = pluginManager.loadedJarOf(id);
        boolean ok;
        try {
            if (wasLoaded) {
                pluginManager.unload(id);
            }
            ExternalPluginLoader.SingleLoadResult reg = loader.registerPrepared(prepared, pluginManager);
            if (!reg.success()) {
                ok = false;
            } else if (wasLoaded) {
                ok = host.onPluginHotReloaded(id);
            } else {
                host.onPluginHotLoaded(id);
                ok = pluginManager.find(id) != null && !pluginManager.hasFailedPanel(id);
            }
        } catch (RuntimeException | LinkageError e) {
            host.appendLog("[警告] [外掛] 熱更新 " + label + " 發生錯誤：" + e);
            ok = false;
        }
        if (ok) {
            batch.hotReloadedIds.add(id);
            batch.hotReloadedVersions.add(entry.descriptor.version());
            host.appendLog("[外掛] 已免重啟更新 " + label);
            io.execute(() -> {
                pluginFolder.clearStaged(id, downloaded);
                if (oldJar != null && !oldJar.toAbsolutePath().normalize()
                        .equals(downloaded.toAbsolutePath().normalize())) {
                    try {
                        Files.deleteIfExists(oldJar);
                    } catch (IOException ignored) {
                        // Windows 上舊 jar 若仍暫時鎖住，下次啟動 cleanupSupersededJars 會清掉
                    }
                }
                SwingUtilities.invokeLater(() -> processNextUpdate(panel, entries, index + 1, batch));
            });
            return;
        }
        // 新版切換／啟動失敗：卸載半套狀態、嘗試恢復舊版，並把新版存成 .new 退回重啟套用
        pluginManager.unload(id);
        boolean rolledBack = false;
        if (wasLoaded && oldJar != null && Files.isRegularFile(oldJar)) {
            ExternalPluginLoader.PrepareResult back = loader.prepareJar(oldJar, coordinator.loadGate());
            if (back.success()) {
                ExternalPluginLoader.SingleLoadResult regBack = loader.registerPrepared(back.prepared(), pluginManager);
                if (regBack.success()) {
                    try {
                        rolledBack = host.onPluginHotReloaded(id);
                    } catch (RuntimeException | LinkageError ignored) {
                        rolledBack = false;
                    }
                }
            }
        }
        if (wasLoaded && !rolledBack) {
            restartPending = true;
        }
        io.execute(() -> stageAndLogFallback(entry, downloaded, "熱更新切換失敗", batch,
                () -> processNextUpdate(panel, entries, index + 1, batch)));
    }

    private void stageAndLogFallback(PluginsManifest.Entry entry, Path downloaded, String reason,
                                     HotUpdateBatch batch, Runnable nextOnEdt) {
        String id = entry.descriptor.id();
        String label = entry.descriptor.name() + " v" + entry.descriptor.version();
        try {
            pluginFolder.stageJar(id, downloaded);
            batch.stagedIds.add(id);
            host.appendLog("[外掛] " + label + " 無法立即熱更新（" + reason + "），已排定重啟後套用");
        } catch (IOException e) {
            restartPending = true;
            batch.failedLabels.add(entry.descriptor.name() + "（無法寫入暫存更新）");
            host.appendLog("[警告] [外掛] 無法排定重啟套用 " + label + "：" + e.getMessage());
        }
        SwingUtilities.invokeLater(nextOnEdt);
    }

    private void finishHotUpdateBatch(PluginSettingsPanel panel, HotUpdateBatch batch) {
        io.execute(() -> {
            int pendingTotal = coordinator.pendingUpdates().size();
            PluginSettingsCoordinator.Snapshot snapshot =
                    batch.hotReloadedIds.isEmpty() ? null : coordinator.scan();
            List<String> pending = snapshot == null ? List.of() : pendingRemovals(snapshot.rows);
            SwingUtilities.invokeLater(() -> {
                panel.setUpdatesBusy(false);
                panel.clearPluginUpdates(batch.handledIds());
                if (snapshot != null) {
                    applySnapshot(panel, lastExternal, snapshot, pending);
                    rewireHandlers(panel, lastExternal);
                }
                panel.setCatalogStatus(batch.statusText(pendingTotal));
                updates.refreshPendingPluginUpdates(!batch.stagedIds.isEmpty());
                if (!batch.stagedIds.isEmpty()) {
                    host.showQuietNotice("部分外掛無法立即熱更新，重新啟動後套用");
                }
                refreshRestartPrompt();
            });
        });
    }

    private void rewireHandlers(PluginSettingsPanel panel, ExternalPluginLoader.Result external) {
        panel.setRemoveHandler((id, remove) -> requestRemoval(panel, id, remove));
        panel.setInstallHandler(id -> approveAndHotLoad(panel, external, id));
        panel.setSkipHandler(id -> skipCustom(panel, external, id));
        panel.setDownloadHandler(id -> startOfficialDownload(panel, id));
        panel.setInstallAllHandler(() -> {
            for (String id : panel.availableIds()) {
                if (!panel.isDownloadBusy(id)) {
                    startOfficialDownload(panel, id);
                }
            }
        });
    }

    /**
     * #1751 「移除」／「復原」：畫面先切換（回傳 true），寫／刪移除記號在背景做；
     * 背景寫失敗（例如外掛 jar 已不在）再回 EDT 把這一列還原並顯示原因。
     */
    boolean requestRemoval(PluginSettingsPanel panel, String id, boolean remove) {
        boolean official = panel.isOfficialPlugin(id);
        io.execute(() -> {
            boolean ok;
            if (remove) {
                ok = pluginFolder.scheduleRemoval(id, official);
            } else {
                pluginFolder.cancelRemoval(id);
                ok = true;
            }
            SwingUtilities.invokeLater(() -> {
                if (!ok) {
                    Set<String> pending = new LinkedHashSet<>();
                    for (String rowId : panel.pluginIds()) {
                        if (panel.isRemovalPending(rowId) && !rowId.equals(id)) {
                            pending.add(rowId);
                        }
                    }
                    panel.setPendingRemoval(pending);
                    panel.setCatalogStatus("無法移除「" + id + "」");
                }
                refreshRestartPrompt();
            });
        });
        return true;
    }

    /** #1751 略過自製外掛：寫狀態檔在背景，寫完回 EDT 重建清單。 */
    void skipCustom(PluginSettingsPanel panel, ExternalPluginLoader.Result external, String id) {
        io.execute(() -> {
            pluginFolder.skipCustom(id);
            SwingUtilities.invokeLater(() -> {
                panel.setCatalogStatus("已略過「" + id + "」");
                wire(external);
            });
        });
    }

    /** #1751 核准自製外掛：寫狀態檔在背景，寫完回 EDT 啟用並熱載入。 */
    void approveAndHotLoad(PluginSettingsPanel panel, ExternalPluginLoader.Result external, String id) {
        panel.setCatalogStatus("正在載入…");
        io.execute(() -> {
            pluginFolder.approveCustom(id);
            SwingUtilities.invokeLater(() -> {
                enableAfterInstall(id);
                hotLoadAfterInstall(panel, external, id);
            });
        });
    }

    static List<String> loadNotes(List<String> skipped) {
        if (skipped == null || skipped.isEmpty()) {
            return skipped;
        }
        List<String> notes = new ArrayList<>();
        for (String line : skipped) {
            if (line != null && (line.contains("尚未核准安裝") || line.contains("略過舊檔"))) {
                continue;
            }
            notes.add(line);
        }
        return notes;
    }

    /** 剛裝好的外掛預設啟用（#1430）：之前存過的停用清單不能讓它裝了卻看不到分頁。 */
    private void enableAfterInstall(String id) {
        if (pluginManager.forgetDisabled(id)) {
            host.refreshNavVisibility();
            host.saveConfigInBackground();
        }
    }

    /**
     * 下載並安裝官方外掛。按鈕馬上變「下載中…」並停用（防連點）；找清單項目、清除「已移除」記號都在背景做，
     * 下載完成後切成「安裝中…」再載入，失敗則還原按鈕（#1658）。
     */
    private void startOfficialDownload(PluginSettingsPanel panel, String id) {
        panel.setDownloadBusy(id, PluginSettingsPanel.DOWNLOADING_LABEL);
        panel.setCatalogStatus("正在下載…");
        io.execute(() -> {
            PluginsManifest.Entry entry = coordinator.manifestEntry(id);
            if (entry != null) {
                SwingUtilities.invokeLater(() -> downloadOfficialEntry(panel, id, entry));
                return;
            }
            // #1695：還沒有清單，或清單裡沒有這一列 → 先在背景補拉官方清單，不再要求使用者先按「檢查更新」
            SwingUtilities.invokeLater(() -> panel.setCatalogStatus("正在取得官方外掛清單…"));
            boolean fetched = updates.refreshOfficialManifestQuietly();
            PluginsManifest.Entry resolved = fetched ? coordinator.manifestEntry(id) : null;
            SwingUtilities.invokeLater(() -> {
                if (resolved != null) {
                    panel.setCatalogStatus("正在下載…");
                    downloadOfficialEntry(panel, id, resolved);
                    return;
                }
                if (!fetched) {
                    // 網路失敗：顯示連線錯誤，不依舊資料判定下架
                    panel.setCatalogStatus("無法下載：無法取得官方外掛清單，請檢查網路後再試");
                    panel.setDownloadBusy(id, null);
                    return;
                }
                // 已取得（或本機已有）清單，但裡面沒有這個外掛：已下架，清掉殘留項目
                io.execute(() -> {
                    pluginFolder.state().forgetRetiredOfficial(Set.of(id));
                    SwingUtilities.invokeLater(() -> {
                        panel.setDownloadBusy(id, null);
                        panel.setCatalogStatus("「" + id + "」已不在官方外掛清單中，已從清單移除");
                        refreshCatalogAfterPrune(panel);
                    });
                });
            });
        });
    }

    /** #1695 清掉殘留項目後背景重掃外掛清單並更新設定頁。 */
    private void refreshCatalogAfterPrune(PluginSettingsPanel panel) {
        io.execute(() -> {
            PluginSettingsCoordinator.Snapshot snapshot = coordinator.scan();
            SwingUtilities.invokeLater(() -> panel.setCatalog(snapshot.rows, this::onToggled));
        });
    }

    /** EDT：依清單項目下載官方外掛，完成後清「已移除」紀錄並載入。 */
    private void downloadOfficialEntry(PluginSettingsPanel panel, String id, PluginsManifest.Entry entry) {
        updates.downloadOfficialPlugin(entry, message -> {
            boolean done = message.startsWith("下載完成");
            if (done) {
                // 寫外掛資料夾狀態檔：用同一條背景執行緒，避免與重掃互相踩踏
                io.execute(() -> {
                    pluginFolder.clearOfficialRemoved(id);
                    SwingUtilities.invokeLater(() -> finishOfficialDownload(panel, id, message));
                });
            } else {
                SwingUtilities.invokeLater(() -> {
                    panel.setCatalogStatus(message);
                    panel.setDownloadBusy(id, null);
                });
            }
        });
    }

    private void finishOfficialDownload(PluginSettingsPanel panel, String id, String message) {
        panel.setCatalogStatus(message);
        panel.setDownloadBusy(id, PluginSettingsPanel.INSTALLING_LABEL);
        enableAfterInstall(id);
        hotLoadAfterInstall(panel, null, id);
    }

    private void hotLoadAfterInstall(PluginSettingsPanel panel, ExternalPluginLoader.Result external, String id) {
        tryHotLoad(id, result -> {
            panel.setDownloadBusy(id, null);
            if (result.success()) {
                com.example.plugin.SysHelperPlugin loaded = pluginManager.find(id);
                String shown = loaded == null || loaded.displayName().isBlank() ? id : loaded.displayName();
                panel.setCatalogStatus("已載入「" + shown + "」");
                wire(external);
                return;
            }
            panel.setCatalogStatus("已就緒，重新啟動後載入");
            restartPending = true;
            panel.setNoteRelaunchVisible(true);
            host.showQuietNotice("無法立即載入外掛，重新啟動後套用");
            wire(external);
        });
    }

    void tryHotLoad(String id, Consumer<ExternalPluginLoader.SingleLoadResult> onUi) {
        if (pluginManager.find(id) != null) {
            onUi.accept(ExternalPluginLoader.SingleLoadResult.skip("外掛已載入"));
            return;
        }
        io.execute(() -> {
            java.nio.file.Path jar = pluginFolder.installedById().get(id);
            ExternalPluginLoader loader = new ExternalPluginLoader(pluginFolder.dir(), coreVersion, parentLoader,
                    host::appendLog);
            ExternalPluginLoader.SingleLoadResult result = jar == null
                    ? ExternalPluginLoader.SingleLoadResult.skip("找不到外掛 jar")
                    : loader.loadJar(jar, pluginManager, coordinator.loadGate());
            SwingUtilities.invokeLater(() -> {
                if (result.success()) {
                    host.onPluginHotLoaded(id);
                }
                onUi.accept(result);
            });
        });
    }

    /**
     * 頁尾「立即重啟」：有已下載的更新、排定移除的外掛，或無法熱載入的外掛時顯示。
     * 移除狀態看畫面上的列（背景寫好記號前畫面已先切換），不在 EDT 讀外掛資料夾（#1658、#1751）。
     */
    void refreshRestartPrompt() {
        PluginSettingsPanel panel = host.panel();
        if (panel == null) {
            return;
        }
        boolean pendingRemoval = false;
        for (String rowId : panel.pluginIds()) {
            if (panel.isRemovalPending(rowId)) {
                pendingRemoval = true;
                break;
            }
        }
        String note = updates.pluginUpdateNote();
        boolean pluginUpdates = note != null && !note.isBlank();
        panel.setNoteRelaunchVisible(pluginUpdates || pendingRemoval || restartPending);
    }

    /** 「設定 → 外掛」開關：立刻隱藏／恢復分頁入口，設定檔在背景寫（#1751）。 */
    void onToggled(String pluginId, boolean enabled) {
        pluginManager.setEnabled(pluginId, enabled);
        host.refreshNavVisibility();
        host.saveConfigInBackground();
    }

    /** #1785 「工具」頁卡片上的小釘選鈕：立刻重排底部列與「工具」頁，設定檔在背景寫（#1751）。 */
    void onPinToggled(String pluginId, boolean pinned) {
        if (pinned) {
            pinnedNavPluginIds.add(pluginId);
        } else {
            pinnedNavPluginIds.remove(pluginId);
        }
        host.applyPinnedNav(pinnedNavPluginIds);
        host.saveConfigInBackground();
    }
}
