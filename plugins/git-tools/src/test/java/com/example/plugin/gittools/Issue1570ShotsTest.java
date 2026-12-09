package com.example.plugin.gittools;

import com.example.ui.NightTheme;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** #1570：差異檢視、勾選 commit、push、作者列與設定框的離線截圖（含選取列與夜間主題）。 */
public class Issue1570ShotsTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int W = 1040;
    private static final int H = 700;

    interface EdtJob {
        void run() throws Exception;
    }

    private static void edt(EdtJob r) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static int indexOf(ChangeList l, String path) {
        for (int i = 0; i < l.getModel().getSize(); i++) {
            if (l.getModel().getElementAt(i).newPath().equals(path)) {
                return i;
            }
        }
        throw new AssertionError("找不到 " + path);
    }

    @Test
    public void statusDiffCommitPushShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path bare = tmp.newFolder("origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path dir = tmp.getRoot().toPath().resolve("teap-eapp-back");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), dir.toString());
        GitHistoryTest.config(dir);
        git(dir, "checkout", "-q", "-b", "main");
        Files.createDirectories(dir.resolve("src/main/java/demo"));
        write(dir, "src/main/java/demo/OrderService.java", String.join("\n",
                "package demo;", "", "public class OrderService {", "    private final int limit = 10;", "",
                "    public String title() {", "        return \"訂單查詢\";", "    }", "",
                "    public int total(int a, int b) {", "        return a + b;", "    }", "}", ""));
        write(dir, "README.md", "# 範例專案\n\n說明文件\n");
        write(dir, "old-notes.txt", "要刪掉的檔案\n");
        Files.write(dir.resolve("form.pdf"), new byte[] {'%', 'P', 'D', 'F', '-', '1', '.', '4', 0, 1, 2, 3, 4, 5});
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        git(dir, "push", "-q", "-u", "origin", "main");
        // 變更：修改（含中文）、已暫存、未追蹤、二進位、刪除
        write(dir, "src/main/java/demo/OrderService.java", String.join("\n",
                "package demo;", "", "public class OrderService {", "    private final int limit = 20;", "",
                "    public String title() {", "        return \"訂單查詢（新版）\";", "    }", "",
                "    public int total(int a, int b) {", "        return a + b;", "    }", "",
                "    public int total(int a, int b, int c) {", "        return a + b + c;", "    }", "}", ""));
        write(dir, "README.md", "# 範例專案\n\n說明文件，補上安裝步驟\n");
        git(dir, "add", "README.md");
        Files.createDirectories(dir.resolve("docs"));
        write(dir, "docs/新功能說明.txt", "第一行：新功能\n第二行：使用方式\n第三行：注意事項\n");
        Files.write(dir.resolve("form.pdf"), new byte[] {'%', 'P', 'D', 'F', '-', '1', '.', '5', 0, 9, 9, 9});
        Files.delete(dir.resolve("old-notes.txt"));

        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            GitHistoryTest.waitUntil(() -> panel.changeCountForTest() == 5);
            ChangeList list = panel.changesForTest();
            DiffView diff = panel.diffForTest();
            // 預設：沒勾、沒訊息 → commit 不能按；push 沒有領先也不能按
            edt(() -> {
                assertFalse(panel.commitButtonForTest().isEnabled());
                assertFalse(panel.pushButtonForTest().isEnabled());
                assertTrue(panel.authorLabelForTest().getText(), panel.authorLabelForTest().getText().contains("專案設定"));
            });
            // 修改檔：差異＋選取列
            edt(() -> {
                list.toggle(indexOf(list, "src/main/java/demo/OrderService.java"));
                list.toggle(indexOf(list, "docs/新功能說明.txt"));
                list.setSelectedIndex(indexOf(list, "src/main/java/demo/OrderService.java"));
            });
            GitHistoryTest.waitUntil(() -> diff.currentForTest() != null
                    && diff.currentForTest().title.contains("OrderService"));
            edt(() -> {
                assertTrue(diff.titleForTest(), diff.titleForTest().contains("+6 −2"));
                diff.listForTest().setSelectedIndices(new int[] {5, 6, 7});
                Shots.write(panel, W, H, "1570", "01-modified-diff-selected.png");
            });
            // 未追蹤
            edt(() -> list.setSelectedIndex(indexOf(list, "docs/新功能說明.txt")));
            GitHistoryTest.waitUntil(() -> diff.currentForTest() != null
                    && diff.currentForTest().title.contains("新功能說明"));
            edt(() -> {
                assertEquals(3, diff.currentForTest().count(GitDiff.Kind.ADD));
                Shots.write(panel, W, H, "1570", "02-untracked.png");
            });
            // 二進位
            edt(() -> list.setSelectedIndex(indexOf(list, "form.pdf")));
            GitHistoryTest.waitUntil(() -> diff.currentForTest() != null && diff.currentForTest().binary);
            edt(() -> Shots.write(panel, W, H, "1570", "03-binary.png"));
            // 已暫存
            edt(() -> list.setSelectedIndex(indexOf(list, "README.md")));
            GitHistoryTest.waitUntil(() -> diff.currentForTest() != null
                    && diff.currentForTest().title.contains("README"));
            edt(() -> Shots.write(panel, W, H, "1570", "04-staged.png"));
            // 作者列：全域設定（模擬）
            edt(() -> {
                panel.setAuthorForTest(new GitService.Author("王小明", "ming@example.com", GitService.Author.Source.GLOBAL));
                panel.messageForTest().setText("訂單服務：新增三個數字的加總");
                assertTrue(panel.commitButtonForTest().isEnabled());
                assertTrue(panel.commitPushButtonForTest().isEnabled());
                Shots.write(panel, W, H, "1570", "05-author-global-ready.png");
            });
            // 設定框
            edt(() -> {
                AuthorDialog.Form f = new AuthorDialog.Form(
                        new GitService.Author("王小明", "ming@example.com", GitService.Author.Source.GLOBAL), false);
                JPanel wrap = new JPanel(new java.awt.BorderLayout());
                wrap.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
                wrap.add(f.panel);
                Shots.write(wrap, 460, 150, "1570", "06-author-dialog.png");
                AuthorDialog.Form f2 = new AuthorDialog.Form(
                        new GitService.Author(null, null, GitService.Author.Source.NONE), true);
                JPanel wrap2 = new JPanel(new java.awt.BorderLayout());
                wrap2.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));
                wrap2.add(f2.panel);
                Shots.write(wrap2, 460, 150, "1570", "07-author-dialog-before-commit.png");
            });
            // 作者未設定 → commit 前先問；這裡回答一組專案作者
            AtomicInteger asked = new AtomicInteger();
            edt(() -> {
                panel.setAuthorForTest(new GitService.Author(null, null, GitService.Author.Source.NONE));
                panel.setAuthorAskerForTest((parent, cur, before) -> {
                    asked.incrementAndGet();
                    assertTrue(before);
                    return new String[] {"專案作者", "proj@example.com"};
                });
                panel.doCommit(false);
            });
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("commit 完成") && !panel.busyForTest()
                    && panel.changeCountForTest() == 3);
            GitHistoryTest.waitUntil(() -> panel.unpushedForTest() == 1);
            edt(() -> {
                assertEquals(1, asked.get());
                assertTrue(panel.authorLabelForTest().getText(), panel.authorLabelForTest().getText().contains("專案作者"));
                assertTrue(panel.authorLabelForTest().getText().contains("專案設定"));
                assertTrue(panel.pushButtonForTest().isEnabled());
                assertEquals("push（1）", panel.pushButtonForTest().getText());
                Shots.write(panel, W, H, "1570", "08-commit-done-push-1.png");
            });
            String author = Issue1570Test.run(dir, "git", "log", "-1", "--format=%an <%ae>");
            assertEquals("專案作者 <proj@example.com>", author.trim());
            // push 成功
            edt(panel::doPush);
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("push 完成") && !panel.busyForTest()
                    && panel.unpushedForTest() == 0);
            edt(() -> {
                assertFalse(panel.pushButtonForTest().isEnabled());
                Shots.write(panel, W, H, "1570", "09-push-done.png");
            });
            // push 被拒：另一份 clone 先推
            Path other = tmp.getRoot().toPath().resolve("other");
            git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), other.toString());
            GitHistoryTest.config(other);
            write(other, "other.txt", "x\n");
            git(other, "add", ".");
            git(other, "commit", "-q", "-m", "other");
            git(other, "push", "-q");
            edt(() -> {
                ChangeList l = panel.changesForTest();
                l.toggle(indexOf(l, "README.md"));
                panel.messageForTest().setText("README：安裝步驟");
                panel.doCommit(true);
            });
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("push 被拒") && !panel.busyForTest());
            GitHistoryTest.waitUntil(() -> panel.unpushedForTest() == 1);
            edt(() -> Shots.write(panel, W, H, "1570", "10-push-rejected.png"));
            // 夜間主題＋選取列（刪除檔：整份紅底）
            edt(() -> {
                ChangeList l = panel.changesForTest();
                l.toggle(indexOf(l, "old-notes.txt"));
                l.setSelectedIndex(indexOf(l, "old-notes.txt"));
            });
            GitHistoryTest.waitUntil(() -> diff.currentForTest() != null
                    && diff.currentForTest().title.contains("old-notes"));
            edt(() -> {
                diff.listForTest().setSelectedIndices(new int[] {diff.listForTest().getModel().getSize() - 1});
                NightTheme.apply(panel);
                Shots.write(panel, W, H, "1570", "11-night-selected.png");
            });
        } finally {
            panel.stop();
        }
    }

    @Test
    public void historyDiffShots() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("hist").toPath();
        GitHistoryTest.mergedRepo(dir);
        write(dir, "a.txt", "one\n二\nthree\nfour\n");
        write(dir, "新增.txt", "新檔案\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "更新說明並新增檔案");
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            GitHistoryTest.waitUntil(() -> panel.branchTextForTest().startsWith("目前分支"));
            GitHistoryPanel h = panel.historyForTest();
            edt(() -> panel.tabsForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.rowCountForTest() >= 3 && !h.loadingForTest());
            edt(() -> h.selectRowForTest(0));
            GitHistoryTest.waitUntil(() -> h.fileListForTest().getModel().getSize() == 2
                    && h.diffForTest().currentForTest() != null);
            edt(() -> Shots.write(panel, W, H, "1570", "12-history-file-diff.png"));
            edt(() -> h.fileListForTest().setSelectedIndex(1));
            GitHistoryTest.waitUntil(() -> h.diffForTest().currentForTest() != null
                    && h.diffForTest().currentForTest().title.contains("新增.txt"));
            edt(() -> {
                h.diffForTest().listForTest().setSelectedIndex(2);
                Shots.write(panel, W, H, "1570", "13-history-second-file-selected.png");
            });
            // 找一個 merge commit，差異對第一個 parent
            int merge = -1;
            for (int i = 0; i < h.rowCountForTest(); i++) {
                if (h.rowForTest(i).commit.isMerge()) {
                    merge = i;
                    break;
                }
            }
            assertTrue("沒有 merge commit", merge >= 0);
            int m = merge;
            edt(() -> h.selectRowForTest(m));
            GitHistoryTest.waitUntil(() -> h.detailForTest().contains("第一個父 commit")
                    && h.diffForTest().currentForTest() != null);
            edt(() -> {
                NightTheme.apply(panel);
                Shots.write(panel, W, H, "1570", "14-history-merge-night.png");
            });
        } finally {
            panel.stop();
        }
    }
}
