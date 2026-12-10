package com.example.plugin;

import java.awt.Window;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/**
 * 主程式提供給外掛的共用服務門面。外掛只看得到這個介面，看不到主視窗的內部成員。
 * 先保持精簡，需要新能力時再往這裡加（並調高 {@link PluginApi#VERSION}；新方法一律給預設實作，舊外掛照樣能用）。
 */
public interface PluginContext {

    /** 主視窗，供對話框當作 owner。 */
    Window owner();

    /** 寫入「系統日誌」分頁與標準輸出（會自動加時間戳記）。可在任何執行緒呼叫。 */
    void log(String message);

    /** 切換到指定識別碼的分頁（外掛 id 或核心分頁 id，例如 {@code "settings"}、{@code "log"}）；找不到則不動作。 */
    void showTab(String tabId);

    /** 打開「設定 → 連線」，例如未設定雲端時引導使用者。 */
    void showCloudSettings();

    /**
     * 目前要連的雲端伺服器網址；沒啟用雲端連線時回傳 {@code null}。外掛 API v2 起提供。
     */
    default String cloudServerUrl() {
        return null;
    }

    // ---- 外掛 API v5（#1581）：專屬資料夾與設定、背景工作、目前主題 ----

    /**
     * 這個外掛專屬的資料夾（核心建立，例如 {@code ~/.punchclock/plugins-data/<外掛 id>/}）。
     * 外掛的檔案只放這裡；移除外掛時核心知道要清哪裡。外掛 API v5 起提供。
     *
     * <p>舊版外掛的檔案放在別處時，用 {@link PluginFiles#adoptLegacy} 第一次啟動複製過來（舊檔保留）。
     *
     * @throws UnsupportedOperationException 主程式不支援 v5（用到的外掛 apiVersion 設 5，舊主程式根本不會載入）
     */
    default Path dataDir() {
        throw new UnsupportedOperationException("主程式不支援外掛 API v5，請更新主程式");
    }

    /**
     * 這個外掛的簡單設定（{@link #dataDir()} 裡的 {@value PluginSettings#FILE_NAME}，原子寫入）。
     * 核心對同一個外掛永遠回傳同一個物件。外掛 API v5 起提供。
     */
    default PluginSettings settings() {
        return PluginSettings.inDir(dataDir());
    }

    /**
     * 在核心管理的背景執行緒跑耗時工作，完成或失敗時回到 Swing 事件緒呼叫回呼。
     * {@code onError} 為 {@code null} 時錯誤只寫入系統日誌；不會彈出任何視窗。
     * 外掛停止或 App 關閉時，還沒結束的工作會被取消（取消後不再呼叫回呼）。外掛 API v5 起提供。
     *
     * @param onDone  完成回呼（EDT），可為 {@code null}
     * @param onError 失敗回呼（EDT），可為 {@code null}
     */
    default <T> BackgroundTask runInBackground(Callable<T> work, Consumer<? super T> onDone,
                                               Consumer<? super Throwable> onError) {
        return PluginBackground.shared().submit(null, work, onDone, onError);
    }

    /** 目前主題的基本顏色與是否夜間。外掛 API v5 起提供。 */
    default PluginTheme theme() {
        return PluginTheme.fromUIManager();
    }

    /** 主題切換時通知（在 EDT 呼叫）。外掛停止時核心會自動移除。外掛 API v5 起提供。 */
    default void addThemeListener(Consumer<PluginTheme> listener) {
    }

    default void removeThemeListener(Consumer<PluginTheme> listener) {
    }

    // ---- 外掛 API v5 追加（#1661）：雲端存檔 ----

    /**
     * 雲端存檔（{@code /api/cloud-saves}）。沒開雲端連線時回傳的物件 {@link CloudSaves#isAvailable()} 為 false。
     * 舊主程式沒有這個方法與 {@link CloudSaves} 類別，外掛請在呼叫時接住 {@link LinkageError} 當作不能用。
     */
    default CloudSaves cloudSaves() {
        return CloudSaves.unavailable();
    }

    // ---- 外掛 API v5 追加（#1665）：私人雲端遊戲庫 ----

    /**
     * 私人雲端遊戲庫（{@code /api/cloud-games/{platform}}，DOS 與 GB／GBC 共用）。沒開雲端連線時回傳的物件
     * {@link CloudGames#isAvailable()} 為 false。舊主程式沒有這個方法與 {@link CloudGames} 類別，
     * 外掛請在呼叫時接住 {@link LinkageError} 當作不能用。
     */
    default CloudGames cloudGames() {
        return CloudGames.unavailable();
    }
}
