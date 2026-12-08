package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.awt.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1432 切換分支：本機、遠端、stash／帶著變更、取消與衝突訊息。 */
public class GitBranchSwitchTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        byte[] out = p.getInputStream().readAllBytes();
        assertEquals(new String(out, StandardCharsets.UTF_8) + " :: " + String.join(" ", cmd), 0, p.waitFor());
    }

    private static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    private Path initRepo(String folder) throws Exception {
        Path dir = tmp.newFolder(folder).toPath();
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.email", "t@example.com");
        git(dir, "config", "user.name", "T");
        git(dir, "config", "commit.gpgsign", "false");
        Files.write(dir.resolve("a.txt"), "one\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        return dir;
    }

    private Path bareOriginWithFeature() throws Exception {
        Path seed = initRepo("seed");
        git(seed, "checkout", "-q", "-b", "feature");
        Files.write(seed.resolve("feat.txt"), "feat\n".getBytes(StandardCharsets.UTF_8));
        git(seed, "add", ".");
        git(seed, "commit", "-q", "-m", "feature work");
        git(seed, "checkout", "-q", "main");
        Path origin = tmp.newFolder("origin.git").toPath();
        git(origin, "init", "-q", "--bare", "-b", "main");
        git(seed, "remote", "add", "origin", origin.toString());
        git(seed, "push", "-q", "-u", "origin", "main");
        git(seed, "push", "-q", "-u", "origin", "feature");
        return origin;
    }

    private Path cloneMainOnly(Path origin, String folder) throws Exception {
        Path clone = tmp.getRoot().toPath().resolve(folder);
        git(tmp.getRoot().toPath(), "clone", "-q", "-b", "main", origin.toString(), clone.toString());
        git(clone, "config", "user.email", "t@example.com");
        git(clone, "config", "user.name", "T");
        git(clone, "config", "commit.gpgsign", "false");
        return clone;
    }

    private static String currentBranch(Path dir) throws Exception {
        Process p = new ProcessBuilder("git", "rev-parse", "--abbrev-ref", "HEAD")
                .directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        assertEquals(out, 0, p.waitFor());
        return out;
    }

    @Test
    public void parseBranchLinesSkipsHeadPointer() {
        List<String> local = GitService.parseBranchLines("* main\n  feature\n+ parked\n", false);
        assertEquals(Arrays.asList("main", "feature", "parked"), local);
        List<String> remote = GitService.parseBranchLines(
                "  origin/HEAD -> origin/main\n  origin/main\n  origin/feature\n", true);
        assertEquals(Arrays.asList("origin/main", "origin/feature"), remote);
    }

    @Test
    public void explainSwitchFailureUsesChineseForOverwrite() {
        GitRunner.Result r = new GitRunner.Result(1, "",
                "error: Your local changes to the following files would be overwritten by checkout:\n\ta.txt\n"
                        + "Please commit your changes or stash them before you switch branches.");
        assertEquals("有衝突的未提交變更，請先 stash 或提交", GitService.explainSwitchFailure(r));
    }

    @Test
    public void switchToLocalBranch() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("local");
        git(dir, "checkout", "-q", "-b", "feature");
        Files.write(dir.resolve("feat.txt"), "x\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "on feature");
        git(dir, "checkout", "-q", "main");
        GitService svc = new GitService();
        List<GitBranch> locals = svc.listLocalBranches(dir);
        assertTrue(locals.stream().anyMatch(b -> b.localName.equals("feature")));
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("feature"), GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已切換到 feature"));
        assertEquals("feature", currentBranch(dir));
    }

    @Test
    public void createAndSwitchFromRemoteBranch() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path origin = bareOriginWithFeature();
        Path clone = cloneMainOnly(origin, "from-remote");
        GitService svc = new GitService();
        assertEquals("main", currentBranch(clone));
        List<GitBranch> remotes = svc.listRemoteBranches(clone);
        GitBranch feature = remotes.stream().filter(b -> b.name.equals("origin/feature")).findFirst().orElse(null);
        assertNotNull("應列出 origin/feature，實際：" + remotes, feature);
        assertFalse(svc.localBranchExists(clone, "feature"));
        GitRunner.Result r = svc.switchTo(clone, feature, GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已從 origin/feature 建立本機分支 feature 並切換"));
        assertEquals("feature", currentBranch(clone));
        assertTrue(svc.localBranchExists(clone, "feature"));
        GitStatus st = svc.parsedStatus(clone);
        assertEquals("feature", st.branch);
        assertEquals("origin/feature", st.upstream);
    }

    @Test
    public void stashThenSwitchOnDirtyTree() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("stash-sw");
        git(dir, "checkout", "-q", "-b", "feature");
        git(dir, "checkout", "-q", "main");
        Files.write(dir.resolve("a.txt"), "dirty\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("new.txt"), "u\n".getBytes(StandardCharsets.UTF_8));
        GitService svc = new GitService();
        assertFalse(svc.parsedStatus(dir).clean());
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("feature"), GitService.SwitchMode.STASH_FIRST);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已暫存目前變更，並切換到 feature"));
        assertEquals("feature", currentBranch(dir));
        assertTrue(svc.parsedStatus(dir).clean());
        Process lp = new ProcessBuilder("git", "stash", "list").directory(dir.toFile()).redirectErrorStream(true).start();
        String listOut = new String(lp.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(listOut, lp.waitFor() == 0 && !listOut.isBlank());
    }

    @Test
    public void carryChangesWhenGitAllows() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("carry");
        git(dir, "checkout", "-q", "-b", "feature");
        Files.write(dir.resolve("feat.txt"), "feat\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature file");
        git(dir, "checkout", "-q", "main");
        Files.write(dir.resolve("a.txt"), "one\ncarried\n".getBytes(StandardCharsets.UTF_8));
        GitService svc = new GitService();
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("feature"), GitService.SwitchMode.DIRECT);
        assertTrue(r.text(), r.ok());
        assertEquals("feature", currentBranch(dir));
        String text = Files.readString(dir.resolve("a.txt"));
        assertTrue(text, text.contains("carried"));
        assertFalse(svc.parsedStatus(dir).clean());
    }

    @Test
    public void conflictingCarryShowsChineseAndStays() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("conflict");
        git(dir, "checkout", "-q", "-b", "feature");
        Files.write(dir.resolve("a.txt"), "feature-side\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature changes a");
        git(dir, "checkout", "-q", "main");
        Files.write(dir.resolve("a.txt"), "main-dirty\n".getBytes(StandardCharsets.UTF_8));
        GitService svc = new GitService();
        GitRunner.Result r = svc.switchTo(dir, GitBranch.local("feature"), GitService.SwitchMode.DIRECT);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("有衝突的未提交變更，請先 stash 或提交"));
        assertEquals("main", currentBranch(dir));
        assertEquals("main-dirty\n", Files.readString(dir.resolve("a.txt")));
    }

    @Test
    public void panelCancelLeavesBranchUnchangedAndLogs() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("cancel");
        git(dir, "checkout", "-q", "-b", "feature");
        git(dir, "checkout", "-q", "main");
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        AtomicInteger dirtyAsked = new AtomicInteger();
        BranchSwitchAsker asker = new BranchSwitchAsker() {
            @Override
            public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
                return null;
            }

            @Override
            public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
                dirtyAsked.incrementAndGet();
                return DirtyChoice.CANCEL;
            }
        };
        GitPanel panel = new GitPanel(projects, new GitService(), asker);
        try {
            waitUntil(() -> !panel.branchTextForTest().contains("請先新增"), 15000);
            panel.switchButtonForTest().doClick();
            waitUntil(() -> panel.logForTest().contains("已取消切換分支"), 15000);
            assertEquals("main", currentBranch(dir));
            assertEquals(0, dirtyAsked.get());
        } finally {
            panel.stop();
        }
    }

    @Test
    public void panelStashThenSwitchViaAsker() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("panel-stash");
        git(dir, "checkout", "-q", "-b", "feature");
        git(dir, "checkout", "-q", "main");
        Files.write(dir.resolve("a.txt"), "dirty-panel\n".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        BranchSwitchAsker asker = new BranchSwitchAsker() {
            @Override
            public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
                return GitBranch.local("feature");
            }

            @Override
            public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
                assertEquals("main", current);
                assertEquals("feature", target);
                assertTrue(changeCount >= 1);
                return DirtyChoice.STASH;
            }
        };
        GitPanel panel = new GitPanel(projects, new GitService(), asker);
        try {
            waitUntil(() -> panel.changeCountForTest() >= 1, 15000);
            assertTrue(panel.switchButtonEnabledForTest());
            panel.switchButtonForTest().doClick();
            waitUntil(() -> "feature".equals(currentBranch(dir)), 15000);
            waitUntil(() -> panel.branchTextForTest().contains("目前分支：feature"), 15000);
            assertTrue(panel.logForTest(), panel.logForTest().contains("已暫存目前變更，並切換到 feature"));
        } finally {
            panel.stop();
        }
    }

    @Test
    public void switchButtonDisabledWhenNoProject() {
        AtomicReference<String> store = new AtomicReference<>("");
        GitPanel panel = new GitPanel(new GitProjects(store::get, store::set), new GitService());
        try {
            assertFalse(panel.switchButtonEnabledForTest());
            assertNotNull(panel.switchButtonForTest());
        } finally {
            panel.stop();
        }
    }

    private static void waitUntil(Check check, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        Exception last = null;
        while (System.currentTimeMillis() < deadline) {
            try {
                if (check.ok()) {
                    return;
                }
                last = null;
            } catch (Exception e) {
                last = e;
            }
            javax.swing.SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(50);
        }
        if (last != null) {
            throw last;
        }
        assertTrue("timeout", false);
    }

    private interface Check {
        boolean ok() throws Exception;
    }
}
