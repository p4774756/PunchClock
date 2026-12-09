package com.example.plugin.gittools;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.example.plugin.gittools.GitHistoryTest.git;
import static com.example.plugin.gittools.GitHistoryTest.write;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** #1570：差異解析、只提交勾選檔案、作者來源、push 參數與被拒訊息。 */
public class Issue1570Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // ---- 白名單 ----

    private static void allowed(String... args) {
        GitRunner.check(Arrays.asList(args));
    }

    private static void rejected(String... args) {
        try {
            GitRunner.check(Arrays.asList(args));
            fail("應該拒絕：" + String.join(" ", args));
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void runnerWhitelist() {
        allowed("push");
        allowed("push", "-u", "origin", "feature/x");
        rejected("push", "--force");
        rejected("push", "-f");
        rejected("push", "--force-with-lease");
        rejected("push", "origin", "+main");
        rejected("push", "origin", ":main");
        rejected("push", "--delete", "origin", "x");
        allowed("add", "--", "a.txt", "clean", "-f");
        rejected("add", "-A");
        rejected("add", "a.txt");
        allowed("commit", "-F", "/tmp/m.txt", "--", "a.txt");
        rejected("commit", "--amend", "-m", "x");
        rejected("commit", "-m", "x", "--", "a.txt");
        allowed("config", "--show-origin", "--get", "user.name");
        allowed("config", "--local", "user.email", "a@b.c");
        allowed("config", "--get", "remote.origin.url");
        rejected("config", "--global", "user.name", "x");
        rejected("config", "--local", "core.hooksPath", "/tmp");
        rejected("config", "--show-origin", "--get", "credential.helper");
        allowed("rev-list", "--count", "HEAD", "--not", "--remotes");
        rejected("rev-list", "--all");
        // switch 照舊不允許「--」
        rejected("switch", "--", "main");
    }

    // ---- 作者來源 ----

    @Test
    public void authorSource() {
        String[] local = GitService.parseOrigin("file:.git/config\t小明\n");
        assertArrayEquals(new String[] {"file:.git/config", "小明"}, local);
        String[] global = GitService.parseOrigin("file:/home/u/.gitconfig\tMing\n");
        String[] winGlobal = GitService.parseOrigin("file:C:/Users/u/.gitconfig\tMing\n");
        assertNull(GitService.parseOrigin(""));
        assertNull(GitService.parseOrigin(null));
        assertTrue(GitService.isLocalOrigin("file:.git/config"));
        assertTrue(GitService.isLocalOrigin("file:/repo/.git/config"));
        assertTrue(GitService.isLocalOrigin("file:C:\\repo\\.git\\config"));
        assertTrue(GitService.isLocalOrigin("file:/repo/.git/worktrees/w1/config.worktree"));
        assertFalse(GitService.isLocalOrigin("file:/home/u/.gitconfig"));
        assertFalse(GitService.isLocalOrigin("file:/etc/gitconfig"));
        assertEquals(GitService.Author.Source.LOCAL, GitService.sourceOf(local, local));
        assertEquals(GitService.Author.Source.GLOBAL, GitService.sourceOf(global, winGlobal));
        assertEquals(GitService.Author.Source.LOCAL, GitService.sourceOf(global, local));
        assertEquals(GitService.Author.Source.NONE, GitService.sourceOf(null, global));
        assertEquals(GitService.Author.Source.NONE, GitService.sourceOf(null, null));
        GitService.Author g = new GitService.Author("Ming", "m@example.com", GitService.Author.Source.GLOBAL);
        assertEquals("作者：Ming <m@example.com>（全域設定）", g.display());
        GitService.Author l = new GitService.Author("小明", "a@b.c", GitService.Author.Source.LOCAL);
        assertEquals("作者：小明 <a@b.c>（專案設定）", l.display());
        GitService.Author n = new GitService.Author(null, null, GitService.Author.Source.NONE);
        assertFalse(n.complete());
        assertTrue(n.display(), n.display().contains("尚未設定"));
        assertNull(AuthorDialog.validate("a", "a@b.c"));
        assertEquals("請填名字", AuthorDialog.validate(" ", "a@b.c"));
        assertEquals("email 格式不正確", AuthorDialog.validate("a", "abc"));
    }

    @Test
    public void authorFromRealConfig() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("r").toPath();
        git(dir, "init", "-q");
        GitService s = new GitService();
        assertTrue(s.setLocalAuthor(dir, "專案作者", "proj@example.com").ok());
        GitService.Author a = s.author(dir);
        assertEquals("專案作者", a.name);
        assertEquals("proj@example.com", a.email);
        assertEquals(GitService.Author.Source.LOCAL, a.source);
        try {
            s.setLocalAuthor(dir, "x", "not-an-email");
            fail();
        } catch (java.io.IOException expected) {
            // ok
        }
    }

    // ---- push ----

    @Test
    public void pushArgsAndRejection() {
        GitStatus noUp = GitStatus.parse("## feature/x\n");
        assertArrayEquals(new String[] {"push", "-u", "origin", "feature/x"}, GitService.pushArgs(noUp));
        GitStatus up = GitStatus.parse("## main...origin/main [ahead 2]\n");
        assertArrayEquals(new String[] {"push"}, GitService.pushArgs(up));
        GitStatus gone = GitStatus.parse("## main...origin/main [gone]\n");
        assertArrayEquals(new String[] {"push", "-u", "origin", "main"}, GitService.pushArgs(gone));
        GitRunner.Result rej = new GitRunner.Result(1, "", "To x\n ! [rejected]        main -> main (fetch first)\n"
                + "error: failed to push some refs to 'x'\nhint: Updates were rejected because the remote contains work");
        assertTrue(GitService.isPushRejected(rej));
        assertFalse(GitService.isPushRejected(new GitRunner.Result(128, "", "fatal: could not read Username")));
        assertFalse(GitService.isPushRejected(new GitRunner.Result(0, "", "")));
        assertTrue(GitService.PUSH_REJECTED_TEXT.contains("pull"));
        assertTrue(GitService.PUSH_REJECTED_TEXT.contains("不提供強制推送"));
    }

    @Test
    public void pushRealRepos() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path bare = tmp.newFolder("origin.git").toPath();
        git(bare, "init", "-q", "--bare", "-b", "main");
        Path a = tmp.getRoot().toPath().resolve("a");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), a.toString());
        GitHistoryTest.config(a);
        git(a, "checkout", "-q", "-b", "main");
        write(a, "x.txt", "1\n");
        git(a, "add", ".");
        git(a, "commit", "-q", "-m", "one");
        GitService s = new GitService();
        GitStatus st = s.parsedStatus(a);
        assertEquals(1, s.unpushedCount(a, st));
        assertArrayEquals(new String[] {"push", "-u", "origin", "main"}, GitService.pushArgs(st));
        GitRunner.Result r = s.push(a);
        assertTrue(r.text(), r.ok());
        st = s.parsedStatus(a);
        assertEquals("origin/main", st.upstream);
        assertEquals(0, s.unpushedCount(a, st));

        // 另一份 clone 先推，這邊再推就被拒
        Path b = tmp.getRoot().toPath().resolve("b");
        git(tmp.getRoot().toPath(), "clone", "-q", bare.toString(), b.toString());
        GitHistoryTest.config(b);
        write(b, "y.txt", "b\n");
        git(b, "add", ".");
        git(b, "commit", "-q", "-m", "from b");
        git(b, "push", "-q");
        write(a, "x.txt", "2\n");
        git(a, "commit", "-q", "-am", "two");
        st = s.parsedStatus(a);
        assertEquals(1, s.unpushedCount(a, st));
        GitRunner.Result rej = s.push(a);
        assertFalse(rej.ok());
        assertTrue(rej.text(), GitService.isPushRejected(rej));

        // 沒有 origin
        Path solo = tmp.newFolder("solo").toPath();
        git(solo, "init", "-q");
        GitHistoryTest.config(solo);
        write(solo, "s.txt", "s\n");
        git(solo, "add", ".");
        git(solo, "commit", "-q", "-m", "s");
        assertEquals(-1, s.unpushedCount(solo, s.parsedStatus(solo)));
    }

    // ---- 只提交勾選的檔案 ----

    @Test
    public void commitOnlyCheckedFiles() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("c").toPath();
        git(dir, "init", "-q");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "a\n");
        write(dir, "b.txt", "b\n");
        write(dir, "old.txt", "rename me\n");
        write(dir, "gone.txt", "bye\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "a.txt", "a2\n");          // 勾
        write(dir, "b.txt", "b2\n");          // 不勾（未暫存）
        write(dir, "c.txt", "staged\n");      // 不勾（已暫存）
        git(dir, "add", "c.txt");
        write(dir, "新檔.txt", "中文\n");     // 勾（未追蹤）
        Files.delete(dir.resolve("gone.txt")); // 勾（刪除，未暫存）
        git(dir, "mv", "old.txt", "renamed.txt"); // 勾（已暫存更名）
        write(dir, "clean", "named clean\n"); // 勾（檔名剛好是 clean）

        GitService s = new GitService();
        GitStatus st = s.parsedStatus(dir);
        List<GitStatus.Change> pick = new ArrayList<>();
        for (GitStatus.Change c : st.changes) {
            String p = c.newPath();
            if (p.equals("a.txt") || p.equals("新檔.txt") || p.equals("gone.txt") || p.equals("renamed.txt")
                    || p.equals("clean")) {
                pick.add(c);
            }
        }
        assertEquals(5, pick.size());
        GitRunner.Result r = s.commitSelected(dir, pick, "只提交勾選\n\n第二段");
        assertTrue(r.text(), r.ok());

        GitStatus after = s.parsedStatus(dir);
        List<String> left = new ArrayList<>();
        for (GitStatus.Change c : after.changes) {
            left.add(c.code + " " + c.newPath());
        }
        assertEquals(Arrays.asList(" M b.txt", "A  c.txt").toString(), sorted(left).toString());
        String files = run(dir, "git", "show", "--name-status", "--format=%s", "HEAD");
        assertTrue(files, files.startsWith("只提交勾選"));
        assertTrue(files, files.contains("a.txt"));
        assertTrue(files, files.contains("新檔.txt"));
        assertTrue(files, files.contains("D\tgone.txt"));
        assertTrue(files, files.contains("renamed.txt"));
        assertTrue(files, files.contains("clean"));
        assertFalse(files, files.contains("b.txt"));
        assertFalse(files, files.contains("c.txt"));
    }

    private static List<String> sorted(List<String> l) {
        List<String> c = new ArrayList<>(l);
        java.util.Collections.sort(c);
        return c;
    }

    static String run(Path dir, String... cmd) throws Exception {
        List<String> full = new ArrayList<>(Arrays.asList(cmd));
        if (full.get(0).equals("git")) {
            full.add(1, "-c");
            full.add(2, "core.quotepath=false");
        }
        Process p = new ProcessBuilder(full).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return out;
    }

    // ---- 差異解析 ----

    @Test
    public void parseUnifiedLineNumbers() {
        String d = "diff --git a/x b/x\nindex 1..2 100644\n--- a/x\n+++ b/x\n@@ -3,4 +3,5 @@ class A\n ctx\n-old\n+new\n+more\n ctx2\n\\ No newline at end of file\n";
        boolean[] t = {false};
        boolean[] b = {false};
        List<GitDiff.Line> l = GitDiff.parseUnified(d, 100, t, b);
        assertEquals(GitDiff.Kind.META, l.get(0).kind);
        assertEquals("--- a/x", l.get(0).text);
        assertEquals(GitDiff.Kind.HUNK, l.get(2).kind);
        assertEquals(GitDiff.Kind.CTX, l.get(3).kind);
        assertEquals(3, l.get(3).oldNo);
        assertEquals(3, l.get(3).newNo);
        assertEquals(GitDiff.Kind.DEL, l.get(4).kind);
        assertEquals(4, l.get(4).oldNo);
        assertEquals(0, l.get(4).newNo);
        assertEquals(GitDiff.Kind.ADD, l.get(5).kind);
        assertEquals(4, l.get(5).newNo);
        assertEquals(5, l.get(6).newNo);
        assertEquals(5, l.get(7).oldNo);
        assertEquals(6, l.get(7).newNo);
        assertEquals(GitDiff.Kind.NOTE, l.get(8).kind);
        assertFalse(t[0]);
        assertEquals("+new", l.get(5).toString());

        List<GitDiff.Line> cut = GitDiff.parseUnified(d, 4, t, b);
        assertEquals(4, cut.size());
        assertTrue(t[0]);

        boolean[] b2 = {false};
        GitDiff.parseUnified("diff --git a/p.pdf b/p.pdf\nindex 1..2 100644\nBinary files a/p.pdf and b/p.pdf differ\n",
                100, new boolean[1], b2);
        assertTrue(b2[0]);
    }

    @Test
    public void untrackedBinaryAndLarge() throws Exception {
        Path dir = tmp.newFolder("u").toPath();
        Path txt = dir.resolve("說明.txt");
        Files.write(txt, "第一行\n第二行\n".getBytes(StandardCharsets.UTF_8));
        GitDiff d = GitDiff.untracked("未追蹤", txt);
        assertEquals(2, d.count(GitDiff.Kind.ADD));
        assertEquals("第二行", d.lines.get(2).text);
        assertEquals(2, d.lines.get(2).newNo);
        Path pdf = dir.resolve("a.pdf");
        Files.write(pdf, new byte[] {'%', 'P', 'D', 'F', 0, 1, 2, 3});
        GitDiff bd = GitDiff.untracked("未追蹤", pdf);
        assertTrue(bd.binary);
        assertEquals("二進位檔案（8 B）", bd.lines.get(0).text);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < GitDiff.MAX_LINES + 50; i++) {
            big.append("line ").append(i).append('\n');
        }
        Path large = dir.resolve("big.txt");
        Files.write(large, big.toString().getBytes(StandardCharsets.UTF_8));
        GitDiff ld = GitDiff.untracked("未追蹤", large);
        assertTrue(ld.truncated);
        assertEquals(GitDiff.MAX_LINES, ld.count(GitDiff.Kind.ADD));
        assertEquals(GitDiff.truncatedText(), ld.lines.get(ld.lines.size() - 1).text);
    }

    @Test
    public void workingAndCommitDiffs() throws Exception {
        Assume.assumeTrue(GitHistoryTest.gitAvailable());
        Path dir = tmp.newFolder("w").toPath();
        git(dir, "init", "-q");
        GitHistoryTest.config(dir);
        write(dir, "a.txt", "1\n2\n3\n");
        Files.write(dir.resolve("p.pdf"), new byte[] {'%', 'P', 0, 1});
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "init");
        write(dir, "a.txt", "1\n二\n3\n");
        git(dir, "add", "a.txt");
        write(dir, "a.txt", "1\n二\n3\n4\n");
        Files.write(dir.resolve("p.pdf"), new byte[] {'%', 'P', 0, 2, 3});
        GitService s = new GitService();
        GitStatus st = s.parsedStatus(dir);
        GitStatus.Change a = null;
        GitStatus.Change p = null;
        for (GitStatus.Change c : st.changes) {
            if (c.newPath().equals("a.txt")) {
                a = c;
            } else if (c.newPath().equals("p.pdf")) {
                p = c;
            }
        }
        GitDiff ad = s.workingDiff(dir, a);
        String all = ad.lines.toString();
        assertTrue(all, all.contains("已暫存的變更"));
        assertTrue(all, all.contains("未暫存的變更"));
        assertTrue(all, all.contains("+二"));
        assertTrue(all, all.contains("+4"));
        GitDiff pd = s.workingDiff(dir, p);
        assertTrue(pd.binary);
        assertTrue(pd.lines.get(0).text, pd.lines.get(0).text.startsWith("二進位檔案（5 B）"));

        git(dir, "commit", "-q", "-am", "second");
        String head = run(dir, "git", "rev-parse", "HEAD").trim();
        GitDiff cd = s.commitFileDiff(dir, head, "a.txt", "a.txt");
        assertTrue(cd.lines.toString(), cd.count(GitDiff.Kind.ADD) == 2 && cd.count(GitDiff.Kind.DEL) == 1);
        String root = run(dir, "git", "rev-list", "--max-parents=0", "HEAD").trim();
        GitDiff rd = s.commitFileDiff(dir, root, "a.txt", "a.txt");
        assertEquals(3, rd.count(GitDiff.Kind.ADD));
    }

    @Test
    public void unquotePaths() {
        assertEquals("a b.txt", GitStatus.unquote("a b.txt"));
        assertEquals("q\"x.txt", GitStatus.unquote("\"q\\\"x.txt\""));
        assertEquals("中.txt", GitStatus.unquote("\"\\344\\270\\255.txt\""));
        GitStatus st = GitStatus.parse("## main\nR  old.txt -> new.txt\n");
        GitStatus.Change c = st.changes.get(0);
        assertTrue(c.renamed());
        assertEquals("old.txt", c.oldPath());
        assertEquals("new.txt", c.newPath());
        assertTrue(c.staged());
        assertFalse(c.unstaged());
    }
}
