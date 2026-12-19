package com.example.plugin.dosbox;

import org.junit.Test;

import javax.swing.JButton;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DosboxFocusTest {

    private static List<JButton> buttons(Component root) {
        List<JButton> out = new ArrayList<>();
        if (root instanceof JButton) {
            out.add((JButton) root);
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                out.addAll(buttons(child));
            }
        }
        return out;
    }

    @Test
    public void canvasIsFocusableAndToolbarButtonsDoNotStealFocus() throws Exception {
        DosboxPanel panel = new DosboxPanel(
                com.example.plugin.PluginSettings.inDir(java.nio.file.Files.createTempDirectory("dosbox-focus-settings")),
                java.nio.file.Files.createTempDirectory("dosbox-focus-data"),
                com.example.plugin.PluginTheme.fromUIManager(), null);
        assertTrue(panel.getCanvasPanelForTest().isFocusable());
        assertFalse(panel.getCanvasPanelForTest().getFocusTraversalKeysEnabled());
        assertFalse(panel.getPauseButtonForTest().isFocusable());
        assertFalse(panel.getMuteButtonForTest().isFocusable());
        boolean stopFound = false;
        for (JButton b : buttons(panel)) {
            if ("停止 / 回選單".equals(b.getText())) {
                stopFound = true;
                assertFalse(b.isFocusable());
            }
        }
        assertTrue(stopFound);
        panel.shutdown();
    }
}
