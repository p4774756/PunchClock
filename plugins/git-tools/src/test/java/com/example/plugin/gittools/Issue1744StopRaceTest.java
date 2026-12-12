package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** #1744：GitHistoryPanel.stop() 之後才觸發的載入／選取，不能因為 executor 已關閉而丟 RejectedExecutionException。 */
public class Issue1744StopRaceTest {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void actionsAfterStopAreIgnoredQuietly() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("repo").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");

        GitHistoryPanel panel = new GitHistoryPanel(new GitService(), h -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> panel.setProject(dir));
        GitHistoryTest.waitUntil(() -> !panel.loadingForTest() && panel.rowCountForTest() == 1);

        panel.stop();

        AtomicReference<Throwable> thrown = new AtomicReference<>();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                panel.reload();
                panel.setProject(dir);
                panel.onlyCurrentForTest().doClick();
                panel.scrollToBottomForTest();
            } catch (Throwable t) {
                thrown.set(t);
            }
        });
        assertNull("stop() 之後重新載入不該丟例外：" + thrown.get(), thrown.get());
        // 已關閉就不再排載入，也不會卡在「讀取中」
        assertEquals(false, panel.loadingForTest());
    }

    @Test
    public void selectingCommitAfterStopDoesNotThrow() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("repo2").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "a\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");

        GitHistoryPanel panel = new GitHistoryPanel(new GitService(), h -> { });
        javax.swing.SwingUtilities.invokeAndWait(() -> panel.setProject(dir));
        GitHistoryTest.waitUntil(() -> !panel.loadingForTest() && panel.rowCountForTest() == 1);

        panel.stop();

        AtomicReference<Throwable> thrown = new AtomicReference<>();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                panel.selectRowForTest(0);
            } catch (Throwable t) {
                thrown.set(t);
            }
        });
        assertNull("stop() 之後選取 commit 不該丟例外：" + thrown.get(), thrown.get());
    }
}
