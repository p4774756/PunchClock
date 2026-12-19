package com.example.plugin.host;

import com.example.plugin.PluginTabs;
import com.example.plugin.TabOrder;
import com.example.ui.UiFonts;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;

/**
 * 排程任務／好友與傳檔外掛沒裝或載入失敗時，原本分頁位置的一行灰字（#1368）。
 * 不跳窗、不搶焦點、沒有聲音；底部入口也會被藏起來，通常看不到這頁。
 */
public final class MissingFeaturePanel {

    static final Color HINT = new Color(96, 96, 96);

    private MissingFeaturePanel() {
    }

    public static String title(String id) {
        return PluginIds.SCHEDULE.equals(id) ? "定時工作" : "好友與傳檔";
    }

    public static String hint(String id) {
        return title(id) + "外掛沒有安裝或沒有載入（底部「工具」分頁）";
    }

    public static PluginTabs.Entry entry(String id) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.setName("missingFeature-" + id);
        JLabel label = new JLabel(hint(id));
        label.setFont(UiFonts.chinesePlain(12));
        label.setForeground(HINT);
        label.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        panel.add(label, BorderLayout.NORTH);
        int order = PluginIds.SCHEDULE.equals(id) ? TabOrder.SCHEDULE : TabOrder.PEER_TRANSFER;
        return new PluginTabs.Entry(id, title(id), hint(id), order, false, panel);
    }
}
