package com.example.plugin.host;

import com.example.service.CheckInHistoryService;
import com.example.service.ConfigPersistenceService;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.service.SchedulerService;
import com.example.service.TaskPersistenceService;

import javax.swing.JFrame;

/**
 * 主程式提供給排程任務外掛的服務（#1368）。排程引擎、任務存檔、打卡紀錄與設定檔
 * 都留在主程式，心跳、首頁倒數與迷你列也會用到；外掛只負責畫面與排程操作。
 */
public interface ScheduleHost {

    JFrame owner();

    SchedulerService scheduler();

    HeartbeatService heartbeat();

    TaskPersistenceService taskPersistence();

    CheckInHistoryService checkInHistory();

    ConfigPersistenceService configPersistence();

    /** 主程式持有的設定物件（同一個實例，排程外掛直接讀寫排程欄位）。 */
    CloudConfig config();

    void log(String line);

    /** 排程狀態改變（卡片、存檔、好友頁狀態要刷新）。 */
    void onSlotStateChanged();
}
