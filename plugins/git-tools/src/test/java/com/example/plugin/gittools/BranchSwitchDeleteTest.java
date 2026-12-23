package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 「分支」分頁：列出本機分支、切換分支、刪除分支（先確認、未合併再確認強制刪除、不能刪目前分支）。 */
public class BranchSwitchDeleteTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    private static String out(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s;
    }

    private static void commit(Path dir, String msg) throws Exception {
        git(dir, "add", ".");
        git(dir, "-c", "user.email=t@example.com", "-c", "user.name=t", "commit", "-q", "-m", msg);
    }

    private static String current(Path dir) throws Exception {
        return out(dir, "rev-parse", "--abbrev-ref", "HEAD").trim();
    }

    private static List<String> branches(Path dir) throws Exception {
        List<String> l = new ArrayList<>();
        for (String x : out(dir, "branch", "--format=%(refname:short)").split("\\r?\\n")) {
            if (!x.trim().isEmpty()) {
                l.add(x.trim());
            }
        }
        return l;
    }

    /**
     * main（目前）、merged（已合併進 main）、unmerged（有 main 沒有的 commit）、feature/x。
     * conflict＝true 時 a.txt 在 main 與 merged 內容不同，工作區改了 a.txt 就不能切到 merged。
     */
    private Path repo(String name, boolean conflict) throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder(name).toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        GitHistoryTest.write(dir, "a.txt", "base\n");
        commit(dir, "init");
        git(dir, "checkout", "-q", "-b", "merged");
        if (conflict) {
            GitHistoryTest.write(dir, "a.txt", "merged\n");
            commit(dir, "merged change");
        } else {
            GitHistoryTest.write(dir, "m.txt", "m\n");
            commit(dir, "merged work");
        }
        git(dir, "checkout", "-q", "main");
        git(dir, "merge", "-q", "--no-ff", "--no-edit", "merged");
        git(dir, "checkout", "-q", "-b", "unmerged");
        GitHistoryTest.write(dir, "u.txt", "u\n");
        commit(dir, "unmerged work");
        git(dir, "checkout", "-q", "main");
        git(dir, "branch", "feature/x");
        if (conflict) {
            GitHistoryTest.write(dir, "a.txt", "main\n");
            commit(dir, "main change");
        }
        return dir;
    }

    // ---------- 指令 ----------

    @Test
    public void listsLocalBranches() throws Exception {
        Path dir = repo("list", false);
        List<String> names = new ArrayList<>();
        for (GitBranch b : svc.listLocalBranches(dir)) {
            assertFalse(b.remote);
            names.add(b.name);
        }
        assertEquals(Arrays.asList("feature/x", "main", "merged", "unmerged"), names);
        assertEquals("main", svc.parsedStatus(dir).branch);
    }

    @Test
    public void switchesToLocalBranch() throws Exception {
        Path dir = repo("switch", false);
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("feature/x"), GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已切換到 feature/x"));
        assertEquals("feature/x", current(dir));
    }

    @Test
    public void switchToMissingBranchFails() throws Exception {
        Path dir = repo("missing", false);
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("nope"), GitService.SwitchMode.DIRECT);
        assertFalse(r.ok());
        assertEquals("main", current(dir));
    }

    @Test
    public void switchBlockedByUncommittedChangesFails() throws Exception {
        Path dir = repo("blocked", true);
        GitHistoryTest.write(dir, "a.txt", "dirty\n");
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("merged"), GitService.SwitchMode.DIRECT);
        assertFalse(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("有衝突的未提交變更"));
        assertEquals("main", current(dir));
        assertEquals("dirty\n", java.nio.file.Files.readString(dir.resolve("a.txt")));
    }

    @Test
    public void safeDeleteRemovesMergedBranch() throws Exception {
        Path dir = repo("del", false);
        GitRunner.Result r = svc.deleteBranch(dir, "merged", null, false);
        assertTrue(r.text(), r.ok());
        assertFalse(branches(dir).contains("merged"));
    }

    @Test
    public void unmergedDeleteFailsThenForceDeletes() throws Exception {
        Path dir = repo("unmerged", false);
        GitRunner.Result r = svc.deleteBranch(dir, "unmerged", null, false);
        assertFalse(r.ok());
        assertTrue(r.text(), GitService.isNotFullyMerged(r));
        assertTrue("沒合併時不能刪掉", branches(dir).contains("unmerged"));
        GitRunner.Result f = svc.deleteBranch(dir, "unmerged", null, true);
        assertTrue(f.text(), f.ok());
        assertFalse(branches(dir).contains("unmerged"));
    }

    @Test
    public void cannotDeleteCurrentBranch() throws Exception {
        Path dir = repo("current", false);
        for (boolean force : new boolean[] {false, true}) {
            GitRunner.Result r = svc.deleteBranch(dir, "main", null, force);
            assertFalse(r.ok());
            assertTrue(r.text(), r.text().contains("不能刪除目前所在的分支"));
        }
        assertTrue(branches(dir).contains("main"));
        assertEquals("main", current(dir));
    }

    // ---------- 面板 ----------

    private static final class FakeAsker implements BranchSwitchAsker {
        boolean deleteAnswer;
        boolean forceAnswer;
        final List<String> deleteAsked = new ArrayList<>();
        final List<String> forceAsked = new ArrayList<>();

        @Override
        public boolean confirmDeleteBranch(Component parent, String branch) {
            deleteAsked.add(branch);
            return deleteAnswer;
        }

        @Override
        public boolean confirmForceDelete(Component parent, String branch) {
            forceAsked.add(branch);
            return forceAnswer;
        }
    }

    private GitPanel panel(Path dir, FakeAsker asker) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel p = new GitPanel(projects, svc, asker);
        waitUntil(() -> p.branchCurrentForTest().getText().startsWith("目前分支：") && !p.busyForTest());
        return p;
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
    public void branchTabListsBranchesAndMarksCurrent() throws Exception {
        Path dir = repo("p-list", false);
        GitPanel p = panel(dir, new FakeAsker());
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("分支", p.tabsForTest().getTitleAt(1));
                assertEquals(Arrays.asList("feature/x", "main", "merged", "unmerged"), p.branchNamesForTest());
                assertEquals("目前分支：main", p.branchCurrentForTest().getText());
                assertTrue(p.isCurrentBranchForTest("main"));
                assertFalse(p.isCurrentBranchForTest("merged"));
                assertEquals("預設選到目前分支", "main", p.branchListForTest().getSelectedValue().name);
                assertFalse("目前分支不能切換", p.switchBranchButtonForTest().isEnabled());
                assertFalse("目前分支不能刪除", p.deleteBranchButtonForTest().isEnabled());
            });
            select(p, "merged");
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(p.switchBranchButtonForTest().isEnabled());
                assertTrue(p.deleteBranchButtonForTest().isEnabled());
            });
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelSwitchesBranchInBackgroundAndRefreshes() throws Exception {
        Path dir = repo("p-switch", false);
        GitPanel p = panel(dir, new FakeAsker());
        try {
            select(p, "feature/x");
            AtomicReference<Boolean> disabled = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                p.switchBranchButtonForTest().doClick();
                disabled.set(p.busyForTest() && !p.switchBranchButtonForTest().isEnabled());
            });
            assertTrue("切換期間按鈕停用", disabled.get());
            waitUntil(() -> p.branchCurrentForTest().getText().equals("目前分支：feature/x") && !p.busyForTest());
            assertEquals("feature/x", current(dir));
            String log = p.logForTest();
            assertTrue(log, log.contains("$ git switch feature/x"));
            assertTrue(log, log.contains("已切換到 feature/x"));
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(p.isCurrentBranchForTest("feature/x"));
                assertFalse(p.isCurrentBranchForTest("main"));
            });
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelSwitchBlockedShowsReason() throws Exception {
        Path dir = repo("p-blocked", true);
        GitHistoryTest.write(dir, "a.txt", "dirty\n");
        GitPanel p = panel(dir, new FakeAsker());
        try {
            select(p, "merged");
            SwingUtilities.invokeAndWait(() -> p.switchBranchButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("切換分支失敗") && !p.busyForTest());
            assertTrue(p.logForTest(), p.logForTest().contains("有衝突的未提交變更"));
            assertEquals("main", current(dir));
            assertEquals("目前分支：main", p.branchCurrentForTest().getText());
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelDeleteAsksFirstAndCancelKeepsBranch() throws Exception {
        Path dir = repo("p-cancel", false);
        FakeAsker asker = new FakeAsker();
        GitPanel p = panel(dir, asker);
        try {
            select(p, "merged");
            SwingUtilities.invokeAndWait(() -> p.deleteBranchButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已取消刪除分支"));
            assertEquals(Arrays.asList("merged"), asker.deleteAsked);
            assertTrue(branches(dir).contains("merged"));
            assertFalse(p.logForTest(), p.logForTest().contains("$ git branch -d"));
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelDeletesMergedBranchAfterConfirm() throws Exception {
        Path dir = repo("p-del", false);
        FakeAsker asker = new FakeAsker();
        asker.deleteAnswer = true;
        GitPanel p = panel(dir, asker);
        try {
            select(p, "merged");
            SwingUtilities.invokeAndWait(() -> p.deleteBranchButtonForTest().doClick());
            waitUntil(() -> !p.branchNamesForTest().contains("merged") && !p.busyForTest());
            assertFalse(branches(dir).contains("merged"));
            assertTrue(asker.forceAsked.isEmpty());
            assertTrue(p.logForTest(), p.logForTest().contains("$ git branch -d merged"));
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelUnmergedDeleteNeedsSecondConfirmForForce() throws Exception {
        Path dir = repo("p-force-no", false);
        FakeAsker asker = new FakeAsker();
        asker.deleteAnswer = true;
        GitPanel p = panel(dir, asker);
        try {
            select(p, "unmerged");
            SwingUtilities.invokeAndWait(() -> p.deleteBranchButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已取消強制刪除") && !p.busyForTest());
            assertEquals(Arrays.asList("unmerged"), asker.forceAsked);
            assertTrue("不同意強制刪除時分支要保留", branches(dir).contains("unmerged"));
            assertFalse(p.logForTest(), p.logForTest().contains("$ git branch -D"));
        } finally {
            p.stop();
        }

        Path dir2 = repo("p-force-yes", false);
        FakeAsker yes = new FakeAsker();
        yes.deleteAnswer = true;
        yes.forceAnswer = true;
        GitPanel p2 = panel(dir2, yes);
        try {
            select(p2, "unmerged");
            SwingUtilities.invokeAndWait(() -> p2.deleteBranchButtonForTest().doClick());
            waitUntil(() -> !p2.branchNamesForTest().contains("unmerged") && !p2.busyForTest());
            assertEquals(Arrays.asList("unmerged"), yes.forceAsked);
            assertFalse(branches(dir2).contains("unmerged"));
            assertTrue(p2.logForTest(), p2.logForTest().contains("$ git branch -D unmerged"));
        } finally {
            p2.stop();
        }
    }

    @Test
    public void confirmTextsNameTheBranchAndDefaultToCancel() {
        assertTrue(GitBranchConfirm.deleteText("feature/x").contains("feature/x"));
        assertTrue(GitBranchConfirm.forceText("feature/x").contains("feature/x"));
        assertTrue(GitBranchConfirm.forceText("a").contains("-D"));
        assertFalse(GitBranchConfirm.deleteText("<b>").contains("<b><b>"));
        assertEquals("取消", GitBranchConfirm.CANCEL_ACTION);
    }
}
