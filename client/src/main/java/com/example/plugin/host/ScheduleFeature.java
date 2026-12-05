package com.example.plugin.host;

import com.example.service.ConfigPersistenceService.CloudConfig;

/**
 * 排程任務外掛（#1368）提供給主程式的功能。外掛沒裝或載入失敗時
 * {@link CoreServices#scheduleFeature()} 是 {@code null}，主程式安靜略過。
 */
public interface ScheduleFeature {

    /** 把設定檔裡排程相關的欄位填到排程畫面。 */
    void loadConfigToUi(CloudConfig config);

    /** 把排程畫面目前的值寫回設定物件（存檔前呼叫）。 */
    void readConfigFromUi(CloudConfig config);

    /** 啟動時載入已存的排程並重新排程。 */
    void initializeFromPersistence();

    /** 每秒一次：更新倒數與卡片。 */
    void refreshCountdowns();

    void refreshSlotCards();

    void persistTasks();

    /** 後台要求取消全部排程。 */
    void handleRemoteCancelAll();

    /** 後台要求取消單一排程。 */
    void handleRemoteCancelTask(String taskId);

    /** 首頁「立即打卡」。 */
    void promptExecuteNow();
}
