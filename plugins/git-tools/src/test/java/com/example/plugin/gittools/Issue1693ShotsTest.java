package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.NightTheme;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertTrue;

/** #1693：Git 歷史表格在核心主題下有表頭分隔線與內容欄線（含選取列）；截圖寫到 target 與 /workspace/screenshots-1693。 */
public class Issue1693ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void historyShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("work-repo").toPath();
        GitHistoryTest.mergedRepo(dir);
        git(dir, "checkout", "-q", "-b", "fix/login");
        GitHistoryTest.write(dir, "login.txt", "fix\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "fix: 登入逾時");
        git(dir, "checkout", "-q", "main");
        git(dir, "merge", "-q", "--no-ff", "fix/login", "-m", "Merge branch 'fix/login'");
        git(dir, "tag", "v1.1");

        SwingUtilities.invokeAndWait(NightTheme::installLook);
        GitHistoryPanel h = new GitHistoryPanel(new GitService(), c -> { });
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.apply(h);
            h.setProject(dir);
        });
        try {
            GitHistoryTest.waitUntil(() -> !h.loadingForTest() && h.rowCountForTest() >= 5);
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(findTable(h).getShowVerticalLines());
                write(h, "git-history-unselected.png");
                h.selectRowForTest(0);
                write(h, "git-history-selected-merge.png");
                h.selectRowForTest(2);
                write(h, "git-history-selected-row3.png");
            });
        } finally {
            h.stop();
        }
    }

    private static javax.swing.JTable findTable(java.awt.Container c) {
        for (java.awt.Component k : c.getComponents()) {
            if (k instanceof javax.swing.JTable) {
                return (javax.swing.JTable) k;
            }
            if (k instanceof java.awt.Container) {
                javax.swing.JTable t = findTable((java.awt.Container) k);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    private static void write(GitHistoryPanel panel, String name) {
        try {
            panel.setSize(900, 360);
            Shots.layoutAll(panel);
            Shots.layoutAll(panel);
            BufferedImage img = WindowChrome.renderOffscreen(panel, 900, 360, ClassicBevel.FACE);
            for (Path d : new Path[] {Paths.get("target", "shots-1693"), Paths.get("/workspace/screenshots-1693")}) {
                if (d.isAbsolute() && !Files.isDirectory(d)) {
                    continue;
                }
                Files.createDirectories(d);
                ImageIO.write(img, "png", d.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
