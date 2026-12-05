package com.example.plugin.host;

import com.example.service.ConfigPersistenceService.CloudConfig;

import java.awt.image.BufferedImage;

/**
 * 好友與傳檔外掛（#1368）提供給主程式的功能。好友在線、聊天、收送檔、好友表、裝置 ID／大頭照／狀態，
 * 以及連雲端的心跳全部在外掛裡；主程式只透過這個介面問「連著嗎」「首頁要顯示什麼」「未讀幾則」。
 *
 * <p>外掛沒裝或載入失敗時 {@link CoreServices#peerFeature()} 是 {@code null}：主程式完全不連雲端、
 * 不顯示好友入口與未讀，也不會有錯誤、彈窗、搶焦點或聲音。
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

    /** 心跳的出入口：現在連著嗎、立刻回報一次。 */
    HeartbeatPort heartbeat();

    /** 設定檔載入後套用：好友設定（裝置 ID、Token、最愛、大頭照、狀態）與內網迷你伺服器設定。 */
    void applyConfig(CloudConfig config);

    /** 存檔前把外掛管的設定寫回。 */
    void captureConfig(CloudConfig config);

    /** 設定載入完、外掛都啟動後：若有勾選連線就開始心跳。 */
    void startConnection();

    /** 使用者在設定頁勾選／取消連線。 */
    void cloudToggled(boolean enabled);

    /** 「信任所有 SSL」除錯選項改變。 */
    void trustAllSslChanged(boolean trust);

    /** 程式結束或重啟前：停掉心跳與 SSE。 */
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
