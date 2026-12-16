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
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1922：「捨棄所選變更」：已追蹤還原、已暫存新增與未追蹤移到垃圾桶、不支援垃圾桶時保留、白名單。 */
public class Issue1922DiscardTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();
    private final Path trashDir;

    public Issue1922DiscardTest() throws Exception {
        trashDir = Files.createTempDirectory("trash1922");
    }

    /** 假垃圾桶：搬到暫存資料夾。 */
    private final class FakeTrash implements GitDiscard.Trash {
        final boolean supported;
        final List<String> moved = new ArrayList<>();

        FakeTrash(boolean supported) {
            this.supported = supported;
        }

        @Override
        public boolean supported() {
            return supported;
        }

        @Override
        public boolean moveToTrash(Path file) {
            try {
                Files.move(file, trashDir.resolve(file.getFileName() + "-" + moved.size()));
                moved.add(file.getFileName().toString());
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    private static String out(Path d, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(d.toFile()).redirectErrorStream(true).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s.replace("\r\n", "\n").trim();
    }

    private static String read(Path p) throws Exception {
        // Windows 上 autocrlf 可能把換行變成 CRLF，統一成 LF 再比（同 Issue1903Test）
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private Path repo() throws Exception {
        Path d = tmp.newFolder().toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "mod.txt", "m1\n");
        GitHistoryTest.write(d, "del.txt", "d1\n");
        GitHistoryTest.write(d, "staged.txt", "s1\n");
        GitHistoryTest.write(d, "old name.txt", "r1\n");
        GitHistoryTest.write(d, "keep.txt", "k1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        return d;
    }

    private List<GitStatus.Change> all(Path d) throws Exception {
        return svc.parsedStatus(d).changes;
    }

    @Test
    public void trackedModifiedDeletedAndRenamedAreRestoredToHead() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = repo();
        GitHistoryTest.write(d, "mod.txt", "changed\n");
        Files.delete(d.resolve("del.txt"));
        GitHistoryTest.write(d, "staged.txt", "s2\n");
        git(d, "add", "staged.txt");
        GitHistoryTest.write(d, "staged.txt", "s3\n");
        git(d, "mv", "old name.txt", "新 名.txt");
        GitHistoryTest.write(d, "keep.txt", "k2\n");
        List<GitStatus.Change> sel = new ArrayList<>();
        for (GitStatus.Change c : all(d)) {
            if (!c.newPath().equals("keep.txt")) {
                sel.add(c);
            }
        }
        assertEquals(4, sel.size());
        GitDiscard.Outcome o = GitDiscard.discard(svc, d, sel, new FakeTrash(true));
        assertFalse(o.log.toString(), o.failed);
        assertEquals(4, o.restored);
        assertEquals("m1\n", read(d.resolve("mod.txt")));
        assertEquals("d1\n", read(d.resolve("del.txt")));
        assertEquals("s1\n", read(d.resolve("staged.txt")));
        assertTrue(Files.exists(d.resolve("old name.txt")));
        assertFalse(Files.exists(d.resolve("新 名.txt")));
        assertEquals("沒勾的檔案不受影響", "k2\n", read(d.resolve("keep.txt")));
        assertEquals("M keep.txt", out(d, "status", "--porcelain"));
        assertTrue(o.log.toString(), o.log.get(0).startsWith("$ git restore --source=HEAD --staged --worktree -- "));
    }

    @Test
    public void stagedNewAndUntrackedGoToTrash() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = repo();
        GitHistoryTest.write(d, "added 新.txt", "a\n");
        git(d, "add", "added 新.txt");
        GitHistoryTest.write(d, "untracked.txt", "u\n");
        GitHistoryTest.write(d, "mod.txt", "m2\n");
        FakeTrash trash = new FakeTrash(true);
        GitDiscard.Outcome o = GitDiscard.discard(svc, d, all(d), trash);
        assertFalse(o.log.toString(), o.failed);
        assertEquals(2, o.trashed);
        assertEquals(1, o.restored);
        assertFalse(Files.exists(d.resolve("added 新.txt")));
        assertFalse(Files.exists(d.resolve("untracked.txt")));
        assertEquals(2, trash.moved.size());
        assertEquals("m1\n", read(d.resolve("mod.txt")));
        assertEquals("", out(d, "status", "--porcelain"));
    }

    @Test
    public void unsupportedTrashKeepsNewFiles() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = repo();
        GitHistoryTest.write(d, "added.txt", "a\n");
        git(d, "add", "added.txt");
        GitHistoryTest.write(d, "untracked.txt", "u\n");
        GitDiscard.Outcome o = GitDiscard.discard(svc, d, all(d), new FakeTrash(false));
        assertEquals(2, o.skipped);
        assertEquals(0, o.trashed);
        assertTrue(Files.exists(d.resolve("added.txt")));
        assertTrue(Files.exists(d.resolve("untracked.txt")));
        assertTrue(o.log.toString(), o.log.toString().contains("不支援移到垃圾桶"));
        // 已暫存的新增取消暫存後變成未追蹤，但檔案還在
        assertEquals("?? added.txt\n?? untracked.txt", out(d, "status", "--porcelain"));
    }

    @Test
    public void whitelistAllowsOnlyExactRestoreForms() {
        GitRunner.check(Arrays.asList("restore", "--source=HEAD", "--staged", "--worktree", "--", "a.txt", "-weird name.txt"));
        GitRunner.check(Arrays.asList("restore", "--staged", "--", "新 檔.txt"));
        String[][] bad = {
                {"restore", "--", "a.txt"},
                {"restore", "a.txt"},
                {"restore", "--source=HEAD", "--staged", "--worktree", "a.txt"},
                {"restore", "--source=HEAD~1", "--staged", "--worktree", "--", "a.txt"},
                {"restore", "--staged", "--worktree", "--", "a.txt"},
                {"restore", "--worktree", "--", "a.txt"},
                {"restore", "--staged", "--", },
                {"restore", "--source=HEAD", "--staged", "--worktree", "--patch", "--", "a.txt"},
                {"restore", "--staged", "--ours", "--", "a.txt"},
                {"checkout", "HEAD", "--", "a.txt"},
                {"checkout", "--", "a.txt"},
                {"switch", "--discard-changes", "main"},
        };
        for (String[] b : bad) {
            try {
                GitRunner.check(Arrays.asList(b));
                fail("應該拒絕：" + Arrays.toString(b));
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
    }

    private GitPanel panel(Path dir) {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        return new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
    }

    @Test
    public void buttonDisabledUntilCheckedAndCancelDoesNothing() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = repo();
        GitHistoryTest.write(d, "mod.txt", "m2\n");
        GitHistoryTest.write(d, "untracked.txt", "u\n");
        GitPanel panel = panel(d);
        AtomicInteger asked = new AtomicInteger();
        AtomicBoolean answer = new AtomicBoolean(false);
        FakeTrash trash = new FakeTrash(true);
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() == 2);
            SwingUtilities.invokeAndWait(() -> {
                panel.setTrashForTest(trash);
                panel.setDiscardAskerForTest((parent, sel) -> {
                    asked.incrementAndGet();
                    assertEquals(1, sel.size());
                    return answer.get();
                });
                panel.changesForTest().setAllChecked(false);
            });
            GitHistoryTest.waitUntil(() -> !panel.discardButtonForTest().isEnabled());
            SwingUtilities.invokeAndWait(() -> panel.changesForTest().setAllChecked(true));
            GitHistoryTest.waitUntil(() -> panel.discardButtonForTest().isEnabled());
            // 只勾 untracked
            SwingUtilities.invokeAndWait(() -> {
                panel.changesForTest().setAllChecked(false);
                for (int i = 0; i < panel.changesForTest().getModel().getSize(); i++) {
                    if (panel.changesForTest().getModel().getElementAt(i).untracked()) {
                        panel.changesForTest().toggle(i);
                    }
                }
                panel.discardButtonForTest().doClick();
            });
            assertEquals(1, asked.get());
            Thread.sleep(300);
            assertTrue("取消時不動檔案", Files.exists(d.resolve("untracked.txt")));

            answer.set(true);
            SwingUtilities.invokeAndWait(() -> panel.discardButtonForTest().doClick());
            GitHistoryTest.waitUntil(() -> !Files.exists(d.resolve("untracked.txt")));
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("捨棄所選變更完成"));
            assertEquals("m2\n", read(d.resolve("mod.txt")));
            assertEquals(1, trash.moved.size());
            assertTrue(panel.logForTest(), panel.logForTest().contains("已移到垃圾桶：untracked.txt"));
        } finally {
            panel.stop();
        }
    }
}
