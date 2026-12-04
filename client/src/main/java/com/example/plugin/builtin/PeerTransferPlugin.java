package com.example.plugin.builtin;

import com.example.plugin.PluginContext;
import com.example.plugin.SysHelperPlugin;
import com.example.plugin.TabOrder;
import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;

/**
 * 內建外掛：好友與傳檔（在線裝置清單、聊天、傳檔案／資料夾、大頭照與狀態）。
 *
 * <p>分頁組裝、「前往雲端設定」導覽與事件綁定的進入點在這裡；
 * 聊天視窗、直傳邀請、中繼等狀態仍留在主程式（心跳回報同事清單、工作列未讀標記、首頁泡泡都會用到），
 * 由 {@code bindListeners} 掛鉤接上。要繼續拆時，把那些狀態收進一個 {@code PeerService} 後，
 * 這個外掛就能完全不依賴主程式。
 */
public final class PeerTransferPlugin implements SysHelperPlugin {

    public static final String ID = "peer-transfer";

    private final PanelFactory.PeerInteractionRefs peerRefs;
    private final Runnable bindListeners;

    public PeerTransferPlugin(PanelFactory.PeerInteractionRefs peerRefs, Runnable bindListeners) {
        this.peerRefs = peerRefs;
        this.bindListeners = bindListeners;
    }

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
    public int tabOrder() {
        return TabOrder.PEER_TRANSFER;
    }

    /** 好友表格撐滿剩餘高度，只留表格自己的一條捲軸（#1302）。 */
    @Override
    public boolean fillsHeight() {
        return true;
    }

    @Override
    public boolean essential() {
        return true;
    }

    @Override
    public JComponent createPanel(PluginContext context) {
        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        JPanel peerBody = PanelFactory.createPeerInteractionPanel(peerRefs, mainFont, boldFont);
        JPanel peerGroup = PanelFactory.createGroupPanel(PanelFactory.PEER_TAB_LABEL, boldFont);
        peerGroup.setLayout(new BorderLayout());
        peerGroup.add(peerBody, BorderLayout.CENTER);
        bindListeners.run();
        if (peerRefs.openCloudSettingsButton != null) {
            peerRefs.openCloudSettingsButton.addActionListener(e -> context.showCloudSettings());
        }
        JPanel peerTab = new JPanel(new BorderLayout());
        peerTab.setOpaque(false);
        peerTab.setBorder(new EmptyBorder(8, 4, 8, 4));
        peerTab.add(peerGroup, BorderLayout.CENTER);
        return peerTab;
    }
}
