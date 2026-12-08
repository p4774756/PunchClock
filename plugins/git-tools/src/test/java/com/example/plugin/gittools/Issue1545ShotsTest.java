package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;


/** #1545：狀態與操作（分組按鈕）＋歷史分支線圖離線截圖。 */
public class Issue1545ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void renderStatusAndHistory() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path origin = tmp.newFolder("origin").toPath();
        GitHistoryTest.mergedRepo(origin);
        git(origin, "checkout", "-q", "-b", "release/2.0", "v1");
        GitHistoryTest.write(origin, "r.txt", "r\n");
        git(origin, "add", ".");
        git(origin, "commit", "-q", "-m", "release: 準備 2.0");
        git(origin, "checkout", "-q", "main");
        Path dir = tmp.getRoot().toPath().resolve("work-repo");
        git(tmp.getRoot().toPath(), "clone", "-q", origin.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "fix/login");
        GitHistoryTest.write(dir, "login.txt", "fix\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "fix: 登入逾時");
        git(dir, "checkout", "-q", "main");
        GitHistoryTest.write(dir, "a.txt", "one\ntwo\nthree\n");
        git(dir, "commit", "-q", "-am", "docs: 更新說明");
        git(dir, "checkout", "-q", "-b", "feature/graph");
        GitHistoryTest.write(dir, "g.txt", "g\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "新增歷史線圖");
        git(dir, "checkout", "-q", "main");
        git(dir, "merge", "-q", "--no-ff", "fix/login", "-m", "Merge branch 'fix/login'");
        git(dir, "tag", "v1.1");
        GitHistoryTest.write(dir, "a.txt", "dirty\n");

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() >= 1);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    write(panel, 760, 500, "status-groups.png");
                    write(panel, 520, 520, "status-narrow.png");
                    for (String label : new String[] {GitPanel.REFRESH_LABEL, GitPanel.FETCH_LABEL, GitPanel.PULL_LABEL,
                            GitPanel.OPEN_LABEL, GitPanel.EXPORT_WORK_LABEL, GitPanel.APPLY_LABEL, GitPanel.EXPORT_COMMIT_LABEL}) {
                        com.example.ui.CandyButton b = panel.buttonForTest(label);
                        java.awt.Rectangle r = SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), panel);
                        org.junit.Assert.assertTrue(label + " 被擠出畫面：" + r, b.isShowing() || (r.width > 30
                                && r.x >= 0 && r.x + r.width <= 520));
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            GitHistoryPanel h = panel.historyForTest();
            SwingUtilities.invokeAndWait(() -> panel.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 8 && !h.loadingForTest());
            SwingUtilities.invokeAndWait(() -> h.selectRowForTest(0));
            GitHistoryTest.waitUntil(() -> h.detailForTest().contains("變更檔案"));
            SwingUtilities.invokeAndWait(() -> {
                try {
                    write(panel, 900, 560, "history-all.png");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            SwingUtilities.invokeAndWait(() -> h.onlyCurrentForTest().doClick());
            GitHistoryTest.waitUntil(() -> !h.loadingForTest() && h.rowCountForTest() > 0 && h.rowCountForTest() < 9);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    write(panel, 900, 560, "history-current.png");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            panel.stop();
        }
    }

    private static void write(JPanel component, int w, int h, String name) throws Exception {
        component.setSize(w, h);
        component.doLayout();
        component.validate();
        BufferedImage img = WindowChrome.renderOffscreen(component, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-1545");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch4/shots/1545");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }
}
