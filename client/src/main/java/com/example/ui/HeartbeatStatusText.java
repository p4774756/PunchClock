package com.example.ui;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * 雲端心跳的低調狀態文字（#1304）：連上只寫「已連線 · 最後更新 HH:MM」，斷線才標成異常（紅字）。
 * 文字同時被底部狀態列、首頁簡報與迷你桌鐘燈號解析，集中在這裡避免各處各寫一套字串。
 */
public final class HeartbeatStatusText {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private HeartbeatStatusText() {
    }

    public static String connected(LocalTime lastUpdate) {
        return "已連線 · 最後更新 " + clock(lastUpdate);
    }

    /** @param lastSuccess 最後一次成功的時間；從未成功傳 null。 */
    public static String disconnected(LocalTime lastSuccess) {
        return lastSuccess == null ? "連線中斷" : "連線中斷 · 最後成功 " + clock(lastSuccess);
    }

    /** 本機沒網路（#1307）：不是伺服器的問題，狀態列只用小字說明，網路回來會自動重連。 */
    public static String localNetworkDown() {
        return "本機無網路 · 等待恢復";
    }

    public static boolean isConnected(String text) {
        return text != null && (text.contains("已連線") || text.contains("正常"));
    }

    public static boolean isDisconnected(String text) {
        return text != null && (text.contains("連線中斷") || text.contains("無網路") || text.contains("異常"));
    }

    /** 首頁簡報／迷你桌鐘用的短標籤：已連上／連線異常／未連線／連線中。 */
    public static String cloudLabel(String text) {
        if (isConnected(text)) {
            return "已連上";
        }
        if (isDisconnected(text)) {
            return "連線異常";
        }
        if (text != null && text.contains("離線")) {
            return "未連線";
        }
        return "連線中";
    }

    private static String clock(LocalTime time) {
        return (time == null ? LocalTime.now() : time).format(HHMM);
    }
}
