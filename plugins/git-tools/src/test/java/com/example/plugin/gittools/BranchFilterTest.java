package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 「分支」分頁的過濾輸入框：不分大小寫比對、配合「顯示遠端分支」、選取與按鈕狀態、清除、重新載入後仍套用。 */
public class BranchFilterTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Path bare;

    /** 本機：Feature/Login、feature/search、fix/login-typo、main；遠端另有 remote-login、origin/feature/search… */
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
        for (String b : new String[] {"Feature/Login", "feature/search", "fix/login-typo", "remote-login"}) {
            git(seed, "branch", b);
        }
        git(seed, "remote", "add", "origin", bare.toString());
        git(seed, "push", "-q", "origin", "main", "Feature/Login", "feature/search", "fix/login-typo", "remote-login");
        Path local = tmp.getRoot().toPath().resolve(name + "-local");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), local.toString());
        GitHistoryTest.config(local);
        for (String b : new String[] {"Feature/Login", "feature/search", "fix/login-typo"}) {
            git(local, "branch", b, "origin/" + b);
        }
        git(local, "remote", "set-head", "origin", "main");
        return local;
    }

    private static GitPanel panel(Path dir) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel p = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
        waitUntil(() -> p.branchCurrentForTest().getText().startsWith("目前分支：") && !p.busyForTest());
        waitUntil(() -> p.branchNamesForTest().contains("main"));
        return p;
    }

    private static void filter(GitPanel p, String text) throws Exception {
        SwingUtilities.invokeAndWait(() -> p.branchFilterForTest().setText(text));
    }

    private static void showRemote(GitPanel p, boolean on) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            p.showRemoteBoxForTest().setSelected(on);
            for (java.awt.event.ActionListener l : p.showRemoteBoxForTest().getActionListeners()) {
                l.actionPerformed(null);
            }
        });
    }

    private static void select(GitPanel p, String name, boolean remote) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < p.branchListForTest().getModel().getSize(); i++) {
                GitBranch b = p.branchListForTest().getModel().getElementAt(i);
                if (b.remote == remote && b.name.equals(name)) {
                    p.branchListForTest().setSelectedIndex(i);
                }
            }
        });
    }

    private static String selected(GitPanel p) {
        GitBranch b = p.branchListForTest().getSelectedValue();
        return b == null ? null : b.name;
    }

    @Test
    public void filtersLocalBranchesCaseInsensitivelyAndClears() throws Exception {
        Path local = setup("local");
        GitPanel p = panel(local);
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("", p.branchFilterForTest().getText());
                assertEquals(Arrays.asList("Feature/Login", "feature/search", "fix/login-typo", "main"), p.branchNamesForTest());
                assertFalse(p.clearFilterButtonForTest().isEnabled());
            });
            filter(p, "  LOGIN ");
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(Arrays.asList("Feature/Login", "fix/login-typo"), p.branchNamesForTest());
                assertEquals("符合 2 / 4 個分支", p.branchFilterStatusForTest().getText());
                assertTrue(p.clearFilterButtonForTest().isEnabled());
            });
            SwingUtilities.invokeAndWait(() -> p.clearFilterButtonForTest().doClick());
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("", p.branchFilterForTest().getText());
                assertEquals(Arrays.asList("Feature/Login", "feature/search", "fix/login-typo", "main"), p.branchNamesForTest());
                assertEquals(" ", p.branchFilterStatusForTest().getText());
            });
        } finally {
            p.stop();
        }
    }

    @Test
    public void filterWorksWithShowRemoteOffAndOn() throws Exception {
        Path local = setup("remote");
        GitPanel p = panel(local);
        try {
            filter(p, "remote-login");
            SwingUtilities.invokeAndWait(() -> {
                assertTrue("沒勾選顯示遠端分支時，遠端分支不會出現", p.branchNamesForTest().isEmpty());
                assertEquals("沒有符合「remote-login」的分支", p.branchFilterStatusForTest().getText());
            });
            showRemote(p, true);
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("origin/remote-login"), p.branchNamesForTest()));
            filter(p, "FEATURE");
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("Feature/Login", "feature/search",
                    "origin/Feature/Login", "origin/feature/search"), p.branchNamesForTest()));
            showRemote(p, false);
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("Feature/Login", "feature/search"),
                    p.branchNamesForTest()));
            filter(p, "");
            showRemote(p, true);
            SwingUtilities.invokeAndWait(() -> assertEquals(9, p.branchNamesForTest().size()));
        } finally {
            p.stop();
        }
    }

    @Test
    public void selectionPreservedWhenMatchedAndButtonsUpdatedWhenFilteredOut() throws Exception {
        Path local = setup("selection");
        GitPanel p = panel(local);
        try {
            select(p, "fix/login-typo", false);
            filter(p, "login");
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("fix/login-typo", selected(p));
                assertTrue(p.switchBranchButtonForTest().isEnabled());
                assertTrue(p.deleteBranchButtonForTest().isEnabled());
            });
            filter(p, "search");
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(Arrays.asList("feature/search"), p.branchNamesForTest());
                assertEquals("選取的分支被篩掉、目前分支也不符合時不選取", null, selected(p));
                assertFalse(p.switchBranchButtonForTest().isEnabled());
                assertFalse(p.deleteBranchButtonForTest().isEnabled());
            });
            filter(p, "mai");
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("目前分支符合時改選目前分支", "main", selected(p));
                assertFalse(p.switchBranchButtonForTest().isEnabled());
                assertFalse(p.deleteBranchButtonForTest().isEnabled());
            });
        } finally {
            p.stop();
        }
    }

    @Test
    public void noMatchDisablesButtonsWithoutFakeRows() throws Exception {
        Path local = setup("nomatch");
        GitPanel p = panel(local);
        try {
            filter(p, "zzz-none");
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(0, p.branchListForTest().getModel().getSize());
                assertNull(p.branchListForTest().getSelectedValue());
                assertEquals("沒有符合「zzz-none」的分支", p.branchFilterStatusForTest().getText());
                assertFalse(p.switchBranchButtonForTest().isEnabled());
                assertFalse(p.deleteBranchButtonForTest().isEnabled());
            });
        } finally {
            p.stop();
        }
    }

    @Test
    public void refreshAndFetchKeepActiveFilter() throws Exception {
        Path local = setup("reload");
        GitPanel p = panel(local);
        try {
            showRemote(p, true);
            filter(p, "login");
            SwingUtilities.invokeAndWait(() -> assertEquals(Arrays.asList("Feature/Login", "fix/login-typo",
                    "origin/Feature/Login", "origin/fix/login-typo", "origin/remote-login"), p.branchNamesForTest()));
            // 遠端新增一個符合的分支
            git(bare, "branch", "hotfix-login", "main");
            SwingUtilities.invokeAndWait(() -> p.fetchRemoteButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已抓取遠端") && !p.busyForTest());
            waitUntil(() -> p.branchNamesForTest().contains("origin/hotfix-login"));
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("login", p.branchFilterForTest().getText());
                assertEquals(Arrays.asList("Feature/Login", "fix/login-typo", "origin/Feature/Login",
                        "origin/fix/login-typo", "origin/hotfix-login", "origin/remote-login"), p.branchNamesForTest());
            });
            // 切換分支後重新載入也保留過濾
            select(p, "Feature/Login", false);
            SwingUtilities.invokeAndWait(() -> p.switchBranchButtonForTest().doClick());
            waitUntil(() -> p.branchCurrentForTest().getText().equals("目前分支：Feature/Login") && !p.busyForTest());
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("login", p.branchFilterForTest().getText());
                assertFalse(p.branchNamesForTest().contains("main"));
                assertFalse(p.branchNamesForTest().contains("feature/search"));
            });
        } finally {
            p.stop();
        }
    }
}
