package com.example.plugin.gittools;

import com.example.plugin.TabOrder;
import com.example.plugin.gittools.GitToolsPlugin;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1279 Git 快捷與 Patch：解析、白名單、專案清單與真實暫存 repo 上的匯出／檢查／套用。 */
public class GitToolsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void parsesBranchAheadBehindAndChanges() {
        GitStatus s = GitStatus.parse("## main...origin/main [ahead 2, behind 1]\n M a.txt\nA  b.txt\n?? c.txt\nUU d.txt\n R old -> new\n");
        assertEquals("main", s.branch);
        assertEquals("origin/main", s.upstream);
        assertEquals(2, s.ahead);
        assertEquals(1, s.behind);
        assertEquals(5, s.changes.size());
        assertEquals("修改", s.changes.get(0).label());
        assertEquals("新增", s.changes.get(1).label());
        assertEquals("未追蹤", s.changes.get(2).label());
        assertEquals("衝突", s.changes.get(3).label());
        assertEquals("更名", s.changes.get(4).label());
        assertTrue(s.summary(), s.summary().contains("領先 2・落後 1"));
        assertFalse(s.clean());

        GitStatus plain = GitStatus.parse("## dev\n");
        assertEquals("dev", plain.branch);
        assertNull(plain.upstream);
        assertTrue(plain.clean());
        assertTrue(plain.summary().contains("沒有追蹤遠端"));
        assertTrue(GitStatus.parse("## HEAD (no branch)\n").detached);
        assertEquals("main", GitStatus.parse("## No commits yet on main\n").branch);
    }

    @Test
    public void runnerRejectsDestructiveCommands() {
        for (String[] bad : new String[][] {
                {"push", "--force"}, {"reset", "--hard"}, {"clean", "-fd"}, {"checkout", "."},
                {"pull", "--force"}, {"stash", "drop"}, {"stash", "clear"}, {"stash", "pop"}, {"stash", "list"}, {"fetch", "-f"}}) {
            try {
                GitRunner.check(Arrays.asList(bad));
                fail(String.join(" ", bad));
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
        GitRunner.check(Arrays.asList("pull", "--ff-only"));
        GitRunner.check(Arrays.asList("stash", "push", "--include-untracked", "-m", "x"));
        GitRunner.check(Arrays.asList("switch", "feature"));
        GitRunner.check(Arrays.asList("checkout", "main"));
        GitRunner.check(Arrays.asList("switch", "-c", "feature", "--track", "origin/feature"));
        GitRunner.check(Arrays.asList("checkout", "-b", "feature/foo", "--track", "origin/feature/foo"));
        for (String[] stillBad : new String[][] {
                {"checkout", "."}, {"checkout", "--"}, {"checkout", "--detach", "main"},
                {"switch", "--discard-changes", "main"}, {"checkout", "-B", "main"},
                {"switch", "--force", "main"}}) {
            try {
                GitRunner.check(Arrays.asList(stillBad));
                fail(String.join(" ", stillBad));
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }

    @Test
    public void projectListPersistsWithoutDuplicates() throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects p = new GitProjects(store::get, store::set);
        Path a = tmp.newFolder("a").toPath();
        Path b = tmp.newFolder("b").toPath();
        assertTrue(p.add(a));
        assertTrue(p.add(a));
        assertTrue(p.add(b));
        assertFalse(p.add(tmp.getRoot().toPath().resolve("missing")));
        assertEquals(2, p.list().size());
        GitProjects again = new GitProjects(store::get, store::set);
        assertEquals(p.list(), again.list());
        again.remove(a.toAbsolutePath().normalize());
        assertEquals(1, new GitProjects(store::get, store::set).list().size());
    }

    private static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(String.join(" ", cmd), 0, p.waitFor());
    }

    private Path repo() throws Exception {
        Path dir = tmp.newFolder("repo").toPath();
        git(dir, "init", "-q");
        git(dir, "config", "user.email", "t@example.com");
        git(dir, "config", "user.name", "T");
        git(dir, "config", "commit.gpgsign", "false");
        Files.write(dir.resolve("a.txt"), "one\ntwo\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        return dir;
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

    @Test
    public void exportCheckAndApplyPatchOnRealRepo() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = repo();
        GitService svc = new GitService();
        assertTrue(svc.isRepo(dir));
        assertFalse(svc.isRepo(tmp.newFolder("plain").toPath()));
        assertTrue(svc.parsedStatus(dir).clean());
        assertNull("沒有變更回 null", svc.diffOfWorkingTree(dir));

        Files.write(dir.resolve("a.txt"), "one\nTWO\nthree\n".getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("new.txt"), "x".getBytes(StandardCharsets.UTF_8));
        GitStatus st = svc.parsedStatus(dir);
        assertEquals(2, st.changes.size());
        String patch = svc.diffOfWorkingTree(dir);
        assertNotNull(patch);
        assertTrue(patch, patch.contains("+TWO"));
        Path patchFile = tmp.getRoot().toPath().resolve("changes.patch");
        svc.writePatch(patchFile, patch);

        // 暫存後工作區乾淨，patch 檢查通過並可套用回來
        GitRunner.Result stash = svc.stash(dir);
        assertTrue(stash.text(), stash.ok());
        assertTrue(svc.parsedStatus(dir).clean());
        GitRunner.Result check = svc.checkPatch(dir, patchFile);
        assertTrue(check.text(), check.ok());
        GitRunner.Result apply = svc.applyPatch(dir, patchFile);
        assertTrue(apply.text(), apply.ok());
        // #1603 Windows 上 git 可能把工作區檔案轉成 CRLF，比對前統一成 LF
        assertEquals("one\nTWO\nthree\n", new String(Files.readAllBytes(dir.resolve("a.txt")), StandardCharsets.UTF_8).replace("\r\n", "\n"));

        // 再套一次會衝突：檢查失敗，檔案不變
        GitRunner.Result again = svc.checkPatch(dir, patchFile);
        assertFalse(again.ok());
        // #1603 Windows 上 git 可能把工作區檔案轉成 CRLF，比對前統一成 LF
        assertEquals("one\nTWO\nthree\n", new String(Files.readAllBytes(dir.resolve("a.txt")), StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    @Test
    public void formatPatchValidatesRevision() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = repo();
        GitService svc = new GitService();
        String p = svc.formatPatch(dir, "HEAD");
        assertTrue(p, p.startsWith("From ") && p.contains("Subject: [PATCH] first"));
        for (String bad : new String[] {"--output=/tmp/x", "HEAD; rm -rf", "nope-branch"}) {
            try {
                svc.formatPatch(dir, bad);
                fail(bad);
            } catch (IOException expected) {
                assertNotNull(expected.getMessage());
            }
        }
    }

    @Test
    public void pluginMetadataAndPanelShowsProjectStatus() throws Exception {
        GitToolsPlugin plugin = new GitToolsPlugin();
        assertEquals("git-tools", plugin.id());
        assertTrue(plugin.tabOrder() > TabOrder.FORMATTER && plugin.tabOrder() < TabOrder.EXTERNAL_START);
        assertTrue(plugin.tooltip().contains("patch"));

        Assume.assumeTrue(gitAvailable());
        Path dir = repo();
        Files.write(dir.resolve("a.txt"), "changed\n".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            assertEquals(1, panel.projectCountForTest());
            long deadline = System.currentTimeMillis() + 15000;
            while (!panel.pathLabelForTest().fullText().contains(dir.getFileName().toString()) && System.currentTimeMillis() < deadline) {
                javax.swing.SwingUtilities.invokeAndWait(() -> { });
                Thread.sleep(50);
            }
            assertTrue(panel.pathLabelForTest().fullText(), panel.pathLabelForTest().fullText().startsWith("目錄："));
            assertEquals(3, panel.tabsForTest().getTabCount());
        } finally {
            panel.stop();
        }
    }
}
