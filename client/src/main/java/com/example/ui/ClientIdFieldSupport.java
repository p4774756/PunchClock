package com.example.ui;

import com.example.PeerFileRules;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;

/** 裝置 ID 可編輯下拉的 placeholder 與讀取草稿（不含提示文字）。 */
public final class ClientIdFieldSupport {

    public static final String PLACEHOLDER = "請先替這台電腦取個名字";

    private static final String PROP_INSTALLED = "clientIdField.placeholderInstalled";

    private ClientIdFieldSupport() {
    }

    public static void install(JComboBox<String> combo, Runnable onDraftChanged) {
        if (combo == null || Boolean.TRUE.equals(combo.getClientProperty(PROP_INSTALLED))) {
            return;
        }
        combo.putClientProperty(PROP_INSTALLED, Boolean.TRUE);
        Component editor = combo.getEditor().getEditorComponent();
        if (!(editor instanceof JTextComponent)) {
            return;
        }
        JTextComponent text = (JTextComponent) editor;
        text.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                if (isShowingPlaceholder(text)) {
                    text.setText("");
                    text.setForeground(UIManager.getColor("TextField.foreground"));
                }
            }

            @Override
            public void focusLost(FocusEvent e) {
                refreshPlaceholder(combo);
                if (onDraftChanged != null) {
                    onDraftChanged.run();
                }
            }
        });
        text.getDocument().addDocumentListener(new DocumentListener() {
            private void notifyChange() {
                if (onDraftChanged != null && !isShowingPlaceholder(text)) {
                    onDraftChanged.run();
                }
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                notifyChange();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                notifyChange();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                notifyChange();
            }
        });
        refreshPlaceholder(combo);
    }

    public static void refreshPlaceholder(JComboBox<String> combo) {
        if (combo == null) {
            return;
        }
        Component editor = combo.getEditor().getEditorComponent();
        if (!(editor instanceof JTextComponent)) {
            return;
        }
        JTextComponent text = (JTextComponent) editor;
        if (text.hasFocus()) {
            if (isShowingPlaceholder(text)) {
                text.setText("");
                text.setForeground(UIManager.getColor("TextField.foreground"));
            }
            return;
        }
        if (effectiveDraft(text.getText()).isEmpty()) {
            text.setText(PLACEHOLDER);
            text.setForeground(NightTheme.MUTED);
        } else {
            text.setForeground(UIManager.getColor("TextField.foreground"));
        }
    }

    public static String effectiveId(JComboBox<String> combo) {
        if (combo == null) {
            return "";
        }
        Component editor = combo.getEditor().getEditorComponent();
        if (editor instanceof JTextComponent) {
            String fromEditor = effectiveDraft(((JTextComponent) editor).getText());
            if (!fromEditor.isEmpty()) {
                return fromEditor;
            }
        }
        Object selected = combo.getSelectedItem();
        if (selected != null) {
            return effectiveDraft(selected.toString());
        }
        return "";
    }

    public static String effectiveDraft(String raw) {
        if (raw == null || raw.isBlank() || PLACEHOLDER.equals(raw.trim())) {
            return "";
        }
        return PeerFileRules.normalizeClientId(raw);
    }

    private static boolean isShowingPlaceholder(JTextComponent text) {
        return PLACEHOLDER.equals(text.getText().trim());
    }
}