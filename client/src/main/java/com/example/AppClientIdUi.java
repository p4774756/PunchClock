package com.example;

import com.example.PeerFileRules;
import com.example.plugin.host.PeerFeature;
import com.example.ui.ClientIdApplyUi;
import com.example.ui.ConfirmEditSupport;
import com.example.ui.PanelFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.ItemEvent;

/** 設定頁「進階連線」的裝置 ID 編輯與立即套用到心跳。 */
final class AppClientIdUi {

    private final App app;

    AppClientIdUi(App app) {
        this.app = app;
    }

    void bindListeners() {
        JComboBox<String> combo = app.serverRefs.clientIdCombo;
        if (combo == null) {
            return;
        }
        combo.addActionListener(e -> applyFromUi(true));
        Component editor = combo.getEditor().getEditorComponent();
        editor.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                applyFromUi(true);
            }
        });
        combo.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED) {
                updateApplyButtonState();
            }
        });
        if (editor instanceof javax.swing.text.JTextComponent) {
            javax.swing.text.JTextComponent textEditor = (javax.swing.text.JTextComponent) editor;
            textEditor.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent ev) {
                    updateApplyButtonState();
                }

                @Override
                public void removeUpdate(DocumentEvent ev) {
                    updateApplyButtonState();
                }

                @Override
                public void changedUpdate(DocumentEvent ev) {
                    updateApplyButtonState();
                }
            });
        }
        if (app.serverRefs.clientIdApplyButton != null) {
            app.serverRefs.clientIdApplyButton.addActionListener(e -> applyFromUi(true));
        }
        if (app.serverRefs.clientIdCancelButton != null) {
            app.serverRefs.clientIdCancelButton.addActionListener(e -> revertFromUi());
        }
    }

    void applyFromConfig(String clientId) {
        JComboBox<String> combo = app.serverRefs.clientIdCombo;
        if (combo == null || clientId == null || clientId.isBlank()) {
            notifyPeerDisplay();
            return;
        }
        app.runWithSuppressConfigSave(() -> {
            ensureComboOption(combo, clientId);
            combo.setSelectedItem(clientId);
            ConfirmEditSupport.setCommitted(combo, clientId);
        });
        updateApplyButtonState();
        notifyPeerDisplay();
    }

    void applyFromUi(boolean persist) {
        if (app.isSuppressConfigSave()) {
            return;
        }
        JComboBox<String> combo = app.serverRefs.clientIdCombo;
        if (combo == null) {
            return;
        }
        Object item = combo.getSelectedItem();
        if (item == null) {
            return;
        }
        String clientId = item.toString().trim();
        if (clientId.isEmpty()) {
            return;
        }

        String previous = app.heartbeatService.getClientId();
        String normalizedNew = PeerFileRules.normalizeClientId(clientId);
        boolean changed = !normalizedNew.isEmpty() && !normalizedNew.equals(previous);

        ensureComboOption(combo, clientId);
        app.heartbeatService.setClientId(clientId);
        app.syncTitleFromHeartbeat();
        PeerFeature peers = App.peerFeature();
        if (peers != null) {
            if (!app.isCloudEnabled()) {
                peers.connectionChanged();
            }
            peers.refreshClientIdDisplay(app.heartbeatService.getClientId());
        }
        if (persist) {
            app.saveCloudConfig();
        }
        if (changed) {
            app.appendLog("[裝置] 裝置 ID 已改為 " + app.heartbeatService.getClientId());
            app.showQuietNotice("裝置 ID 已儲存");
        }
        ConfirmEditSupport.setCommitted(combo, app.heartbeatService.getClientId());
        updateApplyButtonState();
    }

    void captureInto(com.example.service.ConfigPersistenceService.CloudConfig config) {
        JComboBox<String> combo = app.serverRefs.clientIdCombo;
        if (combo == null) {
            return;
        }
        Object item = combo.getSelectedItem();
        if (item != null) {
            config.clientId = item.toString().trim();
        }
    }

    private void revertFromUi() {
        JComboBox<String> combo = app.serverRefs.clientIdCombo;
        if (combo == null) {
            return;
        }
        app.runWithSuppressConfigSave(() -> ConfirmEditSupport.revertCombo(combo));
        updateApplyButtonState();
    }

    private void updateApplyButtonState() {
        PanelFactory.ServerConfigRefs refs = app.serverRefs;
        if (refs.clientIdCombo == null) {
            return;
        }
        String draft = clientIdDraftFromUi(refs.clientIdCombo);
        String effective = app.heartbeatService.getClientId();
        boolean canSave = ClientIdApplyUi.isApplyEnabled(draft, effective);
        String draftNorm = PeerFileRules.normalizeClientId(draft);
        String effectiveNorm = PeerFileRules.normalizeClientId(effective);
        boolean dirty = ConfirmEditSupport.isDirty(draftNorm, effectiveNorm);
        ConfirmEditSupport.syncButtons(
                refs.clientIdApplyButton, refs.clientIdCancelButton, dirty, canSave);
    }

    private static String clientIdDraftFromUi(JComboBox<String> combo) {
        Component editor = combo.getEditor().getEditorComponent();
        if (editor instanceof javax.swing.text.JTextComponent) {
            return ((javax.swing.text.JTextComponent) editor).getText();
        }
        Object item = combo.getSelectedItem();
        return item != null ? item.toString() : "";
    }

    private static void ensureComboOption(JComboBox<String> combo, String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        ComboBoxModel<String> model = combo.getModel();
        for (int i = 0; i < model.getSize(); i++) {
            if (clientId.equals(model.getElementAt(i))) {
                return;
            }
        }
        combo.addItem(clientId);
    }

    private void notifyPeerDisplay() {
        PeerFeature peers = App.peerFeature();
        if (peers != null) {
            peers.refreshClientIdDisplay(app.heartbeatService.getClientId());
        }
    }
}