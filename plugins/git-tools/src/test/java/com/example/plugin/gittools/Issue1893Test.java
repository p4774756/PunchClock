package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Insets;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1893 刪除分支（指令組成、未合併處理、遠端一併刪除、面板流程）與提交區標籤疊字。 */
public class Issue1893Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    /** origin（bare）＋ clone：main 已推；merged 與 main 同一點且已推；wip 有一個沒合併也沒推的 commit；停在 main。 */
    private Path repo(String name) throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path bare = tmp.newFolder(name + "-origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = tmp.getRoot().toPath().resolve(name);
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "main");
        GitHistoryTest.write(dir, "a.txt", "one\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        git(dir, "push", "-q", "-u", "origin", "main");
        git(dir, "branch", "merged");
        git(dir, "push", "-q", "origin", "merged");
        git(dir, "checkout", "-q", "-b", "wip");
        GitHistoryTest.write(dir, "w.txt", "wip\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "wip work");
        git(dir, "checkout", "-q", "main");
        return dir;
    }

    private static String out(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s;
    }

    private static boolean hasLocal(Path dir, String b) throws Exception {
        return !out(dir, "branch", "--list", b).trim().isEmpty();
    }

    // ---------- 清單與指令組成 ----------

    @Test
    public void deletableListExcludesCurrentBranch() {
        List<GitBranch> local = Arrays.asList(GitBranch.local("main"), GitBranch.local("feature"), GitBranch.local("fix/a"));
        List<GitBranch> got = GitService.deletableBranches(local, "main");
        assertEquals(Arrays.asList(GitBranch.local("feature"), GitBranch.local("fix/a")), got);
        assertEquals(3, GitService.deletableBranches(local, null).size());
        assertEquals(0, GitService.deletableBranches(null, "main").size());
    }

    @Test
    public void remoteCounterpartPrefersOriginAndNeedsSameName() {
        List<GitBranch> remote = Arrays.asList(GitBranch.remote("up/feature"), GitBranch.remote("origin/feature"),
                GitBranch.remote("origin/feature/sub"), GitBranch.remote("up/only-up"));
        assertEquals("origin/feature", GitService.remoteCounterpart(remote, "feature").name);
        assertEquals("origin/feature/sub", GitService.remoteCounterpart(remote, "feature/sub").name);
        assertEquals("up/only-up", GitService.remoteCounterpart(remote, "only-up").name);
        assertNull(GitService.remoteCounterpart(remote, "nothing"));
        assertNull(GitService.remoteCounterpart(null, "feature"));
    }

    @Test
    public void runnerAllowsOnlyTheTwoFixedDeleteForms() {
        GitRunner.check(Arrays.asList("branch", "-d", "feature/x"));
        GitRunner.check(Arrays.asList("branch", "-D", "feature/x"));
        GitRunner.check(Arrays.asList("push", "origin", "--delete", "feature/x"));
        for (List<String> bad : Arrays.asList(
                Arrays.asList("branch", "-D", "-x"),
                Arrays.asList("branch", "-D", "a", "b"),
                Arrays.asList("branch", "-D"),
                Arrays.asList("branch", "-D", "a..b"),
                Arrays.asList("branch", "--delete", "a"),
                Arrays.asList("push", "--delete", "origin", "a"),
                Arrays.asList("push", "origin", "--delete", "-f"),
                Arrays.asList("push", "origin", "--delete", "a", "b"),
                Arrays.asList("push", "origin", "--delete", "a b"),
                Arrays.asList("push", "origin", "--force", "--delete", "a"),
                Arrays.asList("push", "-f", "origin", "a"),
                Arrays.asList("push", "origin", "--delete", "main:other"))) {
            try {
                GitRunner.check(bad);
                throw new AssertionError("應該被擋下：" + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    // ---------- service：真實 git repo ----------

    @Test
    public void deletesMergedLocalBranchOnlyAndKeepsRemote() throws Exception {
        Path dir = repo("local-only");
        GitRunner.Result r = svc.deleteBranch(dir, "merged", null, false);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已刪除本機分支 merged"));
        assertFalse(hasLocal(dir, "merged"));
        assertTrue("遠端分支不該被動到", out(dir, "branch", "-r").contains("origin/merged"));
        assertTrue(out(dir, "ls-remote", "--heads", "origin").contains("refs/heads/merged"));
    }

    @Test
    public void deletesLocalAndRemoteWhenAsked() throws Exception {
        Path dir = repo("both");
        GitRunner.Result r = svc.deleteBranch(dir, "merged", "origin/merged", false);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已刪除遠端分支 origin/merged"));
        assertFalse(hasLocal(dir, "merged"));
        assertFalse(out(dir, "branch", "-r").contains("origin/merged"));
        assertFalse(out(dir, "ls-remote", "--heads", "origin").contains("merged"));
        assertTrue("main 的遠端不受影響", out(dir, "ls-remote", "--heads", "origin").contains("refs/heads/main"));
    }

    @Test
    public void unmergedBranchFailsWithDThenForceDeletes() throws Exception {
        Path dir = repo("unmerged");
        GitRunner.Result r = svc.deleteBranch(dir, "wip", null, false);
        assertFalse(r.ok());
        assertTrue(r.text(), GitService.isNotFullyMerged(r));
        assertTrue("-d 失敗時分支還在", hasLocal(dir, "wip"));
        GitRunner.Result f = svc.deleteBranch(dir, "wip", null, true);
        assertTrue(f.text(), f.ok());
        assertFalse(hasLocal(dir, "wip"));
    }

    @Test
    public void remoteIsNotTouchedWhenLocalDeleteFails() throws Exception {
        Path dir = repo("keep-remote");
        git(dir, "push", "-q", "origin", "wip");
        // wip 已推到 origin 但本機 main 沒有它的 commit：-d 仍可能因為沒合併進 HEAD 而失敗
        git(dir, "checkout", "-q", "-b", "other", "main");
        GitRunner.Result r = svc.deleteBranch(dir, "wip", "origin/wip", false);
        if (!r.ok()) {
            assertTrue(GitService.isNotFullyMerged(r) || r.text().length() > 0);
            assertTrue("本機刪除失敗，遠端不能被刪", out(dir, "ls-remote", "--heads", "origin").contains("refs/heads/wip"));
            assertTrue(hasLocal(dir, "wip"));
        }
    }

    @Test
    public void refusesCurrentBranchAndBadNames() throws Exception {
        Path dir = repo("refuse");
        GitRunner.Result cur = svc.deleteBranch(dir, "main", null, true);
        assertFalse(cur.ok());
        assertTrue(cur.text(), cur.text().contains("目前所在的分支"));
        assertTrue(hasLocal(dir, "main"));
        assertFalse(svc.deleteBranch(dir, "-x", null, true).ok());
        assertFalse(svc.deleteBranch(dir, "", null, false).ok());
        GitRunner.Result none = svc.deleteBranch(dir, "no-such", null, false);
        assertFalse(none.ok());
        assertTrue(none.text(), none.text().contains("找不到本機分支"));
    }

    @Test
    public void missingRemoteBranchOnlyDeletesLocalAndSaysSo() throws Exception {
        Path dir = repo("no-remote");
        GitRunner.Result r = svc.deleteBranch(dir, "merged", "origin/not-there", false);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("找不到遠端分支 origin/not-there"));
        assertFalse(hasLocal(dir, "merged"));
    }

    @Test
    public void remoteDeleteFailureIsReportedAfterLocalDelete() throws Exception {
        Path dir = repo("remote-fail");
        // 把 origin 的網址指到不存在的地方，但保留 origin/merged 這個追蹤分支
        git(dir, "remote", "set-url", "origin", tmp.getRoot().toPath().resolve("gone.git").toString());
        GitRunner.Result r = svc.deleteBranch(dir, "merged", "origin/merged", false);
        assertFalse(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("本機分支已刪除，但刪除遠端分支 origin/merged 失敗"));
        assertFalse(hasLocal(dir, "merged"));
    }

    // ---------- 對話框內容 ----------

    @Test
    public void dialogViewListsOnlyOtherBranchesAndRemoteBoxFollowsSelection() throws Exception {
        Path dir = repo("view");
        BranchLoad.Data data = new BranchLoad.Data(svc.listLocalBranches(dir), svc.listRemoteBranches(dir),
                svc.parsedStatus(dir));
        AtomicReference<GitBranchDeleter.DeleterView> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            GitBranchDeleter.DeleterView v = new GitBranchDeleter.DeleterView();
            javax.swing.JButton ok = new javax.swing.JButton("刪除");
            v.bindOk(ok);
            assertFalse("載入前不能按刪除", ok.isEnabled());
            v.setData(data);
            ref.set(v);
            assertEquals(2, v.model.size());
            for (int i = 0; i < v.model.size(); i++) {
                assertFalse("目前的分支不能出現", v.model.get(i).name.equals("main"));
            }
            assertTrue(ok.isEnabled());
            assertFalse("預設不勾遠端", v.remoteBox.isSelected());
            // merged 有遠端；wip 沒有
            v.list.setSelectedValue(GitBranch.local("merged"), true);
            assertTrue(v.remoteBox.isEnabled());
            v.remoteBox.setSelected(true);
            assertEquals("origin/merged", v.request().remoteRef);
            v.list.setSelectedValue(GitBranch.local("wip"), true);
            assertFalse(v.remoteBox.isEnabled());
            assertFalse("換到沒遠端的分支要自動取消勾選", v.remoteBox.isSelected());
            assertNull(v.request().remoteRef);
            assertTrue(v.remoteInfo.getText(), v.remoteInfo.getText().contains("沒有同名"));
            v.filter.setText("mer");
            assertEquals(1, v.model.size());
        });
    }

    // ---------- 面板流程 ----------

    private static final class FakeAsker implements BranchSwitchAsker {
        DeleteBranchRequest request;
        boolean allowForce;
        int askCount;
        int forceAskCount;
        BranchLoad.Data seen;

        @Override
        public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
            return null;
        }

        @Override
        public DeleteBranchRequest askDeleteBranch(Component parent, BranchLoad load) {
            askCount++;
            try {
                seen = load.await(15000);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            return request;
        }

        @Override
        public boolean confirmForceDelete(Component parent, String branch) {
            forceAskCount++;
            return allowForce;
        }

        @Override
        public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
            return DirtyChoice.CANCEL;
        }
    }

    private GitPanel panel(Path dir, FakeAsker asker) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel p = new GitPanel(projects, svc, asker);
        waitUntil(() -> p.branchTextForTest().contains("目前分支") && !p.busyForTest());
        return p;
    }

    private static void click(GitPanel p) throws Exception {
        SwingUtilities.invokeAndWait(() -> p.buttonForTest(GitPanel.DELETE_LABEL).doClick());
    }

    @Test
    public void deleteButtonSitsNextToSwitchAndMatchesStyle() throws Exception {
        Path dir = repo("button");
        FakeAsker asker = new FakeAsker();
        GitPanel p = panel(dir, asker);
        try {
            assertNotNull(p.buttonForTest(GitPanel.DELETE_LABEL));
            assertEquals("刪除分支…", p.buttonForTest(GitPanel.DELETE_LABEL).getText());
            assertTrue(p.buttonForTest(GitPanel.DELETE_LABEL).isEnabled());
            assertEquals(p.buttonForTest(GitPanel.SWITCH_LABEL).getParent(), p.buttonForTest(GitPanel.DELETE_LABEL).getParent());
        } finally {
            p.stop();
        }
    }

    @Test
    public void cancelledDialogDeletesNothing() throws Exception {
        Path dir = repo("cancel");
        FakeAsker asker = new FakeAsker();
        GitPanel p = panel(dir, asker);
        try {
            click(p);
            waitUntil(() -> p.logForTest().contains("已取消刪除分支"));
            assertTrue(hasLocal(dir, "merged"));
            assertTrue(hasLocal(dir, "wip"));
            assertNotNull(asker.seen);
        } finally {
            p.stop();
        }
    }

    @Test
    public void mergedBranchDeletesWithoutWarningAndRefreshes() throws Exception {
        Path dir = repo("panel-merged");
        FakeAsker asker = new FakeAsker();
        asker.request = new DeleteBranchRequest("merged", "origin/merged");
        GitPanel p = panel(dir, asker);
        try {
            click(p);
            waitUntil(() -> p.logForTest().contains("已刪除遠端分支 origin/merged"));
            waitUntil(() -> !p.busyForTest());
            assertEquals("已合併的分支不該跳警告", 0, asker.forceAskCount);
            assertFalse(hasLocal(dir, "merged"));
            assertFalse(out(dir, "ls-remote", "--heads", "origin").contains("refs/heads/merged"));
            assertTrue(p.logForTest(), p.logForTest().contains("git branch -d merged"));
        } finally {
            p.stop();
        }
    }

    @Test
    public void unmergedBranchAsksAgainAndKeepsBranchWhenDeclined() throws Exception {
        Path dir = repo("panel-decline");
        FakeAsker asker = new FakeAsker();
        asker.request = new DeleteBranchRequest("wip", null);
        asker.allowForce = false;
        GitPanel p = panel(dir, asker);
        try {
            click(p);
            waitUntil(() -> p.logForTest().contains("已取消刪除分支，保留 wip"));
            assertEquals(1, asker.forceAskCount);
            assertTrue("沒確認就不能強制刪", hasLocal(dir, "wip"));
            assertFalse(p.logForTest(), p.logForTest().contains("branch -D"));
        } finally {
            p.stop();
        }
    }

    @Test
    public void unmergedBranchForceDeletesOnlyAfterConfirm() throws Exception {
        Path dir = repo("panel-force");
        FakeAsker asker = new FakeAsker();
        asker.request = new DeleteBranchRequest("wip", null);
        asker.allowForce = true;
        GitPanel p = panel(dir, asker);
        try {
            click(p);
            waitUntil(() -> p.logForTest().contains("已刪除本機分支 wip"));
            assertEquals(1, asker.forceAskCount);
            assertFalse(hasLocal(dir, "wip"));
            assertTrue(p.logForTest(), p.logForTest().contains("有尚未合併的 commit"));
            assertTrue(p.logForTest(), p.logForTest().contains("git branch -D wip"));
        } finally {
            p.stop();
        }
    }

    @Test
    public void errorsLandInTheOutputAreaAndWindowIsNotRaised() throws Exception {
        Path dir = repo("panel-error");
        FakeAsker asker = new FakeAsker();
        asker.request = new DeleteBranchRequest("no-such", null);
        GitPanel p = panel(dir, asker);
        try {
            click(p);
            waitUntil(() -> p.logForTest().contains("找不到本機分支「no-such」"));
            waitUntil(() -> !p.busyForTest());
            assertTrue(p.logForTest(), p.logForTest().contains("失敗（代碼"));
            assertEquals("失敗不會再跳確認視窗", 0, asker.forceAskCount);
        } finally {
            p.stop();
        }
    }

    // ---------- 疊字：提交區 ----------

    @Test
    public void commitLabelsNeverCoverTheGroupTitle() throws Exception {
        Path dir = repo("layout");
        GitPanel p = panel(dir, new FakeAsker());
        try {
            for (int[] size : new int[][] {{780, 470}, {760, 430}, {880, 520}, {1100, 760}}) {
                SwingUtilities.invokeAndWait(() -> {
                    p.setSize(size[0], size[1]);
                    Shots.layoutAll(p);
                    Shots.layoutAll(p);
                    java.awt.Container box = p.authorLabelForTest().getParent();
                    while (box != null && !(box instanceof com.example.ui.CandyPanel)) {
                        box = box.getParent();
                    }
                    assertNotNull(box);
                    Insets in = ((javax.swing.JComponent) box).getInsets();
                    int labelTop = SwingUtilities.convertPoint(p.authorLabelForTest().getParent(),
                            p.authorLabelForTest().getLocation(), box).y;
                    assertTrue("作者標籤蓋到群組標題（" + size[0] + "x" + size[1] + "）：top=" + labelTop + " inset=" + in.top,
                            labelTop >= in.top);
                    assertTrue("提交區比內容矮", box.getHeight() >= box.getMinimumSize().height);
                });
            }
        } finally {
            p.stop();
        }
    }
}
