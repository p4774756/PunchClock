package com.example.plugin.gittools;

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
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 合併分支（#1916）：一般合併、快轉、衝突後放棄、工作區不乾淨被擋，以及白名單。 */
public class Issue1916MergeTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    @Before
    public void setUp() {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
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

    private Path init(String name) throws Exception {
        Path d = tmp.newFolder(name).toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "a.txt", "a1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "c1");
        return d;
    }

    /** main 與 feature 各自改不同檔案：合併不會衝突。 */
    private Path diverged(String name) throws Exception {
        Path d = init(name);
        git(d, "checkout", "-q", "-b", "feature");
        GitHistoryTest.write(d, "f.txt", "f1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "f1");
        git(d, "checkout", "-q", "main");
        GitHistoryTest.write(d, "m.txt", "m1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "m1");
        return d;
    }

    /** main 落後 feature：可以快轉。 */
    private Path fastForwardable(String name) throws Exception {
        Path d = init(name);
        git(d, "checkout", "-q", "-b", "feature");
        GitHistoryTest.write(d, "f.txt", "f1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "f1");
        git(d, "checkout", "-q", "main");
        return d;
    }

    /** main 與 feature 改同一行：衝突。 */
    private Path conflicting(String name) throws Exception {
        Path d = init(name);
        git(d, "checkout", "-q", "-b", "feature");
        GitHistoryTest.write(d, "a.txt", "feature\n");
        git(d, "commit", "-q", "-a", "-m", "f1");
        git(d, "checkout", "-q", "main");
        GitHistoryTest.write(d, "a.txt", "main\n");
        git(d, "commit", "-q", "-a", "-m", "m1");
        return d;
    }

    private static int parents(Path d) throws Exception {
        return out(d, "rev-list", "--parents", "-n", "1", "HEAD").split(" ").length - 1;
    }

    @Test
    public void normalMergeCreatesMergeCommit() throws Exception {
        Path d = diverged("normal");
        assertEquals(1, svc.incomingCount(d, "feature"));
        GitService.MergeResult r = svc.merge(d, "feature", false);
        assertEquals(r.message, GitService.MergeResult.Kind.MERGED, r.kind);
        assertEquals(2, parents(d));
        assertTrue(Files.exists(d.resolve("f.txt")));
        assertFalse(svc.mergeState(d).inProgress);
    }

    @Test
    public void fastForwardWhenAllowedOtherwiseMergeCommit() throws Exception {
        Path d = fastForwardable("ff");
        String feature = out(d, "rev-parse", "feature");
        GitService.MergeResult r = svc.merge(d, "feature", true);
        assertEquals(r.message, GitService.MergeResult.Kind.FAST_FORWARD, r.kind);
        assertEquals(feature, out(d, "rev-parse", "HEAD"));
        assertEquals(1, parents(d));

        Path d2 = fastForwardable("noff");
        GitService.MergeResult r2 = svc.merge(d2, "feature", false);
        assertEquals(r2.message, GitService.MergeResult.Kind.MERGED, r2.kind);
        assertEquals(2, parents(d2));
    }

    @Test
    public void conflictStopsAndAbortRestores() throws Exception {
        Path d = conflicting("conflict");
        String before = out(d, "rev-parse", "HEAD");
        GitService.MergeResult r = svc.merge(d, "feature", false);
        assertEquals(r.message, GitService.MergeResult.Kind.CONFLICT, r.kind);
        assertEquals(List.of("a.txt"), r.conflicts);
        GitService.MergeState ms = svc.mergeState(d);
        assertTrue(ms.inProgress);
        assertEquals("feature", ms.from);
        assertEquals(List.of("a.txt"), ms.conflicts);
        assertTrue(GitPanel.branchSummary(svc.parsedStatus(d), null, ms).contains("合併中（合併 feature）"));
        assertTrue(GitPanel.branchSummary(svc.parsedStatus(d), null, ms).contains("1 個衝突未解決"));

        // 衝突沒解決不能完成合併提交
        try {
            svc.commitMerge(d, "x");
            fail("衝突未解決時不應提交");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("衝突"));
        }

        // 合併中不能再開始另一個合併
        assertEquals(GitService.MergeResult.Kind.BLOCKED, svc.merge(d, "feature", false).kind);

        GitRunner.Result ab = svc.abortMerge(d);
        assertTrue(ab.text(), ab.ok());
        assertFalse(svc.mergeState(d).inProgress);
        assertEquals(before, out(d, "rev-parse", "HEAD"));
        assertTrue(svc.parsedStatus(d).clean());
        assertEquals("main\n", new String(Files.readAllBytes(d.resolve("a.txt")), StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    @Test
    public void resolvedConflictCanBeCommittedToFinishMerge() throws Exception {
        Path d = conflicting("resolve");
        assertEquals(GitService.MergeResult.Kind.CONFLICT, svc.merge(d, "feature", false).kind);
        GitHistoryTest.write(d, "a.txt", "resolved\n");
        GitService.MergeState ms = svc.mergeState(d);
        assertTrue(ms.inProgress);
        assertTrue(ms.conflicts.isEmpty());
        // 訊息留空：用 git 準備的合併訊息
        GitRunner.Result c = svc.commitMerge(d, "");
        assertTrue(c.text(), c.ok());
        assertFalse(svc.mergeState(d).inProgress);
        assertEquals(2, parents(d));
        assertTrue(out(d, "log", "-1", "--format=%s").startsWith("Merge branch 'feature'"));
    }

    @Test
    public void dirtyTreeIsBlocked() throws Exception {
        Path d = diverged("dirty");
        String before = out(d, "rev-parse", "HEAD");
        GitHistoryTest.write(d, "a.txt", "changed\n");
        GitService.MergeResult r = svc.merge(d, "feature", false);
        assertEquals(r.message, GitService.MergeResult.Kind.BLOCKED, r.kind);
        assertTrue(r.message, r.message.contains("未提交的變更"));
        assertEquals(before, out(d, "rev-parse", "HEAD"));
        assertFalse(svc.mergeState(d).inProgress);

        // 未追蹤檔也擋
        git(d, "checkout", "-q", "--", "a.txt");
        Files.write(d.resolve("u.txt"), "u\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(GitService.MergeResult.Kind.BLOCKED, svc.merge(d, "feature", false).kind);
        assertEquals(before, out(d, "rev-parse", "HEAD"));
    }

    @Test
    public void upToDateAndSelfMerge() throws Exception {
        Path d = fastForwardable("utd");
        git(d, "checkout", "-q", "feature");
        GitService.MergeResult r = svc.merge(d, "main", true);
        assertEquals(r.message, GitService.MergeResult.Kind.UP_TO_DATE, r.kind);
        assertEquals(0, svc.incomingCount(d, "main"));
        assertEquals(GitService.MergeResult.Kind.BLOCKED, svc.merge(d, "feature", false).kind);
    }

    private static void rejected(String... args) {
        try {
            GitRunner.check(Arrays.asList(args));
            fail("應該拒絕：" + String.join(" ", args));
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void whitelistOnlyAllowsNeededMergeFlags() {
        GitRunner.check(Arrays.asList("merge", "--no-ff", "--no-edit", "feature"));
        GitRunner.check(Arrays.asList("merge", "--no-edit", "origin/feature"));
        GitRunner.check(Arrays.asList("merge", "--abort"));
        GitRunner.check(Arrays.asList("rev-list", "--count", "HEAD..feature"));
        rejected("merge", "feature");
        rejected("merge", "-s", "ours", "--no-edit", "feature");
        rejected("merge", "--no-edit", "-X", "theirs", "feature");
        rejected("merge", "--strategy=ours", "--no-edit", "feature");
        rejected("merge", "-X", "ours", "--no-edit", "feature");
        rejected("merge", "--squash", "--no-edit", "feature");
        rejected("merge", "--continue");
        rejected("merge", "--abort", "feature");
        rejected("merge", "--no-edit", "--ff-only", "feature");
        rejected("merge", "--no-edit", "-feature");
        rejected("merge", "--no-ff", "--no-edit", "a", "b");
        rejected("rev-list", "--count", "HEAD..--all");
        rejected("rev-list", "--count", "main..feature");
    }
}
