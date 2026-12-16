package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JButton;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertTrue;

/** #1915／#1916 截圖：目錄列（一般、長路徑）、專案清單 tooltip、合併分支對話框、衝突提示、合併中狀態（夜間主題，含衝突選取列對比）。 */
public class Issue1915ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void edt(Issue1571ShotsTest.EdtJob r) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void shot(javax.swing.JComponent c, int w, int h, String name) throws Exception {
        Shots.write(c, w, h, "1915", name);
    }

    private Path repo(Path dir) throws Exception {
        Files.createDirectories(dir);
        GitHistoryTest.git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        GitHistoryTest.write(dir, "a.txt", "a1\n");
        GitHistoryTest.write(dir, "README.md", "# backend\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "init");
        GitHistoryTest.git(dir, "checkout", "-q", "-b", "feature/login");
        GitHistoryTest.write(dir, "login.txt", "login\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "login");
        GitHistoryTest.git(dir, "checkout", "-q", "-b", "feature/payment");
        GitHistoryTest.write(dir, "pay.txt", "pay\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "pay");
        GitHistoryTest.git(dir, "checkout", "-q", "main");
        GitHistoryTest.write(dir, "m.txt", "m1\n");
        GitHistoryTest.git(dir, "add", ".");
        GitHistoryTest.git(dir, "commit", "-q", "-m", "m1");
        return dir;
    }

    private GitPanel panel(Path dir) throws Exception {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        return new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
    }

    @Test
    public void pathAndMergeShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path root = tmp.getRoot().toPath();
        Path shortDir = repo(root.resolve("backend"));
        Path longDir = repo(root.resolve("Users/mac/Documents/work/company/projects/2026/platform/services/backend-api-gateway"));

        SwingUtilities.invokeAndWait(NightTheme::installLook);
        GitPanel panel = panel(shortDir);
        try {
            GitHistoryTest.waitUntil(() -> panel.branchTextForTest().startsWith("目前分支"));
            edt(() -> {
                NightTheme.apply(panel);
                shot(panel, 1000, 720, "01-path-line.png");
            });
            // 專案清單 tooltip：清單會轉交每一列 renderer 的 tooltip（完整名稱＋完整路徑）
            edt(() -> {
                javax.swing.JList<Path> list = panel.projectListForTest();
                String tip = GitPanel.projectTooltip(list.getModel().getElementAt(0));
                assertTrue(tip, tip.contains(shortDir.toAbsolutePath().normalize().toString()));
                assertTrue("清單要有覆寫 getToolTipText(MouseEvent)", java.util.Arrays.stream(list.getClass().getDeclaredMethods())
                        .anyMatch(m -> m.getName().equals("getToolTipText")));
                javax.swing.JToolTip tt = list.createToolTip();
                tt.setTipText(tip);
                javax.swing.JPanel box = new javax.swing.JPanel(new java.awt.BorderLayout());
                box.add(tt, java.awt.BorderLayout.CENTER);
                shot(box, 420, 60, "02-project-list-tooltip.png");

                javax.swing.JToolTip pt = panel.pathLabelForTest().createToolTip();
                pt.setTipText(panel.pathLabelForTest().getToolTipText());
                javax.swing.JPanel box2 = new javax.swing.JPanel(new java.awt.BorderLayout());
                box2.add(pt, java.awt.BorderLayout.CENTER);
                shot(box2, 420, 40, "03-path-tooltip.png");
            });
            // 長路徑
            AtomicReference<String> store = new AtomicReference<>("");
            GitProjects projects = new GitProjects(store::get, store::set);
            projects.add(longDir);
            projects.add(shortDir);
            GitPanel lp = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
            try {
                GitHistoryTest.waitUntil(() -> lp.branchTextForTest().startsWith("目前分支")
                        && lp.pathLabelForTest().fullText().contains("backend-api-gateway"));
                edt(() -> {
                    NightTheme.apply(lp);
                    shot(lp, 900, 720, "04-long-path.png");
                    shot(lp, 720, 720, "05-long-path-narrow.png");
                });
            } finally {
                lp.stop();
            }

            // 合併分支對話框
            GitService svc = new GitService();
            BranchLoad load = new BranchLoad();
            load.complete(new BranchLoad.Data(svc.listLocalBranches(shortDir), List.of(), svc.parsedStatus(shortDir)));
            edt(() -> {
                GitMergeDialog.MergeView v = new GitMergeDialog.MergeView();
                v.bindOk(new JButton(GitMergeDialog.MERGE_ACTION));
                v.setData(load.data());
                v.list.setSelectedIndex(0);
                v.setInfoForTest("合併 feature/login 會帶進 1 個 commit");
                javax.swing.JPanel content = dialogContent(v.panel, GitMergeDialog.MERGE_ACTION, GitMergeDialog.CANCEL_ACTION);
                NightTheme.apply(content);
                shot(content, 500, 380, "06-merge-dialog.png");
            });
        } finally {
            panel.stop();
        }

        // 衝突
        Path cd = repo(root.resolve("conflict-demo"));
        GitHistoryTest.git(cd, "checkout", "-q", "-b", "feature/conflict", "main~1");
        GitHistoryTest.write(cd, "a.txt", "feature\n");
        GitHistoryTest.git(cd, "commit", "-q", "-a", "-m", "feature change");
        GitHistoryTest.git(cd, "checkout", "-q", "main");
        GitHistoryTest.write(cd, "a.txt", "main\n");
        GitHistoryTest.git(cd, "commit", "-q", "-a", "-m", "main change");
        GitService svc = new GitService();
        GitService.MergeResult mr = svc.merge(cd, "feature/conflict", false);
        assertTrue(mr.message, mr.kind == GitService.MergeResult.Kind.CONFLICT);
        edt(() -> {
            javax.swing.JPanel cv = GitMergeDialog.createConflictView("feature/conflict", mr.conflicts);
            javax.swing.JPanel content = dialogContent(cv, GitMergeDialog.ABORT_ACTION);
            NightTheme.apply(content);
            shot(content, 480, 260, "07-conflict-prompt.png");
        });
        GitPanel cp = panel(cd);
        try {
            GitHistoryTest.waitUntil(() -> cp.branchTextForTest().contains("合併中"));
            edt(() -> {
                NightTheme.apply(cp);
                shot(cp, 1000, 720, "08-merge-in-progress-conflict.png");
                cp.changesForTest().setSelectedIndex(0);
                shot(cp, 1000, 720, "09-merge-conflict-selected-row.png");
            });
            // 解決衝突後：合併中、可 commit 完成
            GitHistoryTest.write(cd, "a.txt", "resolved\n");
            edt(() -> cp.buttonForTest(GitPanel.REFRESH_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> cp.branchTextForTest().contains("可 commit 完成"));
            edt(() -> {
                NightTheme.apply(cp);
                shot(cp, 1000, 720, "10-merge-in-progress-resolved.png");
            });
        } finally {
            cp.stop();
        }
    }

    private static javax.swing.JPanel dialogContent(javax.swing.JPanel body, String... buttons) {
        javax.swing.JPanel row = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 6, 0));
        for (String b : buttons) {
            row.add(new JButton(b));
        }
        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout(0, 8));
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 12, 10, 12));
        content.add(body, java.awt.BorderLayout.CENTER);
        content.add(row, java.awt.BorderLayout.SOUTH);
        return content;
    }
}
