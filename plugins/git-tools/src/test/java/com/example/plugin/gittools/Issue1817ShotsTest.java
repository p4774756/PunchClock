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

/** #1817 截圖：BBS 深黑主題的歷史分頁（hash 欄一般列＋選取列）與右下差異檢視。 */
public class Issue1817ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void historyShot() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("repo").toPath();
        GitHistoryTest.mergedRepo(dir);
        GitHistoryTest.write(dir, "app.txt", "line 1\nline 2\nold value\nline 4\nline 5\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feat: 新增設定檔");
        GitHistoryTest.write(dir, "app.txt", "line 1\nline 2\nnew value\nextra line\nline 4\nline 5\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "fix: 修正設定值");

        SwingUtilities.invokeAndWait(NightTheme::installLook);
        GitHistoryPanel h = new GitHistoryPanel(new GitService(), c -> { });
        SwingUtilities.invokeAndWait(() -> {
            NightTheme.apply(h);
            h.setProject(dir);
        });
        try {
            GitHistoryTest.waitUntil(() -> !h.loadingForTest() && h.rowCountForTest() >= 4);
            SwingUtilities.invokeAndWait(() -> h.selectRowForTest(0));
            GitHistoryTest.waitUntil(() -> h.fileListForTest().getModel().getSize() >= 1
                    && h.diffForTest().currentForTest() != null);
            SwingUtilities.invokeAndWait(() -> write(h, "verify-git-history.png"));
        } finally {
            h.stop();
        }
    }

    private static void write(GitHistoryPanel panel, String name) {
        try {
            panel.setSize(1000, 560);
            Shots.layoutAll(panel);
            Shots.layoutAll(panel);
            BufferedImage img = WindowChrome.renderOffscreen(panel, 1000, 560, ClassicBevel.FACE);
            Path d = Paths.get("target", "shots-1817");
            Files.createDirectories(d);
            ImageIO.write(img, "png", d.resolve(name).toFile());
            Path ws = Paths.get("/workspace");
            if (Files.isDirectory(ws) && Files.isWritable(ws)) {
                ImageIO.write(img, "png", ws.resolve(name).toFile());
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
