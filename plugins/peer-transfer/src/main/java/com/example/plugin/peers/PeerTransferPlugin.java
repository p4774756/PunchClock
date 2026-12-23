package com.example.plugin.peers;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerFeature;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.service.HeartbeatService;
import com.example.ui.PanelFactory;

import javax.swing.JComponent;
import java.util.List;

/**
 * 好友與傳檔外掛（#1368 起是獨立 jar）。
 *
 * <p>只負責好友在線列表、聊天、傳收檔、好友分頁，以及首頁泡泡、未讀點與狀態列好友文字。
 * 雲端心跳、即時推送、更新檢查與中繼 Proxy 都在主程式，只看設定頁「啟用連線」，跟本外掛無關。
 * 外掛移除時沒有好友畫面；進來的聊天或檔案只寫一行日誌。設定檔與收到的檔案位置維持原樣。
 */
public final class PeerTransferPlugin implements SysHelperPlugin {

    public static final String ID = "peer-transfer";

    private final LanHubService lanHubService = new LanHubService();
    private LanHubController lan;
    private Feature feature;
    private FriendsController controller;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String displayName() {
        return PanelFactory.PEER_TAB_LABEL;
    }

    @Override
    public String tooltip() {
        return "查看在線裝置、傳訊息、傳檔案／資料夾與傳檔狀態";
    }

    @Override
    public String navLabel() {
        return "好友傳檔";
    }

    @Override
    public int tabOrder() {
        return TabOrder.PEER_TRANSFER;
    }

    /** 好友表格撐滿剩餘高度，只留表格自己的一條捲軸（#1302）。 */
    @Override
    public boolean fillsHeight() {
        return true;
    }

    /** 與清單的 apiVersion 一致；不用 PluginApi.VERSION（編譯期常數，API 升版重編後舊主程式會略過，#1581）。 */
    @Override
    public int apiVersion() {
        return 3;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        PeerHost host = CoreServices.peerHost();
        if (host == null) {
            return null;
        }
        controller = new FriendsController(host);
        return controller.buildPanel(context::showCloudSettings);
    }

    @Override
    public void onStart(PluginContext context) {
        PeerHost host = CoreServices.peerHost();
        if (host == null || controller == null) {
            if (context != null) {
                context.log("[外掛] 好友與傳檔：主程式沒有提供好友服務，略過");
            }
            return;
        }
        lan = new LanHubController(host, lanHubService);
        lan.bindListeners();
        feature = new Feature(controller, lan);
        CoreServices.registerPeerFeature(feature);
    }

    @Override
    public void onStop() {
        Feature current = feature;
        feature = null;
        try {
            if (controller != null) {
                controller.shutdown();
            }
            lanHubService.stop();
            if (lan != null) {
                // 停掉 15 秒狀態計時器，並拆掉掛在主程式設定元件上的監聽器（熱更新重載不會殘留）。
                lan.stop();
                lan.unbindListeners();
            }
        } finally {
            if (current != null) {
                CoreServices.unregisterPeerFeature(current);
            }
        }
    }

    LanHubService lanHubServiceForTests() {
        return lanHubService;
    }

    LanHubController lanForTests() {
        return lan;
    }

    String displayedClientIdForTests() {
        return controller == null ? "" : controller.displayedClientIdForTests();
    }

    private static final class Feature implements PeerFeature {
        private final FriendsController friends;
        private final LanHubController lan;

        Feature(FriendsController friends, LanHubController lan) {
            this.friends = friends;
            this.lan = lan;
        }

        @Override
        public void applyConfig(CloudConfig config) {
            friends.applyConfig(config);
            lan.applyConfig(config);
        }

        @Override
        public void captureConfig(CloudConfig config) {
            friends.captureConfig(config);
            lan.captureConfigInto(config);
        }

        @Override
        public void connectionChanged() {
            friends.connectionChanged();
        }

        @Override
        public void onPeers(List<HeartbeatService.PeerInfo> peers) {
            friends.onPeers(peers);
        }

        @Override
        public void onPeerCommand(String command) {
            friends.onPeerCommand(command);
        }

        @Override
        public void shutdown() {
            friends.shutdown();
        }

        @Override
        public boolean transferBusy() {
            return friends.transferBusy();
        }

        @Override
        public String statusLine() {
            return friends.statusLine();
        }

        @Override
        public HomeFriends homeSummary() {
            return friends.homeSummary();
        }

        @Override
        public boolean openRecentFriend() {
            return friends.openRecentFriend();
        }

        @Override
        public void openTransferDialog() {
            friends.promptSendFile();
        }

        @Override
        public void refreshUnreadBadge() {
            friends.refreshUnreadBadge();
        }

        @Override
        public void refreshClientIdDisplay(String clientId) {
            friends.refreshClientIdDisplay(clientId);
        }
    }
}
