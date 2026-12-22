package com.example;

import com.example.service.ClientUpdateCoordinator;
import com.example.service.ClientUpdateDownloader;
import com.example.service.ClientUpdateInstaller;
import com.example.plugin.PendingPluginUpdates;
import com.example.plugin.PluginFolder;
import com.example.plugin.PluginSettingsCoordinator;
import com.example.plugin.PluginUpdater;
import com.example.plugin.PluginsManifest;
import com.example.service.GithubReleaseUpdateCheck;
import com.example.service.PluginUpdateSync;
import com.example.service.UpdateNotice;
import com.example.service.TransferCancel;
import com.example.service.TransferIo;
import com.example.ui.NightTheme;
import com.example.ui.UiTheme;
import com.example.ui.TransferProgressDialog;
import com.example.ui.UiFonts;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 設定頁程式更新：檢查、提示、下載與套用。
 */
final class AppClientUpdateUi {

  private static final DateTimeFormatter UPDATE_CHECK_TIME =
          DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  /** 檢查來源顯示文字（#1296）：讓沒連雲端的使用者知道是直接問 GitHub。 */
  static final String SOURCE_GITHUB = "透過 GitHub Releases 檢查";
  static final String SOURCE_SERVER = "透過雲端伺服器檢查";

  private final App app;
  private final PluginSettingsCoordinator coordinatorForTests;
  private GithubReleaseUpdateCheck githubCheck = new GithubReleaseUpdateCheck();
  private java.util.concurrent.Executor githubExecutor = command -> {
    Thread thread = new Thread(command, "github-update-check");
    thread.setDaemon(true);
    thread.start();
  };
  private String lastCheckSource = "";
  /** #1361 最近一次取得的外掛清單（含主程式原始碼摘要），供「只更新外掛」判斷。 */
  private volatile PluginsManifest latestPluginsManifest;
  /** 外掛更新已下載、待重新啟動套用的提示；空字串表示沒有。 */
  private PluginUpdateSync pluginSync;
  private PluginUpdateSync pluginSyncForTests;

  AppClientUpdateUi(App app) {
    this.app = app;
    this.coordinatorForTests = null;
  }

  /** 測試用：不建立完整 {@link App}，只測外掛清單重新整理。 */
  AppClientUpdateUi(PluginSettingsCoordinator coordinator) {
    this.app = null;
    this.coordinatorForTests = coordinator;
  }

  private PluginSettingsCoordinator pluginCoordinator() {
    return coordinatorForTests != null ? coordinatorForTests : app.pluginSettingsCoordinator();
  }

  /** 測試用：換掉 GitHub 查詢與執行緒。 */
  void useGithubCheckForTests(GithubReleaseUpdateCheck check, java.util.concurrent.Executor executor) {
    this.githubCheck = check;
    this.githubExecutor = executor;
  }

  /** 沒啟用雲端或心跳沒在跑時，直接問 GitHub Releases，不必先架伺服器。 */
  static boolean shouldCheckGithubDirectly(boolean cloudEnabled, boolean heartbeatActive) {
    return !cloudEnabled || !heartbeatActive;
  }

  ClientUpdateCoordinator.Actions actions() {
    return new ClientUpdateCoordinator.Actions() {
      @Override
      public String localDigest() {
        return AppVersion.SOURCE_DIGEST;
      }

      @Override
      public String localVersion() {
        return AppVersion.VERSION;
      }

      @Override
      public String localLabel() {
        return AppVersion.buildLabel();
      }

      @Override
      public boolean idle() {
        return app.isIdleForUpdate();
      }

      @Override
      public void log(String line) {
        app.appendLog(line);
      }

      @Override
      public void phase(String title) {
        showUpdatePhase(title);
      }

      @Override
      public void warn(String message) {
        showUpdateWarning(message);
      }

      @Override
      public Path download(UpdateNotice notice) throws Exception {
        Path jar = downloadClientUpdateWithProgress(notice);
        // #1512 版本頁只更新主程式；外掛到「設定 → 外掛」按「檢查更新」另外處理。
        return jar;
      }

      @Override
      public boolean canInstall() {
        return ClientUpdateInstaller.installTarget() != null;
      }

      @Override
      public void install(Path jar) throws Exception {
        ClientUpdateInstaller.relaunch(jar, ClientUpdateInstaller.installTarget());
      }

      @Override
      public void restart() {
        app.restartAfterUpdate();
      }

      @Override
      public void finished(boolean restarted) {
        SwingUtilities.invokeLater(() -> finishUpdateApply(restarted));
      }
    };
  }

