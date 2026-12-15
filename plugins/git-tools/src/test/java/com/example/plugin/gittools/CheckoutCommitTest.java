package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 「切到這個 commit」與「回到分支」。 */
public class CheckoutCommitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    @Before
    public void setUp() {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
    }

    /** main：c1 → c2 → c3；feature 從 c2 分出 f1。回到 main。 */
    private Path repo(String name) throws Exception {
        Path d = tmp.newFolder(name).toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        for (String v : new String[] {"c1", "c2", "c3"}) {
            GitHistoryTest.write(d, "a.txt", v + "\n");
            git(d, "add", ".");
            git(d, "commit", "-q", "-m", "commit " + v);
        }
        git(d, "checkout", "-q", "-b", "feature", "HEAD~1");
        GitHistoryTest.write(d, "f.txt", "f1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "feature f1");
        git(d, "checkout", "-q", "main");
        return d;
    }

    private static String out(Path d, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(d.toFile()).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s.replace("\r\n", "\n").trim();
    }

    private static String rev(Path d, String r) throws Exception {
        return out(d, "rev-parse", r);
    }

    @Test
    public void checkoutCommitDetachesAndKeepsBranches() throws Exception {
        Path d = repo("co");
        String c1 = rev(d, "main~2");
        String mainBefore = rev(d, "main");
        GitService.CheckoutResult r = svc.checkoutCommit(d, c1, c1.substring(0, 7));
        assertTrue(r.message, r.ok);
        assertEquals(c1, rev(d, "HEAD"));
        assertEquals(mainBefore, rev(d, "main"));
        assertEquals("c1", new String(Files.readAllBytes(d.resolve("a.txt")), StandardCharsets.UTF_8).replace("\r\n", "\n").trim());
        GitService.HeadInfo h = svc.headInfo(d);
        assertTrue(h.detached);
        assertNull(h.branch);
        assertEquals("commit c1", h.subject);
        assertEquals(c1.substring(0, 7), h.shortHash.substring(0, 7));
        assertTrue(svc.parsedStatus(d).detached);
    }

    @Test
    public void dirtyTrackedTreeIsBlockedButUntrackedIsFine() throws Exception {
        Path d = repo("dirty");
        String c1 = rev(d, "main~2");
        String head = rev(d, "HEAD");
        Files.write(d.resolve("new.txt"), "n\n".getBytes(StandardCharsets.UTF_8));
        GitHistoryTest.write(d, "a.txt", "changed\n");
        GitService.CheckoutResult r = svc.checkoutCommit(d, c1, null);
        assertFalse(r.ok);
        assertTrue(r.blocked);
        assertTrue(r.message, r.message.contains("未提交的變更"));
        assertTrue(r.message, r.message.contains("請先提交"));
        assertTrue(r.message, r.message.contains("暫存"));
        assertEquals(head, rev(d, "HEAD"));

        // 只有未追蹤檔：可以切
        git(d, "checkout", "-q", "--", "a.txt");
        GitService.CheckoutResult r2 = svc.checkoutCommit(d, c1, null);
        assertTrue(r2.message, r2.ok);
        assertEquals(c1, rev(d, "HEAD"));
        assertTrue(Files.exists(d.resolve("new.txt")));

        // 回到分支時也擋未提交變更
        GitHistoryTest.write(d, "a.txt", "c1 modified\n");
        GitService.CheckoutResult back = svc.returnToBranch(d, "main");
        assertTrue(back.blocked);
        assertEquals(c1, rev(d, "HEAD"));
    }

    @Test
    public void untrackedFileThatWouldBeOverwrittenIsRefusedByGit() throws Exception {
        Path d = repo("untr");
        String f1 = rev(d, "feature");
        Files.write(d.resolve("f.txt"), "mine\n".getBytes(StandardCharsets.UTF_8));
        GitService.CheckoutResult r = svc.checkoutCommit(d, f1, null);
        assertFalse(r.ok);
        assertFalse(r.blocked);
        assertTrue(r.message, r.message.contains("會被覆蓋"));
        assertEquals("main", out(d, "rev-parse", "--abbrev-ref", "HEAD"));
        assertEquals("mine\n", new String(Files.readAllBytes(d.resolve("f.txt")), StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    @Test
    public void headInfoDetectsBranchAndDetached() throws Exception {
        Path d = repo("head");
        GitService.HeadInfo h = svc.headInfo(d);
        assertFalse(h.detached);
        assertEquals("main", h.branch);
        assertEquals("commit c3", h.subject);
        git(d, "checkout", "-q", "--detach", "main~1");
        h = svc.headInfo(d);
        assertTrue(h.detached);
        assertNull(h.branch);
        assertEquals("commit c2", h.subject);
        GitStatus st = svc.parsedStatus(d);
        String text = GitPanel.branchSummary(st, h);
        assertTrue(text, text.startsWith("目前在 commit " + h.shortHash + "（不在分支上）"));
        assertTrue(text, text.contains("commit c2"));
        assertFalse(text, text.contains("目前分支"));
    }

    @Test
    public void returnToRememberedBranchOrPrevious() throws Exception {
        Path d = repo("back");
        String c1 = rev(d, "main~2");
        assertTrue(svc.checkoutCommit(d, c1, null).ok);
        GitService.CheckoutResult r = svc.returnToBranch(d, "main");
        assertTrue(r.message, r.ok);
        assertEquals("main", out(d, "rev-parse", "--abbrev-ref", "HEAD"));
        assertEquals("已回到分支 main", r.message);

        // 不知道原本分支：git checkout - 回到上一個位置
        git(d, "checkout", "-q", "feature");
        assertTrue(svc.checkoutCommit(d, c1, null).ok);
        GitService.CheckoutResult r2 = svc.returnToBranch(d, null);
        assertTrue(r2.message, r2.ok);
        assertEquals("feature", out(d, "rev-parse", "--abbrev-ref", "HEAD"));

        // 記住的分支已被刪除：退回 git checkout -
        git(d, "checkout", "-q", "main");
        assertTrue(svc.checkoutCommit(d, c1, null).ok);
        GitService.CheckoutResult r3 = svc.returnToBranch(d, "deleted-branch");
        assertTrue(r3.message, r3.ok);
        assertEquals("main", out(d, "rev-parse", "--abbrev-ref", "HEAD"));
    }

    @Test
    public void runnerAllowsOnlyExactDetachForms() {
        GitRunner.check(Arrays.asList("checkout", "--detach", "abc1234"));
        GitRunner.check(Arrays.asList("checkout", "-"));
        for (List<String> bad : Arrays.asList(
                Arrays.asList("checkout", "--detach", "main"),
                Arrays.asList("checkout", "--detach"),
                Arrays.asList("switch", "--detach", "abc1234"),
                Arrays.asList("checkout", "--detach", "abc1234", "--force"),
                Arrays.asList("checkout", "--detach", "--", "a.txt"),
                Arrays.asList("switch", "-"))) {
            try {
                GitRunner.check(bad);
                throw new AssertionError("應該拒絕：" + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    // ---- 畫面 ----

    private GitPanel panel(Path dir, GitToolsPrefs prefs) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        AtomicReference<GitPanel> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            GitPanel p = new GitPanel(projects, new GitService(), new GitBranchPicker.SwingAsker(), prefs);
            p.selectProjectForTest(dir);
            ref.set(p);
        });
        GitPanel p = ref.get();
        GitHistoryTest.waitUntil(() -> p.branchTextForTest().startsWith("目前") && !p.busyForTest());
        return p;
    }

    @Test
    public void panelCheckoutConfirmCancelDirtyAndBack() throws Exception {
        Path d = repo("ui");
        GitToolsPrefs prefs = GitToolsPrefs.memory();
        GitPanel p = panel(d, prefs);
        try {
            GitHistoryPanel h = p.historyForTest();
            SwingUtilities.invokeAndWait(() -> p.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 4 && !h.loadingForTest());
            assertFalse(p.backToBranchButtonForTest().isVisible());

            // 取消確認：不動
            String head = rev(d, "HEAD");
            p.setCheckoutAskerForTest(new GitPanel.CheckoutAsker() {
                @Override
                public boolean confirmCheckout(java.awt.Component parent, String message) {
                    return false;
                }

                @Override
                public void showProblem(java.awt.Component parent, String title, String message) {
                }
            });
            int c1row = findRow(h, "commit c1");
            SwingUtilities.invokeAndWait(() -> {
                h.selectRowForTest(c1row);
                h.checkoutButtonForTest().doClick();
            });
            GitHistoryTest.waitUntil(() -> p.logForTest().contains("已取消切到 commit"));
            assertEquals(head, rev(d, "HEAD"));

            // 確認：切過去，記住 main
            AtomicReference<String> confirmMsg = new AtomicReference<>();
            p.setCheckoutAskerForTest(new GitPanel.CheckoutAsker() {
                @Override
                public boolean confirmCheckout(java.awt.Component parent, String message) {
                    confirmMsg.set(message);
                    return true;
                }

                @Override
                public void showProblem(java.awt.Component parent, String title, String message) {
                }
            });
            SwingUtilities.invokeAndWait(() -> h.checkoutButtonForTest().doClick());
            GitHistoryTest.waitUntil(() -> p.branchTextForTest().contains("（不在分支上）") && !p.busyForTest());
            assertTrue(confirmMsg.get(), confirmMsg.get().contains("commit c1"));
            assertEquals(rev(d, "main~2"), rev(d, "HEAD"));
            assertTrue(p.branchTextForTest(), p.branchTextForTest().contains("commit c1"));
            assertTrue(p.backToBranchButtonForTest().isVisible());
            assertEquals("回到分支（main）", p.backToBranchButtonForTest().getText());
            assertEquals("main", prefs.get(GitPanel.detachReturnKey(d), ""));
            // 歷史重新整理後，HEAD 標籤在 c1
            GitHistoryTest.waitUntil(() -> !h.loadingForTest() && rev(d, "main~2").equals(h.headHash()));

            // 回到分支
            SwingUtilities.invokeAndWait(() -> p.backToBranchButtonForTest().doClick());
            GitHistoryTest.waitUntil(() -> p.branchTextForTest().startsWith("目前分支：main") && !p.busyForTest());
            assertEquals("main", out(d, "rev-parse", "--abbrev-ref", "HEAD"));
            assertFalse(p.backToBranchButtonForTest().isVisible());
            assertEquals("", prefs.get(GitPanel.detachReturnKey(d), ""));
        } finally {
            p.stop();
        }
    }

    @Test
    public void panelBlocksDirtyTreeWithMessage() throws Exception {
        Path d = repo("uidirty");
        GitPanel p = panel(d, GitToolsPrefs.memory());
        try {
            GitHistoryTest.write(d, "a.txt", "dirty\n");
            GitHistoryPanel h = p.historyForTest();
            SwingUtilities.invokeAndWait(() -> p.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 4 && !h.loadingForTest());
            AtomicReference<String> problem = new AtomicReference<>();
            AtomicReference<Boolean> asked = new AtomicReference<>(false);
            p.setCheckoutAskerForTest(new GitPanel.CheckoutAsker() {
                @Override
                public boolean confirmCheckout(java.awt.Component parent, String message) {
                    asked.set(true);
                    return true;
                }

                @Override
                public void showProblem(java.awt.Component parent, String title, String message) {
                    problem.set(message);
                }
            });
            String head = rev(d, "HEAD");
            int row = findRow(h, "commit c1");
            SwingUtilities.invokeAndWait(() -> {
                h.selectRowForTest(row);
                h.checkoutButtonForTest().doClick();
            });
            GitHistoryTest.waitUntil(() -> problem.get() != null);
            assertTrue(problem.get(), problem.get().contains("未提交的變更"));
            assertFalse(asked.get());
            assertEquals(head, rev(d, "HEAD"));
        } finally {
            p.stop();
        }
    }

    private static int findRow(GitHistoryPanel h, String subject) throws Exception {
        AtomicReference<Integer> idx = new AtomicReference<>(-1);
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < h.rowCountForTest(); i++) {
                if (subject.equals(h.rowForTest(i).commit.subject)) {
                    idx.set(i);
                }
            }
        });
        assertTrue("找不到 " + subject, idx.get() >= 0);
        return idx.get();
    }
}
