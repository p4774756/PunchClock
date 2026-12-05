package com.example.ui;

import org.junit.Test;

import javax.swing.JComboBox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ClientIdFieldSupportTest {

    @Test
    public void effectiveId_ignoresPlaceholderText() {
        JComboBox<String> combo = new JComboBox<>();
        combo.setEditable(true);
        ClientIdFieldSupport.install(combo, null);
        combo.getEditor().setItem(ClientIdFieldSupport.PLACEHOLDER);
        assertEquals("", ClientIdFieldSupport.effectiveId(combo));
    }

    @Test
    public void effectiveDraft_normalizesWhitespace() {
        assertEquals("皮卡丘", ClientIdFieldSupport.effectiveDraft("  皮卡丘  "));
        assertEquals("", ClientIdFieldSupport.effectiveDraft(ClientIdFieldSupport.PLACEHOLDER));
        assertFalse(ClientIdApplyUi.isApplyEnabled(" ", "existing"));
    }
}