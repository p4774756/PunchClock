package com.example.plugin.host;

import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * 好友與傳檔外掛（#1368）提供給主程式的功能：好友在線列表、聊天、傳收檔、好友分頁，
 * 以及首頁聊天泡泡、工作列未讀點與狀態列好友文字。
 *
 * <p>雲端連線（心跳、即時推送）在主程式，只看設定頁「啟用連線」。外掛沒裝時主程式照常連雲端，
 * 裝置會出現在網頁主控台；好友相關畫面全部隱藏，收到的聊天或檔案只寫一行日誌，不報錯、不彈窗、不出聲。
 */
public interface PeerFeature {

    /** 首頁給「最近的好友」用的摘要。 */
    final class HomeFriends {
        public static final HomeFriends NONE = new HomeFriends(0, "", "", null, false);

        public final int onlineCount;
        public final String recentName;
        public final String recentState;
        public final BufferedImage recentFace;
        public final boolean recentKnown;

        public HomeFriends(int onlineCount, String recentName, String recentState,
                           BufferedImage recentFace, boolean recentKnown) {
            this.onlineCount = onlineCount;
            this.recentName = recentName;
            this.recentState = recentState;
            this.recentFace = recentFace;
            this.recentKnown = recentKnown;
        }
    }

    /** 設定檔載入後套用：好友設定（最愛、大頭照、狀態）與內網迷你伺服器設定。 */
    void applyConfig(CloudConfig config);

    /** 主程式改了裝置 ID 後，更新好友分頁的唯讀顯示。 */
    void refreshClientIdDisplay(String clientId);

    /** 存檔前把外掛管的設定寫回。 */
    void captureConfig(CloudConfig config);

    /** 雲端連線狀態變了（勾選或心跳已啟動／停止），用來刷新好友表。 */
    void connectionChanged();

    /** 心跳帶回的在線好友列表。 */
    void onPeers(List<HeartbeatService.PeerInfo> peers);

    /**
     * 心跳或即時推送來的好友指令（{@code MSG|}、{@code MSGI|}、{@code RELAY|}）。
     * 主程式已辨識為好友相關才會呼叫。
     */
    void onPeerCommand(String command);

    /** 程式結束或重啟前：停掉內網迷你伺服器等外掛自己的背景工作（不停主程式心跳）。 */
    void shutdown();

    /** 有檔案正在傳送或接收（自動更新要等）。 */
    boolean transferBusy();

    /** 好友分頁的狀態列文字（例如「共 3 位好友 · 1 位在線」）；沒有時空字串。 */
    String statusLine();

    /** 首頁最近好友摘要。 */
    HomeFriends homeSummary();

    /** 開啟最近的好友聊天；沒有好友時回 false。 */
    boolean openRecentFriend();

    /** 開啟傳檔視窗。 */
    void openTransferDialog();

    /** 換了 Dock／工作列圖示後，把未讀角標重畫上去。 */
    void refreshUnreadBadge();

    /** 使用者開了中繼 Proxy：兩者只能擇一，關掉內網迷你伺服器。 */
    void stopLanForRelay();
}
