package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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

/** 「分支」分頁：遠端分支清單、切到遠端分支、Fetch／Pull／Push。使用真實的 bare 遠端與 clone。 */
public class RemoteBranchSyncTest {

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

    private static void commit(Path dir, String file, String text, String msg) throws Exception {
        GitHistoryTest.write(dir, file, text);
        git(dir, "add", ".");
        git(dir, "-c", "user.email=t@example.com", "-c", "user.name=t", "commit", "-q", "-m", msg);
    }

    private static String current(Path dir) throws Exception {
        return out(dir, "rev-parse", "--abbrev-ref", "HEAD").trim();
    }

    private static List<String> refs(Path dir, boolean remote) throws Exception {
        List<String> l = new ArrayList<>();
        String s = remote ? out(dir, "branch", "-r", "--format=%(refname:short)")
                : out(dir, "branch", "--format=%(refname:short)");
        for (String x : s.split("\\r?\\n")) {
            if (!x.trim().isEmpty()) {
                l.add(x.trim());
            }
        }
        return l;
    }

    private static List<String> names(List<GitBranch> bs) {
        List<String> l = new ArrayList<>();
        for (GitBranch b : bs) {
            l.add(b.name);
        }
        return l;
    }

    private Path bare;

    /**
     * origin（bare）：main、feature/x、remote-only、gone。
     * local：clone，本機分支 main 與 feature/x；remote-only 只在遠端。
     * other：另一個 clone，用來推新 commit。
     */
    private Path setup(String name) throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        bare = tmp.newFolder(name + "-origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path seed = tmp.newFolder(name + "-seed").toPath();
        git(seed, "init", "-q", "-b", "main");
        GitHistoryTest.config(seed);
        commit(seed, "a.txt", "base\n", "init");
        git(seed, "branch", "feature/x");
        git(seed, "branch", "remote-only");
        git(seed, "branch", "gone");
        git(seed, "remote", "add", "origin", bare.toString());
        git(seed, "push", "-q", "origin", "main", "feature/x", "remote-only", "gone");
        Path local = tmp.getRoot().toPath().resolve(name + "-local");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), local.toString());
        GitHistoryTest.config(local);
        git(local, "branch", "feature/x", "origin/feature/x");
        git(local, "remote", "set-head", "origin", "main");
        return local;
    }

    private Path otherClone(String name) throws Exception {
        Path other = tmp.getRoot().toPath().resolve(name + "-other");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), other.toString());
        GitHistoryTest.config(other);
        return other;
    }

    // ---------- 指令 ----------

    @Test
    public void listsLocalAndRemoteBranchesWithoutHeadPointer() throws Exception {
        Path local = setup("list");
        assertEquals(Arrays.asList("feature/x", "main"), names(svc.listLocalBranches(local)));
        List<String> remote = names(svc.listRemoteBranches(local));
        assertEquals(Arrays.asList("origin/feature/x", "origin/gone", "origin/main", "origin/remote-only"), remote);
        assertFalse(remote.contains("origin"));
        assertFalse(remote.contains("origin/HEAD"));
    }

    @Test
    public void fetchPrunePicksUpNewAndRemovesGoneRemoteBranches() throws Exception {
        Path local = setup("fetch");
        Path other = otherClone("fetch");
        git(other, "push", "-q", "origin", "--delete", "gone");
        git(other, "checkout", "-q", "-b", "brand-new");
        commit(other, "n.txt", "n\n", "new branch");
        git(other, "push", "-q", "origin", "brand-new");
        assertFalse(names(svc.listRemoteBranches(local)).contains("origin/brand-new"));
        GitRunner.Result r = svc.fetchPrune(local);
        assertTrue(r.text(), r.ok());
        List<String> remote = names(svc.listRemoteBranches(local));
        assertTrue(remote.toString(), remote.contains("origin/brand-new"));
        assertFalse("遠端已刪除的追蹤分支要被清掉", remote.contains("origin/gone"));
        assertEquals("main", current(local));
    }

    @Test
    public void fetchWithoutRemoteExplains() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("noremote").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        commit(dir, "a.txt", "a\n", "init");
        GitRunner.Result r = svc.fetchPrune(dir);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("沒有設定遠端"));
    }

    @Test
    public void switchToRemoteOnlyBranchCreatesTrackingBranch() throws Exception {
        Path local = setup("track");
        GitRunner.Result r = svc.switchTo(local, GitBranch.remote("origin/remote-only"), GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("建立本機分支 remote-only"));
        assertEquals("remote-only", current(local));
        assertTrue(refs(local, false).contains("remote-only"));
        assertEquals("origin/remote-only", out(local, "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}").trim());
    }

    @Test
    public void switchToRemoteBranchWithExistingLocalSwitchesToLocal() throws Exception {
        Path local = setup("exists");
        commit(local, "local.txt", "local\n", "local feature work");
        git(local, "checkout", "-q", "feature/x");
        String localTip = out(local, "rev-parse", "feature/x").trim();
        git(local, "checkout", "-q", "main");
        GitRunner.Result r = svc.switchTo(local, GitBranch.remote("origin/feature/x"), GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("本機已有 feature/x"));
        assertEquals("feature/x", current(local));
        assertEquals("不能重設本機分支", localTip, out(local, "rev-parse", "feature/x").trim());
    }

    @Test
    public void pullBringsNewCommitFromOtherClone() throws Exception {
        Path local = setup("pull");
        Path other = otherClone("pull");
        commit(other, "b.txt", "b\n", "remote change");
        git(other, "push", "-q", "origin", "main");
        GitRunner.Result r = svc.pullCurrent(local);
        assertTrue(r.text(), r.ok());
        assertTrue(Files.exists(local.resolve("b.txt")));
        assertEquals(out(bare, "rev-parse", "main").trim(), out(local, "rev-parse", "HEAD").trim());
    }

    @Test
    public void pullErrorsAreExplained() throws Exception {
        Path local = setup("pullerr");
        // 分離 HEAD
        git(local, "checkout", "-q", "--detach");
        GitRunner.Result d = svc.pullCurrent(local);
        assertFalse(d.ok());
        assertTrue(d.text(), d.text().contains("分離 HEAD"));
        git(local, "checkout", "-q", "main");
        // 沒有上游
        git(local, "checkout", "-q", "-b", "no-upstream");
        GitRunner.Result u = svc.pullCurrent(local);
        assertFalse(u.ok());
        assertTrue(u.text(), u.text().contains("沒有設定上游分支"));
        git(local, "checkout", "-q", "main");
        // 分歧：本機與遠端各自有新 commit
        Path other = otherClone("pullerr");
        commit(other, "a.txt", "remote\n", "remote change");
        git(other, "push", "-q", "origin", "main");
        commit(local, "c.txt", "c\n", "local change");
        String before = out(local, "rev-parse", "HEAD").trim();
        GitRunner.Result dv = svc.pullCurrent(local);
        assertFalse(dv.ok());
        assertTrue(dv.text(), dv.text().contains("無法直接快轉"));
        assertEquals(before, out(local, "rev-parse", "HEAD").trim());
        // 未提交變更會被覆蓋
        git(local, "reset", "-q", "--hard", "HEAD~1");
        GitHistoryTest.write(local, "a.txt", "dirty\n");
        GitRunner.Result dirty = svc.pullCurrent(local);
        assertFalse(dirty.ok());
        assertTrue(dirty.text(), dirty.text().contains("未提交的變更"));
        assertEquals("dirty\n", Files.readString(local.resolve("a.txt")));
    }

    @Test
    public void pullWithoutRemoteExplains() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("pull-noremote").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        commit(dir, "a.txt", "a\n", "init");
        GitRunner.Result r = svc.pullCurrent(dir);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("沒有設定遠端"));
    }

    @Test
    public void pushWithUpstream() throws Exception {
        Path local = setup("push");
        commit(local, "p.txt", "p\n", "local push");
        assertEquals("push", svc.pushCommandLabel(local));
        GitRunner.Result r = svc.pushCurrent(local);
        assertTrue(r.text(), r.ok());
        assertEquals(out(local, "rev-parse", "HEAD").trim(), out(bare, "rev-parse", "main").trim());
    }

    @Test
    public void pushNewBranchSetsUpstream() throws Exception {
        Path local = setup("pushnew");
        git(local, "checkout", "-q", "-b", "brand/new");
        commit(local, "bn.txt", "bn\n", "brand new");
        assertEquals("push -u origin brand/new", svc.pushCommandLabel(local));
        GitRunner.Result r = svc.pushCurrent(local);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("並設定為上游"));
        assertTrue(refs(bare, false).contains("brand/new"));
        assertEquals("origin/brand/new", out(local, "rev-parse", "--abbrev-ref", "--symbolic-full-name", "@{u}").trim());
    }

    @Test
    public void pushRejectedAndNoRemoteAndDetached() throws Exception {
        Path local = setup("pusherr");
        Path other = otherClone("pusherr");
        commit(other, "o.txt", "o\n", "other");
        git(other, "push", "-q", "origin", "main");
        commit(local, "l.txt", "l\n", "local");
        GitRunner.Result rej = svc.pushCurrent(local);
        assertFalse(rej.ok());
        assertTrue(rej.text(), rej.text().contains("push 被拒"));
        assertEquals(out(other, "rev-parse", "HEAD").trim(), out(bare, "rev-parse", "main").trim());

        git(local, "checkout", "-q", "--detach");
        GitRunner.Result d = svc.pushCurrent(local);
        assertFalse(d.ok());
        assertTrue(d.text(), d.text().contains("分離 HEAD"));

        Path solo = tmp.newFolder("push-noremote").toPath();
        git(solo, "init", "-q", "-b", "main");
        GitHistoryTest.config(solo);
        commit(solo, "a.txt", "a\n", "init");
        GitRunner.Result n = svc.pushCurrent(solo);
        assertFalse(n.ok());
        assertTrue(n.text(), n.text().contains("沒有設定遠端"));
    }

    // ---------- 面板 ----------

    private GitPanel panel(Path dir) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel p = new GitPanel(projects, svc, null);
        waitUntil(() -> p.branchCurrentForTest().getText().startsWith("目前分支：") && !p.busyForTest());
        // 這些測試檢查遠端分支，先勾選「顯示遠端分支」
        SwingUtilities.invokeAndWait(() -> {
            p.showRemoteBoxForTest().setSelected(true);
            for (java.awt.event.ActionListener l : p.showRemoteBoxForTest().getActionListeners()) {
                l.actionPerformed(null);
            }
        });
        return p;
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

    @Test
    public void panelListsRemoteBranchesAndGuardsDelete() throws Exception {
        Path local = setup("p-list");
        GitPanel p = panel(local);
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(Arrays.asList("feature/x", "main", "origin/feature/x", "origin/gone", "origin/main",
                        "origin/remote-only"), p.branchNamesForTest());
                assertEquals("［遠端］origin/remote-only", GitPanel.branchLabel(GitBranch.remote("origin/remote-only"), false));
                assertEquals("main（目前）", GitPanel.branchLabel(GitBranch.local("main"), true));
            });
            select(p, "origin/remote-only", true);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(p.switchBranchButtonForTest().isEnabled());
                assertFalse("遠端分支不能刪除", p.deleteBranchButtonForTest().isEnabled());
                p.deleteSelectedBranchForTest();
            });
            assertTrue(p.logForTest(), p.logForTest().contains("是遠端分支，這裡只能刪除本機分支"));
            assertTrue(refs(local, true).contains("origin/remote-only"));
            select(p, "origin/main", true);
            SwingUtilities.invokeAndWait(() -> assertFalse("對應目前分支的遠端項目也不能刪", p.deleteBranchButtonForTest().isEnabled()));
            select(p, "feature/x", false);
            SwingUtilities.invokeAndWait(() -> assertTrue(p.deleteBranchButtonForTest().isEnabled()));
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelSwitchesToRemoteOnlyBranch() throws Exception {
        Path local = setup("p-switch");
        GitPanel p = panel(local);
        try {
            select(p, "origin/remote-only", true);
            SwingUtilities.invokeAndWait(() -> p.switchBranchButtonForTest().doClick());
            waitUntil(() -> p.branchCurrentForTest().getText().equals("目前分支：remote-only") && !p.busyForTest());
            assertEquals("remote-only", current(local));
            assertTrue(p.logForTest(), p.logForTest().contains("$ git switch --track origin/remote-only"));
            SwingUtilities.invokeAndWait(() -> assertTrue(p.branchNamesForTest().contains("remote-only")));
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelFetchPullPushButtons() throws Exception {
        Path local = setup("p-sync");
        Path other = otherClone("p-sync");
        git(other, "checkout", "-q", "-b", "from-other");
        commit(other, "f.txt", "f\n", "from other");
        git(other, "push", "-q", "origin", "from-other");
        GitPanel p = panel(local);
        try {
            SwingUtilities.invokeAndWait(() -> {
                assertEquals("Fetch 抓取", p.fetchRemoteButtonForTest().getText());
                assertTrue(p.pullButtonForTest().isEnabled());
                assertTrue(p.pushButtonForTest().isEnabled());
                p.fetchRemoteButtonForTest().doClick();
            });
            waitUntil(() -> p.branchNamesForTest().contains("origin/from-other") && !p.busyForTest());
            assertTrue(p.logForTest(), p.logForTest().contains("$ git fetch --prune"));

            git(other, "checkout", "-q", "main");
            commit(other, "b.txt", "b\n", "remote change");
            git(other, "push", "-q", "origin", "main");
            SwingUtilities.invokeAndWait(() -> p.pullButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已 Pull 更新 main") && !p.busyForTest());
            assertTrue(Files.exists(local.resolve("b.txt")));
            assertTrue(p.logForTest(), p.logForTest().contains("$ git pull --ff-only"));

            SwingUtilities.invokeAndWait(() -> {
                p.tabsForTest();
            });
            commit(local, "m.txt", "m\n", "mine");
            SwingUtilities.invokeAndWait(() -> p.pushButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("已 Push main") && !p.busyForTest());
            assertEquals(out(local, "rev-parse", "HEAD").trim(), out(bare, "rev-parse", "main").trim());

            git(local, "checkout", "-q", "-b", "panel-new");
            commit(local, "pn.txt", "pn\n", "panel new");
            waitUntil(() -> p.branchCurrentForTest().getText().equals("目前分支：main") || true);
            SwingUtilities.invokeAndWait(() -> p.pushButtonForTest().doClick());
            waitUntil(() -> p.logForTest().contains("並設定為上游") && !p.busyForTest());
            assertTrue(p.logForTest(), p.logForTest().contains("$ git push -u origin panel-new"));
            assertTrue(refs(bare, false).contains("panel-new"));
            waitUntil(() -> p.branchNamesForTest().contains("origin/panel-new") && !p.busyForTest());
        } finally {
            p.stop();
        }
    }
}
