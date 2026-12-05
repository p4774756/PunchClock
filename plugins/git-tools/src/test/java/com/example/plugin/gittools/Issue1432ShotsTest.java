package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** #1432：真實面板離線截圖（一般寬、窄窗、選分支、有變更提示、切換完成後）。 */
public class Issue1432ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void renderPanelAndDialogs() throws Exception {
        Assume.assumeTrue(gitAvailable());
        Path dir = repoWithBranches();
        Files.write(dir.resolve("a.txt"), "dirty for shot\n".getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        RecordingAsker asker = new RecordingAsker();
        GitPanel panel = new GitPanel(projects, new GitService(), asker);
        try {
            waitUntil(() -> panel.changeCountForTest() >= 1 && panel.branchTextForTest().contains("目前分支："), 15000);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    write(panel, 720, 480, "panel-normal.png");
                    write(panel, 480, 520, "panel-narrow.png");
                    assertSwitchVisible(panel, 480, 520);

                    GitBranchPicker.PickerView view = GitBranchPicker.createPickerView(
                            new GitService().listLocalBranches(dir),
                            java.util.List.of(GitBranch.remote("origin/feature"), GitBranch.remote("origin/docs")),
                            "main");
                    view.setShowRemotes(true);
                    write(wrapDialog("切換分支", view.panel, GitBranchPicker.SWITCH_ACTION, GitBranchPicker.CANCEL_ACTION),
                            460, 340, "picker-with-remotes.png");

                    JPanel dirty = GitBranchPicker.createDirtyView("main", "feature", 1);
                    write(wrapDialog(GitBranchPicker.DIRTY_TITLE, dirty,
                                    GitBranchPicker.STASH_ACTION, GitBranchPicker.CARRY_ACTION, GitBranchPicker.CANCEL_ACTION),
                            460, 200, "dirty-confirm.png");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            // 切換完成後：用 asker 先 stash 再切，再截一張
            asker.dest = GitBranch.local("feature");
            asker.dirty = BranchSwitchAsker.DirtyChoice.STASH;
            SwingUtilities.invokeAndWait(() -> panel.switchButtonForTest().doClick());
            waitUntil(() -> panel.branchTextForTest().contains("目前分支：feature"), 15000);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    write(panel, 720, 480, "after-switch.png");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            assertTrue(panel.logForTest(), panel.logForTest().contains("已暫存目前變更，並切換到 feature"));
        } finally {
            panel.stop();
        }
    }

    private Path repoWithBranches() throws Exception {
        Path dir = tmp.newFolder("shot-repo").toPath();
        git(dir, "init", "-q", "-b", "main");
        git(dir, "config", "user.email", "t@example.com");
        git(dir, "config", "user.name", "T");
        git(dir, "config", "commit.gpgsign", "false");
        Files.write(dir.resolve("a.txt"), "one\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        git(dir, "checkout", "-q", "-b", "feature");
        Files.write(dir.resolve("feat.txt"), "feat\n".getBytes(StandardCharsets.UTF_8));
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature");
        git(dir, "checkout", "-q", "main");
        return dir;
    }

    private static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        if (p.waitFor() != 0) {
            throw new IllegalStateException(String.join(" ", cmd));
        }
    }

    private static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void assertSwitchVisible(GitPanel panel, int w, int h) {
        panel.setSize(w, h);
        panel.doLayout();
        var btn = panel.switchButtonForTest();
        assertNotNull(btn);
        Rectangle r = SwingUtilities.convertRectangle(btn.getParent(), btn.getBounds(), panel);
        assertTrue("切換按鈕被切掉：" + r + " panel=" + w + "x" + h,
                r.x >= 0 && r.y >= 0 && r.x + r.width <= w && r.y + r.height <= h);
        assertTrue("切換按鈕寬度不夠", btn.getWidth() >= btn.getPreferredSize().width - 1);
    }

    private static JPanel wrapDialog(String title, JPanel body, String... actions) {
        JPanel chrome = new JPanel(new BorderLayout(0, 8));
        chrome.setBackground(ClassicBevel.FACE);
        chrome.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(80, 80, 80)),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        JLabel head = new JLabel(title);
        head.setFont(com.example.ui.UiFonts.chineseBold(14));
        chrome.add(head, BorderLayout.NORTH);
        chrome.add(body, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.setOpaque(false);
        Font f = com.example.ui.UiFonts.chinesePlain(13);
        for (String a : actions) {
            JButton b = new JButton(a);
            b.setFont(f);
            buttons.add(b);
        }
        chrome.add(buttons, BorderLayout.SOUTH);
        chrome.setPreferredSize(new Dimension(440, title.contains("變更") ? 180 : 320));
        return chrome;
    }

    private static void write(JPanel component, int w, int h, String name) throws Exception {
        component.setSize(w, h);
        component.doLayout();
        BufferedImage img = WindowChrome.renderOffscreen(component, w, h, ClassicBevel.FACE);
        Path dir = Paths.get("target", "shots-1432");
        Files.createDirectories(dir);
        ImageIO.write(img, "png", dir.resolve(name).toFile());
        Path keep = Paths.get("/workspace/batch3/shots/1432");
        if (Files.isDirectory(keep)) {
            ImageIO.write(img, "png", keep.resolve(name).toFile());
        }
    }

    private static void waitUntil(Check check, long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            if (check.ok()) {
                return;
            }
            SwingUtilities.invokeAndWait(() -> { });
            Thread.sleep(50);
        }
        assertTrue("timeout waiting for panel", false);
    }

    private interface Check {
        boolean ok() throws Exception;
    }

    private static final class RecordingAsker implements BranchSwitchAsker {
        GitBranch dest;
        DirtyChoice dirty = DirtyChoice.CANCEL;

        @Override
        public GitBranch chooseBranch(Component parent, java.util.List<GitBranch> local,
                java.util.List<GitBranch> remote, String current) {
            return dest;
        }

        @Override
        public DirtyChoice confirmDirty(Component parent, String current, String target, int changeCount) {
            return dirty;
        }
    }
}
