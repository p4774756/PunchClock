package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;

/** #1585 截圖：分支篩選（前／後／無符合／夜間選取）與暫存清單（清單、diff、套用、pop 衝突、夜間選取）。 */
public class Issue1585ShotsTest {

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

    private static GitBranchPicker.PickerView picker() {
        return GitBranchPicker.createPickerView(
                Arrays.asList(GitBranch.local("main"), GitBranch.local("BAU-263-login"), GitBranch.local("BAU-301-report"),
                        GitBranch.local("feature/search-box"), GitBranch.local("hotfix/2.6.3")),
                Arrays.asList(GitBranch.remote("origin/RE202602689-fix"), GitBranch.remote("origin/BAU-263-login"),
                        GitBranch.remote("origin/release/2.6")),
                "main");
    }

    @Test
    public void pickerShots() throws Exception {
        edt(() -> {
            GitBranchPicker.PickerView v = picker();
            Shots.write(v.panel, 460, 330, "1585", "01-picker-before-filter.png");
            v.filter.setText("26");
            Shots.write(v.panel, 460, 330, "1585", "02-picker-filtered-26.png");
            v.setShowRemotes(true);
            v.filter.setText("26");
            v.moveSelection(1);
            Shots.write(v.panel, 460, 330, "1585", "03-picker-filtered-with-remote.png");
            v.filter.setText("zzz");
            Shots.write(v.panel, 460, 330, "1585", "04-picker-no-match.png");
            v.filter.setText("BAU");
            v.moveSelection(1);
            NightTheme.apply(v.panel);
            Shots.write(v.panel, 460, 330, "1585", "05-picker-night-selected.png");
        });
    }

    private Path repo() throws Exception {
        Path dir = tmp.newFolder("order-service").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "one\ntwo\nthree\n");
        write(dir, "b.txt", "b\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "a.txt", "one\n改成 stash 版本\nthree\n");
        git(dir, "stash", "push", "-q", "-m", "訂單頁面改一半");
        write(dir, "a.txt", "one\n改成 commit 版本\nthree\n");
        git(dir, "commit", "-q", "-am", "另一邊的修改");
        git(dir, "checkout", "-q", "-b", "BAU-263-login");
        write(dir, "b.txt", "b\nb 新增一行\n");
        write(dir, "notes.txt", "新增的筆記\n第二行\n");
        git(dir, "stash", "push", "-q", "-u", "-m", "切換分支前暫存");
        git(dir, "checkout", "-q", "main");
        return dir;
    }

    @Test
    public void stashShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repo();
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            StashPanel sp = panel.stashForTest();
            edt(() -> panel.tabsForTest().setSelectedIndex(3));
            GitHistoryTest.waitUntil(() -> sp.listForTest().getModel().getSize() == 2);
            edt(() -> Shots.write(panel, 1000, 640, "1585", "06-stash-list.png"));
            edt(() -> sp.listForTest().setSelectedIndex(0));
            GitHistoryTest.waitUntil(() -> sp.diffForTest().currentForTest() != null);
            edt(() -> Shots.write(panel, 1000, 640, "1585", "07-stash-diff-selected.png"));
            // 套用（保留）
            edt(() -> sp.buttonForTest(StashPanel.APPLY_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> !sp.busyForTest() && sp.resultForTest().contains("已套用") && sp.statusForTest().contains("共 2 筆")
                    && sp.diffForTest().currentForTest() != null);
            edt(() -> Shots.write(panel, 1000, 640, "1585", "08-apply-success.png"));
            git(dir, "reset", "-q", "--hard");
            git(dir, "clean", "-qfd");
            // pop 衝突
            edt(() -> sp.listForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> sp.diffForTest().currentForTest() != null);
            edt(() -> sp.buttonForTest(StashPanel.POP_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> !sp.busyForTest() && sp.resultForTest().contains("衝突") && sp.statusForTest().contains("共 2 筆")
                    && sp.diffForTest().currentForTest() != null);
            edt(() -> Shots.write(panel, 1000, 640, "1585", "09-pop-conflict-stash-kept.png"));
            edt(() -> sp.listForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> sp.diffForTest().currentForTest() != null);
            edt(() -> {
                NightTheme.apply(panel);
                Shots.write(panel, 1000, 640, "1585", "10-stash-night-selected.png");
            });
        } finally {
            panel.stop();
        }
    }
}