  void onServerUpdateNotice(UpdateNotice notice) {
    boolean manual = app.pendingManualCheck;
    app.pendingManualCheck = false;
    if (!acceptServerUpdateNotice(manual, app.updateApplying)) {
      refreshUpdateButtons();
      return;
    }
    applyUpdateNotice(notice, manual);
  }

  /** 只有手動「檢查更新」才套用心跳回來的更新通知；背景自動檢查已取消。 */
  static boolean acceptServerUpdateNotice(boolean manual, boolean updateApplying) {
    return manual && !updateApplying;
  }

  void applyUpdateNotice(UpdateNotice notice, boolean manual) {
    rememberUpdateCheck(LocalDateTime.now());
    if (notice != null && PluginUpdateSync.coreUnchanged(latestPluginsManifest, notice.version, AppVersion.SOURCE_DIGEST)) {
      // #1361 這版只改了外掛（主程式原始碼沒變）：不必重抓主程式，外掛到外掛頁「檢查更新」。
      app.appendLog("[更新] v" + notice.version + " 主程式沒有變動，只需要更新外掛");
      notice = null;
    }
    UpdateNotice offer = app.updateCoordinator.offer(notice);
    if (offer == null) {
      app.offeredUpdate = null;
      showUpToDate(manual);
    } else {
      app.offeredUpdate = offer;
      showOfferedUpdate();
      announceOffer(offer);
    }
    refreshUpdateButtons();
  }

  void checkForUpdateNow() {
    if (app.updateApplying || app.pendingManualCheck) {
      return;
    }
    if (shouldCheckGithubDirectly(app.isCloudEnabled(), app.heartbeatPort().active())) {
      checkGithubNow();
      return;
    }
    app.pendingManualCheck = true;
    lastCheckSource = SOURCE_SERVER;
    showUpdateText("正在檢查更新…", "正在透過雲端伺服器檢查…", NightTheme.MUTED);
    refreshUpdateButtons();
    // #1512 版本頁只管主程式：請伺服器檢查，不碰外掛。
    app.heartbeatPort().sendHeartbeat(app::appendLog, ok ->
            SwingUtilities.invokeLater(() -> finishManualUpdateCheck(ok)));
  }

  /**
   * #1488 外掛的下載路線跟主程式一致：開雲端（「啟用連線」）走雲端或區網中繼，關雲端直連 GitHub。
   * 須在 EDT 或已知安全的執行緒呼叫（會讀設定頁的雲端網址）。
   */
  synchronized PluginUpdateSync pluginSync() {
    if (pluginSyncForTests != null) {
      return pluginSyncForTests;
    }
    if (app != null && app.isCloudEnabled()) {
      ClientUpdateDownloader.Source source = app.updateSource();
      String base = PluginUpdateSync.normalizeBase(source.url());
      if (!base.isEmpty()) {
        return PluginUpdateSync.viaCloud(new PluginFolder(PluginFolder.defaultDir(), app::appendLog),
                app::appendLog, source.client(), base);
      }
    }
    if (pluginSync == null) {
      pluginSync = new PluginUpdateSync(new PluginFolder(PluginFolder.defaultDir(), app::appendLog), app::appendLog);
    }
    return pluginSync;
  }

  /** 測試用：換掉外掛同步。 */
  void usePluginSyncForTests(PluginUpdateSync sync) {
    this.pluginSyncForTests = sync;
  }

  /**
   * 背景執行緒：最新主程式 Release 附的外掛清單網址（#1543 起只當備援）。走雲端時直接用雲端清單，不問 GitHub。
   */
  static String pluginManifestUrl(PluginUpdateSync sync, GithubReleaseUpdateCheck check)
          throws GithubReleaseUpdateCheck.CheckException {
    if (sync.viaCloud()) {
      return sync.cloudManifestUrl();
    }
    return check.check(AppVersion.VERSION).pluginsManifestUrl;
  }

