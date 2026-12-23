package com.example.plugin.peers;

import com.example.plugin.host.PeerHost;
import com.example.service.ConfigPersistenceService;
import com.example.service.LanHubSettings;
import com.example.ui.NightTheme;
import com.example.ui.PanelFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.ChangeListener;

/**
 * #1297 內網迷你伺服器：啟停與安靜的狀態文字（#1368 起在好友與傳檔外掛裡）；可與中繼 Proxy 同時啟用。
 * 不跳視窗、不搶焦點；狀態只顯示在設定區與 log。
 */
final class LanHubController {

    private static final Color RUNNING = new Color(34, 197, 94);

    private final PeerHost host;
    private final PanelFactory.ServerConfigRefs refs;
    private final LanHubService lanHubService;
    private String token = "";
    private Timer statusTimer;
    /** bindListeners() 掛到主程式共用設定元件上的監聽器；外掛停止時全部拆掉，熱更新重載後才不會重複。 */
    private final List<Runnable> unbinders = new ArrayList<>();

    LanHubController(PeerHost host, LanHubService lanHubService) {
        this.host = host;
        this.refs = host.serverRefs();
        this.lanHubService = lanHubService;
    }

    void bindListeners() {
        if (refs.lanHubEnabledCheckBox == null) {
            return;
        }
        unbindListeners();
        bindAction(refs.lanHubEnabledCheckBox, e -> {
            if (refs.lanHubEnabledCheckBox.isSelected()) {
                start();
            } else {
                stop();
            }
            host.saveConfig();
        });
        if (refs.lanHubPortSpinner != null) {
            ChangeListener listener = e -> {
                if (lanHubService.isRunning()) {
                    start();
                }
                host.saveConfig();
            };
            refs.lanHubPortSpinner.addChangeListener(listener);
            unbinders.add(() -> refs.lanHubPortSpinner.removeChangeListener(listener));
        }
        bindAction(refs.lanHubCopyButton, e -> copyShareInfo());
        bindAction(refs.lanHubRegenerateButton, e -> showRegenerateConfirm());
        bindAction(refs.lanHubRegenerateConfirmButton, e -> confirmRegenerateToken());
        bindAction(refs.lanHubRegenerateCancelButton, e -> hideRegenerateConfirm());
    }

    private void bindAction(AbstractButton button, ActionListener listener) {
        if (button == null) {
            return;
        }
        button.addActionListener(listener);
        unbinders.add(() -> button.removeActionListener(listener));
    }

    /** 拆掉 bindListeners() 掛上的所有監聽器；可重複呼叫。 */
    void unbindListeners() {
        for (Runnable unbind : unbinders) {
            unbind.run();
        }
        unbinders.clear();
    }

    /** 測試用：目前仍掛在主程式設定元件上的監聽器數量。 */
    int boundListenerCountForTests() {
        return unbinders.size();
    }

    /** 測試用：狀態更新計時器是否仍在跑。 */
    boolean statusTimerRunningForTests() {
        return statusTimer != null && statusTimer.isRunning();
    }

    /** 測試用：直接啟動狀態更新計時器。 */
    void startStatusTimerForTests() {
        ensureTimer().start();
    }

    void start() {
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
        if (refs.lanHubRegenerateButton != null) {
            boolean pending = refs.lanHubRegenerateConfirmRow != null && refs.lanHubRegenerateConfirmRow.isVisible();
            refs.lanHubRegenerateButton.setEnabled(LanHubSettings.isValidToken(token) && !pending);
        }
    }

    private void showRegenerateConfirm() {
        if (!LanHubSettings.isValidToken(token)) {
            return;
        }
        if (refs.lanHubRegenerateConfirmRow != null) {
            refs.lanHubRegenerateConfirmRow.setVisible(true);
        }
        if (refs.lanHubRegenerateButton != null) {
            refs.lanHubRegenerateButton.setEnabled(false);
        }
        JPanel panel = refs.lanHubPanel;
        if (panel != null) {
            panel.revalidate();
            panel.repaint();
        }
    }

    void hideRegenerateConfirm() {
        if (refs.lanHubRegenerateConfirmRow != null) {
            refs.lanHubRegenerateConfirmRow.setVisible(false);
        }
        refreshStatus();
        JPanel panel = refs.lanHubPanel;
        if (panel != null) {
            panel.revalidate();
            panel.repaint();
        }
    }

    private void confirmRegenerateToken() {
        hideRegenerateConfirm();
        if (!LanHubSettings.isValidToken(token)) {
            return;
        }
        String newToken = LanHubService.generateToken();
        boolean running = lanHubService.isRunning();
        token = newToken;
        if (running) {
            lanHubService.replaceToken(newToken);
            host.log("[內網] 已重新產生 Token，舊連線已斷開");
        } else {
            host.log("[內網] 已重新產生 Token");
        }
        if (refs.lanHubTokenRotateHintLabel != null) {
            refs.lanHubTokenRotateHintLabel.setText("請通知同事在連線設定重新填心跳 Token。");
            refs.lanHubTokenRotateHintLabel.setVisible(true);
        }
        host.saveConfig();
        refreshStatus();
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
