package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1596：Patch 與清理瘦身兩個分頁、輸出區收合／展開並記住。 */
public class Issue1596Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static boolean ancestor(java.awt.Component c, java.awt.Component anc) {
        for (java.awt.Component p = c; p != null; p = p.getParent()) {
            if (p == anc) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void lastLineAndFailureDetection() {
        assertEquals("", OutputPane.lastNonEmptyLine(null));
        assertEquals("", OutputPane.lastNonEmptyLine("\n\n"));
        assertEquals("完成", OutputPane.lastNonEmptyLine("$ git apply --check a.patch\n完成\n\n"));
        assertEquals("b", OutputPane.lastNonEmptyLine("a\r\nb\r\n"));
        assertTrue(OutputPane.looksFailed("失敗（代碼 1）"));
        assertTrue(OutputPane.looksFailed("error: something"));
        assertTrue(OutputPane.looksFailed("套用時有衝突"));
        assertFalse(OutputPane.looksFailed("完成"));
        assertFalse(OutputPane.looksFailed("已匯出 patch"));
    }

    @Test
    public void layoutButtonsPatchTabAndOutputToggle() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("proj").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "a.txt", "a\nb\n");

        Map<String, String> store = new HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(store);
        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> panel.pathLabelForTest().fullText().startsWith("目錄：") && !panel.busyForTest());
            SwingUtilities.invokeAndWait(() -> {
                javax.swing.JTabbedPane tabs = panel.tabsForTest();
                assertEquals(3, tabs.getTabCount());
                assertEquals(GitPanel.PATCH_TAB, tabs.getTitleAt(0));
                assertEquals(GitPanel.BRANCH_TAB, tabs.getTitleAt(1));
                assertEquals(GitPanel.CLEANUP_TAB, tabs.getTitleAt(2));
                assertEquals(0, tabs.getSelectedIndex());
                java.awt.Component patch = tabs.getComponentAt(0);
                for (String l : new String[] {GitPanel.EXPORT_WORK_LABEL, GitPanel.APPLY_LABEL}) {
                    assertTrue(l, ancestor(panel.buttonForTest(l), patch));
                    assertTrue(l, panel.buttonForTest(l).isEnabled());
                }
                assertTrue(ancestor(panel.cleanupButtonForTest(), tabs.getComponentAt(2)));
                OutputPane out = panel.outputForTest();
                assertFalse(out.isExpanded());
                assertFalse(out.logVisibleForTest());
                out.toggle();
                assertTrue(out.isExpanded());
                assertTrue(out.logVisibleForTest());
                assertEquals("true", store.get(OutputPane.EXPANDED_KEY));
                out.toggle();
                assertFalse(out.isExpanded());
                assertEquals("false", store.get(OutputPane.EXPANDED_KEY));
            });
            prefs.put(OutputPane.EXPANDED_KEY, "true");
            GitPanel again = new GitPanel(projects, new GitService(), null, prefs);
            try {
                SwingUtilities.invokeAndWait(() -> assertTrue(again.outputForTest().isExpanded()));
            } finally {
                again.stop();
            }
        } finally {
            panel.stop();
        }
    }
}
