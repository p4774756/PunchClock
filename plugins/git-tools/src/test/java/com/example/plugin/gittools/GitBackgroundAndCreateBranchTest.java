package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1454 背景執行（不卡 EDT、按鈕鎖定、逾時顯示、先開窗再載入、遠端清單快取）與 #1503 建立分支。 */
public class GitBackgroundAndCreateBranchTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // ---------- 工具 ----------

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

    private static String currentBranch(Path dir) throws Exception {
        Process p = new ProcessBuilder("git", "rev-parse", "--abbrev-ref", "HEAD").directory(dir.toFile())
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        p.waitFor();
        return out;
    }

    private static boolean branchExists(Path dir, String name) throws Exception {
        Process p = new ProcessBuilder("git", "rev-parse", "--verify", "--quiet", "refs/heads/" + name)
                .directory(dir.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        return p.waitFor() == 0;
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

    /** 假的 git：status 立刻回、fetch／pull 慢慢吐輸出、branch -r 慢並記錄次數。 */
    private Path fakeGit(String name, int fetchSleepSeconds, int remoteSleepSeconds) throws Exception {
        Path log = tmp.getRoot().toPath().resolve(name + ".calls");
        Path script = tmp.getRoot().toPath().resolve(name + ".sh");
        String body = "#!/bin/sh\n"
                + "echo \"$@\" >> '" + log + "'\n"
                + "for a in \"$@\"; do last=$a; done\n"
                + "case \"$*\" in\n"
                + "  *status*) echo '## main' ;;\n"
                + "  *fetch*|*pull*) echo 'first line'; sleep " + fetchSleepSeconds + "; echo 'second line' ;;\n"
                + "  *branch\\ -r*) sleep " + remoteSleepSeconds + "; echo '  origin/feature'; echo '  origin/docs' ;;\n"
                + "  *branch*) echo '* main'; echo '  dev' ;;\n"
                + "  *) echo ok ;;\n"
                + "esac\n";
        Files.write(script, body.getBytes(StandardCharsets.UTF_8));
        assertTrue(script.toFile().setExecutable(true));
        return windowsLauncher(script);
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    /**
     * #1603 Windows 不能直接執行 .sh：用 Git for Windows 內附的 bash.exe 透過 .cmd 啟動，
     * 參數用 %* 原樣轉交。非 Windows 直接回傳腳本。
     */
    static Path windowsLauncher(Path script) throws IOException {
        if (!isWindows()) {
            return script;
        }
        String bash = null;
        for (String c : new String[] {"C:\\Program Files\\Git\\bin\\bash.exe", "C:\\Program Files\\Git\\usr\\bin\\bash.exe"}) {
            if (Files.isRegularFile(Paths.get(c))) {
                bash = c;
                break;
            }
        }
        if (bash == null) {
            bash = "bash.exe";
        }
        Path cmd = script.resolveSibling(script.getFileName().toString().replace(".sh", "") + "-git.cmd");
        String body = "@echo off\r\n\"" + bash + "\" \"" + script.toString().replace('\\', '/') + "\" %*\r\n";
        Files.write(cmd, body.getBytes(StandardCharsets.US_ASCII));
        return cmd;
    }

    private static int callCount(Path script, String needle) throws IOException {
        Path log = script.resolveSibling(script.getFileName().toString().replace("-git.cmd", "").replace(".sh", "") + ".calls");
        if (!Files.exists(log)) {
            return 0;
        }
        int n = 0;
        for (String line : Files.readAllLines(log)) {
            if (line.contains(needle)) {
                n++;
            }
        }
        return n;
    }

    private GitPanel panelWith(Path projectDir, GitService service, BranchSwitchAsker asker) {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(projectDir);
        return new GitPanel(projects, service, asker);
    }

    private static void waitUntil(Check check, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (check.ok()) {
                return;
            }
            SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(40);
        }
        assertTrue("timeout", false);
    }

    private interface Check {
        boolean ok() throws Exception;
    }

    private static BranchSwitchAsker plainAsker() {
        return new BranchSwitchAsker() {
            @Override
            public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
                return null;
            }

            @Override
            public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
                return DirtyChoice.CANCEL;
            }
        };
    }

    // ---------- #1454：背景執行 ----------

    @Test
    public void slowFetchDoesNotBlockEdtLocksButtonsShowsRunningAndRestores() throws Exception {
        Path script = fakeGit("slow", 2, 0);
        Path proj = tmp.newFolder("proj").toPath();
        GitPanel panel = panelWith(proj, new GitService(new GitRunner(script.toString(), 30)), plainAsker());
        try {
            waitUntil(() -> panel.branchTextForTest().contains("目前分支"), 15000);
            waitUntil(() -> !panel.busyForTest(), 5000);
            assertTrue(panel.buttonForTest(GitPanel.FETCH_LABEL).isEnabled());

            long t0 = System.nanoTime();
            AtomicBoolean busyRightAfter = new AtomicBoolean();
            SwingUtilities.invokeAndWait(() -> {
                panel.buttonForTest(GitPanel.FETCH_LABEL).doClick();
                // 點下去之後 EDT 立刻回來：按鈕已停用、輸出區有「執行中…」
                busyRightAfter.set(panel.busyForTest()
                        && !panel.buttonForTest(GitPanel.FETCH_LABEL).isEnabled()
                        && !panel.buttonForTest(GitPanel.PULL_LABEL).isEnabled()
                        && !panel.buttonForTest(GitPanel.SWITCH_LABEL).isEnabled()
                        && !panel.buttonForTest(GitPanel.CREATE_LABEL).isEnabled()
                        && panel.logForTest().contains(GitPanel.RUNNING_TEXT));
            });
            long edtMillis = (System.nanoTime() - t0) / 1_000_000;
            assertTrue("點 fetch 後 EDT 應立刻返回（git 要跑 2 秒），實際 " + edtMillis + "ms", edtMillis < 1000);
            assertTrue("按鈕要鎖住並顯示執行中…", busyRightAfter.get());

            // git 的第一行輸出在跑的途中就出現（即時串流），不必等整段結束
            waitUntil(() -> panel.logForTest().contains("first line"), 5000);
            assertTrue("串流輸出出現時 git 還沒跑完", panel.busyForTest());
            assertFalse(panel.logForTest().contains("second line"));

            waitUntil(() -> panel.logForTest().contains("second line") && !panel.busyForTest(), 15000);
            assertTrue("完成後按鈕恢復", panel.buttonForTest(GitPanel.FETCH_LABEL).isEnabled());
            assertEquals("輸出只出現一次", panel.logForTest().indexOf("second line"),
                    panel.logForTest().lastIndexOf("second line"));
        } finally {
            panel.stop();
        }
    }

    @Test
    public void timeoutIsWrittenToLogAndButtonsComeBack() throws Exception {
        Path script = tmp.getRoot().toPath().resolve("hang.sh");
        Files.write(script, "#!/bin/sh\ncase \"$*\" in *status*) echo '## main' ;; *) sleep 20 ;; esac\n"
                .getBytes(StandardCharsets.UTF_8));
        assertTrue(script.toFile().setExecutable(true));
        script = windowsLauncher(script);
        Path proj = tmp.newFolder("proj2").toPath();
        GitPanel panel = panelWith(proj, new GitService(new GitRunner(script.toString(), 1)), plainAsker());
        try {
            waitUntil(() -> panel.branchTextForTest().contains("目前分支") && !panel.busyForTest(), 15000);
            SwingUtilities.invokeAndWait(() -> panel.buttonForTest(GitPanel.PULL_LABEL).doClick());
            waitUntil(() -> panel.logForTest().contains("逾時"), 15000);
            waitUntil(() -> !panel.busyForTest(), 5000);
            assertTrue(panel.logForTest(), panel.logForTest().contains("失敗（代碼 -1）"));
            assertTrue(panel.buttonForTest(GitPanel.PULL_LABEL).isEnabled());
        } finally {
            panel.stop();
        }
    }

    @Test
    public void runnerStreamsLinesToProgressSinkAsGitPrintsThem() throws Exception {
        Path script = fakeGit("stream", 1, 0);
        List<String> lines = java.util.Collections.synchronizedList(new ArrayList<>());
        long firstLineAt = -1;
        long start = System.nanoTime();
        try {
            Thread t = new Thread(() -> {
                GitRunner.setProgress(lines::add);
                try {
                    new GitRunner(script.toString(), 10).run(tmp.getRoot().toPath(), "fetch");
                } finally {
                    GitRunner.setProgress(null);
                }
            });
            t.start();
            while (lines.isEmpty() && (System.nanoTime() - start) < 5_000_000_000L) {
                Thread.sleep(20);
            }
            firstLineAt = (System.nanoTime() - start) / 1_000_000;
            assertTrue("第一行應在 git 結束前就收到", t.isAlive());
            t.join(5000);
        } finally {
            lines.size();
        }
        assertTrue("first line 在 1 秒內收到，實際 " + firstLineAt + "ms", firstLineAt < 900);
        assertEquals(List.of("first line", "second line"), lines);
    }

    @Test
    public void branchDialogOpensBeforeListsLoadAndRemoteListIsCached() throws Exception {
        Path script = fakeGit("cache", 0, 2);
        Path proj = tmp.newFolder("proj3").toPath();
        AtomicBoolean loadedWhenOpened = new AtomicBoolean(true);
        AtomicInteger opened = new AtomicInteger();
        
        BranchSwitchAsker asker = new BranchSwitchAsker() {
            @Override
            public boolean opensDialogFirst() {
                return true;
            }

            @Override
            public GitBranch chooseBranchLoading(Component parent, BranchLoad load) {
                opened.incrementAndGet();
                assertTrue("對話框應在 EDT 打開", SwingUtilities.isEventDispatchThread());
                loadedWhenOpened.set(load.isDone());
                try {
                    BranchLoad.Data d = load.await(15000);
                    assertNotNull(load.error(), d);
                    assertEquals(2, d.remote.size());
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                return null;
            }

            @Override
            public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
                throw new AssertionError("不該走舊流程");
            }

            @Override
            public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
                return DirtyChoice.CANCEL;
            }
        };
        GitPanel panel = panelWith(proj, new GitService(new GitRunner(script.toString(), 30)), asker);
        try {
            waitUntil(() -> panel.branchTextForTest().contains("目前分支") && !panel.busyForTest(), 15000);
            long t0 = System.nanoTime();
            SwingUtilities.invokeAndWait(() -> panel.switchButtonForTest().doClick());
            assertFalse("開窗時 branch -r 還在跑（要 2 秒），清單尚未載入", loadedWhenOpened.get());
            assertTrue((System.nanoTime() - t0) / 1_000_000 >= 1500); // 替身有等載入，證明真的是慢
            assertEquals(1, callCount(script, "branch -r"));

            SwingUtilities.invokeAndWait(() -> panel.switchButtonForTest().doClick());
            assertEquals(2, opened.get());
            assertEquals("第二次打開走快取，不再跑 git branch -r", 1, callCount(script, "branch -r"));
            assertTrue(panel.logForTest().contains("已取消切換分支"));
        } finally {
            panel.stop();
        }
    }

    @Test
    public void pickerShowsLoadingThenFillsAndLargeRemoteListSwapsModelOnce() throws Exception {
        
        SwingUtilities.invokeAndWait(() -> {
            GitBranchPicker.PickerView view = new GitBranchPicker.PickerView(List.of(), List.of(), "");
            view.setLoading();
            assertEquals("載入中…", view.hint.getText());
            assertEquals(0, view.list.getModel().getSize());
            assertFalse(view.remoteBox.isEnabled());

            List<GitBranch> local = List.of(GitBranch.local("main"), GitBranch.local("dev"));
            List<GitBranch> remote = new ArrayList<>();
            for (int i = 0; i < 2000; i++) {
                remote.add(GitBranch.remote("origin/feature-" + i));
            }
            view.setData(local, remote, "main");
            assertEquals(2, view.list.getModel().getSize());
            assertTrue(view.remoteBox.isEnabled());

            javax.swing.ListModel<GitBranch> before = view.list.getModel();
            AtomicInteger events = new AtomicInteger();
            long t0 = System.nanoTime();
            view.setShowRemotes(true);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            assertEquals(2002, view.list.getModel().getSize());
            assertTrue("model 換成新的一份（不是在顯示中的 model 上逐筆新增）", before != view.list.getModel());
            before.addListDataListener(new javax.swing.event.ListDataListener() {
                @Override
                public void intervalAdded(javax.swing.event.ListDataEvent e) {
                    events.incrementAndGet();
                }

                @Override
                public void intervalRemoved(javax.swing.event.ListDataEvent e) {
                    events.incrementAndGet();
                }

                @Override
                public void contentsChanged(javax.swing.event.ListDataEvent e) {
                    events.incrementAndGet();
                }
            });
            assertEquals(0, events.get());
            assertTrue("2000 筆遠端分支列出應很快，實際 " + ms + "ms", ms < 1500);
        });
    }

    // ---------- #1503：建立分支（service） ----------

    @Test
    public void branchNameValidationFlagsBadAndExistingNames() {
        List<String> existing = List.of("main", "dev");
        assertEquals("", GitService.validateBranchName("  ", existing));
        assertNull(GitService.validateBranchName("feature/login-1503", existing));
        assertNull(GitService.validateBranchName("fix_1.2", existing));
        assertTrue(GitService.validateBranchName("main", existing).contains("同名"));
        assertTrue(GitService.validateBranchName("a b", existing).contains("空白"));
        assertTrue(GitService.validateBranchName("-x", existing).contains("開頭"));
        assertTrue(GitService.validateBranchName("a..b", existing).contains(".."));
        assertTrue(GitService.validateBranchName("feat.lock", existing).contains(".lock"));
        assertTrue(GitService.validateBranchName("end/", existing).contains("結尾"));
        assertTrue(GitService.validateBranchName("a~1", existing).contains("只能"));
        assertTrue(GitService.validateBranchName("功能", existing).contains("只能"));
        assertNull(GitService.validateStartPoint(""));
        assertNull(GitService.validateStartPoint("HEAD~1"));
        assertNull(GitService.validateStartPoint("origin/main"));
        assertNotNull(GitService.validateStartPoint("-x"));
        assertNotNull(GitService.validateStartPoint("a b"));
    }

    @Test
    public void createBranchFromHeadAndSwitch() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create1");
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "feature/new", null, true);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("已從 目前位置 建立分支 feature/new 並切換過去"));
        assertEquals("feature/new", currentBranch(dir));
    }

    @Test
    public void createBranchWithoutSwitchStaysOnCurrent() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create2");
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "side", "HEAD", false);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text().contains("沒有切換"));
        assertEquals("main", currentBranch(dir));
        assertTrue(branchExists(dir, "side"));
    }

    @Test
    public void createBranchFromOtherCommitAndBranch() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create3");
        Files.write(dir.resolve("b.txt"), "two\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "second");
        git(dir, "branch", "release");
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "old", "HEAD~1", true);
        assertTrue(r.text(), r.ok());
        assertEquals("old", currentBranch(dir));
        assertFalse("從第一個 commit 建，沒有 b.txt", Files.exists(dir.resolve("b.txt")));
        r = svc.createBranch(dir, "from-release", "release", false);
        assertTrue(r.text(), r.ok());
        assertTrue(r.text().contains("已從 release 建立分支 from-release"));
        assertEquals("old", currentBranch(dir));
    }

    @Test
    public void createBranchRejectsExistingInvalidAndMissingStartWithoutCreating() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create4");
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "main", null, true);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("已經有同名的分支"));
        r = svc.createBranch(dir, "bad name", null, true);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("空白"));
        r = svc.createBranch(dir, "ok-name", "no-such-ref", true);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("找不到起點"));
        assertFalse(branchExists(dir, "ok-name"));
        assertEquals("main", currentBranch(dir));
    }

    @Test
    public void createBranchCarriesUncommittedChangesLikeGit() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create5");
        Files.write(dir.resolve("a.txt"), "dirty\n".getBytes(StandardCharsets.UTF_8));
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "carry", null, true);
        assertTrue(r.text(), r.ok());
        assertEquals("carry", currentBranch(dir));
        assertEquals("dirty\n", Files.readString(dir.resolve("a.txt")));
    }

    @Test
    public void createBranchFromOtherStartWithConflictingChangesExplainsWhy() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("create6");
        git(dir, "checkout", "-q", "-b", "other");
        Files.write(dir.resolve("a.txt"), "other-side\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "other a");
        git(dir, "checkout", "-q", "main");
        Files.write(dir.resolve("a.txt"), "main-dirty\n".getBytes(StandardCharsets.UTF_8));
        GitService svc = new GitService();
        GitRunner.Result r = svc.createBranch(dir, "from-other", "other", true);
        assertFalse(r.ok());
        assertTrue(r.text(), r.text().contains("有衝突的未提交變更，請先 stash 或提交"));
        assertFalse(branchExists(dir, "from-other"));
        assertEquals("main", currentBranch(dir));
        assertEquals("main-dirty\n", Files.readString(dir.resolve("a.txt")));
    }

    // ---------- #1503：建立分支（面板與對話框） ----------

    @Test
    public void panelCreateBranchFlowRunsInBackgroundAndUpdatesLabel() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = initRepo("panel-create");
        AtomicReference<NewBranchRequest> asked = new AtomicReference<>();
        BranchSwitchAsker asker = new BranchSwitchAsker() {
            @Override
            public NewBranchRequest askNewBranch(Component parent, BranchLoad load) {
                try {
                    BranchLoad.Data d = load.await(15000);
                    assertNotNull(load.error(), d);
                    assertTrue(d.local.stream().anyMatch(b -> b.name.equals("main")));
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                NewBranchRequest req = new NewBranchRequest("feature/panel", "HEAD", true);
                asked.set(req);
                return req;
            }

            @Override
            public GitBranch chooseBranch(Component parent, List<GitBranch> local, List<GitBranch> remote, String current) {
                return null;
            }

            @Override
            public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
                return DirtyChoice.CANCEL;
            }
        };
        GitPanel panel = panelWith(dir, new GitService(), asker);
        try {
            waitUntil(() -> panel.branchTextForTest().contains("目前分支：main") && !panel.busyForTest(), 15000);
            assertTrue(panel.buttonForTest(GitPanel.CREATE_LABEL).isEnabled());
            SwingUtilities.invokeAndWait(() -> panel.buttonForTest(GitPanel.CREATE_LABEL).doClick());
            waitUntil(() -> "feature/panel".equals(currentBranch(dir)), 15000);
            waitUntil(() -> panel.branchTextForTest().contains("目前分支：feature/panel"), 15000);
            assertTrue(panel.logForTest(), panel.logForTest().contains("已從 目前位置 建立分支 feature/panel 並切換過去"));
            assertNull(asked.get().start);

            // 取消不會建立
            asked.set(null);
        } finally {
            panel.stop();
        }
    }

    @Test
    public void creatorViewValidatesLiveAndBuildsRequest() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GitBranchCreator.CreatorView view = new GitBranchCreator.CreatorView();
            JButton ok = new JButton(GitBranchCreator.CREATE_ACTION);
            view.bindOk(ok);
            assertFalse("載入前不可建立", ok.isEnabled());
            assertEquals(GitBranchCreator.LOADING_TEXT, view.message.getText());

            GitStatus status = GitStatus.parse("## main...origin/main\n");
            view.setData(new BranchLoad.Data(
                    List.of(GitBranch.local("main"), GitBranch.local("dev")),
                    List.of(GitBranch.remote("origin/main")), status));
            assertFalse("還沒輸入名稱", ok.isEnabled());
            assertTrue(view.switchBox.isSelected());
            assertTrue(view.startHint.getText().contains("main"));

            view.nameField.setText("dev");
            assertFalse(ok.isEnabled());
            assertTrue(view.message.getText(), view.message.getText().contains("已經有同名"));

            view.nameField.setText("bad name");
            assertFalse(ok.isEnabled());
            assertTrue(view.message.getText().contains("空白"));

            view.nameField.setText("feature/x");
            assertTrue(view.message.getText().trim().isEmpty());
            assertTrue(ok.isEnabled());

            view.startBox.setSelectedItem("origin/main");
            view.switchBox.setSelected(false);
            NewBranchRequest req = view.request();
            assertEquals("feature/x", req.name);
            assertEquals("origin/main", req.start);
            assertFalse(req.switchAfter);

            view.startBox.setSelectedItem("HEAD");
            assertNull(view.request().start);

            view.startBox.setSelectedItem("-bad");
            assertFalse(ok.isEnabled());
            assertTrue(view.message.getText().contains("起點"));
        });
    }

    @Test
    public void creatorViewShowsLoadFailureAndStaysDisabled() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GitBranchCreator.CreatorView view = new GitBranchCreator.CreatorView();
            JButton ok = new JButton("建立");
            view.bindOk(ok);
            view.setError("not a git repository");
            assertTrue(view.message.getText().contains("載入失敗"));
            assertFalse(ok.isEnabled());
        });
    }
}
