package com.example.plugin.host;

import com.example.model.CheckInTask;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.service.UpdateNotice;
import com.example.ui.PanelFactory;
import com.example.ui.hud.AnimeShell;

import javax.swing.JFrame;
import java.awt.Image;
import java.util.List;
import java.util.function.Supplier;

/**
 * 主程式提供給好友與傳檔外掛的服務（#1368）。外掛自己組好友分頁、處理聊天與收送檔；
 * 雲端心跳由主程式管，外掛透過 {@link #heartbeatService()} 使用同一條連線來傳訊息與檔案。
 */
public interface PeerHost {

    /** 設定頁元件（雲端連線與內網迷你伺服器的欄位）。 */
    PanelFactory.ServerConfigRefs serverRefs();

    /** 主程式的心跳服務（傳訊息、設裝置 ID／大頭照／狀態）。未啟動時 {@link HeartbeatService#active()} 為 false。 */
    HeartbeatService heartbeatService();

    /** 主視窗（對話框的 owner）。 */
    JFrame window();

    /** 目前的設定物件（外掛只改自己管的欄位，再呼叫 {@link #saveConfig()}）。 */
    CloudConfig config();

    void saveConfig();

    /** 設定載入或套用中，不要存檔。 */
    boolean suppressConfigSave();

    void suppressConfigSave(boolean suppress);

    /** config.json 的位置（大頭照檔放在它旁邊）。 */
    java.nio.file.Path configPath();

    /** 切到指定分頁。 */
    void showTab(String tabId);

    /** 設定頁「啟用雲端連線」是否勾著。 */
    boolean cloudChecked();

    /** 中繼 Proxy 是否開著（或已勾選）。 */
    boolean relayActive();

    /** 為了開內網迷你伺服器而關掉中繼 Proxy（取消勾選並停止）。 */
    void stopRelay();

    void log(String line);

    /** 首頁角色舞台與導覽列；啟動早期可能是 null。 */
    AnimeShell shell();

    /** 重畫底部狀態列。 */
    void refreshStatusBar();

    /** 狀態列安靜提示（不彈窗、不出聲）。 */
    void showQuietNotice(String text);

    /** 裝置 ID 有變：更新視窗標題。 */
    void setTitleClientId(String clientId);

    /** 目前排程任務（隨心跳回報）。 */
    Supplier<List<CheckInTask>> tasks();

    /** 心跳回應帶來的伺服器更新通知。 */
    void serverUpdateNotice(UpdateNotice notice);

    /** 目前使用中的 Dock／工作列圖示（最大張）。 */
    Image appIcon();

    /** 沒有未讀角標的基底圖示組。 */
    List<Image> baseIcons();

    /** 套用帶角標的圖示組到主視窗。 */
    void setFrameIcons(List<Image> icons);
}