  /**
   * #1543 背景執行緒：抓外掛清單。走雲端時只問雲端（雲端自己會退回）；直連時先讀固定的
   * {@code plugins} Release 清單，抓不到或內容不對才問 GitHub 最新主程式 Release 附的清單。
   */
  static PluginUpdateSync.ManifestFetch fetchPluginManifest(PluginUpdateSync sync, GithubReleaseUpdateCheck check)
          throws IOException, InterruptedException {
    if (sync.viaCloud()) {
      return sync.fetchManifestWithBody(sync.cloudManifestUrl());
    }
    IOException fixedFailure;
    try {
      return sync.fetchManifestWithBody(com.example.ClientUpdatePolicy.PLUGINS_RELEASE_MANIFEST_URL);
    } catch (IOException | RuntimeException ex) {
      fixedFailure = ex instanceof IOException ? (IOException) ex : new IOException(ex.getMessage(), ex);
    }
    String fallback = pluginManifestUrl(sync, check);
    if (fallback == null || fallback.isBlank()) {
      throw fixedFailure;
    }
    return sync.fetchManifestWithBody(fallback);
  }

    /** 測試用：不要在啟動時抓線上清單（免得真的連網的結果蓋掉測試放進去的清單）。 */
    static volatile boolean skipStartupManifestFetchForTests;

    /** 啟動後在背景安靜抓一次 {@code plugins.json}；失敗沿用快取，不彈窗、不出聲。 */
    void startupFetchPluginManifest() {
        if (skipStartupManifestFetchForTests) {
            return;
        }
        PluginUpdateSync sync = pluginSync();
        githubExecutor.execute(() -> {
            if (refreshOfficialManifestQuietly(sync) && app.serverRefs.pluginSettingsPanel != null) {
                SwingUtilities.invokeLater(app::wirePluginSettingsPanelForManifestRefresh);
            }
        });
    }

    /** #1512 外掛頁「檢查更新」一次檢查的結果。 */
    static final class PluginCheck {
        /** 這次有抓到線上清單（false 表示用本機快取）。 */
        final boolean fetched;
        final PluginSettingsCoordinator.Snapshot snapshot;
        /** 有新版的外掛：id → 清單裡的新版。 */
        final java.util.Map<String, PluginsManifest.Entry> updates;
        /** #1581 有新版但需要較新主程式的外掛：id → 清單裡的新版（不下載，只提示）。 */
        final java.util.Map<String, PluginsManifest.Entry> needsCore;

        PluginCheck(boolean fetched, PluginSettingsCoordinator.Snapshot snapshot,
                    java.util.Map<String, PluginsManifest.Entry> updates) {
            this(fetched, snapshot, updates, java.util.Map.of());
        }

        PluginCheck(boolean fetched, PluginSettingsCoordinator.Snapshot snapshot,
                    java.util.Map<String, PluginsManifest.Entry> updates,
                    java.util.Map<String, PluginsManifest.Entry> needsCore) {
            this.fetched = fetched;
            this.snapshot = snapshot;
            this.updates = updates;
            this.needsCore = needsCore == null ? java.util.Map.of() : needsCore;
        }

        /** 狀態文字：已是最新／N 個外掛有新版／M 個外掛的新版需先更新主程式／檢查失敗（使用本機快取）。 */
        String statusText() {
            String core = needsCore.isEmpty() ? "" : needsCore.size() + " 個外掛的新版需先更新主程式";
            if (!updates.isEmpty()) {
                return updates.size() + " 個外掛有新版" + (core.isEmpty() ? "" : "；" + core);
            }
            if (!core.isEmpty()) {
                return core;
            }
            return fetched ? "已是最新" : "檢查失敗（使用本機快取）";
        }
    }

