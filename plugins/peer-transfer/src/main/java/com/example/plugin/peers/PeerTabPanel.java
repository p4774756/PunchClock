package com.example.plugin.peers;

import com.example.ui.PanelFactory;
import com.example.ui.UiFonts;

import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;
import java.awt.BorderLayout;
import java.awt.Font;

/**
 * 「好友與傳檔」分頁內容（好友表格、聊天、傳檔按鈕、內網迷你伺服器設定區）。
 * #1368 起分頁由好友與傳檔外掛放出來；內容仍由主程式組好並接好事件，
 * 外掛沒裝時這頁不顯示，好友在線與聊天照常（首頁、工作列未讀都會用到）。
 */
public final class PeerTabPanel {

    private PeerTabPanel() {
    }

    public static JPanel build(PeerPanelFactory.PeerInteractionRefs peerRefs, Runnable showCloudSettings) {
        Font mainFont = UiFonts.chinesePlain(13);
        Font boldFont = UiFonts.chineseBold(13);
        JPanel peerBody = PeerPanelFactory.createPeerInteractionPanel(peerRefs, mainFont, boldFont);
        JPanel peerGroup = PanelFactory.createGroupPanel(PanelFactory.PEER_TAB_LABEL, boldFont);
        peerGroup.setLayout(new BorderLayout());
        peerGroup.add(peerBody, BorderLayout.CENTER);
        if (peerRefs.openCloudSettingsButton != null && showCloudSettings != null) {
            peerRefs.openCloudSettingsButton.addActionListener(e -> showCloudSettings.run());
        }
        JPanel peerTab = new JPanel(new BorderLayout());
        peerTab.setOpaque(false);
        peerTab.setBorder(new EmptyBorder(8, 4, 8, 4));
        peerTab.add(peerGroup, BorderLayout.CENTER);
        return peerTab;
    }
}
