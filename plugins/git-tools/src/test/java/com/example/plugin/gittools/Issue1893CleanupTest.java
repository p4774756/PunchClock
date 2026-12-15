package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.awt.Component;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1893 清理瘦身：指令白名單、大小計算與顯示、真實 repo 清理後分支不變、面板流程。 */
public class Issue1893CleanupTest {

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

    private static List<String> lines(String s) {
        List<String> l = new ArrayList<>();
        for (String x : s.split("\\r?\\n")) {
            if (!x.trim().isEmpty()) {
                l.add(x.trim());
            }
        }
        return l;
    }

    /** origin＋clone：main、topic 兩個本機分支；origin 還有 gone（之後會在遠端被刪）；有一堆沒人指向的大物件（reset 掉的 commit）。 */
    private Path messyRepo(String name, boolean withRemote) throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir;
        Path bare = null;
        if (withRemote) {
            bare = tmp.newFolder(name + "-origin.git").toPath();
            git(bare, "init", "-q", "--bare", "-b", "main");
            dir = tmp.getRoot().toPath().resolve(name);
            git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), dir.toString());
        } else {
            dir = tmp.newFolder(name).toPath();
            git(dir, "init", "-q");
        }
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "main");
        GitHistoryTest.write(dir, "a.txt", "one\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        git(dir, "branch", "topic");
        if (withRemote) {
            git(dir, "push", "-q", "-u", "origin", "main");
            git(dir, "push", "-q", "origin", "topic");
            git(dir, "branch", "gone");
            git(dir, "push", "-q", "origin", "gone");
            git(dir, "branch", "-D", "gone");
            git(bare, "branch", "-D", "gone"); // 遠端刪了，本機還留著 origin/gone
        }
        // 製造垃圾：commit 一個 3MB 隨機檔再 reset 掉（物件還在 reflog 裡）
        byte[] junk = new byte[3 * 1024 * 1024];
        new SecureRandom().nextBytes(junk);
        Files.write(dir.resolve("junk.bin"), junk);
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "junk");
        git(dir, "reset", "-q", "--hard", "HEAD~1");
        return dir;
    }

    // ---------- 白名單 ----------

    @Test
    public void runnerAllowsOnlyTheCleanupForms() {
        GitRunner.check(Arrays.asList("fetch", "--prune"));
        GitRunner.check(Arrays.asList("remote"));
        GitRunner.check(Arrays.asList("reflog", "expire", "--expire=now", "--all"));
        GitRunner.check(Arrays.asList("gc", "--prune=now"));
        GitRunner.check(Arrays.asList("gc", "--prune=now", "--aggressive"));
        for (List<String> bad : Arrays.asList(
                Arrays.asList("remote", "remove", "origin"),
                Arrays.asList("remote", "add", "x", "url"),
                Arrays.asList("reflog"),
                Arrays.asList("reflog", "delete", "HEAD@{0}"),
                Arrays.asList("reflog", "expire", "--expire=now", "--all", "--stale-fix"),
                Arrays.asList("gc"),
                Arrays.asList("gc", "--prune=now", "--force"),
                Arrays.asList("gc", "--aggressive"),
                Arrays.asList("gc", "--prune=all"))) {
            try {
                GitRunner.check(bad);
                throw new AssertionError("應該被擋下：" + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    // ---------- 大小 ----------

    @Test
    public void formatsSizesInPlainUnits() {
        assertEquals("0 B", GitService.formatSize(0));
        assertEquals("512 B", GitService.formatSize(512));
        assertEquals("1 KB", GitService.formatSize(1024));
        assertEquals("1.5 KB", GitService.formatSize(1536));
        assertEquals("820 KB", GitService.formatSize(820L * 1024));
        assertEquals("1 MB", GitService.formatSize(1024L * 1024));
        assertEquals("250 MB", GitService.formatSize(250L * 1024 * 1024));
        assertEquals("500 MB", GitService.formatSize(500L * 1024 * 1024));
        assertEquals("2.3 GB", GitService.formatSize((long) (2.3 * 1024 * 1024 * 1024)));
        assertEquals(".git：500 MB → 250 MB",
                GitService.sizeSummary(500L * 1024 * 1024, 250L * 1024 * 1024));
    }

    @Test
    public void gitDirSizeAddsUpEveryFile() throws Exception {
        Path dir = messyRepo("size", false);
        long expected;
        try (java.util.stream.Stream<Path> s = Files.walk(dir.resolve(".git"))) {
            expected = s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
        assertEquals(expected, svc.gitDirSize(dir));
        assertTrue("垃圾物件至少 3MB", expected > 3L * 1024 * 1024);
        assertEquals(0, svc.gitDirSize(tmp.newFolder("not-a-repo").toPath()));
    }

    // ---------- 清理（真實 repo） ----------

    @Test
    public void cleanupKeepsBranchesAndWorkTreeAndShrinksGit() throws Exception {
        Path dir = messyRepo("clean", true);
        GitHistoryTest.write(dir, "dirty.txt", "還沒 commit\n");
        GitHistoryTest.write(dir, "a.txt", "one\nedited\n");
        List<String> localBefore = lines(out(dir, "branch", "--format=%(refname:short)"));
        String tipsBefore = out(dir, "for-each-ref", "--format=%(refname) %(objectname)", "refs/heads");
        int commitsBefore = lines(out(dir, "rev-list", "--all")).size();
        assertTrue(out(dir, "branch", "-r"), out(dir, "branch", "-r").contains("origin/gone"));
        long before;
        try (java.util.stream.Stream<Path> s = Files.walk(dir.resolve(".git"))) {
            before = s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
        List<String> log = new ArrayList<>();
        GitRunner.Result r = svc.cleanup(dir, false, log::add);
        assertTrue(r.text() + log, r.ok());
        long after;
        try (java.util.stream.Stream<Path> s = Files.walk(dir.resolve(".git"))) {
            after = s.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
        assertTrue("清理後要變小：" + before + " → " + after, after < before);
        assertEquals("大小摘要要等於實際前後大小", "清理完成。" + GitService.sizeSummary(before, after), r.text());
        // 分支不變
        assertEquals(localBefore, lines(out(dir, "branch", "--format=%(refname:short)")));
        assertEquals(tipsBefore, out(dir, "for-each-ref", "--format=%(refname) %(objectname)", "refs/heads"));
        assertEquals("分支上的 commit 數不變", commitsBefore, lines(out(dir, "rev-list", "--all")).size());
        // 遠端已刪的追蹤分支被清掉，遠端還在的留著
        String remotes = out(dir, "branch", "-r");
        assertFalse(remotes, remotes.contains("origin/gone"));
        assertTrue(remotes, remotes.contains("origin/topic"));
        assertTrue(remotes, remotes.contains("origin/main"));
        // 工作區沒 commit 的修改還在
        assertEquals("還沒 commit\n", Files.readString(dir.resolve("dirty.txt")));
        assertEquals("one\nedited\n", Files.readString(dir.resolve("a.txt")));
        // reflog 清空了
        assertEquals("", out(dir, "reflog", "--all").trim());
        // 每一步都有寫進 log
        String all = String.join("\n", log);
        assertTrue(all, all.contains("$ git fetch --prune"));
        assertTrue(all, all.contains("$ git reflog expire --expire=now --all"));
        assertTrue(all, all.contains("$ git gc --prune=now"));
        assertFalse(all, all.contains("--aggressive"));
    }

    @Test
    public void aggressiveFlagOnlyWhenAsked() throws Exception {
        Path dir = messyRepo("aggr", true);
        List<String> log = new ArrayList<>();
        GitRunner.Result r = svc.cleanup(dir, true, log::add);
        assertTrue(r.text() + log, r.ok());
        assertTrue(String.join("\n", log), String.join("\n", log).contains("gc --prune=now --aggressive"));
        assertEquals(2, lines(out(dir, "branch", "--format=%(refname:short)")).size());
    }

    @Test
    public void skipsFetchWhenThereIsNoRemote() throws Exception {
        Path dir = messyRepo("noremote", false);
        List<String> log = new ArrayList<>();
        GitRunner.Result r = svc.cleanup(dir, false, log::add);
        assertTrue(r.text() + log, r.ok());
        String all = String.join("\n", log);
        assertTrue(all, all.contains("沒有設定遠端"));
        assertFalse(all, all.contains("$ git fetch"));
        assertTrue(all, all.contains("$ git gc --prune=now"));
        assertEquals(2, lines(out(dir, "branch", "--format=%(refname:short)")).size());
    }

    @Test
    public void stopsAtFirstFailure() throws Exception {
        Path dir = messyRepo("fetchfail", true);
        git(dir, "remote", "set-url", "origin", tmp.getRoot().toPath().resolve("nowhere.git").toString());
        List<String> log = new ArrayList<>();
        GitRunner.Result r = svc.cleanup(dir, false, log::add);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("fetch --prune 失敗"));
        assertFalse("fetch 失敗後不能繼續清 reflog", String.join("\n", log).contains("reflog expire"));
        assertFalse(out(dir, "reflog", "--all").trim().isEmpty());
    }

    // ---------- 面板流程 ----------

    private static final class FakeAsker implements BranchSwitchAsker {
        CleanupRequest request;
        int asked;

        @Override
        public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
            return null;
        }

        @Override
        public CleanupRequest askCleanup(Component parent) {
            asked++;
            return request;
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

    @Test
    public void cancelledConfirmDoesNothing() throws Exception {
        Path dir = messyRepo("p-cancel", true);
        FakeAsker asker = new FakeAsker();
        GitPanel p = panel(dir, asker);
        try {
            SwingUtilities.invokeAndWait(() -> p.buttonForTest(GitPanel.CLEANUP_LABEL).doClick());
            waitUntil(() -> p.logForTest().contains("已取消清理瘦身"));
            assertEquals(1, asker.asked);
            assertFalse(out(dir, "reflog", "--all").trim().isEmpty());
            assertTrue(p.buttonForTest(GitPanel.CLEANUP_LABEL).isEnabled());
        } finally {
            p.stop();
        }
    }

    @Test
    public void runsInBackgroundDisablesButtonAndReportsSizes() throws Exception {
        Path dir = messyRepo("p-run", true);
        FakeAsker asker = new FakeAsker();
        asker.request = new CleanupRequest(false);
        GitPanel p = panel(dir, asker);
        try {
            assertNotNull(p.buttonForTest(GitPanel.CLEANUP_LABEL));
            AtomicReference<Boolean> disabledWhileRunning = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                p.buttonForTest(GitPanel.CLEANUP_LABEL).doClick();
                disabledWhileRunning.set(!p.buttonForTest(GitPanel.CLEANUP_LABEL).isEnabled() && p.busyForTest());
            });
            assertTrue("跑的時候這顆按鈕要停用、EDT 立刻回來", disabledWhileRunning.get());
            waitUntil(() -> p.logForTest().contains("清理完成。.git："));
            waitUntil(() -> !p.busyForTest());
            assertTrue(p.buttonForTest(GitPanel.CLEANUP_LABEL).isEnabled());
            String log = p.logForTest();
            assertTrue(log, log.contains("$ git fetch --prune"));
            assertTrue(log, log.contains("$ git reflog expire --expire=now --all"));
            assertTrue(log, log.contains("$ git gc --prune=now"));
            assertTrue(log, log.matches("(?s).*\\.git：\\S+ \\S+ → \\S+ \\S+.*"));
            assertEquals(2, lines(out(dir, "branch", "--format=%(refname:short)")).size());
        } finally {
            p.stop();
        }
    }

    @Test
    public void dialogViewHasPlainWordsAndAggressiveDefaultsOff() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GitCleanupDialog.CleanupView v = new GitCleanupDialog.CleanupView();
            assertFalse("深度壓縮預設不勾", v.aggressiveBox.isSelected());
            assertEquals("深度壓縮（較慢）", v.aggressiveBox.getText());
            assertFalse(v.request().aggressive);
            v.aggressiveBox.setSelected(true);
            assertTrue(v.request().aggressive);
            for (String must : new String[] {GitCleanupDialog.DOES_TEXT, GitCleanupDialog.SAFE_TEXT, GitCleanupDialog.WARN_TEXT}) {
                assertTrue(must, must.length() > 10);
            }
            assertTrue(GitCleanupDialog.DOES_TEXT.contains("origin/") && GitCleanupDialog.DOES_TEXT.contains("reflog"));
            assertTrue(GitCleanupDialog.SAFE_TEXT.contains("本機分支") && GitCleanupDialog.SAFE_TEXT.contains("沒 commit"));
            assertTrue(GitCleanupDialog.WARN_TEXT.contains("救不回來") && GitCleanupDialog.WARN_TEXT.contains("stash"));
            String all = GitCleanupDialog.DOES_TEXT + GitCleanupDialog.SAFE_TEXT + GitCleanupDialog.WARN_TEXT
                    + GitCleanupDialog.TITLE + GitPanel.CLEANUP_LABEL;
            assertFalse("畫面文字不能出現打卡", all.contains("打卡"));
        });
    }
}
