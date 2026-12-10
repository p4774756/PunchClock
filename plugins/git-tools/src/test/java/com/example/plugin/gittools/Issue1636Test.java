package com.example.plugin.gittools;

import com.example.ui.CandyButton;
import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** #1636：保留 fetch 全部，新增「只 fetch 目前分支」。 */
public class Issue1636Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private static final String BRANCH = "UAT_SKL_TSB_SecurityScan";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static GitStatus status(String header) {
        return GitStatus.parse(header + "\n");
    }

    @Test
    public void resolveBuildsFetchRemoteBranch() {
        GitService.CurrentFetch f = GitService.resolveCurrentFetch(
                status("## " + BRANCH + "..." + "origin/" + BRANCH), "origin\n", "refs/heads/" + BRANCH + "\n");
        assertTrue(f.reason, f.ok());
        assertArrayEquals(new String[] {"fetch", "origin", BRANCH}, f.args());
        assertEquals("origin/" + BRANCH, f.display());
        // 本機名稱與遠端分支名稱不同也照 merge 設定抓
        GitService.CurrentFetch g = GitService.resolveCurrentFetch(
                status("## local...upstream/feature/x [behind 2]"), "upstream", "refs/heads/feature/x");
        assertArrayEquals(new String[] {"fetch", "upstream", "feature/x"}, g.args());
    }

    @Test
    public void resolveRefusesDetachedNoUpstreamGoneAndLocalUpstream() {
        GitService.CurrentFetch detached = GitService.resolveCurrentFetch(status("## HEAD (no branch)"), "origin", "refs/heads/main");
        assertFalse(detached.ok());
        assertEquals(GitService.DETACHED_TEXT, detached.reason);
        GitService.CurrentFetch none = GitService.resolveCurrentFetch(status("## main"), null, null);
        assertFalse(none.ok());
        assertEquals(GitService.NO_UPSTREAM_TEXT, none.reason);
        GitService.CurrentFetch gone = GitService.resolveCurrentFetch(status("## main...origin/main [gone]"), "origin", "refs/heads/main");
        assertEquals(GitService.GONE_TEXT, gone.reason);
        GitService.CurrentFetch local = GitService.resolveCurrentFetch(status("## topic...main"), ".", "refs/heads/main");
        assertFalse("上游是本機分支，沒有遠端可 fetch", local.ok());
        GitService.CurrentFetch noMerge = GitService.resolveCurrentFetch(status("## main...origin/main"), "origin", "");
        assertFalse(noMerge.ok());
        GitService.CurrentFetch tag = GitService.resolveCurrentFetch(status("## main...origin/main"), "origin", "refs/tags/v1");
        assertFalse(tag.ok());
        assertTrue(GitService.currentFetchBlocker(null) != null);
    }

    @Test
    public void runnerAllowsOnlyReadingBranchTrackingConfig() {
        assertTrue(GitRunner.isBranchTrackingKey("branch.main.remote"));
        assertTrue(GitRunner.isBranchTrackingKey("branch.feature/x.merge"));
        assertFalse(GitRunner.isBranchTrackingKey("branch..remote"));
        assertFalse(GitRunner.isBranchTrackingKey("core.sshCommand"));
        assertFalse(GitRunner.isBranchTrackingKey("branch.main.pushRemote"));
    }

    private static String out(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String o = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        p.waitFor();
        return o;
    }

    /** 遠端有 main 與 BRANCH；本機在 BRANCH 追蹤 origin/BRANCH；另一個 clone 在兩條分支都推了新 commit。 */
    private Path[] repoWithTwoMovedBranches() throws Exception {
        Path root = tmp.getRoot().toPath();
        Path bare = tmp.newFolder("origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = root.resolve("mobile-insurance-api");
        git(root, "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        git(dir, "push", "-q", "-u", "origin", "main");
        git(dir, "checkout", "-q", "-b", BRANCH);
        git(dir, "push", "-q", "-u", "origin", BRANCH);
        Path other = root.resolve("other");
        git(root, "clone", "-q", bare.toString(), other.toString());
        GitHistoryTest.config(other);
        for (String b : new String[] {"main", BRANCH}) {
            git(other, "checkout", "-q", b);
            write(other, b + ".txt", b + "\n");
            git(other, "add", ".");
            git(other, "commit", "-q", "-m", "remote " + b);
            git(other, "push", "-q", "origin", b);
        }
        return new Path[] {dir, other};
    }

    @Test
    public void fetchCurrentBranchUpdatesOnlyThatRemoteRef() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path[] r = repoWithTwoMovedBranches();
        Path dir = r[0];
        String mainBefore = out(dir, "rev-parse", "refs/remotes/origin/main");
        String branchBefore = out(dir, "rev-parse", "refs/remotes/origin/" + BRANCH);
        GitService svc = new GitService();
        GitService.CurrentFetch f = svc.currentBranchFetch(dir);
        assertTrue(f.reason, f.ok());
        assertArrayEquals(new String[] {"fetch", "origin", BRANCH}, f.args());
        GitRunner.Result res = svc.fetchCurrentBranch(dir);
        assertTrue(res.text(), res.ok());
        assertNotEquals("目前分支的遠端追蹤參照要更新", branchBefore, out(dir, "rev-parse", "refs/remotes/origin/" + BRANCH));
        assertEquals("其他遠端分支不該被 fetch", mainBefore, out(dir, "rev-parse", "refs/remotes/origin/main"));
        assertTrue(svc.parsedStatus(dir).behind > 0);
        // fetch 全部仍會更新 main
        assertTrue(svc.fetch(dir).ok());
        assertNotEquals(mainBefore, out(dir, "rev-parse", "refs/remotes/origin/main"));
    }

    @Test
    public void fetchCurrentBranchExplainsDetachedAndNoUpstream() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repoWithTwoMovedBranches()[0];
        GitService svc = new GitService();
        git(dir, "checkout", "-q", "-b", "no-upstream");
        GitRunner.Result none = svc.fetchCurrentBranch(dir);
        assertFalse(none.ok());
        assertEquals(GitService.NO_UPSTREAM_TEXT, none.text());
        git(dir, "checkout", "-q", "--detach", "HEAD");
        GitRunner.Result det = svc.fetchCurrentBranch(dir);
        assertFalse(det.ok());
        assertEquals(GitService.DETACHED_TEXT, det.text());
    }

    @Test
    public void toolbarShowsBothFetchButtonsUntruncatedAndDisablesWithoutUpstream() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repoWithTwoMovedBranches()[0];
        java.util.Map<String, String> store = new java.util.HashMap<>();
        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(store));
        try {
            GitHistoryTest.waitUntil(() -> panel.branchLabelForTest().getText().contains(BRANCH)
                    && panel.buttonForTest(GitPanel.FETCH_CURRENT_LABEL).isEnabled());
            for (int w : new int[] {1000, 720}) {
                final int width = w;
                SwingUtilities.invokeAndWait(() -> {
                    panel.setSize(width, 700);
                    Shots.layoutAll(panel);
                    Shots.layoutAll(panel);
                    for (String l : new String[] {GitPanel.REFRESH_LABEL, GitPanel.FETCH_LABEL, GitPanel.FETCH_CURRENT_LABEL,
                            GitPanel.PULL_LABEL, GitPanel.OPEN_LABEL, GitPanel.CREATE_LABEL, GitPanel.SWITCH_LABEL}) {
                        Issue1630Test.CandyButtonCheck.visible(panel.buttonForTest(l), l + " @" + width);
                    }
                });
                shot(panel, w, 700, "1636-toolbar-" + w + ".png");
            }
            CandyButton all = panel.buttonForTest(GitPanel.FETCH_LABEL);
            CandyButton cur = panel.buttonForTest(GitPanel.FETCH_CURRENT_LABEL);
            assertTrue(all.getToolTipText(), all.getToolTipText().contains("全部"));
            assertTrue(cur.getToolTipText(), cur.getToolTipText().contains("origin/" + BRANCH));
            // 切到沒有上游的分支：按鈕停用、tooltip 寫原因，fetch 全部仍可按
            git(dir, "checkout", "-q", "-b", "no-upstream");
            SwingUtilities.invokeAndWait(() -> panel.buttonForTest(GitPanel.REFRESH_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> panel.branchLabelForTest().getText().contains("no-upstream")
                    && !panel.buttonForTest(GitPanel.FETCH_CURRENT_LABEL).isEnabled()
                    && panel.buttonForTest(GitPanel.FETCH_LABEL).isEnabled());
            assertEquals(GitService.NO_UPSTREAM_TEXT, panel.buttonForTest(GitPanel.FETCH_CURRENT_LABEL).getToolTipText());
            shot(panel, 1000, 700, "1636-no-upstream.png");
        } finally {
            panel.stop();
        }
    }

    private static void shot(GitPanel panel, int w, int h, String name) throws Exception {
        String outDir = System.getProperty("issue1636.shots");
        SwingUtilities.invokeAndWait(() -> {
            try {
                panel.setSize(w, h);
                Shots.layoutAll(panel);
                Shots.layoutAll(panel);
                BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
                Path d = outDir == null || outDir.isEmpty() ? Paths.get("target", "shots-1636") : Paths.get(outDir);
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }
}
