package com.example.plugin.gittools;

import org.junit.Test;

import javax.swing.SwingUtilities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 輸出區最多保留 500 行。 */
public class LogLineCapTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    public void logStaysCappedAt500Lines() throws Exception {
        GitPanel[] holder = new GitPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new GitPanel());
        GitPanel panel = holder[0];
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 1; i <= 1200; i++) {
                panel.appendLogForTest("line " + i);
            }
        });
        String text = panel.logAreaForTest().getText();
        long lines = text.chars().filter(c -> c == '\n').count();
        assertEquals(GitPanel.MAX_LOG_LINES, lines);
        assertEquals(500, GitPanel.MAX_LOG_LINES);
        assertTrue(text.endsWith("line 1200\n"));
        assertTrue(text, text.contains("\nline 701\n") || text.startsWith("line 701\n"));
        assertFalse(text.contains("line 700\n"));
    }

    @Test
    public void multiLineAppendIsAlsoCapped() throws Exception {
        GitPanel[] holder = new GitPanel[1];
        SwingUtilities.invokeAndWait(() -> holder[0] = new GitPanel());
        GitPanel panel = holder[0];
        StringBuilder big = new StringBuilder();
        for (int i = 1; i <= 800; i++) {
            big.append("row ").append(i).append(i < 800 ? "\n" : "");
        }
        SwingUtilities.invokeAndWait(() -> panel.appendLogForTest(big.toString()));
        String text = panel.logAreaForTest().getText();
        assertEquals(500, text.chars().filter(c -> c == '\n').count());
        assertTrue(text.endsWith("row 800\n"));
        assertTrue(text, text.contains("\nrow 301\n") || text.startsWith("row 301\n"));
    }
}
