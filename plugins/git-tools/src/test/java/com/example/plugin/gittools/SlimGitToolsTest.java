package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.AbstractButton;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 精簡後的 Git 外掛：只留專案清單、Patch、清理瘦身；狀態與操作、歷史、建置指令、暫存都已拿掉。 */
public class SlimGitToolsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static List<String> texts(Component c) {
        List<String> out = new ArrayList<>();
        if (c instanceof AbstractButton) {
            out.add(((AbstractButton) c).getText());
        } else if (c instanceof javax.swing.JLabel) {
            out.add(((javax.swing.JLabel) c).getText());
        }
        if (c instanceof JTabbedPane) {
            JTabbedPane t = (JTabbedPane) c;
            for (int i = 0; i < t.getTabCount(); i++) {
                out.add(t.getTitleAt(i));
            }
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                out.addAll(texts(k));
            }
        }
        return out;
    }

    private static boolean ancestor(Component c, Component anc) {
        for (Component p = c; p != null; p = p.getParent()) {
            if (p == anc) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void onlyPatchAndCleanupTabsRemain() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("PunchClock").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        GitHistoryTest.write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
        try {
            GitHistoryTest.waitUntil(() -> panel.pathLabelForTest().fullText().startsWith("目錄：") && !panel.busyForTest());
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = panel.tabsForTest();
                assertEquals(2, tabs.getTabCount());
                assertEquals("Patch", tabs.getTitleAt(0));
                assertEquals("清理瘦身", tabs.getTitleAt(1));
                assertEquals("Patch 預設選取", 0, tabs.getSelectedIndex());
                List<String> all = texts(panel);
                for (String gone : new String[] {"狀態與操作", "歷史", "建置指令", "暫存", "fetch 全部", "fetch 本分支",
                        "pull", "push", "切換分支…", "建立分支…", "合併分支…", "刪除分支…", "commit", "commit 並 push",
                        "全選", "捨棄所選變更"}) {
                    assertFalse("應該已移除：" + gone, all.contains(gone));
                }
                for (String kept : new String[] {"新增專案…", "移除", "複製", "開啟資料夾", "Git 路徑…", "匯出未提交變更",
                        "包含未追蹤檔", "套用 patch…", "匯出 commit", "清理瘦身…"}) {
                    assertTrue("應該保留：" + kept, all.contains(kept));
                }
                Component patch = tabs.getComponentAt(0);
                assertTrue(ancestor(panel.buttonForTest(GitPanel.EXPORT_WORK_LABEL), patch));
                assertTrue(ancestor(panel.buttonForTest(GitPanel.APPLY_LABEL), patch));
                assertTrue(ancestor(panel.buttonForTest(GitPanel.EXPORT_COMMIT_LABEL), patch));
                assertTrue(ancestor(panel.includeUntrackedForTest(), patch));
                assertTrue(ancestor(panel.commitFieldForTest(), patch));
                assertTrue(ancestor(panel.cleanupButtonForTest(), tabs.getComponentAt(1)));
                assertNotNull(panel.outputForTest());
                assertTrue(ancestor(panel.outputForTest(), panel));
                assertTrue(panel.pathLabelForTest().fullText().contains(dir.toString()));
                for (String t : all) {
                    assertFalse("畫面文字不能出現打卡", t != null && t.contains("打卡"));
                }
            });
        } finally {
            panel.stop();
        }
    }

    @Test
    public void pluginNameAndTooltipDescribePatchAndCleanup() {
        GitToolsPlugin plugin = new GitToolsPlugin();
        assertEquals("git-tools", plugin.id());
        assertTrue(plugin.tooltip(), plugin.tooltip().contains("patch") || plugin.tooltip().contains("Patch"));
        assertTrue(plugin.tooltip(), plugin.tooltip().contains("清理"));
        for (String gone : new String[] {"歷史", "commit", "push", "Maven", "fetch"}) {
            assertFalse(gone, plugin.tooltip().contains(gone));
        }
    }
}
