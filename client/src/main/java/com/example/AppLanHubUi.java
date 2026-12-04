package com.example;

import com.example.service.ConfigPersistenceService;
import com.example.service.LanHubService;
import com.example.ui.NightTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;

/**
 * #1297 設定頁「內網迷你伺服器」：啟停、與中繼 Proxy 互斥、安靜的狀態文字。
 * 不跳視窗、不搶焦點；狀態只顯示在設定頁與 log。
 */
final class AppLanHubUi {

    private static final Color RUNNING = new Color(34, 197, 94);

    private final App app;
    private String token = "";
    private Timer statusTimer;

    AppLanHubUi(App app) {
        this.app = app;
    }

    void bindListeners() {
        if (app.serverRefs.lanHubEnabledCheckBox == null) {
            return;
        }
        app.serverRefs.lanHubEnabledCheckBox.addActionListener(e -> {
            if (app.serverRefs.lanHubEnabledCheckBox.isSelected()) {
                start();
            } else {
                stop();
            }
            app.saveCloudConfig();
        });
        if (app.serverRefs.lanHubPortSpinner != null) {
            app.serverRefs.lanHubPortSpinner.addChangeListener(e -> {
                if (app.lanHubService.isRunning()) {
                    start();
                }
                app.saveCloudConfig();
            });
        }
        if (app.serverRefs.lanHubCopyButton != null) {
            app.serverRefs.lanHubCopyButton.addActionListener(e -> copyShareInfo());
        }
    }

    void start() {
        // 與中繼 Proxy 互斥
        if (app.relayProxyService.isRunning()
                || (app.serverRefs.relayEnabledCheckBox != null && app.serverRefs.relayEnabledCheckBox.isSelected())) {
            if (app.serverRefs.relayEnabledCheckBox != null) {
                app.serverRefs.relayEnabledCheckBox.setSelected(false);
            }
            app.relayProxyUi.stopRelayProxy();
            app.appendLog("[內網] 已關閉中繼 Proxy（兩者只能擇一）");
        }
        if (!LanHubService.isValidToken(token)) {
            token = LanHubService.generateToken();
        }
        boolean ok = app.lanHubService.start(port(), token, app::appendLog);
        if (!ok && app.serverRefs.lanHubEnabledCheckBox != null) {
            app.serverRefs.lanHubEnabledCheckBox.setSelected(false);
        }
        refreshStatus();
        if (ok) {
            ensureTimer().start();
        }
    }

    void stop() {
        app.lanHubService.stop();
        if (statusTimer != null) {
            statusTimer.stop();
        }
        refreshStatus();
    }

    /** 中繼 Proxy 啟用時呼叫：關掉內網迷你伺服器。 */
    void stopForRelay() {
        if (app.serverRefs.lanHubEnabledCheckBox != null && app.serverRefs.lanHubEnabledCheckBox.isSelected()) {
            app.serverRefs.lanHubEnabledCheckBox.setSelected(false);
            stop();
            app.appendLog("[內網] 已關閉內網迷你伺服器（兩者只能擇一）");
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
        if (app.serverRefs.lanHubPortSpinner != null) {
            Object val = app.serverRefs.lanHubPortSpinner.getValue();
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
        boolean running = app.lanHubService.isRunning();
        if (app.serverRefs.lanHubStatusLabel != null) {
            app.serverRefs.lanHubStatusLabel.setText(statusText(running, app.lanHubService.getBindAddress(),
                    app.lanHubService.getPort(), running ? app.lanHubService.onlineCount() : 0));
            app.serverRefs.lanHubStatusLabel.setForeground(running ? RUNNING : NightTheme.MUTED);
        }
        if (app.serverRefs.lanHubUrlField != null) {
            app.serverRefs.lanHubUrlField.setText(running ? app.lanHubService.getShareUrl() : "");
        }
        if (app.serverRefs.lanHubTokenField != null) {
            app.serverRefs.lanHubTokenField.setText(token);
        }
        if (app.serverRefs.lanHubCopyButton != null) {
            app.serverRefs.lanHubCopyButton.setEnabled(running);
        }
    }

    private void copyShareInfo() {
        if (!app.lanHubService.isRunning()) {
            return;
        }
        String text = "Server 網址：" + app.lanHubService.getShareUrl() + "\n心跳 Token：" + token;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            app.appendLog("[內網] 已複製網址與 Token");
        } catch (Exception ex) {
            app.appendLog("[內網] 複製失敗：" + ex.getMessage());
        }
    }

    void applyConfig(ConfigPersistenceService.CloudConfig config) {
        token = config.lanHubToken == null ? "" : config.lanHubToken;
        if (app.serverRefs.lanHubPortSpinner != null) {
            app.serverRefs.lanHubPortSpinner.setValue(config.lanHubPort);
        }
        if (app.serverRefs.lanHubEnabledCheckBox != null) {
            app.serverRefs.lanHubEnabledCheckBox.setSelected(config.lanHubEnabled);
            if (config.lanHubEnabled) {
                SwingUtilities.invokeLater(this::start);
            }
        }
        refreshStatus();
    }

    void captureConfigInto(ConfigPersistenceService.CloudConfig config) {
        config.lanHubEnabled = app.serverRefs.lanHubEnabledCheckBox != null
                && app.serverRefs.lanHubEnabledCheckBox.isSelected();
        config.lanHubPort = port();
        config.lanHubToken = token == null ? "" : token;
    }
}
