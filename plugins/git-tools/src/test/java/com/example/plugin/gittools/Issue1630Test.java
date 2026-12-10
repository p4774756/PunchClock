package com.example.plugin.gittools;

import com.example.ui.ClassicBevel;
import com.example.ui.WindowChrome;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #1630：狀態與操作分頁——分支名稱獨占一列、作者列與 commit 按鈕分兩列不截斷；
 * 變更清單與提交區之間可上下拖曳，並記住提交區高度。
 * 帶 {@code -Dissue1630.shots=資料夾} 時另存截圖。
 */
public class Issue1630Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String BRANCH = "UAT_SKL_TSB_SecurityScan";

    private Path repoBehindUpstream() throws Exception {
        Path bare = tmp.newFolder("origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = tmp.getRoot().toPath().resolve("mobile-insurance-api");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", BRANCH);
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        git(dir, "push", "-q", "-u", "origin", BRANCH);
        // 另一個 clone 推了 3 筆，本機 fetch 後就落後 3
        Path other = tmp.getRoot().toPath().resolve("other");
        git(tmp.getRoot().toPath(), "clone", "-q", "-b", BRANCH, bare.toString(), other.toString());
        GitHistoryTest.config(other);
        for (int i = 1; i <= 3; i++) {
            write(other, "b" + i + ".txt", i + "\n");
            git(other, "add", ".");
            git(other, "commit", "-q", "-m", "upstream " + i);
        }
        git(other, "push", "-q");
        git(dir, "fetch", "-q");
        write(dir, "a.txt", "a\nb\n");
        write(dir, "README.md", "說明\n");
        return dir;
    }

    private static boolean ancestor(Component c, Component anc) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p == anc) {
                return true;
            }
        }
        return false;
    }

    private static int bottom(Component c, Component root) {
        return SwingUtilities.convertPoint(c.getParent(), c.getX(), c.getY() + c.getHeight(), root).y;
    }

    private static int top(Component c, Component root) {
        return SwingUtilities.convertPoint(c.getParent(), c.getX(), c.getY(), root).y;
    }

    @Test
    public void branchAuthorRowsAndDraggableCommitSplit() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repoBehindUpstream();
        Map<String, String> store = new HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(store);
        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() == 2
                    && panel.branchLabelForTest().getText().contains("落後"));
            SwingUtilities.invokeAndWait(() -> {
                panel.setAuthorForTest(new GitService.Author("王小明", "wang.xiaoming.security-team@example-insurance.com.tw",
                        GitService.Author.Source.GLOBAL));
                panel.messageForTest().setText("修正弱掃報告\n\n- 補上檢核");
                panel.setSize(1000, 700);
                Shots.layoutAll(panel);

                // 1. 分支名稱獨占一列，在所有按鈕上方，而且完整顯示
                javax.swing.JLabel branch = panel.branchLabelForTest();
                assertTrue(branch.getText(), branch.getText().contains(BRANCH));
                assertTrue("分支名稱不該被截斷：" + branch.getWidth() + " < " + branch.getPreferredSize().width,
                        branch.getWidth() >= branch.getPreferredSize().width);
                for (String l : new String[] {GitPanel.REFRESH_LABEL, GitPanel.FETCH_LABEL, GitPanel.PULL_LABEL,
                        GitPanel.OPEN_LABEL, GitPanel.CREATE_LABEL, GitPanel.SWITCH_LABEL}) {
                    CandyButtonCheck.visible(panel.buttonForTest(l), l);
                    assertTrue(l + " 應在分支名稱下方", top(panel.buttonForTest(l), panel) >= bottom(branch, panel));
                }
                CandyButtonCheck.visible(panel.pushButtonForTest(), "push");

                // 3. 作者一列、commit 按鈕另一列，作者信箱完整
                javax.swing.JLabel author = panel.authorLabelForTest();
                javax.swing.JLabel mail = panel.authorMailLabelForTest();
                assertTrue(mail.getText(), mail.getText().contains("@example-insurance.com.tw>"));
                for (javax.swing.JLabel l : new javax.swing.JLabel[] {author, mail}) {
                    assertTrue("作者不該被截斷：" + l.getText() + " " + l.getWidth() + " < " + l.getPreferredSize().width,
                            l.getWidth() >= l.getPreferredSize().width);
                }
                assertTrue("commit 按鈕應在作者列下方",
                        top(panel.commitButtonForTest(), panel) >= bottom(mail, panel));
                assertTrue(top(panel.commitPushButtonForTest(), panel) >= bottom(mail, panel));

                // 2. 變更清單與提交區之間是上下分隔，可拖曳
                JSplitPane v = panel.filesVSplitForTest();
                assertEquals(JSplitPane.VERTICAL_SPLIT, v.getOrientation());
                assertTrue(ancestor(panel.changesForTest(), v.getTopComponent()));
                assertTrue(ancestor(panel.messageForTest(), v.getBottomComponent()));
                assertTrue(ancestor(panel.commitButtonForTest(), v.getBottomComponent()));
            });
            shot(panel, 1000, 700, "issue-1630.png");
            shot(panel, 820, 640, "issue-1630-narrow.png");

            // 拖曳：分隔線往上拉，放開後記住提交區高度
            SwingUtilities.invokeAndWait(() -> {
                panel.setSize(1000, 700);
                Shots.layoutAll(panel);
                JSplitPane v = panel.filesVSplitForTest();
                int before = panel.commitHeight();
                v.setDividerLocation(Math.max(GitPanel.MIN_FILES_HEIGHT, v.getDividerLocation() - 60));
                Shots.layoutAll(panel);
                int after = panel.commitHeight();
                assertTrue("拉高提交區：" + before + " → " + after, after > before);
                panel.rememberCommitHeight();
                assertEquals(String.valueOf(GitPanel.clampCommitHeight(after)), store.get(GitToolsPrefs.COMMIT_HEIGHT));
            });
            shot(panel, 1000, 700, "issue-1630-dragged.png");
        } finally {
            panel.stop();
        }

        // 重新開啟：提交區沿用記住的高度
        int saved = Integer.parseInt(store.get(GitToolsPrefs.COMMIT_HEIGHT));
        GitPanel again = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> again.changeCountForTest() == 2);
            SwingUtilities.invokeAndWait(() -> {
                again.setSize(1000, 700);
                Shots.layoutAll(again);
                assertTrue("重開後提交區高度 " + again.commitHeight() + " 應接近 " + saved,
                        Math.abs(again.commitHeight() - saved) <= 2);
            });
        } finally {
            again.stop();
        }
    }

    @Test
    public void authorTwoLines() {
        String[] h = GitPanel.authorLines(new GitService.Author("王小明", "xm@c.tw", GitService.Author.Source.LOCAL));
        assertEquals("作者：王小明（專案設定）", h[0]);
        assertEquals("<xm@c.tw>", h[1]);
        String[] none = GitPanel.authorLines(new GitService.Author("", "", GitService.Author.Source.NONE));
        assertTrue(none[0], none[0].contains("尚未設定"));
    }

    @Test
    public void commitHeightClamp() {
        assertEquals(GitPanel.MIN_COMMIT_HEIGHT, GitPanel.clampCommitHeight(5));
        assertEquals(GitPanel.MAX_COMMIT_HEIGHT, GitPanel.clampCommitHeight(99999));
        assertEquals(200, GitPanel.clampCommitHeight(200));
    }

    private static void shot(GitPanel panel, int w, int h, String name) throws Exception {
        String out = System.getProperty("issue1630.shots");
        SwingUtilities.invokeAndWait(() -> {
            try {
                panel.setSize(w, h);
                Shots.layoutAll(panel);
                Shots.layoutAll(panel);
                BufferedImage img = WindowChrome.renderOffscreen(panel, w, h, ClassicBevel.FACE);
                Path dirOut = out == null || out.isEmpty() ? Paths.get("target", "shots-1630") : Paths.get(out);
                Files.createDirectories(dirOut);
                ImageIO.write(img, "png", dirOut.resolve(name).toFile());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** 按鈕有實際大小、在畫面上。 */
    static final class CandyButtonCheck {
        static void visible(Component b, String label) {
            assertTrue(label + " 應存在", b != null);
            assertTrue(label + " 應有寬度", b.getWidth() > 0 && b.getHeight() > 0);
            assertTrue(label + " 按鈕文字不該被截：" + b.getWidth() + " < " + b.getPreferredSize().width,
                    b.getWidth() >= b.getPreferredSize().width);
        }
    }
}
