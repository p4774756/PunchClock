package com.example.plugin.peers;

import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;

/**
 * #1297 內網迷你伺服器：啟停、與中繼 Proxy 互斥、安靜的狀態文字（#1368 起在好友與傳檔外掛裡）。
 * 不跳視窗、不搶焦點；狀態只顯示在設定區與 log。
 */
final class LanHubController {

    private static final Color RUNNING = new Color(34, 197, 94);

    private final PeerHost host;
    private final PanelFactory.ServerConfigRefs refs;
    private final LanHubService lanHubService;
    private String token = "";
    private Timer statusTimer;

    LanHubController(PeerHost host, LanHubService lanHubService) {
        this.host = host;
        this.refs = host.serverRefs();
        this.lanHubService = lanHubService;
    }

    void bindListeners() {
        if (refs.lanHubEnabledCheckBox == null) {
            return;
        }
        refs.lanHubEnabledCheckBox.addActionListener(e -> {
            if (refs.lanHubEnabledCheckBox.isSelected()) {
                start();
            } else {
                stop();
            }
            host.saveConfig();
        });
        if (refs.lanHubPortSpinner != null) {
            refs.lanHubPortSpinner.addChangeListener(e -> {
                if (lanHubService.isRunning()) {
                    start();
                }
                host.saveConfig();
            });
        }
        if (refs.lanHubCopyButton != null) {
            refs.lanHubCopyButton.addActionListener(e -> copyShareInfo());
        }
    }

    void start() {
        // 與中繼 Proxy 互斥
        if (host.relayActive()) {
            host.stopRelay();
            host.log("[內網] 已關閉中繼 Proxy（兩者只能擇一）");
        }
        if (!LanHubService.isValidToken(token)) {
            token = LanHubService.generateToken();
        }
        boolean ok = lanHubService.start(port(), token, host::log);
        if (!ok && refs.lanHubEnabledCheckBox != null) {
            refs.lanHubEnabledCheckBox.setSelected(false);
        }
        refreshStatus();
        if (ok) {
            ensureTimer().start();
        }
    }

    void stop() {
        lanHubService.stop();
        if (statusTimer != null) {
            statusTimer.stop();
        }
        refreshStatus();
    }

    /** 中繼 Proxy 啟用時呼叫：關掉內網迷你伺服器。 */
    void stopForRelay() {
        if (refs.lanHubEnabledCheckBox != null && refs.lanHubEnabledCheckBox.isSelected()) {
            refs.lanHubEnabledCheckBox.setSelected(false);
            stop();
            host.log("[內網] 已關閉內網迷你伺服器（兩者只能擇一）");
        }
    }

    private Timer ensureTimer() {
        if (statusTimer == null) {
            statusTimer = new Timer(15_000, e -> refreshStatus());
            statusTimer.setRepeats(true);
        }
        return statusTimer;
    }

    private int port() {
        if (refs.lanHubPortSpinner != null) {
            Object val = refs.lanHubPortSpinner.getValue();
            if (val instanceof Number) {
                return ((Number) val).intValue();
            }
        }
        return LanHubService.DEFAULT_PORT;
    }

    static String statusText(boolean running, String bind, int port, int online) {
        if (!running) {
            return "未啟動";
        }
        return "執行中 · " + bind + ":" + port + " · " + online + " 位同事";
    }

    void refreshStatus() {
        boolean running = lanHubService.isRunning();
        if (refs.lanHubStatusLabel != null) {
            refs.lanHubStatusLabel.setText(statusText(running, lanHubService.getBindAddress(),
                    lanHubService.getPort(), running ? lanHubService.onlineCount() : 0));
            refs.lanHubStatusLabel.setForeground(running ? RUNNING : NightTheme.MUTED);
        }
        if (refs.lanHubUrlField != null) {
            refs.lanHubUrlField.setText(running ? lanHubService.getShareUrl() : "");
        }
        if (refs.lanHubTokenField != null) {
            refs.lanHubTokenField.setText(token);
        }
        if (refs.lanHubCopyButton != null) {
            refs.lanHubCopyButton.setEnabled(running);
        }
    }

    private void copyShareInfo() {
        if (!lanHubService.isRunning()) {
            return;
        }
        String text = "Server 網址：" + lanHubService.getShareUrl() + "\n心跳 Token：" + token;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            host.log("[內網] 已複製網址與 Token");
        } catch (Exception ex) {
            host.log("[內網] 複製失敗：" + ex.getMessage());
        }
    }

    void applyConfig(ConfigPersistenceService.CloudConfig config) {
        token = config.lanHubToken == null ? "" : config.lanHubToken;
        if (refs.lanHubPortSpinner != null) {
            refs.lanHubPortSpinner.setValue(config.lanHubPort);
        }
        if (refs.lanHubEnabledCheckBox != null) {
            refs.lanHubEnabledCheckBox.setSelected(config.lanHubEnabled);
            if (config.lanHubEnabled) {
                SwingUtilities.invokeLater(this::start);
            }
        }
        refreshStatus();
    }

    void captureConfigInto(ConfigPersistenceService.CloudConfig config) {
        config.lanHubEnabled = refs.lanHubEnabledCheckBox != null
                && refs.lanHubEnabledCheckBox.isSelected();
        config.lanHubPort = port();
        config.lanHubToken = token == null ? "" : token;
    }
}
