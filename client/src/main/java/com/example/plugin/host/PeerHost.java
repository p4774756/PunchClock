package com.example.plugin.host;

import com.example.ui.PanelFactory;

import javax.swing.JComponent;

/**
 * 主程式提供給好友與傳檔外掛的服務（#1368）。好友表格、聊天與送檔流程留在主程式
 * （心跳、首頁泡泡與工作列未讀都會用到），外掛把分頁放出來，並負責傳檔挑選視窗與內網迷你伺服器。
 */
public interface PeerHost {

    /** 主程式已組好、事件也接好的「好友與傳檔」分頁內容（含內網迷你伺服器設定區）。 */
    JComponent peerPanel();

    /** 設定頁元件（內網迷你伺服器的勾選、埠號、狀態、Token 等欄位）。 */
    PanelFactory.ServerConfigRefs serverRefs();

    void saveConfig();

    /** 中繼 Proxy 是否開著（或已勾選）。 */
    boolean relayActive();

    /** 為了開內網迷你伺服器而關掉中繼 Proxy（取消勾選並停止）。 */
    void stopRelay();

    void log(String line);
}
