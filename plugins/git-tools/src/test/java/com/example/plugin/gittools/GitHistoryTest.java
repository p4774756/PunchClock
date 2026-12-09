package com.example.plugin.gittools;

import org.junit.Assume;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1545 歷史分頁：log 解析、線圖配置、分頁、commit 詳細、匯出 commit 留空＝HEAD 與預設檔名。 */
public class GitHistoryTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static GitCommit c(String hash, String... parents) {
        return new GitCommit(hash, Arrays.asList(parents), new java.util.ArrayList<>(), "T", 0, hash);
    }

    @Test
    public void parseLogAndRefs() {
        String out = "aaaaaaa1111111111111111111111111111111aa\u001fbbbbbbb2222222222222222222222222222222bb ccccccc3333333333333333333333333333333cc"
                + "\u001fHEAD -> refs/heads/main, tag: refs/tags/v1.0, refs/remotes/origin/main, refs/remotes/origin/HEAD, refs/heads/feature/x"
                + "\u001f王小明\u001f1700000000\u001fMerge branch 'x'\u001e\n"
                + "bbbbbbb2222222222222222222222222222222bb\u001f\u001f\u001fT\u001f1690000000\u001ffirst\u001e\n";
        List<GitCommit> list = GitCommit.parseLog(out);
        assertEquals(2, list.size());
        GitCommit m = list.get(0);
        assertTrue(m.isMerge());
        assertEquals("aaaaaaa", m.shortHash());
        assertEquals("王小明", m.author);
        assertEquals(1700000000L, m.time);
        assertEquals("[HEAD:HEAD, BRANCH:main, TAG:v1.0, REMOTE:origin/main, BRANCH:feature/x]", m.refs.toString());
        assertTrue(list.get(1).parents.isEmpty());
        assertTrue(list.get(1).refs.isEmpty());
        assertEquals("[HEAD:HEAD]", GitCommit.parseRefs("HEAD").toString());
    }

    @Test
    public void relativeTimeIsChinese() {
        assertEquals("剛剛", GitCommit.relativeTime(100, 130));
        assertEquals("5 分鐘前", GitCommit.relativeTime(0, 300));
        assertEquals("3 小時前", GitCommit.relativeTime(0, 3 * 3600));
        assertEquals("2 天前", GitCommit.relativeTime(0, 2 * 86400));
        assertEquals("1 年前", GitCommit.relativeTime(0, 400L * 86400));
    }

    @Test
    public void linearHistoryStaysInOneLane() {
        GitGraph g = new GitGraph();
        List<GitGraph.Row> rows = g.addAll(Arrays.asList(c("c3", "c2"), c("c2", "c1"), c("c1")));
        for (GitGraph.Row r : rows) {
            assertEquals(0, r.col);
            assertEquals(1, r.width);
        }
        assertEquals(1, rows.get(0).edgesDownFromNode());
        assertEquals(0, rows.get(0).edgesIntoNode());
        assertEquals(0, rows.get(2).edgesDownFromNode());
    }

    @Test
    public void mergeNodeConnectsTwoLines() {
        // M 合併 A2（主線）與 B1（分支），兩者都從 A1 分出去
        GitGraph g = new GitGraph();
        List<GitGraph.Row> rows = g.addAll(Arrays.asList(
                c("M", "A2", "B1"), c("B1", "A1"), c("A2", "A1"), c("A1", "A0"), c("A0")));
        GitGraph.Row m = rows.get(0);
        assertEquals(2, m.edgesDownFromNode());
        assertEquals(0, m.col);
        GitGraph.Row b1 = rows.get(1);
        assertEquals(1, b1.col);
        assertTrue("主線要穿過 B1 那列", b1.segments.stream()
                .anyMatch(s -> s.fromCol == 0 && s.toCol == 0 && s.fromY == GitGraph.Y.TOP && s.toY == GitGraph.Y.BOTTOM));
        GitGraph.Row a2 = rows.get(2);
        assertEquals(0, a2.col);
        assertTrue("分支線要在 A2 下方收回主線：" + a2.segments, a2.segments.stream()
                .anyMatch(s -> s.fromCol == 1 && s.fromY == GitGraph.Y.TOP && s.toCol == 0 && s.toY == GitGraph.Y.BOTTOM));
        GitGraph.Row a1 = rows.get(3);
        assertEquals(1, a1.edgesIntoNode());
        assertEquals(0, a1.col);
        assertEquals(1, a1.width);
        assertEquals(1, rows.get(4).width);
        assertTrue(m.color != b1.color);
    }

    @Test
    public void graphContinuesAcrossPages() {
        GitGraph g = new GitGraph();
        g.addAll(Arrays.asList(c("M", "A2", "B1"), c("B1", "A1")));
        List<GitGraph.Row> page2 = g.addAll(Arrays.asList(c("A2", "A1"), c("A1")));
        assertEquals(0, page2.get(0).col);
        assertEquals(2, page2.get(0).width);
        assertEquals(0, page2.get(1).col);
        assertEquals(1, page2.get(1).width);
    }

    @Test
    public void patchFileNameAndEmptyMeansHead() {
        assertEquals("1a2b3c4-fix-login.patch", GitService.patchFileName("1a2b3c4", "Fix login"));
        assertEquals("1a2b3c4-fix-login-page.patch", GitService.patchFileName("1a2b3c4", "  fix: login/page!! "));
        assertEquals("1a2b3c4-修正登入.patch", GitService.patchFileName("1a2b3c4", "修正登入"));
        assertEquals("1a2b3c4.patch", GitService.patchFileName("1a2b3c4", "!!!"));
        String longName = GitService.patchFileName("1a2b3c4", "a very long commit message that keeps going and going");
        assertTrue(longName, longName.length() <= "1a2b3c4-".length() + 24 + ".patch".length());
        assertEquals("HEAD", GitService.normalizeRev(""));
        assertEquals("HEAD", GitService.normalizeRev("   "));
        assertEquals("main", GitService.normalizeRev(" main "));
    }

    @Test
    public void nameStatusLabels() {
        List<String[]> f = GitService.parseNameStatus("A\tnew.txt\nM\ta.txt\nD\told.txt\nR100\tx.txt\ty.txt\n");
        assertEquals(4, f.size());
        assertEquals("新增", f.get(0)[0]);
        assertEquals("修改", f.get(1)[0]);
        assertEquals("刪除", f.get(2)[0]);
        assertEquals("改名", f.get(3)[0]);
        assertEquals("x.txt → y.txt", f.get(3)[1]);
    }

    @Test
    public void realRepoMergeLogDetailAndExportHead() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = mergedRepo(tmp.newFolder("hist").toPath());
        GitService svc = new GitService();
        List<GitCommit> all = svc.log(dir, true, 0, 200);
        assertEquals(4, all.size());
        GitCommit merge = all.get(0);
        assertTrue(merge.isMerge());
        assertTrue(merge.refs.toString(), merge.refs.toString().contains("HEAD:HEAD"));
        assertTrue(merge.refs.toString(), merge.refs.toString().contains("BRANCH:main"));
        assertTrue(merge.refs.toString(), merge.refs.toString().contains("TAG:v1"));
        List<GitGraph.Row> rows = new GitGraph().addAll(all);
        assertEquals(2, rows.get(0).edgesDownFromNode());
        assertEquals(0, rows.get(3).col);
        assertEquals(1, rows.get(3).width);

        GitService.CommitDetail det = svc.commitDetail(dir, merge.hash);
        assertTrue(det.message, det.message.contains("合併 feature"));
        assertEquals(1, det.files.size());
        assertEquals("新增", det.files.get(0)[0]);
        assertEquals("feat.txt", det.files.get(0)[1]);

        // 只看目前分支：feature 分支沒合併前的 commit 也在 main 歷史裡（合併後），切到 other 分支就只剩兩筆
        git(dir, "checkout", "-q", "-b", "other", "HEAD~1");
        List<GitCommit> current = svc.log(dir, false, 0, 200);
        assertTrue(current.size() < svc.log(dir, true, 0, 200).size());
        git(dir, "checkout", "-q", "main");

        // 匯出 commit 留空＝HEAD，不再丟「寫法不正確」
        String patch = svc.formatPatch(dir, "");
        assertTrue(patch.startsWith("From " + merge.hash) || patch.isEmpty() || patch.contains("Subject"));
        String[] sum = svc.commitSummary(dir, "");
        assertEquals(merge.shortHash(), sum[0].substring(0, 7));
        assertTrue(sum[1].contains("合併 feature"));

        // 空 repo 不會丟錯
        Path empty = tmp.newFolder("empty").toPath();
        git(empty, "init", "-q");
        assertTrue(svc.log(empty, true, 0, 200).isEmpty());
        assertTrue(svc.log(empty, false, 0, 200).isEmpty());
    }

    @Test
    public void panelPagesAndFillsExportCommit() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = tmp.newFolder("many").toPath();
        git(dir, "init", "-q", "-b", "main");
        config(dir);
        for (int i = 0; i < 205; i++) {
            git(dir, "commit", "-q", "--allow-empty", "-m", "c" + i);
        }
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            GitHistoryPanel h = panel.historyForTest();
            SwingUtilities.invokeAndWait(() -> panel.tabsForTest().setSelectedIndex(1));
            try {
                waitUntil(() -> h.rowCountForTest() == 200 && !h.loadingForTest());
            } catch (AssertionError e) {
                throw new AssertionError("rows=" + h.rowCountForTest() + " loading=" + h.loadingForTest()
                        + " detail=" + h.detailForTest());
            }
            assertTrue(h.hasMoreForTest());
            SwingUtilities.invokeAndWait(() -> {
                h.setSize(600, 400);
                h.doLayout();
                h.scrollToBottomForTest();
            });
            try {
                waitUntil(() -> h.rowCountForTest() == 205 && !h.loadingForTest());
            } catch (AssertionError e) {
                throw new AssertionError("rows=" + h.rowCountForTest() + " loading=" + h.loadingForTest()
                        + " more=" + h.hasMoreForTest() + " detail=" + h.detailForTest());
            }
            assertFalse(h.hasMoreForTest());
            SwingUtilities.invokeAndWait(() -> h.selectRowForTest(0));
            waitUntil(() -> h.detailForTest().contains("作者："));
            SwingUtilities.invokeAndWait(() -> h.fillButtonForTest().doClick());
            String expect = h.rowForTest(0).commit.shortHash();
            assertEquals(expect, panel.commitFieldForTest().getText());
            assertEquals(GitPanel.PATCH_TAB, panel.tabsForTest().getTitleAt(panel.tabsForTest().getSelectedIndex()));
            assertTrue(panel.logForTest().contains("已填入匯出 commit：" + expect));

            // 新 commit 後按「重新整理」，切回歷史分頁會更新
            git(dir, "commit", "-q", "--allow-empty", "-m", "newest");
            SwingUtilities.invokeAndWait(() -> panel.buttonForTest(GitPanel.REFRESH_LABEL).doClick());
            SwingUtilities.invokeAndWait(() -> panel.tabsForTest().setSelectedIndex(1));
            waitUntil(() -> h.rowCountForTest() == 200 && !h.loadingForTest()
                    && "newest".equals(h.rowForTest(0).commit.subject));
        } finally {
            panel.stop();
        }
    }

    @Test
    public void stashButtonsAreGone() throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitPanel panel = new GitPanel(new GitProjects(store::get, store::set), new GitService());
        try {
            assertEquals(null, panel.buttonForTest("stash"));
            assertEquals(null, panel.buttonForTest("stash pop"));
            assertEquals("", panel.commitFieldForTest().getText());
            assertEquals(GitPanel.COMMIT_HINT, ((GitPanel.HintField) panel.commitFieldForTest()).hint());
        } finally {
            panel.stop();
        }
    }

    static Path mergedRepo(Path dir) throws Exception {
        git(dir, "init", "-q", "-b", "main");
        config(dir);
        write(dir, "a.txt", "one\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        git(dir, "checkout", "-q", "-b", "feature");
        write(dir, "feat.txt", "feat\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature work");
        git(dir, "checkout", "-q", "main");
        write(dir, "a.txt", "one\ntwo\n");
        git(dir, "commit", "-q", "-am", "main work");
        git(dir, "merge", "-q", "--no-ff", "feature", "-m", "合併 feature");
        git(dir, "tag", "v1");
        return dir;
    }

    static void config(Path dir) throws Exception {
        git(dir, "config", "user.email", "t@example.com");
        git(dir, "config", "user.name", "T");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "tag.gpgsign", "false");
    }

    static void write(Path dir, String name, String text) throws Exception {
        Files.write(dir.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException(String.join(" ", cmd) + "\n" + out);
        }
    }

    static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    static void waitUntil(Check check) throws Exception {
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            AtomicReference<Boolean> ok = new AtomicReference<>(false);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ok.set(check.ok());
                } catch (Exception e) {
                    ok.set(false);
                }
            });
            if (ok.get()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("timeout");
    }

    interface Check {
        boolean ok() throws Exception;
    }
}
