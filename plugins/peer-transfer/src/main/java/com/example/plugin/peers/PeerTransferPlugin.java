package com.example.plugin.peers;

import com.example.plugin.PluginApi;
import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.plugin.host.CoreServices;
import com.example.plugin.host.PeerFeature;
import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService.CloudConfig;
import com.example.ui.PanelFactory;
import com.example.ui.TransferPick;

import javax.swing.JComponent;
import java.awt.Component;
import java.nio.file.Path;
import java.util.List;

/**
 * 好友與傳檔外掛（#1368 起是獨立 jar）。
 *
 * <p>把主程式組好的「好友與傳檔」分頁放出來，並提供傳檔挑選視窗（{@link FileTransferDialog}）
 * 與內網迷你伺服器（{@link LanHubService}）。好友在線、聊天、收檔與送出檔案留在主程式，
 * 首頁泡泡與工作列未讀也會用到。
 */
public final class PeerTransferPlugin implements SysHelperPlugin {

    public static final String ID = "peer-transfer";

    private final LanHubService lanHubService = new LanHubService();
    private LanHubController lan;
    private Feature feature;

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
        return host == null ? null : host.peerPanel();
    }

    @Override
    public void onStart(PluginContext context) {
        PeerHost host = CoreServices.peerHost();
        if (host == null) {
            if (context != null) {
                context.log("[外掛] 好友與傳檔：主程式沒有提供好友服務，略過");
            }
            return;
        }
        lan = new LanHubController(host, lanHubService);
        lan.bindListeners();
        feature = new Feature(lan);
        CoreServices.registerPeerFeature(feature);
    }

    @Override
    public void onStop() {
        Feature current = feature;
        feature = null;
        try {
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
        private final LanHubController lan;

        Feature(LanHubController lan) {
            this.lan = lan;
        }

        @Override
        public TransferPick.Result pickTransfer(Component parent, List<TransferPick.Friend> friends,
                                                String preselectId, List<Path> initialFiles) {
            return FileTransferDialog.show(parent, friends, preselectId, initialFiles);
        }

        @Override
        public void applyLanConfig(CloudConfig config) {
            lan.applyConfig(config);
        }

        @Override
        public void captureLanConfig(CloudConfig config) {
            lan.captureConfigInto(config);
        }

        @Override
        public void stopLanForRelay() {
            lan.stopForRelay();
        }
    }
}