    /**
     * #1512 外掛頁「檢查更新」：背景重掃本機外掛資料夾並檢查線上清單（開雲端走雲端，關雲端走 GitHub），
     * 找出有新版的外掛但不下載；結果在 EDT 回呼。
     */
    void checkPlugins(java.util.function.Consumer<PluginCheck> onEdt) {
        PluginUpdateSync sync = pluginSync();
        githubExecutor.execute(() -> {
            boolean fetched = refreshOfficialManifestQuietly(sync);
            PluginSettingsCoordinator.Snapshot snapshot = pluginCoordinator().scan();
            java.util.Map<String, PluginsManifest.Entry> updates = new java.util.LinkedHashMap<>();
            java.util.Map<String, PluginsManifest.Entry> needsCore = new java.util.LinkedHashMap<>();
            try {
                PluginsManifest manifest = pluginCoordinator().effectiveManifest();
                for (PluginsManifest.Entry entry : sync.availableUpdates(manifest, AppVersion.VERSION)) {
                    updates.put(entry.descriptor.id(), entry);
                }
                for (PluginsManifest.Entry entry : sync.needsNewerCore(manifest, AppVersion.VERSION)) {
                    needsCore.put(entry.descriptor.id(), entry);
                    if (app != null) {
                        String min = entry.descriptor.minCoreVersion();
                        app.appendLog("[外掛] " + entry.descriptor.name() + " v" + entry.descriptor.version()
                                + " 需要" + (min.isEmpty() ? "較新的主程式" : "主程式 v" + min + " 以上")
                                + "（外掛 API v" + entry.descriptor.apiVersion() + "），請先更新主程式；目前版本照常使用");
                    }
                }
            } catch (RuntimeException ex) {
                if (app != null) {
                    app.appendLog("[外掛] 比對外掛版本失敗：" + ex.getMessage());
                }
            }
            if (onEdt != null) {
                SwingUtilities.invokeLater(() -> onEdt.accept(new PluginCheck(fetched, snapshot, updates, needsCore)));
            }
        });
    }

    /** #1512 外掛頁「更新」／「全部更新」的結果。 */
    static final class PluginUpdateResult {
        /** 已下載完成、重新啟動後套用的外掛 id。 */
        final java.util.List<String> updatedIds = new java.util.ArrayList<>();
        final java.util.List<String> updatedLabels = new java.util.ArrayList<>();
        final java.util.List<String> failedLabels = new java.util.ArrayList<>();

        String statusText() {
            if (updatedIds.isEmpty()) {
                return failedLabels.isEmpty() ? "沒有需要更新的外掛" : "更新失敗：" + String.join("、", failedLabels);
            }
            String text = "已更新 " + updatedIds.size() + " 個外掛";
            return failedLabels.isEmpty() ? text : text + "；失敗：" + String.join("、", failedLabels);
        }

        /**
         * #1606 累計版：有更新成功時顯示磁碟上全部待重啟套用的總數（含先前幾次點擊下載的），
         * 不是只算這一次；失敗的照舊列出，沒有成功的維持原本的說法。
         */
        String statusText(int pendingTotal) {
            if (updatedIds.isEmpty()) {
                return statusText();
            }
            String text = "已下載 " + Math.max(pendingTotal, updatedIds.size()) + " 個外掛更新，重新啟動後套用";
            return failedLabels.isEmpty() ? text : text + "；失敗：" + String.join("、", failedLabels);
        }
    }

    /**
     * #1512 使用者按「更新」後才下載：背景逐一下載成 {@code .new}（走雲端或 GitHub，同主程式路線），
     * 下次啟動套用；結果在 EDT 回呼。
     */
    void updatePlugins(java.util.Collection<PluginsManifest.Entry> entries,
                       java.util.function.Consumer<PluginUpdateResult> onEdt) {
        PluginUpdateSync sync = pluginSync();
        java.util.List<PluginsManifest.Entry> todo = new java.util.ArrayList<>(entries);
        githubExecutor.execute(() -> {
            PluginUpdateResult result = new PluginUpdateResult();
            for (PluginsManifest.Entry entry : todo) {
                String label = entry.descriptor.name() + " v" + entry.descriptor.version();
                try {
                    sync.update(entry);
                    result.updatedIds.add(entry.descriptor.id());
                    result.updatedLabels.add(label);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result.failedLabels.add(entry.descriptor.name());
                    break;
                } catch (IOException | RuntimeException e) {
                    result.failedLabels.add(entry.descriptor.name() + "（" + PluginUpdater.shortReason(e) + "）");
                    if (app != null) {
                        app.appendLog("[警告] [外掛] 更新 " + label + " 失敗：" + e.getMessage());
                    }
                }
            }
            if (onEdt != null) {
                SwingUtilities.invokeLater(() -> onEdt.accept(result));
            }
        });
    }

