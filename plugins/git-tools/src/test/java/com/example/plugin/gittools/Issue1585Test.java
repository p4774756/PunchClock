package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1585：分支篩選、stash 清單解析、apply／pop／drop、pop 衝突保留 stash。 */
public class Issue1585Test {

    static {
        System.setProperty("java.awt.headless", "true");
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static List<GitBranch> branches() {
        return Arrays.asList(GitBranch.local("main"), GitBranch.local("BAU-263-login"),
                GitBranch.local("feature/Search"), GitBranch.remote("origin/RE202602689-fix"),
                GitBranch.remote("origin/release/2.6.3"));
    }

    @Test
    public void filterLogic() {
        List<GitBranch> all = branches();
        assertEquals(all, GitBranchPicker.filterBranches(all, ""));
        assertEquals(all, GitBranchPicker.filterBranches(all, "   "));
        assertEquals(Arrays.asList("BAU-263-login", "origin/RE202602689-fix"),
                names(GitBranchPicker.filterBranches(all, "26")));
        assertEquals(Arrays.asList("BAU-263-login"), names(GitBranchPicker.filterBranches(all, "263")));
        assertEquals(Arrays.asList("feature/Search"), names(GitBranchPicker.filterBranches(all, "SEARCH")));
        assertEquals(Arrays.asList("BAU-263-login"), names(GitBranchPicker.filterBranches(all, "bau-263")));
        assertEquals(Arrays.asList("feature/Search", "origin/RE202602689-fix", "origin/release/2.6.3"),
                names(GitBranchPicker.filterBranches(all, "re")));
        assertTrue(GitBranchPicker.filterBranches(all, "zzz").isEmpty());
    }

    private static List<String> names(List<GitBranch> l) {
        List<String> n = new ArrayList<>();
        for (GitBranch b : l) {
            n.add(b.name);
        }
        return n;
    }

    @Test
    public void pickerFiltersLocalAndRemoteAndKeys() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            GitBranchPicker.PickerView v = GitBranchPicker.createPickerView(
                    Arrays.asList(GitBranch.local("main"), GitBranch.local("BAU-263-login"), GitBranch.local("dev")),
                    Arrays.asList(GitBranch.remote("origin/RE202602689-fix"), GitBranch.remote("origin/x")), "main");
            AtomicInteger changes = new AtomicInteger();
            v.onStateChange = changes::incrementAndGet;
            assertEquals(3, v.list.getModel().getSize());
            v.filter.setText("263");
            assertEquals(1, v.list.getModel().getSize());
            assertEquals("BAU-263-login", v.list.getSelectedValue().name);
            // 勾遠端後同樣適用
            v.setShowRemotes(true);
            assertEquals(1, v.list.getModel().getSize());
            v.filter.setText("26");
            assertEquals("origin/RE202602689-fix", v.list.getModel().getElementAt(1).name);
            assertEquals(2, v.list.getModel().getSize());
            // 無符合
            v.filter.setText("nope");
            assertEquals(0, v.list.getModel().getSize());
            assertEquals(null, v.list.getSelectedValue());
            assertTrue(v.panel.toString().length() > 0);
            assertTrue(changes.get() > 0);
            // 回復與上下鍵
            v.filter.setText("");
            assertEquals(5, v.list.getModel().getSize());
            v.moveSelection(1);
            int a = v.list.getSelectedIndex();
            v.moveSelection(1);
            assertEquals(a + 1, v.list.getSelectedIndex());
            v.moveSelection(-1);
            assertEquals(a, v.list.getSelectedIndex());
            for (int i = 0; i < 10; i++) {
                v.moveSelection(-1);
            }
            assertEquals(0, v.list.getSelectedIndex());
        });
    }

    // ---- stash ----

    @Test
    public void runnerWhitelistForStash() {
        ok("stash", "push", "-u", "-m", "x");
        ok("stash", "list", GitRunner.STASH_LIST_FORMAT);
        ok("stash", "apply", "stash@{0}");
        ok("stash", "pop", "stash@{12}");
        ok("stash", "drop", "stash@{3}");
        ok("stash", "show", "-p", "--no-color", "stash@{1}");
        ok("stash", "show", "-p", "--include-untracked", "--no-color", "stash@{1}");
        no("stash", "drop");
        no("stash", "drop", "stash@{0}", "stash@{1}");
        no("stash", "drop", "--all");
        no("stash", "clear");
        no("stash", "pop", "HEAD");
        no("stash", "apply", "--index", "stash@{0}");
        no("stash", "list", "--all");
        no("stash", "show", "-p", "stash@{1}");
        no("stash", "branch", "x", "stash@{0}");
    }

    private static void ok(String... a) {
        GitRunner.check(Arrays.asList(a));
    }

    private static void no(String... a) {
        try {
            GitRunner.check(Arrays.asList(a));
            fail("應拒絕 " + String.join(" ", a));
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void parseList() {
        String out = "stash@{0}\u001f1765000000\u001fOn main: 切換分支前暫存\n"
                + "stash@{1}\u001f1764000000\u001fWIP on feature/x: abc1234 做一半\n"
                + "garbage\n"
                + "stash@{2}\u001fnotanumber\u001fOn (no branch): detached\n";
        List<GitService.StashEntry> l = GitService.parseStashList(out);
        assertEquals(3, l.size());
        assertEquals("stash@{0}", l.get(0).ref);
        assertEquals("main", l.get(0).branch);
        assertEquals("切換分支前暫存", l.get(0).message);
        assertEquals(1765000000L, l.get(0).time);
        assertEquals(0, l.get(0).index());
        assertEquals("feature/x", l.get(1).branch);
        assertEquals("WIP：abc1234 做一半", l.get(1).message);
        assertEquals(2, l.get(2).index());
        assertEquals("(no branch)", l.get(2).branch);
        assertEquals(0L, l.get(2).time);
        assertTrue(GitService.parseStashList(null).isEmpty());
    }

    private Path repoWithTwoStashes() throws Exception {
        Path dir = tmp.newFolder("s").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "one\ntwo\n");
        write(dir, "b.txt", "b\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "b.txt", "b2\n");
        git(dir, "stash", "push", "-q", "-m", "first change");
        write(dir, "a.txt", "one\nTWO-stash\n");
        write(dir, "new.txt", "untracked\n");
        git(dir, "stash", "push", "-q", "-u", "-m", "second change");
        return dir;
    }

    @Test
    public void applyKeepsPopAndDropRemove() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repoWithTwoStashes();
        GitService s = new GitService();
        List<GitService.StashEntry> l = s.stashList(dir);
        assertEquals(2, l.size());
        assertEquals("second change", l.get(0).message);
        assertEquals("main", l.get(0).branch);
        assertEquals("first change", l.get(1).message);
        GitDiff d = s.stashDiff(dir, l.get(0));
        String all = d.lines.toString();
        assertTrue(all, all.contains("+TWO-stash"));
        assertTrue(all, all.contains("+untracked"));

        GitRunner.Result r = s.stashApply(dir, "stash@{0}");
        assertTrue(r.text(), r.ok());
        assertEquals(2, s.stashList(dir).size());
        assertTrue(Files.readString(dir.resolve("a.txt")).contains("TWO-stash"));
        git(dir, "checkout", "-q", "--", "a.txt");
        Files.delete(dir.resolve("new.txt"));

        r = s.stashPop(dir, "stash@{0}");
        assertTrue(r.text(), r.ok());
        assertEquals(1, s.stashList(dir).size());
        assertEquals("first change", s.stashList(dir).get(0).message);

        r = s.stashDrop(dir, "stash@{0}");
        assertTrue(r.text(), r.ok());
        assertTrue(s.stashList(dir).isEmpty());
        try {
            s.stashDrop(dir, "stash@{0}; rm");
            fail();
        } catch (java.io.IOException expected) {
            // ok
        }
    }

    @Test
    public void popConflictKeepsStash() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("c").toPath();
        git(dir, "init", "-q", "-b", "main");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "one\ntwo\nthree\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "a.txt", "one\nstash-side\nthree\n");
        git(dir, "stash", "push", "-q", "-m", "stash edit");
        write(dir, "a.txt", "one\ncommit-side\nthree\n");
        git(dir, "commit", "-q", "-am", "other edit");
        GitService s = new GitService();
        GitRunner.Result r = s.stashPop(dir, "stash@{0}");
        assertFalse(r.text(), r.ok());
        assertTrue(r.text(), r.text().contains("衝突"));
        assertTrue(r.text(), r.text().contains("仍保留"));
        assertEquals("衝突時 stash 必須保留", 1, s.stashList(dir).size());
        // apply 衝突也一樣
        git(dir, "checkout", "-q", "-f", "HEAD", "--", "a.txt");
        git(dir, "reset", "-q", "--hard");
        GitRunner.Result a = s.stashApply(dir, "stash@{0}");
        assertFalse(a.text(), a.ok());
        assertEquals(1, s.stashList(dir).size());
        // 工作區有會被蓋掉的變更
        git(dir, "reset", "-q", "--hard");
        write(dir, "a.txt", "dirty\n");
        GitRunner.Result o = s.stashPop(dir, "stash@{0}");
        assertFalse(o.text(), o.ok());
        assertTrue(o.text(), o.text().contains("仍保留"));
        assertEquals(1, s.stashList(dir).size());
    }

    @Test
    public void panelFlowWithConfirmOnDrop() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = repoWithTwoStashes();
        AtomicReference<String> store = new AtomicReference<>("");
        GitProjects projects = new GitProjects(store::get, store::set);
        projects.add(dir);
        GitPanel panel = new GitPanel(projects, new GitService());
        try {
            StashPanel sp = panel.stashForTest();
            SwingUtilities.invokeAndWait(() -> panel.tabsForTest().setSelectedIndex(3));
            GitHistoryTest.waitUntil(() -> sp.listForTest().getModel().getSize() == 2);
            AtomicInteger asked = new AtomicInteger();
            AtomicInteger answer = new AtomicInteger(0);
            SwingUtilities.invokeAndWait(() -> {
                sp.setConfirmer((parent, e) -> {
                    asked.incrementAndGet();
                    return answer.get() == 1;
                });
                assertTrue(sp.buttonForTest(StashPanel.DROP_LABEL).isEnabled());
            });
            GitHistoryTest.waitUntil(() -> sp.diffForTest().currentForTest() != null);
            // 取消刪除：不動
            SwingUtilities.invokeAndWait(() -> sp.buttonForTest(StashPanel.DROP_LABEL).doClick());
            assertEquals(1, asked.get());
            assertEquals(2, new GitService().stashList(dir).size());
            // 確認刪除
            answer.set(1);
            SwingUtilities.invokeAndWait(() -> sp.buttonForTest(StashPanel.DROP_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> sp.listForTest().getModel().getSize() == 1 && !sp.busyForTest());
            assertEquals(2, asked.get());
            // 套用並刪除（first change）
            SwingUtilities.invokeAndWait(() -> sp.buttonForTest(StashPanel.POP_LABEL).doClick());
            GitHistoryTest.waitUntil(() -> sp.listForTest().getModel().getSize() == 0 && !sp.busyForTest());
            // #1603 Windows 上 git 可能把工作區檔案轉成 CRLF，比對前統一成 LF
            assertEquals("b2\n", Files.readString(dir.resolve("b.txt")).replace("\r\n", "\n"));
            GitHistoryTest.waitUntil(() -> panel.logForTest().contains("已套用並刪除"));
            assertFalse(sp.buttonForTest(StashPanel.APPLY_LABEL).isEnabled());
        } finally {
            panel.stop();
        }
    }
}
