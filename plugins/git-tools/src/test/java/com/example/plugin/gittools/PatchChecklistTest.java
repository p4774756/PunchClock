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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** git-tools 1.13.0：Patch 分頁的變更檔案勾選清單、只匯出勾選的檔案、專案暱稱。 */
public class PatchChecklistTest {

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

    private Path repo(String name) throws Exception {
        Path d = tmp.newFolder(name).toPath();
        git(d, "init", "-q", "-b", "main");
        GitHistoryTest.config(d);
        return d;
    }

    private static void write(Path d, String name, String text) throws Exception {
        Path f = d.resolve(name);
        Files.createDirectories(f.getParent());
        Files.write(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String indexState(Path d) throws Exception {
        Process p = new ProcessBuilder("git", "ls-files", "-s").directory(d.toFile()).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return s;
    }

    private static List<GitStatus.Change> pick(List<GitStatus.Change> all, String... paths) {
        List<GitStatus.Change> out = new ArrayList<>();
        for (GitStatus.Change c : all) {
            for (String p : paths) {
                if (c.newPath().equals(p)) {
                    out.add(c);
                }
            }
        }
        assertEquals("找不到要勾選的檔案", paths.length, out.size());
        return out;
    }

    /** 把 repo 還原成乾淨狀態，確認 patch 能 git apply --check 通過，再真的套用。 */
    private void assertAppliesCleanly(Path d, String patch) throws Exception {
        Path pf = tmp.newFile().toPath();
        Files.write(pf, patch.getBytes(StandardCharsets.UTF_8));
        git(d, "reset", "-q", "--hard");
        git(d, "clean", "-fdq");
        Process p = new ProcessBuilder("git", "apply", "--check", pf.toString()).directory(d.toFile())
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("git apply --check 失敗：" + out + "\n" + patch, 0, p.waitFor());
        git(d, "apply", pf.toString());
    }

    @Test
    public void changedFilesListsAllKindsIncludingSpacesAndCjk() throws Exception {
        Path d = repo("r");
        write(d, "a.txt", "a\n");
        write(d, "del.txt", "d\n");
        write(d, "old.txt", "o\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        write(d, "a.txt", "a2\n");
        Files.delete(d.resolve("del.txt"));
        git(d, "mv", "old.txt", "新 名.txt");
        write(d, "dir/未 追蹤.txt", "n\n");
        List<GitStatus.Change> all = svc.changedFiles(d);
        List<String> desc = new ArrayList<>();
        for (GitStatus.Change c : all) {
            desc.add(c.label() + ":" + (c.renamed() ? c.oldPath() + "->" + c.newPath() : c.newPath()));
        }
        assertTrue(desc.toString(), desc.contains("修改:a.txt"));
        assertTrue(desc.toString(), desc.contains("刪除:del.txt"));
        assertTrue(desc.toString(), desc.contains("更名:old.txt->新 名.txt"));
        assertTrue(desc.toString(), desc.contains("未追蹤:dir/未 追蹤.txt"));
        assertEquals(4, all.size());
    }

    @Test
    public void exportOnlyCheckedFilesAndAppliesCleanly() throws Exception {
        Path d = repo("r");
        write(d, "mod.txt", "1\n");
        write(d, "other.txt", "1\n");
        write(d, "del.txt", "d\n");
        write(d, "bin.dat", "x\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        write(d, "mod.txt", "2\n");
        write(d, "other.txt", "2\n");
        Files.delete(d.resolve("del.txt"));
        Files.write(d.resolve("bin.dat"), new byte[] {0, 1, 2, 3, 0, (byte) 255});
        write(d, "my file.txt", "space\n");
        write(d, "中文 檔.txt", "cjk\n");
        write(d, "skip me.txt", "skip\n");
        String before = indexState(d);

        List<GitStatus.Change> all = svc.changedFiles(d);
        GitService.WorkingPatch wp = svc.exportSelected(d,
                pick(all, "mod.txt", "del.txt", "bin.dat", "my file.txt", "中文 檔.txt"));
        assertNotNull(wp.patch);
        assertEquals(2, wp.untracked);
        assertTrue(wp.patch, wp.patch.contains("mod.txt"));
        assertTrue(wp.patch, wp.patch.contains("del.txt"));
        assertTrue(wp.patch, wp.patch.contains("GIT binary patch"));
        assertFalse("沒勾選的檔案不能出現", wp.patch.contains("other.txt"));
        assertFalse("沒勾選的未追蹤檔不能出現", wp.patch.contains("skip me.txt"));
        assertEquals("不能動到使用者的索引", before, indexState(d));
        assertTrue(Files.exists(d.resolve("skip me.txt")));

        assertAppliesCleanly(d, wp.patch);
        assertEquals("2", Files.readString(d.resolve("mod.txt")).trim());
        assertEquals("1", Files.readString(d.resolve("other.txt")).trim());
        assertFalse(Files.exists(d.resolve("del.txt")));
        assertTrue(Files.exists(d.resolve("my file.txt")));
        assertTrue(Files.exists(d.resolve("中文 檔.txt")));
        assertFalse(Files.exists(d.resolve("skip me.txt")));
    }

    @Test
    public void exportRenameOnlyIncludesRename() throws Exception {
        Path d = repo("r");
        write(d, "old.txt", "o\n");
        write(d, "keep.txt", "k\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        git(d, "mv", "old.txt", "新 名.txt");
        write(d, "keep.txt", "k2\n");
        List<GitStatus.Change> all = svc.changedFiles(d);
        GitService.WorkingPatch wp = svc.exportSelected(d, pick(all, "新 名.txt"));
        assertNotNull(wp.patch);
        assertFalse(wp.patch, wp.patch.contains("keep.txt"));
        assertAppliesCleanly(d, wp.patch);
        assertTrue(Files.exists(d.resolve("新 名.txt")));
        assertFalse(Files.exists(d.resolve("old.txt")));
    }

    @Test
    public void exportWorksBeforeFirstCommit() throws Exception {
        Path d = repo("r");
        write(d, "staged.txt", "s\n");
        git(d, "add", "staged.txt");
        write(d, "new 檔.txt", "n\n");
        List<GitStatus.Change> all = svc.changedFiles(d);
        GitService.WorkingPatch wp = svc.exportSelected(d, pick(all, "staged.txt", "new 檔.txt"));
        assertNotNull(wp.patch);
        Path pf = tmp.newFile().toPath();
        Files.write(pf, wp.patch.getBytes(StandardCharsets.UTF_8));
        Path e = repo("empty");
        git(e, "apply", "--check", pf.toString());
    }

    @Test
    public void exportNothingCheckedGivesNoPatch() throws Exception {
        Path d = repo("r");
        write(d, "a.txt", "a\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        write(d, "a.txt", "b\n");
        assertNull(svc.exportSelected(d, new ArrayList<>()).patch);
    }

    // ---- 勾選清單預設 ----

    @Test
    public void checklistDefaultsTrackedCheckedUntrackedUnchecked() throws Exception {
        Path d = repo("r");
        write(d, "a.txt", "a\n");
        git(d, "add", ".");
        git(d, "commit", "-q", "-m", "init");
        write(d, "a.txt", "b\n");
        write(d, "u.txt", "u\n");
        ChangeList cl = new ChangeList();
        cl.setChanges(svc.changedFiles(d), true);
        assertEquals(2, cl.changeCount());
        for (int i = 0; i < cl.changeCount(); i++) {
            GitStatus.Change c = cl.getModel().getElementAt(i);
            assertEquals(c.path, !c.untracked(), cl.isChecked(c));
        }
        // 使用者取消勾選後重新整理，保留取消
        for (int i = 0; i < cl.changeCount(); i++) {
            cl.setChecked(i, false);
        }
        cl.setAllChecked(true);
        assertEquals(2, cl.checkedCount());
        cl.setAllChecked(false);
        assertEquals(0, cl.checkedCount());
    }

    // ---- 暱稱 ----

    @Test
    public void nicknamesSaveLoadRenameClearAndKeepOldPathList() throws Exception {
        Path a = repo("PunchClock");
        Path b = repo("copy/PunchClock");
        AtomicReference<String> paths = new AtomicReference<>(a.toString() + "\n" + b.toString());
        AtomicReference<String> nicks = new AtomicReference<>("");
        // 舊版只存路徑的設定：讀得進來，沒有暱稱
        GitProjects p = new GitProjects(paths::get, paths::set, nicks::get, nicks::set);
        assertEquals(2, p.list().size());
        assertEquals("PunchClock", p.displayName(p.list().get(0)));
        assertNull(p.nickname(p.list().get(0)));

        Path first = p.list().get(0);
        Path second = p.list().get(1);
        p.setNickname(second, "  PunchClock（備份） ");
        assertEquals("PunchClock（備份）", p.displayName(second));
        assertEquals("路徑清單格式不變", a + "\n" + b, paths.get());

        GitProjects again = new GitProjects(paths::get, paths::set, nicks::get, nicks::set);
        assertEquals("PunchClock（備份）", again.displayName(second));
        again.setNickname(second, "改名");
        assertEquals("改名", new GitProjects(paths::get, paths::set, nicks::get, nicks::set).displayName(second));
        again.setNickname(second, "   ");
        assertEquals("PunchClock", again.displayName(second));
        assertEquals("", nicks.get());
        again.setNickname(first, "家裡");
        again.setNickname(first, null);
        assertEquals("家裡".equals(again.displayName(first)), false);
        again.setNickname(first, "家裡");
        again.remove(first);
        assertFalse(nicks.get().contains("家裡"));
        assertEquals(b.toString(), paths.get());
    }

    @Test
    public void panelRenameShowsNicknameInList() throws Exception {
        Path a = repo("PunchClock");
        AtomicReference<String> ps = new AtomicReference<>("");
        GitProjects projects = new GitProjects(ps::get, ps::set);
        projects.add(a);
        GitPanel panel = new GitPanel(projects, svc, null, GitToolsPrefs.memory(new HashMap<>()));
        try {
            GitHistoryTest.waitUntil(() -> panel.pathLabelForTest().fullText().startsWith("目錄：") && !panel.busyForTest());
            Path p = projects.list().get(0);
            SwingUtilities.invokeAndWait(() -> {
                panel.renameProject(p, "家裡的 PunchClock");
                assertEquals("家裡的 PunchClock", projects.displayName(panel.projectListForTest().getModel().getElementAt(0)));
                assertTrue(panel.pathLabelForTest().fullText().contains(p.toString()));
                assertEquals("重新命名…", panel.renameButtonForTest().getText());
                panel.renameProject(p, "");
                assertEquals("PunchClock", projects.displayName(p));
            });
        } finally {
            panel.stop();
        }
    }
}