    /** 背景執行緒：下載單一外掛到獨立的帶版號 jar（免重啟熱更新用）。 */
    java.nio.file.Path downloadPluginForHotReload(PluginsManifest.Entry entry)
            throws IOException, InterruptedException {
        return pluginSync().downloadForHotReload(entry);
    }

    /** 安靜下載並套用 {@code plugins.json}；須在背景執行緒呼叫。 */
    boolean refreshOfficialManifestQuietly() {
        return refreshOfficialManifestQuietly(pluginSync());
    }

    boolean refreshOfficialManifestQuietly(PluginUpdateSync sync) {
        try {
            PluginUpdateSync.ManifestFetch fetched = fetchPluginManifest(sync, githubCheck);
            latestPluginsManifest = fetched.manifest;
            pluginCoordinator().setManifest(fetched.manifest, fetched.rawJson);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    void downloadOfficialPlugin(PluginsManifest.Entry entry, java.util.function.Consumer<String> onDone) {
        PluginUpdateSync sync = pluginSync();
        githubExecutor.execute(() -> {
            String message;
            try {
                sync.downloadOfficial(entry);
                message = "下載完成";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                message = "下載已中斷";
            } catch (java.io.IOException | RuntimeException e) {
                String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                message = "下載失敗：" + detail;
                app.appendLog("[警告] [外掛] " + message);
            }
            if (onDone != null) {
                onDone.accept(message);
            }
        });
    }

  /**
   * #1606 目前待重啟套用的外掛更新說明（以資料夾裡實際存在的 .new 檔累計，不是只算單次點擊）；沒有就是空字串。
   */
  String pluginUpdateNote() {
    return PendingPluginUpdates.summary(pluginCoordinator().pendingUpdates());
  }

  /** #1606 頂端狀態列：待套用的總數；沒有待套用就是空字串。 */
  String pluginPendingStatus() {
    return PendingPluginUpdates.statusText(pluginCoordinator().pendingUpdates());
  }

  /** EDT：外掛更新已下載、被套用或按了檢查更新之後，把累計的待重啟更新同步到「設定 → 外掛」（列標示與下方提示）。 */
  void refreshPendingPluginUpdates(boolean log) {
    java.util.List<PluginFolder.StagedUpdate> pending = pluginCoordinator().pendingUpdates();
    String note = PendingPluginUpdates.summary(pending);
    if (app == null) {
      return;
    }
    if (log && !note.isEmpty()) {
      app.appendLog("[外掛] " + note);
    }
    // 版本卡片正顯示「已是最新版本」時，待重啟的外掛更新提示與按鈕也跟著更新
    if (app.serverRefs.updateStatusTitle != null && app.offeredUpdate == null
        && "已是最新版本".equals(app.serverRefs.updateStatusTitle.getText())) {
      showUpToDate(false);
    }
    if (app.serverRefs.pluginSettingsPanel != null) {
      app.serverRefs.pluginSettingsPanel.setPendingRestart(PendingPluginUpdates.rowTexts(pending), note);
      app.refreshPluginRestartPrompt();
    }
  }

  void finishManualUpdateCheck(boolean ok) {
    if (!app.pendingManualCheck) {
      refreshUpdateButtons();
      return;
    }
    app.pendingManualCheck = false;
    if (app.updateApplying) {
      refreshUpdateButtons();
      return;
    }
    if (!ok) {
      if (app.offeredUpdate != null) {
        showOfferedUpdate();
        if (app.serverRefs.updateStatusTitle != null) {
          app.serverRefs.updateStatusTitle.setText("檢查失敗");
          app.serverRefs.updateStatusTitle.setForeground(updateErrorColor());
        }
        refreshUpdateButtons();
        return;
      }
      // 伺服器連不上時改問 GitHub，不讓使用者卡住。
      app.appendLog("[更新] 伺服器連不上，改透過 GitHub Releases 檢查");
      checkGithubNow();
      return;
    }
    applyUpdateNotice(null, true);
  }

  /** 在背景問 GitHub；結果回 EDT 套用。失敗只顯示白話提示並恢復按鈕。 */
  void checkGithubNow() {
    app.pendingManualCheck = true;
    lastCheckSource = SOURCE_GITHUB;
    showUpdateText("正在檢查更新…", "正在透過 GitHub 檢查更新…", NightTheme.MUTED);
    refreshUpdateButtons();
    GithubReleaseUpdateCheck check = githubCheck;
    githubExecutor.execute(() -> {
      UpdateNotice notice = null;
      String error = null;
      try {
        GithubReleaseUpdateCheck.Result result = check.check(AppVersion.VERSION);
        notice = result.notice;
      } catch (GithubReleaseUpdateCheck.CheckException ex) {
        error = ex.getMessage();
      } catch (RuntimeException ex) {
        error = "無法連線至 GitHub 檢查更新，請稍後再試。";
      }
      final UpdateNotice found = notice;
      final String failure = error;
      SwingUtilities.invokeLater(() -> finishGithubCheck(found, failure));
    });
  }

  void finishGithubCheck(UpdateNotice notice, String error) {
    app.pendingManualCheck = false;
    if (app.updateApplying) {
      refreshUpdateButtons();
      return;
    }
    if (error != null) {
      app.appendLog("[更新] " + error);
      if (app.offeredUpdate != null) {
        showOfferedUpdate();
        if (app.serverRefs.updateStatusTitle != null) {
          app.serverRefs.updateStatusTitle.setText("檢查失敗");
          app.serverRefs.updateStatusTitle.setForeground(updateErrorColor());
        }
      } else {
        showUpdateText("檢查失敗", error, updateErrorColor());
      }
      refreshUpdateButtons();
      return;
    }
    applyUpdateNotice(notice, true);
  }

  String lastCheckSourceForTests() {
    return lastCheckSource;
  }

  void applyOfferedUpdate() {
    if (app.offeredUpdate == null || app.updateApplying || app.pendingManualCheck) {
      return;
    }
    app.updateApplying = true;
    refreshUpdateButtons();
    if (!app.updateCoordinator.apply(app.offeredUpdate)) {
      app.updateApplying = false;
      showOfferedUpdate();
      refreshUpdateButtons();
    }
  }

  void finishUpdateApply(boolean restarted) {
    app.updateApplying = false;
    if (!restarted && app.offeredUpdate != null) {
      showOfferedUpdate();
    }
    refreshUpdateButtons();
  }


  /**
   * 「設定 → 版本」狀態文字顏色（v4.4.51）：BBS 深黑主題下 NightTheme.PINK 是深藍 #0038A8，配近黑底只有約 2:1 看不清，
   * 改用主題的高對比亮色；經典灰底維持原本深色。兩種主題對比都 ≥ 4.5。
   */
  static Color updateAvailableColor(boolean bbs) {
    return bbs ? UiTheme.BBS_CYAN : new Color(0, 0, 128);
  }

  static Color updateAvailableColor() {
    return updateAvailableColor(UiTheme.bbs());
  }

  /** 「已是最新版本」：BBS 亮綠；經典灰底原本的亮綠 #22C55E 配灰底只有約 1.3:1，改深綠。 */
  static Color updateOkColor(boolean bbs) {
    return bbs ? UiTheme.BBS_GREEN : new Color(0x14, 0x52, 0x1F);
  }

  static Color updateOkColor() {
    return updateOkColor(UiTheme.bbs());
  }

  /** 「檢查失敗」：BBS 亮紅；經典灰底維持深藍。 */
  static Color updateErrorColor(boolean bbs) {
    return bbs ? new Color(0xFF, 0x6B, 0x6B) : new Color(0, 0, 128);
  }

  static Color updateErrorColor() {
    return updateErrorColor(UiTheme.bbs());
  }

  void showUpdateUnchecked() {
    // 版本號已在卡片第一行；沒東西可說就不顯示說明框（#1368）。
    showUpdateText("尚未檢查更新", "", NightTheme.MUTED);
    refreshUpdateButtons();
  }

  void showUpToDate(boolean announce) {
    String pluginNote = pluginUpdateNote();
    showUpdateText("已是最新版本", pluginNote, updateOkColor());
    showPluginRestartButton(app.offeredUpdate == null && !pluginNote.isBlank());
    refreshLastCheckLabel();
    if (announce) {
      app.appendLog("[更新] 已是最新版本，目前 " + AppVersion.displayLabel());
    }
  }

  void showOfferedUpdate() {
    UpdateNotice notice = app.offeredUpdate;
    if (notice == null) {
      return;
    }
    StringBuilder detail = new StringBuilder();
    detail.append("新版 ").append(ClientUpdateCoordinator.describe(notice));
    detail.append("\n大小 ").append(formatUpdateSize(notice.size));
    detail.append(sourceLine());
    String notes = notesSection(notice);
    if (!notes.isEmpty()) {
      detail.append("\n\n").append(notes);
    }
    if (ClientUpdateInstaller.runningJar() == null) {
      detail.append("\n\n目前不是以 jar 啟動，更新後會改執行下載的程式。");
    }
    showUpdateText("有可用的更新", detail.toString(), updateAvailableColor());
  }

  /** 接在「上次檢查」後面的短來源：「 · 透過 GitHub」「 · 透過雲端」。 */
  private String shortSource() {
    if (SOURCE_GITHUB.equals(lastCheckSource)) {
      return " · 透過 GitHub";
    }
    if (SOURCE_SERVER.equals(lastCheckSource)) {
      return " · 透過雲端";
    }
    return "";
  }

  private String sourceLine() {
    return lastCheckSource == null || lastCheckSource.isEmpty() ? "" : "\n（" + lastCheckSource + "）";
  }

  void rememberUpdateCheck(LocalDateTime at) {
    app.lastUpdateCheckAt = at;
    refreshLastCheckLabel();
    String minute = at.format(UPDATE_CHECK_TIME);
    if (minute.equals(app.lastUpdateCheckMinute)) {
      return;
    }
    app.lastUpdateCheckMinute = minute;
    app.saveCloudConfig();
  }

  void refreshLastCheckLabel() {
    if (app.serverRefs.updateCheckedAtLabel == null) {
      return;
    }
    if (app.lastUpdateCheckAt == null) {
      app.serverRefs.updateCheckedAtLabel.setText("尚未檢查過");
      return;
    }
    app.serverRefs.updateCheckedAtLabel.setText(
            "上次檢查 " + app.lastUpdateCheckAt.format(UPDATE_CHECK_TIME) + shortSource());
  }

  static String formatCheckMinute(LocalDateTime at) {
    return at.format(UPDATE_CHECK_TIME);
  }

  static LocalDateTime parseUpdateCheckAt(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return LocalDateTime.parse(raw.trim());
    } catch (java.time.format.DateTimeParseException e) {
      return null;
    }
  }

  /** 「這次修改：」完整本文，不截斷、不加「…還有 N 項」。 */
  static String notesSection(UpdateNotice notice) {
    if (notice == null) {
      return "";
    }
    if (notice.releaseNotes != null && !notice.releaseNotes.isBlank()) {
      return GithubReleaseNotes.dialogSection(notice.releaseNotes);
    }
    return GithubReleaseNotes.dialogSection(GithubReleaseNotes.formatFallbackLines(notice.changes));
  }

  void announceOffer(UpdateNotice notice) {
    if (notice.version.equals(app.announcedUpdateVersion)) {
      return;
    }
    app.announcedUpdateVersion = notice.version;
    app.appendLog("[更新] 發現新版 " + ClientUpdateCoordinator.describe(notice)
            + "，目前 " + AppVersion.displayLabel() + "。要升級請到設定按「現在更新」");
    if (!notice.changes.isEmpty()) {
      app.appendLog("[更新] 這次修改：" + String.join("；", notice.changes));
    }
  }

  void showUpdatePhase(String title) {
    Runnable show = () -> {
      if (app.serverRefs.updateStatusTitle == null || title == null) {
        return;
      }
      app.serverRefs.updateStatusTitle.setText(title);
      app.serverRefs.updateStatusTitle.setForeground(updateAvailableColor());
    };
    if (SwingUtilities.isEventDispatchThread()) {
      show.run();
    } else {
      SwingUtilities.invokeLater(show);
    }
  }

  /** 版本卡片的「立即重新啟動」：只在「已是最新版本」且有外掛更新待重啟套用時顯示，其他狀態一律收起。 */
  void showPluginRestartButton(boolean visible) {
    javax.swing.JButton button = app.serverRefs.restartForPluginButton;
    if (button == null || button.isVisible() == visible) {
      return;
    }
    button.setVisible(visible);
    if (button.getParent() != null) {
      button.getParent().revalidate();
      button.getParent().repaint();
    }
  }

  void showUpdateText(String title, String detail, Color titleColor) {
    if (!"已是最新版本".equals(title)) {
      showPluginRestartButton(false);
    }
    if (app.serverRefs.updateStatusTitle != null) {
      app.serverRefs.updateStatusTitle.setText(title == null ? "" : title);
      app.serverRefs.updateStatusTitle.setForeground(titleColor == null ? NightTheme.MUTED : titleColor);
    }
    if (app.serverRefs.updateStatusDetail == null) {
      return;
    }
    String text = detail == null ? "" : detail.strip();
    JTextArea detailArea = app.serverRefs.updateStatusDetail;
    JScrollPane notesScroll = app.serverRefs.updateStatusDetailScroll;
    if (notesScroll != null && notesScroll.isVisible() == text.isEmpty()) {
      // 大白框只在有新版、失敗原因或外掛提示時才出現（#1368）。
      notesScroll.setVisible(!text.isEmpty());
      if (notesScroll.getParent() != null) {
        notesScroll.getParent().revalidate();
        notesScroll.getParent().repaint();
      }
    }
    if (text.equals(detailArea.getText())) {
      return;
    }
    detailArea.setText(text);
    if (detailArea.getDocument().getLength() > 0) {
      detailArea.setCaretPosition(0);
    }
    JScrollPane scroll = app.serverRefs.updateStatusDetailScroll;
    if (scroll != null) {
      scroll.getVerticalScrollBar().setValue(0);
      scroll.revalidate();
    }
    detailArea.revalidate();
    SwingUtilities.invokeLater(() -> {
      if (detailArea.getDocument().getLength() > 0) {
        detailArea.setCaretPosition(0);
      }
      if (scroll != null) {
        scroll.getVerticalScrollBar().setValue(0);
      }
    });
  }

  void refreshUpdateButtons() {
    boolean busy = app.pendingManualCheck || app.updateApplying;
    if (app.serverRefs.checkUpdateButton != null) {
      app.serverRefs.checkUpdateButton.setEnabled(!busy);
    }
    if (app.serverRefs.applyUpdateButton != null) {
      boolean available = app.offeredUpdate != null;
      boolean wasVisible = app.serverRefs.applyUpdateButton.isVisible();
      app.serverRefs.applyUpdateButton.setVisible(available);
      app.serverRefs.applyUpdateButton.setEnabled(available && !busy);
      if (wasVisible != available && app.serverRefs.applyUpdateButton.getParent() != null) {
        app.serverRefs.applyUpdateButton.getParent().revalidate();
      }
    }
  }

  static String formatUpdateSize(long bytes) {
    if (bytes < 1024) {
      return bytes + " B";
    }
    if (bytes < 1024 * 1024) {
      return String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0);
    }
    return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
  }

