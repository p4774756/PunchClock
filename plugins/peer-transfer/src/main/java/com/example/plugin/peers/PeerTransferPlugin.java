package com.example.plugin.peers;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.HeartbeatPort;
import com.example.plugin.host.PeerFeature;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.ui.PanelFactory;

import javax.swing.JComponent;
import java.util.function.Consumer;

/**
 * 好友與傳檔外掛（#1368 起是獨立 jar）。
 *
 * <p>好友在線、聊天、收檔、送檔、好友表、裝置 ID／大頭照／狀態、連雲端的心跳，以及傳檔挑選視窗
 * （{@link FileTransferDialog}）與內網迷你伺服器（{@link LanHubService}）都在這裡（{@link FriendsController}）。
 * 外掛移除時主程式不連雲端、沒有好友入口與未讀角標。設定檔、收到的檔案位置維持原樣。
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

    @Override
    public int apiVersion() {
        return PluginApi.VERSION;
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
        controller.bindHeartbeat();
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
        } finally {
            if (current != null) {
                CoreServices.unregisterPeerFeature(current);
            }
        }
    }

    LanHubService lanHubServiceForTests() {
        return lanHubService;
    }

    private static final class Feature implements PeerFeature {
        private final FriendsController friends;
        private final LanHubController lan;
        private final HeartbeatPort heartbeat;

        Feature(FriendsController friends, LanHubController lan) {
            this.friends = friends;
            this.lan = lan;
            this.heartbeat = new HeartbeatPort() {
                @Override
                public boolean active() {
                    return friends.heartbeatService.active();
                }

                @Override
                public void sendHeartbeat(Consumer<String> logger, Consumer<Boolean> statusCallback) {
                    friends.heartbeatService.sendHeartbeat(logger, statusCallback);
                }
            };
        }

        @Override
        public HeartbeatPort heartbeat() {
            return heartbeat;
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
        public void startConnection() {
            friends.startHeartbeatService();
        }

        @Override
        public void cloudToggled(boolean enabled) {
            friends.cloudToggled(enabled);
        }

        @Override
        public void trustAllSslChanged(boolean trust) {
            friends.heartbeatService.setTrustAllSsl(trust);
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
        public void stopLanForRelay() {
            lan.stopForRelay();
        }
    }
}
