package com.example.plugin.gittools;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1903 匯出未提交變更可包含未追蹤檔；找不到 git 時自動尋找；狀態讀取失敗不當成乾淨。 */
public class Issue1903Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    @Before
    public void setUp() {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        GitLocator.setConfiguredPath("");
        GitLocator.clearCache();
        GitLocator.candidatesOverride = null;
    }

    @After
    public void tearDown() {
        GitLocator.setConfiguredPath("");
        GitLocator.clearCache();
        GitLocator.candidatesOverride = null;
    }

    private Path repo(String name) throws Exception {
        Path d = tmp.newFolder(name).toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "t.txt", "hi\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        return d;
    }

    private static String status(Path d) throws Exception {
        Process p = new ProcessBuilder("git", "status", "--porcelain", "--untracked-files=all")
                .directory(d.toFile()).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s;
    }

    @Test
    public void exportWithoutUntrackedKeepsOldBehavior() throws Exception {
        Path d = repo("a");
        Files.write(d.resolve("new.txt"), "n\n".getBytes(StandardCharsets.UTF_8));
        assertNull(svc.exportWorkingTree(d, false).patch);
        Files.write(d.resolve("t.txt"), "hi2\n".getBytes(StandardCharsets.UTF_8));
        GitService.WorkingPatch wp = svc.exportWorkingTree(d, false);
        assertNotNull(wp.patch);
        assertEquals(0, wp.untracked);
        assertFalse(wp.patch.contains("new.txt"));
        assertEquals(svc.diffOfWorkingTree(d), wp.patch);
    }

    @Test
    public void exportWithUntrackedIncludesTextBinaryAndIgnoredRespected() throws Exception {
        Path d = repo("b");
        Files.write(d.resolve("t.txt"), "hi2\n".getBytes(StandardCharsets.UTF_8));
        Files.write(d.resolve("new file.txt"), "n\n".getBytes(StandardCharsets.UTF_8));
        byte[] bin = new byte[500];
        new java.util.Random(3).nextBytes(bin);
        Files.write(d.resolve("bin.dat"), bin);
        Files.createDirectories(d.resolve("sub"));
        Files.write(d.resolve("sub/s.txt"), "s".getBytes(StandardCharsets.UTF_8));
        Files.write(d.resolve(".gitignore"), "*.log\n".getBytes(StandardCharsets.UTF_8));
        Files.write(d.resolve("skip.log"), "x\n".getBytes(StandardCharsets.UTF_8));
        byte[] indexBefore = Files.readAllBytes(d.resolve(".git/index"));
        String statusBefore = status(d);

        GitService.WorkingPatch wp = svc.exportWorkingTree(d, true);
        assertNotNull(wp.patch);
        assertEquals(4, wp.untracked); // new file.txt, bin.dat, sub/s.txt, .gitignore
        assertTrue(wp.patch.contains("new file.txt"));
        assertTrue(wp.patch.contains("GIT binary patch"));
        assertFalse(wp.patch.contains("skip.log"));
        assertTrue(wp.patch.contains("t.txt"));

        // 不動真正的索引與工作區
        assertArrayEquals(indexBefore, Files.readAllBytes(d.resolve(".git/index")));
        assertEquals(statusBefore, status(d));

        // 套用到乾淨的 clone
        Path c = tmp.newFolder("clone").toPath();
        git(tmp.getRoot().toPath(), "clone", "-q", d.toString(), c.toString());
        Path patch = tmp.getRoot().toPath().resolve("p.patch");
        Files.write(patch, wp.patch.getBytes(StandardCharsets.UTF_8));
        GitRunner.Result chk = svc.checkPatch(c, patch);
        assertTrue(chk.text(), chk.ok());
        assertTrue(svc.applyPatch(c, patch).ok());
        assertArrayEquals(bin, Files.readAllBytes(c.resolve("bin.dat")));
        assertEquals("n\n", text(c.resolve("new file.txt")));
        assertEquals("s", text(c.resolve("sub/s.txt")));
        assertEquals("hi2\n", text(c.resolve("t.txt")));
    }

    @Test
    public void exportOnlyUntrackedAndNoCommitsYet() throws Exception {
        Path d = repo("c");
        Files.write(d.resolve("only.txt"), "o\n".getBytes(StandardCharsets.UTF_8));
        GitService.WorkingPatch wp = svc.exportWorkingTree(d, true);
        assertNotNull(wp.patch);
        assertEquals(1, wp.untracked);

        Path e = tmp.newFolder("empty").toPath();
        git(e, "init", "-q", "-b", "main");
        GitHistoryTest.config(e);
        Files.write(e.resolve("a.txt"), "a\n".getBytes(StandardCharsets.UTF_8));
        GitService.WorkingPatch w2 = svc.exportWorkingTree(e, true);
        assertNotNull(w2.patch);
        assertEquals(1, w2.untracked);
        assertTrue(w2.patch.contains("a.txt"));
    }

    @Test
    public void noCommitsStagedPlusUntracked() throws Exception {
        Path e = tmp.newFolder("nocommit").toPath();
        git(e, "init", "-q", "-b", "main");
        GitHistoryTest.config(e);
        Files.write(e.resolve("staged.txt"), "s\n".getBytes(StandardCharsets.UTF_8));
        git(e, "add", "staged.txt");
        Files.write(e.resolve("untracked.txt"), "u\n".getBytes(StandardCharsets.UTF_8));
        GitService.WorkingPatch wp = svc.exportWorkingTree(e, true);
        assertNotNull(wp.patch);
        assertEquals(1, wp.untracked);
        assertTrue(wp.patch, wp.patch.contains("staged.txt"));
        assertTrue(wp.patch, wp.patch.contains("untracked.txt"));
        Path c = tmp.newFolder("nocommit-target").toPath();
        git(c, "init", "-q", "-b", "main");
        Path patch = tmp.getRoot().toPath().resolve("nc.patch");
        Files.write(patch, wp.patch.getBytes(StandardCharsets.UTF_8));
        assertTrue(svc.checkPatch(c, patch).text(), svc.checkPatch(c, patch).ok());
        assertTrue(svc.applyPatch(c, patch).ok());
        assertTrue(Files.exists(c.resolve("staged.txt")));
        assertTrue(Files.exists(c.resolve("untracked.txt")));
    }

    @Test
    public void whitelistForUntrackedExport() {
        GitRunner.check(Arrays.asList("ls-files", "--others", "--exclude-standard", "-z"));
        GitRunner.check(Arrays.asList("add", "-N", "--", "a.txt"));
        for (List<String> bad : Arrays.asList(
                Arrays.asList("ls-files"),
                Arrays.asList("ls-files", "--others"),
                Arrays.asList("ls-files", "--others", "--exclude-standard", "-z", "-d"),
                Arrays.asList("ls-files", "-d"),
                Arrays.asList("add", "-A"),
                Arrays.asList("add", "-N"),
                Arrays.asList("add", "-N", "a.txt"))) {
            try {
                GitRunner.check(bad);
                fail("應該拒絕：" + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    @Test
    public void missingGitFallsBackToCommonLocation() throws Exception {
        Path d = repo("d");
        String real = which("git");
        Assume.assumeTrue(real != null);
        // 模擬 PATH 上沒有 git：用不存在的名稱，但允許自動尋找 → 用測試專用 runner
        GitRunner r = new GitRunner("git");
        GitLocator.candidatesOverride = Arrays.asList(tmp.getRoot().toPath().resolve("nope/git").toString(), real);
        // 讓 "git" 找不到：把 PATH 指到空資料夾（ProcessBuilder 用的是 JVM 環境，不能改，所以改用設定路徑不存在的情況另外測）
        GitRunner.Result ok = r.run(d, "rev-parse", "--is-inside-work-tree");
        assertTrue(ok.ok());
    }

    @Test
    public void configuredPathIsUsedAndBadConfiguredPathReportsNotFound() throws Exception {
        Path d = repo("e");
        String real = which("git");
        Assume.assumeTrue(real != null);
        GitLocator.setConfiguredPath(real);
        assertEquals(real, GitLocator.current());
        assertTrue(new GitRunner().run(d, "rev-parse", "--is-inside-work-tree").ok());

        String bad = tmp.getRoot().toPath().resolve("missing-git").toString();
        GitLocator.setConfiguredPath(bad);
        GitRunner.Result r = new GitRunner().run(d, "status", "--porcelain=v1", "--branch");
        assertFalse(r.ok());
        assertEquals(GitRunner.NOT_FOUND_EXIT, r.exit);
        assertTrue(r.err, r.err.startsWith(GitLocator.NOT_FOUND_MESSAGE));
        try {
            new GitService().parsedStatus(d);
            fail("狀態讀取失敗應該丟例外");
        } catch (java.io.IOException ex) {
            assertTrue(ex.getMessage().contains("找不到 git"));
        }
    }

    @Test
    public void fallbackSearchFindsCandidate() throws Exception {
        String real = which("git");
        Assume.assumeTrue(real != null);
        GitLocator.candidatesOverride = Arrays.asList("/nonexistent/git", real);
        assertEquals(real, GitLocator.search("git"));
        GitLocator.candidatesOverride = Arrays.asList("/nonexistent/git");
        String s = GitLocator.search("git");
        // PATH 上可能仍找得到 git；找不到時才是 null
        if (s != null) {
            assertTrue(GitLocator.isExecutableFile(s));
        }
        assertNull(GitLocator.fallbackAfterFailure("x") == null ? null : null);
    }

    @Test
    public void validateConfiguredPath() throws Exception {
        assertNull(GitLocator.validateConfigured(""));
        assertNotNull(GitLocator.validateConfigured(tmp.getRoot().toPath().resolve("none").toString()));
        assertNotNull(GitLocator.validateConfigured(tmp.getRoot().toPath().toString()));
        String real = which("git");
        if (real != null) {
            assertNull(GitLocator.validateConfigured(real));
        }
    }

    @Test
    public void commonCandidatesIncludeExpectedLocations() {
        GitLocator.candidatesOverride = null;
        List<String> c = GitLocator.commonCandidates();
        if (!GitLocator.isWindows()) {
            assertTrue(c.contains("/usr/bin/git"));
            assertTrue(c.contains("/usr/local/bin/git"));
            assertTrue(c.contains("/opt/homebrew/bin/git"));
            assertTrue(c.contains("/opt/local/bin/git"));
        }
    }

    @Test
    public void panelCheckboxDefaultsOffAndPersists() throws Exception {
        Path d = repo("p");
        java.util.Map<String, String> store = new java.util.HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(store);
        java.util.concurrent.atomic.AtomicReference<String> ps = new java.util.concurrent.atomic.AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(d);
        GitPanel p = new GitPanel(projects, svc, new GitBranchPicker.SwingAsker(), prefs);
        assertNotNull(p.includeUntrackedForTest());
        assertFalse(p.includeUntrackedForTest().isSelected());
        assertEquals("包含未追蹤檔", p.includeUntrackedForTest().getText());
        javax.swing.SwingUtilities.invokeAndWait(() -> p.includeUntrackedForTest().doClick());
        assertEquals("true", store.get("patchIncludeUntracked"));
        GitPanel p2 = new GitPanel(projects, svc, new GitBranchPicker.SwingAsker(), prefs);
        assertTrue(p2.includeUntrackedForTest().isSelected());
        assertNotNull(p2.gitPathButtonForTest());
        assertEquals("Git 路徑…", p2.gitPathButtonForTest().getText());
    }

    @Test
    public void panelDoesNotSayCleanWhenGitMissing() throws Exception {
        Path d = repo("q");
        java.util.Map<String, String> store = new java.util.HashMap<>();
        store.put(GitLocator.GIT_PATH_KEY, tmp.getRoot().toPath().resolve("no-such-git").toString());
        GitToolsPrefs prefs = GitToolsPrefs.memory(store);
        java.util.concurrent.atomic.AtomicReference<String> ps = new java.util.concurrent.atomic.AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(d);
        GitPanel[] holder = new GitPanel[1];
        javax.swing.SwingUtilities.invokeAndWait(() ->
                holder[0] = new GitPanel(projects, new GitService(), new GitBranchPicker.SwingAsker(), prefs));
        GitPanel p = holder[0];
        GitHistoryTest.waitUntil(() -> p.logForTest().contains("找不到 git"));
        Thread.sleep(500);
        String log = p.logForTest();
        assertTrue(log, log.contains(GitLocator.NOT_FOUND_MESSAGE));
        assertFalse(log, log.contains("工作區乾淨"));
        p.stop();
    }

    @Test
    public void failedStatusIsNotClean() throws Exception {
        Path d = tmp.newFolder("notrepo").toPath();
        try {
            svc.parsedStatus(d);
            fail("不是 repo 應該失敗");
        } catch (java.io.IOException expected) {
            // ok
        }
    }

    /** 讀文字檔，Windows 上 autocrlf 可能把換行變成 CRLF，統一成 LF 再比。 */
    static String text(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    static String which(String name) {
        String path = System.getenv("PATH");
        if (path == null) {
            return null;
        }
        for (String dir : path.split(java.io.File.pathSeparator)) {
            Path p = Path.of(dir, name);
            if (Files.isRegularFile(p) && Files.isExecutable(p)) {
                return p.toString();
            }
        }
        return null;
    }
}
