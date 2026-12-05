package com.example.plugin.host;

import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.ui.TransferPick;

import java.awt.Component;
import java.nio.file.Path;
import java.util.List;

/**
 * 好友與傳檔外掛（#1368）提供給主程式的功能：傳檔挑選視窗與內網迷你伺服器。
 * 外掛沒裝或載入失敗時 {@link CoreServices#peerFeature()} 是 {@code null}，主程式安靜略過；
 * 好友在線、聊天、收檔與送出檔案仍在主程式。
 */
public interface PeerFeature {

    /** 挑選收件人與檔案；使用者取消時回傳 {@code null}。 */
    TransferPick.Result pickTransfer(Component parent, List<TransferPick.Friend> friends,
                                     String preselectId, List<Path> initialFiles);

    /** 設定檔載入後套用內網迷你伺服器設定（勾選時會啟動）。 */
    void applyLanConfig(CloudConfig config);

    /** 存檔前把內網迷你伺服器的設定寫回。 */
    void captureLanConfig(CloudConfig config);

    /** 使用者開了中繼 Proxy：兩者只能擇一，關掉內網迷你伺服器。 */
    void stopLanForRelay();
}
