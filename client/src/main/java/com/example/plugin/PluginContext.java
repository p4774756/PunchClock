package com.example.plugin;

import java.awt.Window;

/**
 * 主程式提供給外掛的共用服務門面。外掛只看得到這個介面，看不到主視窗的內部成員。
 * 先保持精簡，需要新能力時再往這裡加（並視情況調高 {@link PluginManager#HOST_API_VERSION}）。
 */
public interface PluginContext {

    /** 主視窗，供對話框當作 owner。 */
    Window owner();

    /** 寫入「系統日誌」分頁與標準輸出（會自動加時間戳記）。可在任何執行緒呼叫。 */
    void log(String message);

    /** 切換到指定識別碼的分頁（外掛 id 或核心分頁 id，見 {@link PluginTabs}）；找不到則不動作。 */
    void showTab(String tabId);

    /** 打開「設定 → 連線」，例如未設定雲端時引導使用者。 */
    void showCloudSettings();
}