  Path downloadClientUpdateWithProgress(UpdateNotice notice) throws Exception {
    String label = notice.version == null || notice.version.isBlank() ? "新版本" : "v" + notice.version;
    TransferCancel cancel = new TransferCancel();
    TransferProgressDialog[] holder = new TransferProgressDialog[1];
    Runnable open = () -> {
      holder[0] = TransferProgressDialog.open(app, "程式更新");
      holder[0].setOnCancel(cancel::cancel);
      holder[0].setStatus("正在下載桌面端 " + label + "…");
    };
    if (SwingUtilities.isEventDispatchThread()) {
      open.run();
    } else {
      SwingUtilities.invokeAndWait(open);
    }
    TransferProgressDialog progress = holder[0];
    try {
      if (notice.size > 0) {
        progress.setProgress(0L, notice.size);
      }
      Path jar = new com.example.service.ClientUpdateDownloader(app.updateSource()).downloadClientUpdate(
              notice.path, notice.size, TransferIo.throttle(progress::setProgress), cancel);
      progress.finishAndAwait();
      return jar;
    } finally {
      progress.close();
    }
  }

  void showUpdateWarning(String message) {
    Runnable show = () -> UiFonts.showWarning(app, message, "程式更新");
    if (SwingUtilities.isEventDispatchThread()) {
      show.run();
      return;
    }
    try {
      SwingUtilities.invokeAndWait(show);
    } catch (Exception ex) {
      app.appendLog("[更新] " + message);
    }
  }
}