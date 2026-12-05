package com.example;

import com.example.service.ConfigPersistenceService;
import com.example.service.RelayProxyService;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;
import com.example.ui.RecentValuesHelper;

import javax.swing.*;
import java.awt.*;

/**
 * 設定頁中繼 Proxy 啟動、狀態與說明文字。
 */
final class AppRelayProxyUi {

    private final App app;

    AppRelayProxyUi(App app) {
        this.app = app;
    }

    void bindRelayProxyListeners() {
        if (app.serverRefs.relayEnabledCheckBox == null) {
            return;
        }
        if (app.serverRefs.enableServerCheckBox != null) {
            app.serverRefs.enableServerCheckBox.addItemListener(e -> syncRelayAvailability());
        }
        app.serverRefs.relayEnabledCheckBox.addActionListener(e -> {
            boolean enabled = app.serverRefs.relayEnabledCheckBox.isSelected();
            if (enabled) {
                com.example.plugin.host.PeerFeature peers = App.peerFeature();
                if (peers != null) {
                    peers.stopLanForRelay();
                }
                startRelayProxy();
            } else {
                stopRelayProxy();
            }
            app.saveCloudConfig();
        });
        if (app.serverRefs.relayPortSpinner != null) {
            app.serverRefs.relayPortSpinner.addChangeListener(e -> {
                if (app.relayProxyService.isRunning()) {
                    startRelayProxy();
                }
                app.saveCloudConfig();
            });
        }
    }

    void startRelayProxy() {
        String serverUrl = RecentValuesHelper.getValue(app.serverRefs.serverUrlCombo);
        if (serverUrl == null || serverUrl.isBlank()) {
            app.appendLog("[中繼] 請先設定 Server 雲端網址");
            app.serverRefs.relayEnabledCheckBox.setSelected(false);
            updateRelayStatusLabel(false);
            return;
        }
        int port = RelayProxyService.DEFAULT_PORT;
        if (app.serverRefs.relayPortSpinner != null) {
            Object val = app.serverRefs.relayPortSpinner.getValue();
            if (val instanceof Number) {
                port = ((Number) val).intValue();
            }
        }
        String token = "";
        if (app.serverRefs.heartbeatTokenField != null) {
            token = new String(app.serverRefs.heartbeatTokenField.getPassword());
        }
        boolean ok = app.relayProxyService.start(port, serverUrl, token, app::appendLog);
        updateRelayStatusLabel(ok);
        if (ok) {
            updateRelayHelpWithIp();
        } else {
            app.serverRefs.relayEnabledCheckBox.setSelected(false);
        }
    }

    void stopRelayProxy() {
        app.relayProxyService.stop();
        updateRelayStatusLabel(false);
        resetRelayHelp();
    }

    /** 沒在跑時換回一般說明（以前停掉後還留著「中繼 Proxy 已啟動！」）。 */
    void resetRelayHelp() {
        if (app.serverRefs.relayHelpLabel == null) {
            return;
        }
        app.serverRefs.relayHelpLabel.setText(relayHelpText(false, cloudEnabled(), "", 0));
    }

    private boolean cloudEnabled() {
        return app.serverRefs.enableServerCheckBox != null && app.serverRefs.enableServerCheckBox.isSelected();
    }

    /** 說明文字：執行中顯示同事要填的網址；沒啟用雲端時提示先啟用。 */
    static String relayHelpText(boolean running, boolean cloudEnabled, String ips, int port) {
        if (running) {
            return "執行中：同事的「Server 雲端網址」改成 http://" + (ips == null || ips.isEmpty() ? "你的IP" : ips)
                    + ":" + port;
        }
        return cloudEnabled ? PanelFactory.RELAY_IDLE_HELP : PanelFactory.RELAY_NEEDS_CLOUD;
    }

    /**
     * 中繼 Proxy 只有在雲端連線啟用時才有意義（#1368）：沒啟用時變灰並提示；
     * 已經在跑的不強制關掉，讓使用者自己取消。
     */
    void syncRelayAvailability() {
        if (app.serverRefs.relayEnabledCheckBox == null) {
            return;
        }
        boolean running = app.relayProxyService.isRunning();
        boolean usable = cloudEnabled() || running || app.serverRefs.relayEnabledCheckBox.isSelected();
        app.serverRefs.relayEnabledCheckBox.setEnabled(usable);
        if (app.serverRefs.relayPortSpinner != null) {
            app.serverRefs.relayPortSpinner.setEnabled(usable);
        }
        if (!running) {
            resetRelayHelp();
        }
    }

    void updateRelayStatusLabel(boolean running) {
        if (app.serverRefs.relayStatusLabel == null) {
            return;
        }
        if (running) {
            int port = app.relayProxyService.getPort();
            app.serverRefs.relayStatusLabel.setText("執行中 (埠 " + port + ")");
            app.serverRefs.relayStatusLabel.setForeground(new Color(34, 197, 94));
        } else {
            app.serverRefs.relayStatusLabel.setText("未啟動");
            app.serverRefs.relayStatusLabel.setForeground(NightTheme.MUTED);
        }
    }

    void updateRelayHelpWithIp() {
        if (app.serverRefs.relayHelpLabel == null) {
            return;
        }
        int port = app.relayProxyService.getPort();
        String target = app.relayProxyService.getTargetServerUrl();
        app.serverRefs.relayHelpLabel.setText(relayHelpText(true, true, getLocalIpAddresses(), port));
        app.serverRefs.relayHelpLabel.setToolTipText("轉發目標：" + target);
    }

    static String getLocalIpAddresses() {
        try {
            java.util.List<String> ips = new java.util.ArrayList<>();
            java.util.Enumeration<java.net.NetworkInterface> interfaces =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                java.net.NetworkInterface ni = interfaces.nextElement();
                if (ni.isLoopback() || !ni.isUp()) {
                    continue;
                }
                java.util.Enumeration<java.net.InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    java.net.InetAddress addr = addresses.nextElement();
                    if (addr instanceof java.net.Inet4Address && !addr.isLoopbackAddress()) {
                        ips.add(addr.getHostAddress());
                    }
                }
            }
            return ips.isEmpty() ? "未知" : String.join(", ", ips);
        } catch (Exception ex) {
            return "未知";
        }
    }

    void applyRelayConfig(ConfigPersistenceService.CloudConfig config) {
        if (app.serverRefs.relayPortSpinner != null) {
            app.serverRefs.relayPortSpinner.setValue(config.relayPort);
        }
        if (app.serverRefs.relayEnabledCheckBox != null) {
            app.serverRefs.relayEnabledCheckBox.setSelected(config.relayEnabled);
            if (config.relayEnabled) {
                SwingUtilities.invokeLater(this::startRelayProxy);
            }
        }
        syncRelayAvailability();
    }

    void captureRelayConfigInto(ConfigPersistenceService.CloudConfig config) {
        config.relayEnabled = app.serverRefs.relayEnabledCheckBox != null
                && app.serverRefs.relayEnabledCheckBox.isSelected();
        if (app.serverRefs.relayPortSpinner != null) {
            Object val = app.serverRefs.relayPortSpinner.getValue();
            if (val instanceof Number) {
                config.relayPort = ((Number) val).intValue();
            }
        }
    }
}