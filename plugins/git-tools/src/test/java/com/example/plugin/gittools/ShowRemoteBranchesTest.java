package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「分支」分頁的「顯示遠端分支」勾選框：預設不勾、勾選後列出遠端分支、切換時保留選取並更新按鈕、記住設定。 */
public class ShowRemoteBranchesTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path bare;

    /** origin：main、feature/x、remote-only；本機 clone：main、feature/x。 */
    private Path setup(String name) throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        bare = tmp.newFolder(name + "-origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path seed = tmp.newFolder(name + "-seed").toPath();
        git(seed, "init", "-q", "-b", "main");
        GitHistoryTest.config(seed);
        GitHistoryTest.write(seed, "a.txt", "a\n");
        git(seed, "add", ".");
        git(seed, "commit", "-q", "-m", "init");
        git(seed, "branch", "feature/x");
        git(seed, "branch", "remote-only");
        git(seed, "remote", "add", "origin", bare.toString());
        git(seed, "push", "-q", "origin", "main", "feature/x", "remote-only");
        Path local = tmp.getRoot().toPath().resolve(name + "-local");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), local.toString());
        GitHistoryTest.config(local);
        git(local, "branch", "feature/x", "origin/feature/x");
        git(local, "remote", "set-head", "origin", "main");
        return local;
    }

    private static GitPanel panel(Path dir, Map<String, String> prefs) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel p = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(prefs));
        waitUntil(() -> p.branchCurrentForTest().getText().startsWith("目前分支：") && !p.busyForTest());
        waitUntil(() -> p.branchNamesForTest().contains("main"));
        return p;
    }

    private static void toggle(GitPanel p, boolean on) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            p.showRemoteBoxForTest().setSelected(on);
            for (java.awt.event.ActionListener l : p.showRemoteBoxForTest().getActionListeners()) {
                l.actionPerformed(null);
            }
        });
    }

    private static void select(GitPanel p, String name) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < p.branchListForTest().getModel().getSize(); i++) {
                if (p.branchListForTest().getModel().getElementAt(i).name.equals(name)) {
                    p.branchListForTest().setSelectedIndex(i);
                }
            }
        });
    }

    @Test
    public void defaultHidesRemoteBranchesAndToggleShowsThem() throws Exception {
        Path local = setup("toggle");
        Map<String, String> prefs = new HashMap<>();
        GitPanel p = panel(local, prefs);
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("顯示遠端分支", p.showRemoteBoxForTest().getText());
                assertFalse("預設不勾", p.showRemoteBoxForTest().isSelected());
                assertEquals(Arrays.asList("feature/x", "main"), p.branchNamesForTest());
            });
            select(p, "feature/x");
            toggle(p, true);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(Arrays.asList("feature/x", "main", "origin/feature/x", "origin/main", "origin/remote-only"),
                        p.branchNamesForTest());
                assertEquals("原本選取的本機分支要保留", "feature/x", p.branchListForTest().getSelectedValue().name);
                assertTrue(p.switchBranchButtonForTest().isEnabled());
                assertTrue(p.deleteBranchButtonForTest().isEnabled());
            });
            assertEquals("true", prefs.get(GitToolsPrefs.SHOW_REMOTE));

            select(p, "origin/remote-only");
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(p.switchBranchButtonForTest().isEnabled());
                assertFalse(p.deleteBranchButtonForTest().isEnabled());
            });
            toggle(p, false);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(Arrays.asList("feature/x", "main"), p.branchNamesForTest());
                assertEquals("選取的遠端分支被隱藏時改選目前分支", "main", p.branchListForTest().getSelectedValue().name);
                assertFalse("目前分支不能切換", p.switchBranchButtonForTest().isEnabled());
                assertFalse("目前分支不能刪除", p.deleteBranchButtonForTest().isEnabled());
            });
            assertEquals("false", prefs.get(GitToolsPrefs.SHOW_REMOTE));
        } finally {
            p.stop();
        }
    }

    @Test
    public void settingIsRememberedAndRespectedByRefreshAndFetch() throws Exception {
        Path local = setup("remember");
        Map<String, String> prefs = new HashMap<>();
        prefs.put(GitToolsPrefs.SHOW_REMOTE, "true");
        GitPanel p = panel(local, prefs);
        try {
            waitUntil(() -> p.branchNamesForTest().contains("origin/remote-only"));
            SwingUtilities.invokeAndWait(() -> assertTrue(p.showRemoteBoxForTest().isSelected()));

            toggle(p, false);
            SwingUtilities.invokeAndWait(() -> p.tabsForTest().setSelectedIndex(1));
            // 重新整理
            SwingUtilities.invokeAndWait(() -> {
                for (java.awt.Component c : allButtons(p)) {
                    if (c instanceof javax.swing.AbstractButton
                            && GitPanel.REFRESH_BRANCHES_LABEL.equals(((javax.swing.AbstractButton) c).getText())
                            && isInBranchTab(p, c)) {
                        ((javax.swing.AbstractButton) c).doClick();
                    }
                }
            });
            waitUntil(() -> !p.busyForTest());
            Thread.sleep(300);
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("feature/x", "main"), p.branchNamesForTest()));

            // Fetch 後仍照勾選狀態
            git(bare, "branch", "another-remote", "main");
            SwingUtilities.invokeAndWait(() -> p.fetchRemoteButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已抓取遠端") && !p.busyForTest());
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("feature/x", "main"), p.branchNamesForTest()));
            toggle(p, true);
            SwingUtilities.invokeAndWait(() -> assertTrue(p.branchNamesForTest().contains("origin/another-remote")));
        } finally {
            p.stop();
        }
    }

    private static java.util.List<java.awt.Component> allButtons(java.awt.Container c) {
        java.util.List<java.awt.Component> out = new java.util.ArrayList<>();
        for (java.awt.Component k : c.getComponents()) {
            out.add(k);
            if (k instanceof java.awt.Container) {
                out.addAll(allButtons((java.awt.Container) k));
            }
        }
        return out;
    }

    private static boolean isInBranchTab(GitPanel p, java.awt.Component c) {
        java.awt.Component tab = p.tabsForTest().getComponentAt(1);
        for (java.awt.Component k = c; k != null; k = k.getParent()) {
            if (k == tab) {
                return true;
            }
        }
        return false;
    }
}
