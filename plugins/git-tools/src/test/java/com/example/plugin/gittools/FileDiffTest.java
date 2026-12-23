package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** git-tools 1.16.0：Patch 分頁「查看改動」——各種變更檔案的差異內容與視窗的過期結果保護。 */
public class FileDiffTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final GitService svc = new GitService();

    @Before
    public void needGit() {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
    }

    private Path repo() throws Exception {
        Path d = tmp.newFolder().toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        GitHistoryTest.write(d, "a.txt", "1\n2\n3\n");
        GitHistoryTest.write(d, "del.txt", "bye\n");
        GitHistoryTest.write(d, "old-name.txt", "same content\nline two\n");
        GitHistoryTest.write(d, "both.txt", "x\ny\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        return d;
    }

    private GitStatus.Change find(Path d, String path) throws Exception {
        for (GitStatus.Change c : svc.changedFiles(d)) {
            if (c.newPath().equals(path)) {
                return c;
            }
        }
        throw new AssertionError("找不到變更檔案 " + path + "：" + svc.changedFiles(d));
    }

    private static String text(GitDiff d) {
        StringBuilder sb = new StringBuilder();
        for (GitDiff.Line l : d.lines) {
            sb.append(l).append('\n');
        }
        return sb.toString();
    }

    @Test
    public void modifiedUnstaged() throws Exception {
        Path d = repo();
        GitHistoryTest.write(d, "a.txt", "1\n二\n3\n");
        GitStatus.Change c = find(d, "a.txt");
        assertFalse(c.staged());
        GitDiff diff = svc.workingDiff(d, c);
        String t = text(diff);
        assertTrue(t, t.contains("-2"));
        assertTrue(t, t.contains("+二"));
        assertFalse(t, t.contains("已暫存的變更"));
        assertEquals("已修改", DiffView.statusText(c));
    }

    @Test
    public void stagedOnly() throws Exception {
        Path d = repo();
        GitHistoryTest.write(d, "a.txt", "1\n2\n3\n4\n");
        git(d, "add", "a.txt");
        GitStatus.Change c = find(d, "a.txt");
        assertTrue(c.staged());
        assertFalse(c.unstaged());
        String t = text(svc.workingDiff(d, c));
        assertTrue(t, t.contains("+4"));
        assertEquals("已暫存修改", DiffView.statusText(c));
    }

    @Test
    public void stagedAndUnstagedBothShown() throws Exception {
        Path d = repo();
        GitHistoryTest.write(d, "both.txt", "x\nY\n");
        git(d, "add", "both.txt");
        GitHistoryTest.write(d, "both.txt", "x\nY\nz\n");
        GitStatus.Change c = find(d, "both.txt");
        assertTrue(c.staged() && c.unstaged());
        String t = text(svc.workingDiff(d, c));
        assertTrue(t, t.contains("已暫存的變更"));
        assertTrue(t, t.contains("未暫存的變更"));
        assertTrue(t, t.contains("+Y"));
        assertTrue(t, t.contains("+z"));
        assertTrue(DiffView.statusText(c), DiffView.statusText(c).contains("已暫存＋未暫存"));
    }

    @Test
    public void untrackedTextAndBinary() throws Exception {
        Path d = repo();
        Files.createDirectories(d.resolve("new"));
        GitHistoryTest.write(d, "new/說明.txt", "新的一行\n第二行\n");
        Files.write(d.resolve("bin.dat"), new byte[] {1, 2, 0, 3});
        GitStatus.Change c = find(d, "new/說明.txt");
        assertTrue(c.untracked());
        GitDiff diff = svc.workingDiff(d, c);
        String t = text(diff);
        assertTrue(t, t.contains("+新的一行"));
        assertEquals(2, diff.count(GitDiff.Kind.ADD));
        assertEquals("未追蹤", DiffView.statusText(c));
        GitDiff b = svc.workingDiff(d, find(d, "bin.dat"));
        assertTrue(b.binary);
    }

    @Test
    public void deletedFile() throws Exception {
        Path d = repo();
        Files.delete(d.resolve("del.txt"));
        GitStatus.Change c = find(d, "del.txt");
        GitDiff diff = svc.workingDiff(d, c);
        String t = text(diff);
        assertTrue(t, t.contains("-bye"));
        assertEquals(1, diff.count(GitDiff.Kind.DEL));
        assertEquals("已刪除", DiffView.statusText(c));
    }

    @Test
    public void renamedFile() throws Exception {
        Path d = repo();
        git(d, "mv", "old-name.txt", "new-name.txt");
        GitHistoryTest.write(d, "new-name.txt", "same content\nline two\nline three\n");
        git(d, "add", "new-name.txt");
        GitStatus.Change c = find(d, "new-name.txt");
        assertTrue(c.renamed());
        GitDiff diff = svc.workingDiff(d, c);
        String t = text(diff);
        assertTrue(t, t.contains("rename from old-name.txt"));
        assertTrue(t, t.contains("+line three"));
        assertEquals("old-name.txt → new-name.txt", DiffView.pathText(c));
        assertTrue(DiffView.statusText(c), DiffView.statusText(c).contains("重新命名"));
    }

    @Test
    public void largeDiffIsCappedInView() throws Exception {
        Path d = repo();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DiffView.MAX_SHOW_LINES + 500; i++) {
            sb.append("line ").append(i).append('\n');
        }
        GitHistoryTest.write(d, "big.txt", sb.toString());
        GitStatus.Change c = find(d, "big.txt");
        GitDiff diff = svc.workingDiff(d, c);
        DiffView[] v = new DiffView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new DiffView();
            v[0].showChange(c, diff);
        });
        String shown = v[0].plainTextForTest();
        assertTrue(shown.contains("已截斷"));
        assertTrue(v[0].subtitleForTest(), v[0].subtitleForTest().contains("已截斷"));
        assertTrue(shown.split("\n").length <= DiffView.MAX_SHOW_LINES + 2);
    }

    @Test
    public void viewShowsBinaryMessageAndHeader() throws Exception {
        Path d = repo();
        Files.write(d.resolve("bin.dat"), new byte[] {1, 2, 0, 3});
        GitStatus.Change c = find(d, "bin.dat");
        GitDiff diff = svc.workingDiff(d, c);
        DiffView[] v = new DiffView[1];
        SwingUtilities.invokeAndWait(() -> {
            v[0] = new DiffView();
            v[0].showChange(c, diff);
        });
        assertEquals("bin.dat", v[0].titleForTest());
        assertTrue(v[0].subtitleForTest(), v[0].subtitleForTest().contains("未追蹤"));
        assertTrue(v[0].plainTextForTest(), v[0].plainTextForTest().contains(DiffView.BINARY_TEXT));
        assertFalse(v[0].paneForTest().isEditable());
    }

    /** 快速換選檔案：先送出的慢請求後回來時，不能蓋掉後面選的檔案。 */
    @Test
    public void staleResultIsIgnored() throws Exception {
        Path d = repo();
        GitHistoryTest.write(d, "a.txt", "1\n二\n3\n");
        GitHistoryTest.write(d, "slow.txt", "slow\n");
        GitStatus.Change slow = find(d, "slow.txt");
        GitStatus.Change fast = find(d, "a.txt");
        CountDownLatch release = new CountDownLatch(1);
        FileDiffLoader[] dlg = new FileDiffLoader[1];
        SwingUtilities.invokeAndWait(() -> dlg[0] = new FileDiffLoader(new DiffView(), (dir, c) -> {
            if (c.newPath().equals("slow.txt")) {
                release.await(10, TimeUnit.SECONDS);
            }
            return svc.workingDiff(dir, c);
        }));
        try {
            SwingUtilities.invokeAndWait(() -> {
                dlg[0].show(d, slow);
                dlg[0].show(d, fast);
            });
            GitHistoryTest.waitUntil(() -> "a.txt".equals(dlg[0].view.titleForTest()));
            release.countDown();
            Thread.sleep(600);
            SwingUtilities.invokeAndWait(() -> { });
            assertEquals("a.txt", dlg[0].view.titleForTest());
            assertNotNull(dlg[0].view.currentForTest());
            assertTrue(dlg[0].view.plainTextForTest().contains("+ 二"));
        } finally {
            release.countDown();
            SwingUtilities.invokeAndWait(() -> dlg[0].shutdown());
        }
    }

    @Test
    public void noSelectionShowsHint() throws Exception {
        FileDiffLoader[] dlg = new FileDiffLoader[1];
        SwingUtilities.invokeAndWait(() -> {
            dlg[0] = new FileDiffLoader(new DiffView(), svc::workingDiff);
            dlg[0].show(tmp.getRoot().toPath(), null);
        });
        try {
            assertTrue(dlg[0].view.titleForTest(), dlg[0].view.titleForTest().contains("選一個檔案"));
        } finally {
            SwingUtilities.invokeAndWait(() -> dlg[0].shutdown());
        }
    }
}
