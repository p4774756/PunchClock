package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** #1569：專案清單與右側之間可左右拖曳，寬度記住，長名稱 tooltip。 */
public class Issue1569SplitTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void clampAndTooltip() {
        assertEquals(GitPanel.MIN_LEFT_WIDTH, GitPanel.clampLeftWidth(10));
        assertEquals(GitPanel.MAX_LEFT_WIDTH, GitPanel.clampLeftWidth(5000));
        assertEquals(200, GitPanel.clampLeftWidth(200));
        Path proj = Paths.get("/home/u/teap-eapp-back-management");
        String tip = GitPanel.projectTooltip(proj);
        assertTrue(tip, tip.contains("teap-eapp-back-management</b>"));
        // #1603 Windows 的路徑分隔是反斜線，用實際的 Path 字串比對
        assertTrue(tip, tip.contains(proj.toString() + "</html>"));
        // #1603 Windows 檔名不能含 < >，直接測跳脫函式
        assertEquals("a&lt;b&gt;", GitPanel.escapeHtml("a<b>"));
    }

    @Test
    public void prefsIntParsing() {
        GitToolsPrefs p = GitToolsPrefs.memory();
        assertEquals(7, p.getInt("k", 7));
        p.put("k", "oops");
        assertEquals(7, p.getInt("k", 7));
        p.putInt("k", 42);
        assertEquals(42, p.getInt("k", 7));
    }

    @Test
    public void dragWidthIsRememberedAndShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path a = tmp.newFolder("teap-eapp-back-management-service").toPath();
        GitHistoryTest.git(a, "init", "-q");
        GitHistoryTest.config(a);
        GitHistoryTest.write(a, "a.txt", "a\n");
        GitHistoryTest.git(a, "add", ".");
        GitHistoryTest.git(a, "commit", "-q", "-m", "init");
        Path b = tmp.newFolder("syshelper-tools").toPath();
        GitHistoryTest.git(b, "init", "-q");

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(a);
        projects.add(b);
        Map<String, String> map = new HashMap<>();
        GitToolsPrefs prefs = GitToolsPrefs.memory(map);

        GitPanel first = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> first.pathLabelForTest().fullText().startsWith("目錄："));
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Shots.write(first, 820, 480, "1569", "1-default.png");
                    JSplitPane split = first.splitForTest();
                    assertEquals(GitPanel.DEFAULT_LEFT_WIDTH, split.getDividerLocation());
                    assertTrue(split.getDividerSize() >= 6);
                    // 模擬拖曳：移動分隔線後放開
                    split.setDividerLocation(300);
                    first.rememberLeftWidth();
                    Shots.write(first, 820, 480, "1569", "2-dragged-wide.png");
                    // 拖不到看不見：右側保有最小寬度
                    // 拖曳範圍受最小寬度限制（拖曳時 Swing 依這兩個值夾住分隔線）
                    assertTrue("右側可被擠掉：" + split.getMaximumDividerLocation(),
                            split.getMaximumDividerLocation() <= 820 - GitPanel.MIN_RIGHT_WIDTH);
                    assertTrue("左側可被擠掉：" + split.getMinimumDividerLocation(),
                            split.getMinimumDividerLocation() >= GitPanel.MIN_LEFT_WIDTH);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            first.stop();
        }
        assertEquals("300", map.get(GitToolsPrefs.LEFT_WIDTH));

        GitPanel second = new GitPanel(projects, new GitService(), null, prefs);
        try {
            GitHistoryTest.waitUntil(() -> second.pathLabelForTest().fullText().startsWith("目錄："));
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Shots.write(second, 820, 480, "1569", "3-reopened.png");
                    assertEquals(300, second.splitForTest().getDividerLocation());
                    NightTheme.apply(second);
                    Shots.write(second, 820, 480, "1569", "4-reopened-night.png");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            second.stop();
        }
    }
}
