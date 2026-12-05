package com.example.plugin.host;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 主程式與「打卡／排程／好友與傳檔」外掛之間的掛勾（#1368）。
 *
 * <p>外掛 jar 由獨立的類別載入器載入，主程式不能直接 new 外掛裡的類別；
 * 外掛在 {@code onStart} 把自己的實作登記到這裡，主程式透過介面呼叫。
 * 沒登記（外掛被移除或載入失敗）時取到 {@code null}，呼叫端要安靜地略過。
 */
public final class CoreServices {

    private static volatile CheckInEngine checkInEngine;
    private static volatile ScheduleHost scheduleHost;
    private static volatile ScheduleFeature scheduleFeature;
    private static volatile PeerHost peerHost;
    private static volatile PeerFeature peerFeature;
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private CoreServices() {
    }

    public static CheckInEngine checkInEngine() {
        return checkInEngine;
    }

    public static void registerCheckInEngine(CheckInEngine engine) {
        checkInEngine = engine;
        fire();
    }

    /** 只有目前登記的是同一個實作時才清掉（避免後登記的被前一個外掛的 onStop 清掉）。 */
    public static void unregisterCheckInEngine(CheckInEngine engine) {
        if (checkInEngine == engine) {
            checkInEngine = null;
            fire();
        }
    }

    /** 主程式在外掛啟動前登記，讓排程外掛取得排程引擎與設定。 */
    public static void registerScheduleHost(ScheduleHost host) {
        scheduleHost = host;
    }

    public static ScheduleHost scheduleHost() {
        return scheduleHost;
    }

    public static ScheduleFeature scheduleFeature() {
        return scheduleFeature;
    }

    public static void registerScheduleFeature(ScheduleFeature feature) {
        scheduleFeature = feature;
        fire();
    }

    public static void unregisterScheduleFeature(ScheduleFeature feature) {
        if (scheduleFeature == feature) {
            scheduleFeature = null;
            fire();
        }
    }

    /** 主程式在外掛啟動前登記，讓好友與傳檔外掛取得分頁與設定欄位。 */
    public static void registerPeerHost(PeerHost host) {
        peerHost = host;
    }

    public static PeerHost peerHost() {
        return peerHost;
    }

    public static PeerFeature peerFeature() {
        return peerFeature;
    }

    public static void registerPeerFeature(PeerFeature feature) {
        peerFeature = feature;
        fire();
    }

    public static void unregisterPeerFeature(PeerFeature feature) {
        if (peerFeature == feature) {
            peerFeature = null;
            fire();
        }
    }

    /** 任何掛勾變動時通知（例如狀態列重新判斷「打卡未運作」）。可在任何執行緒觸發。 */
    public static void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private static void fire() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException ignored) {
                // 通知失敗不影響登記
            }
        }
    }

    /** 測試用：清掉所有登記。 */
    public static void resetForTests() {
        checkInEngine = null;
        scheduleHost = null;
        scheduleFeature = null;
        peerHost = null;
        peerFeature = null;
        listeners.clear();
    }
}
