package com.example.plugin.gittools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Git 快捷與 Patch 動作（#1279）：全部經過 {@link GitRunner} 白名單。 */
public final class GitService {

    private static final Pattern REV = Pattern.compile("^[A-Za-z0-9_./~^@{}-]{1,100}$");

    private final GitRunner git;

    public GitService() {
        this(new GitRunner());
    }

    public GitService(GitRunner git) {
        this.git = git;
    }

    public boolean isRepo(Path dir) {
        GitRunner.Result r = git.run(dir, "rev-parse", "--is-inside-work-tree");
        return r.ok() && r.out.trim().equals("true");
    }

    public GitRunner.Result status(Path dir) {
        return git.run(dir, "status", "--porcelain=v1", "--branch", "--untracked-files=all");
    }

    public GitStatus parsedStatus(Path dir) throws IOException {
        GitRunner.Result r = status(dir);
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return GitStatus.parse(r.out);
    }

    public GitRunner.Result fetch(Path dir) {
        return git.run(dir, "fetch");
    }

    /** 只允許快轉合併，不會產生 merge commit 或覆蓋本機變更。 */
    public GitRunner.Result pull(Path dir) {
        return git.run(dir, "pull", "--ff-only");
    }

    public GitRunner.Result stash(Path dir) {
        return git.run(dir, "stash", "push", "--include-untracked", "-m", "SysHelper stash");
    }

    public GitRunner.Result stashPop(Path dir) {
        return git.run(dir, "stash", "pop");
    }

    /** 匯出未提交變更（含已暫存）為 patch；沒有變更回 null。 */
    public String diffOfWorkingTree(Path dir) throws IOException {
        GitRunner.Result head = git.run(dir, "rev-parse", "--verify", "HEAD");
        GitRunner.Result r = head.ok()
                ? git.run(dir, "diff", "--binary", "HEAD")
                : git.run(dir, "diff", "--binary", "--cached");
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return r.out.isEmpty() ? null : r.out;
    }

    /** 匯出指定 commit（含 format-patch 信頭）；rev 不合法或不存在丟 IOException。 */
    public String formatPatch(Path dir, String rev) throws IOException {
        String v = rev == null ? "" : rev.trim();
        if (!REV.matcher(v).matches() || v.startsWith("-")) {
            throw new IOException("commit 寫法不正確（可輸入 HEAD、HEAD~1、分支名或 SHA）");
        }
        GitRunner.Result chk = git.run(dir, "rev-parse", "--verify", "--quiet", v + "^{commit}");
        if (!chk.ok()) {
            throw new IOException("找不到 commit：" + v);
        }
        GitRunner.Result r = git.run(dir, "format-patch", "-1", "--stdout", "--binary", v);
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return r.out;
    }

    public void writePatch(Path file, String patch) throws IOException {
        Files.write(file, patch.getBytes(StandardCharsets.UTF_8));
    }

    /** 預覽：{@code git apply --check}，不修改任何檔案。 */
    public GitRunner.Result checkPatch(Path dir, Path patch) {
        return git.run(dir, "apply", "--check", "--verbose", patch.toAbsolutePath().toString());
    }

    /** 套用 patch（不加 --index，只改工作區）。呼叫前請先 {@link #checkPatch} 通過。 */
    public GitRunner.Result applyPatch(Path dir, Path patch) {
        return git.run(dir, "apply", patch.toAbsolutePath().toString());
    }
}
