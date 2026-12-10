package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** #1631：「只看目前分支」一併顯示追蹤中的遠端上游提交；沒有上游或上游已刪時退回只看 HEAD。 */
public class Issue1631Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String subjects(List<GitCommit> list) {
        return list.stream().map(c -> c.subject).collect(Collectors.joining(","));
    }

    @Test
    public void onlyCurrentIncludesUpstreamCommitsWhenBehind() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path root = tmp.getRoot().toPath();
        Path bare = tmp.newFolder("origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = root.resolve("mine");
        git(root, "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "UAT_SecurityScan");
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        git(dir, "push", "-q", "-u", "origin", "UAT_SecurityScan");
        // 另一個無關分支：不該出現在「只看目前分支」
        git(dir, "checkout", "-q", "-b", "other");
        write(dir, "o.txt", "o\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "other work");
        git(dir, "push", "-q", "-u", "origin", "other");
        git(dir, "checkout", "-q", "UAT_SecurityScan");

        Path peer = root.resolve("peer");
        git(root, "clone", "-q", "-b", "UAT_SecurityScan", bare.toString(), peer.toString());
        GitHistoryTest.config(peer);
        for (int i = 1; i <= 3; i++) {
            write(peer, "p" + i + ".txt", i + "\n");
            git(peer, "add", ".");
            git(peer, "commit", "-q", "-m", "upstream " + i);
        }
        git(peer, "push", "-q");
        git(dir, "fetch", "-q");

        GitService svc = new GitService();
        assertEquals("refs/remotes/origin/UAT_SecurityScan", svc.upstreamRef(dir));
        List<GitCommit> current = svc.log(dir, false, 0, 200);
        String s = subjects(current);
        assertEquals(s, 4, current.size());
        assertTrue(s, s.contains("upstream 1") && s.contains("upstream 3") && s.contains("init"));
        assertFalse("其他分支不該出現：" + s, s.contains("other work"));
        // 第一筆是上游最新的提交（落後的那幾筆排在前面）
        assertEquals("upstream 3", current.get(0).subject);
        // 分頁也照樣含上游
        assertEquals(2, svc.log(dir, false, 0, 2).size());
        assertEquals("init", svc.log(dir, false, 3, 2).get(0).subject);
        // --all 仍然包含其他分支
        assertTrue(subjects(svc.log(dir, true, 0, 200)).contains("other work"));

        // 歷史分頁：勾「只看目前分支」，畫面上直接看得到上游的 3 筆
        GitHistoryPanel panel = new GitHistoryPanel(svc, h -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            panel.onlyCurrentForTest().setSelected(true);
            panel.setProject(dir);
        });
        GitHistoryTest.waitUntil(() -> !panel.loadingForTest() && panel.rowCountForTest() == 4);
        try {
            shot(panel, "issue-1631-history.png", false);
            shot(panel, "issue-1631-history-selected.png", true);
        } finally {
            panel.stop();
        }
    }

    private static void shot(GitHistoryPanel panel, String name, boolean select) throws Exception {
        String out = System.getProperty("issue1631.shots");
        if (out == null || out.isEmpty()) {
            return;
        }
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                if (select) {
                    panel.selectRowForTest(0);
                }
                panel.setSize(900, 460);
                Shots.layoutAll(panel);
                Shots.layoutAll(panel);
                java.awt.image.BufferedImage img = com.example.ui.WindowChrome.renderOffscreen(panel, 900, 460,
                        com.example.ui.ClassicBevel.FACE);
                java.nio.file.Files.createDirectories(java.nio.file.Paths.get(out));
                javax.imageio.ImageIO.write(img, "png", java.nio.file.Paths.get(out, name).toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    public void noUpstreamOrGoneUpstreamFallsBackToHead() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path root = tmp.getRoot().toPath();
        GitService svc = new GitService();

        // 沒有遠端：只看 HEAD，不報錯
        Path local = root.resolve("local");
        java.nio.file.Files.createDirectories(local);
        git(local, "init", "-q", "-b", "main");
        GitHistoryTest.config(local);
        assertTrue("還沒有 commit 時回空清單", svc.log(local, false, 0, 50).isEmpty());
        assertNull(svc.upstreamRef(local));
        write(local, "a.txt", "a\n");
        git(local, "add", ".");
        git(local, "commit", "-q", "-m", "only local");
        assertNull(svc.upstreamRef(local));
        assertEquals("only local", subjects(svc.log(local, false, 0, 50)));

        // 有設定上游，但遠端分支已刪（fetch --prune 後 origin/x 不在了）
        Path bare = tmp.newFolder("gone.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = root.resolve("gone");
        git(root, "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "feature");
        write(dir, "f.txt", "f\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature work");
        git(dir, "push", "-q", "-u", "origin", "feature");
        git(dir, "push", "-q", "origin", "--delete", "feature");
        git(dir, "fetch", "-q", "--prune");
        assertNull("上游已不存在時不帶上游", svc.upstreamRef(dir));
        assertEquals("feature work", subjects(svc.log(dir, false, 0, 50)));

        // 分離 HEAD
        git(dir, "checkout", "-q", "--detach");
        assertNull(svc.upstreamRef(dir));
        assertEquals("feature work", subjects(svc.log(dir, false, 0, 50)));
    }
}
