package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1921：歷史分頁右鍵「複製訊息」「複製 hash」、Ctrl/Cmd+C，以及下方詳細資訊可選取。 */
public class Issue1921HistoryCopyTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String BODY = "多行訊息的標題\n\n內文第一行\n內文第二行：中文";

    private Path repo() throws Exception {
        Path d = tmp.newFolder("repo").toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "a.txt", "a1\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "第一筆");
        GitHistoryTest.write(d, "a.txt", "a2\n");
        git(d, "commit", "-q", "-am", BODY);
        return d;
    }

    private GitPanel panel(Path dir) {
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        return new GitPanel(projects, new GitService(), null, GitToolsPrefs.memory(new HashMap<>()));
    }

    private static JMenuItem item(JPopupMenu p, String label) {
        for (Component c : p.getComponents()) {
            if (c instanceof JMenuItem && label.equals(((JMenuItem) c).getText())) {
                return (JMenuItem) c;
            }
        }
        return null;
    }

    private static int rowOf(GitHistoryPanel h, String subject) {
        for (int i = 0; i < h.rowCountForTest(); i++) {
            if (subject.equals(h.rowForTest(i).commit.subject)) {
                return i;
            }
        }
        return -1;
    }

    @Test
    public void copyMessageAndHash() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path d = repo();
        GitPanel panel = panel(d);
        List<String> clip = new ArrayList<>();
        try {
            GitHistoryTest.waitUntil(() -> panel.branchTextForTest().startsWith("目前分支"));
            GitHistoryPanel h = panel.historyForTest();
            SwingUtilities.invokeAndWait(() -> panel.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 2 && !h.loadingForTest());
            SwingUtilities.invokeAndWait(() -> h.setClipboardForTest(clip::add));

            JPopupMenu popup = h.popupForTest();
            JMenuItem copyMsg = item(popup, GitHistoryPanel.COPY_MESSAGE_LABEL);
            JMenuItem copyHash = item(popup, GitHistoryPanel.COPY_HASH_LABEL);
            assertTrue("選單要有「複製訊息」", copyMsg != null);
            assertTrue("選單要有「複製 hash」", copyHash != null);
            assertTrue("原本的「切到這個 commit」要保留", item(popup, GitHistoryPanel.CHECKOUT_LABEL) != null);

            // 右鍵按在多行訊息那一列：先選別列，確認右鍵會改選到該列
            AtomicReference<Integer> target = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                int row = rowOf(h, "多行訊息的標題");
                target.set(row);
                h.selectRowForTest(row == 0 ? 1 : 0);
                Rectangle r = h.tableForTest().getCellRect(row, 2, true);
                int x = r.x + 5;
                int y = r.y + r.height / 2;
                try {
                h.tableForTest().dispatchEvent(new MouseEvent(h.tableForTest(), MouseEvent.MOUSE_PRESSED,
                        System.currentTimeMillis(), InputEvent.BUTTON3_DOWN_MASK, x, y, 1, true, MouseEvent.BUTTON3));
                h.tableForTest().dispatchEvent(new MouseEvent(h.tableForTest(), MouseEvent.MOUSE_RELEASED,
                        System.currentTimeMillis(), InputEvent.BUTTON3_DOWN_MASK, x, y, 1, true, MouseEvent.BUTTON3));
                } catch (java.awt.IllegalComponentStateException notShowing) {
                    // 離線沒有顯示視窗時，選單 show() 會失敗；選取列發生在 show() 之前
                }
                assertEquals("右鍵要選取該列", row, h.tableForTest().getSelectedRow());
            });
            popup.setVisible(false);
            String hash = h.rowForTest(target.get()).commit.hash;
            assertEquals(40, hash.length());

            // 詳細資訊還沒讀完也要能複製完整訊息（背景讀取）
            SwingUtilities.invokeAndWait(copyMsg::doClick);
            GitHistoryTest.waitUntil(() -> !clip.isEmpty());
            assertEquals(BODY, clip.get(0).trim());

            SwingUtilities.invokeAndWait(copyHash::doClick);
            assertEquals(2, clip.size());
            assertEquals(hash, clip.get(1));

            // 詳細資訊載入後（走快取）
            GitHistoryTest.waitUntil(() -> h.detailForTest().contains("內文第二行"));
            SwingUtilities.invokeAndWait(copyMsg::doClick);
            GitHistoryTest.waitUntil(() -> clip.size() >= 3);
            assertEquals(BODY, clip.get(2).trim());

            // Ctrl/Cmd+C
            SwingUtilities.invokeAndWait(() -> {
                int mask = GitHistoryPanel.menuShortcutMask();
                javax.swing.KeyStroke ks = javax.swing.KeyStroke.getKeyStroke(KeyEvent.VK_C, mask);
                Object action = h.tableForTest().getInputMap(JComponent.WHEN_FOCUSED).get(ks);
                assertEquals("gitHistoryCopyMessage", action);
                h.tableForTest().getActionMap().get(action).actionPerformed(
                        new ActionEvent(h.tableForTest(), 0, "copy"));
            });
            GitHistoryTest.waitUntil(() -> clip.size() >= 4);
            assertEquals(BODY, clip.get(3).trim());

            // 下方詳細資訊：唯讀但可選取
            SwingUtilities.invokeAndWait(() -> {
                javax.swing.text.JTextComponent area = h.detailAreaForTest();
                assertFalse(area.isEditable());
                assertTrue(area.isEnabled());
                area.selectAll();
                assertTrue(area.getSelectedText().contains("作者："));
                assertTrue(area.getSelectedText().contains(hash));
            });
        } finally {
            panel.stop();
        }
    }
}
