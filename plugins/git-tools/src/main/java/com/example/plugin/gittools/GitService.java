package com.example.plugin.gittools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Git 快捷與 Patch 動作（#1279、#1432）：全部經過 {@link GitRunner} 白名單。 */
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

    public enum SwitchMode {
        /** 帶著未提交變更切（git 允許時才會成功）。 */
        DIRECT,
        /** 先 stash（含未追蹤檔）再切，不會自動 stash pop。 */
        STASH_FIRST
    }

    public List<GitBranch> listLocalBranches(Path dir) throws IOException {
        GitRunner.Result r = git.run(dir, "branch");
        if (!r.ok()) {
            throw new IOException(r.text().isEmpty() ? "無法列出本機分支" : r.text());
        }
        List<GitBranch> out = new ArrayList<>();
        for (String name : parseBranchLines(r.out, false)) {
            out.add(GitBranch.local(name));
        }
        return out;
    }

    public List<GitBranch> listRemoteBranches(Path dir) throws IOException {
        GitRunner.Result r = git.run(dir, "branch", "-r");
        if (!r.ok()) {
            throw new IOException(r.text().isEmpty() ? "無法列出遠端分支" : r.text());
        }
        List<GitBranch> out = new ArrayList<>();
        for (String name : parseBranchLines(r.out, true)) {
            out.add(GitBranch.remote(name));
        }
        return out;
    }

    static List<String> parseBranchLines(String out, boolean remotes) {
        List<String> names = new ArrayList<>();
        for (String raw : (out == null ? "" : out).split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.contains(" -> ")) {
                continue;
            }
            if (line.startsWith("*") || line.startsWith("+")) {
                line = line.substring(1).trim();
            }
            if (line.isEmpty() || line.equals("HEAD") || line.endsWith("/HEAD")) {
                continue;
            }
            if (!GitRunner.isSafeRef(line)) {
                continue;
            }
            if (remotes && !line.contains("/")) {
                continue;
            }
            names.add(line);
        }
        return names;
    }

    public boolean localBranchExists(Path dir, String name) {
        if (!GitRunner.isSafeRef(name)) {
            return false;
        }
        GitRunner.Result r = git.run(dir, "rev-parse", "--verify", "--quiet", "refs/heads/" + name);
        return r.ok();
    }

    /** 切換到本機分支，或從遠端追蹤分支建立同名本機分支再切過去。 */
    public GitRunner.Result switchTo(Path dir, GitBranch dest, SwitchMode mode) {
        if (dest == null || !GitRunner.isSafeRef(dest.localName)
                || (dest.remote && !GitRunner.isSafeRef(dest.name))) {
            return new GitRunner.Result(-1, "", "分支名稱不正確");
        }
        String stashText = "";
        if (mode == SwitchMode.STASH_FIRST) {
            GitRunner.Result stash = stash(dir);
            stashText = stash.text();
            if (!stash.ok()) {
                String err = "暫存變更失敗，沒有切換分支";
                if (!stashText.isEmpty()) {
                    err = err + "\n" + stashText;
                }
                return new GitRunner.Result(stash.exit, stash.out, err);
            }
        }
        boolean createFromRemote = dest.remote && !localBranchExists(dir, dest.localName);
        GitRunner.Result r = createFromRemote
                ? runSwitch(dir, true, dest.localName, dest.name)
                : runSwitch(dir, false, dest.localName, null);
        if (!r.ok()) {
            String msg = explainSwitchFailure(r);
            String raw = r.text();
            String err = raw.isEmpty() ? msg : (msg.equals(raw) ? raw : msg + "\n" + raw);
            return new GitRunner.Result(r.exit, r.out, err);
        }
        String note;
        if (mode == SwitchMode.STASH_FIRST && createFromRemote) {
            note = "已暫存目前變更，並從 " + dest.name + " 建立本機分支 " + dest.localName + " 後切換";
        } else if (mode == SwitchMode.STASH_FIRST) {
            note = "已暫存目前變更，並切換到 " + dest.localName;
        } else if (createFromRemote) {
            note = "已從 " + dest.name + " 建立本機分支 " + dest.localName + " 並切換";
        } else {
            note = "已切換到 " + dest.localName;
        }
        StringBuilder out = new StringBuilder(note);
        if (!stashText.isEmpty()) {
            out.append("\n").append(stashText);
        }
        String raw = r.text();
        if (!raw.isEmpty()) {
            out.append("\n").append(raw);
        }
        return new GitRunner.Result(0, out.toString(), "");
    }

    // ---- 建立分支（#1503） ----

    /**
     * 新分支名稱檢查（純邏輯，不呼叫 git，可在畫面上即時提示）。
     * @param existingLocal 目前已有的本機分支名稱；可為 null（不檢查是否已存在）
     * @return 錯誤說明；合法回 null。空字串回 "" 代表「還沒輸入」，畫面不必顯示錯誤。
     */
    public static String validateBranchName(String name, java.util.Collection<String> existingLocal) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) {
            return "";
        }
        if (n.length() > 100) {
            return "分支名稱太長（最多 100 字）";
        }
        if (n.contains(" ") || n.contains("\t")) {
            return "分支名稱不能有空白，可改用 - 或 _";
        }
        if (n.startsWith("-")) {
            return "分支名稱不能以 - 開頭";
        }
        if (n.startsWith(".") || n.startsWith("/") || n.endsWith("/") || n.endsWith(".")) {
            return "分支名稱不能以 . 或 / 開頭或結尾";
        }
        if (n.contains("..") || n.contains("//") || n.contains("@{") || n.equals("@") || n.contains("\\")) {
            return "分支名稱不能含有 .. 、// 、@{ 或反斜線";
        }
        for (String part : n.split("/")) {
            if (part.startsWith(".") || part.endsWith(".lock")) {
                return "分支名稱的每一段不能以 . 開頭或以 .lock 結尾";
            }
        }
        if (!n.matches("^[A-Za-z0-9][A-Za-z0-9._/-]*$")) {
            return "分支名稱只能使用英數字、. _ - /（不支援中文與特殊符號）";
        }
        if (existingLocal != null && existingLocal.contains(n)) {
            return "已經有同名的分支「" + n + "」";
        }
        return null;
    }

    /** 建立分支的起點寫法檢查（空白＝目前位置 HEAD）。合法回 null。 */
    public static String validateStartPoint(String start) {
        String v = start == null ? "" : start.trim();
        if (v.isEmpty() || v.equals("HEAD")) {
            return null;
        }
        if (!REV.matcher(v).matches() || v.startsWith("-")) {
            return "起點寫法不正確（可輸入分支名、標籤、commit SHA 或 HEAD~1）";
        }
        return null;
    }

    /**
     * 建立新分支。
     * @param start 起點（分支、標籤、commit）；null、空白或 HEAD 代表目前位置
     * @param switchAfter true＝建立後切換過去（git switch -c）；false＝只建立（git branch）
     * 有未提交變更時照 git 原本行為：建立並切換會帶著變更；若起點不同且衝突，git 會拒絕並說明原因。
     */
    public GitRunner.Result createBranch(Path dir, String name, String start, boolean switchAfter) {
        String n = name == null ? "" : name.trim();
        String err = validateBranchName(n, null);
        if (err != null) {
            return new GitRunner.Result(-1, "", err.isEmpty() ? "請輸入分支名稱" : err);
        }
        err = validateStartPoint(start);
        if (err != null) {
            return new GitRunner.Result(-1, "", err);
        }
        GitRunner.Result fmt = git.run(dir, "check-ref-format", "--branch", n);
        if (!fmt.ok()) {
            return new GitRunner.Result(-1, "", "不是合法的 git 分支名稱：" + n);
        }
        if (localBranchExists(dir, n)) {
            return new GitRunner.Result(-1, "", "已經有同名的分支「" + n + "」，沒有建立");
        }
        String startLabel = start == null || start.isBlank() ? "HEAD" : start.trim();
        String sha = null;
        if (!startLabel.equals("HEAD")) {
            GitRunner.Result rev = git.run(dir, "rev-parse", "--verify", "--quiet", startLabel + "^{commit}");
            if (!rev.ok() || rev.out.trim().isEmpty()) {
                return new GitRunner.Result(-1, "", "找不到起點：" + startLabel + "，沒有建立分支");
            }
            sha = rev.out.trim();
        }
        GitRunner.Result r;
        if (switchAfter) {
            r = runCreateSwitch(dir, n, sha);
        } else {
            r = sha == null ? git.run(dir, "branch", n) : git.run(dir, "branch", n, sha);
        }
        if (!r.ok()) {
            String msg = switchAfter ? explainSwitchFailure(r) : (r.text().isEmpty() ? "建立分支失敗" : r.text());
            String raw = r.text();
            String text = raw.isEmpty() ? msg : (msg.equals(raw) ? raw : msg + "\n" + raw);
            return new GitRunner.Result(r.exit, r.out, text);
        }
        String from = startLabel.equals("HEAD") ? "目前位置" : startLabel;
        StringBuilder out = new StringBuilder(switchAfter
                ? "已從 " + from + " 建立分支 " + n + " 並切換過去"
                : "已從 " + from + " 建立分支 " + n + "（沒有切換）");
        String raw = r.text();
        if (!raw.isEmpty()) {
            out.append("\n").append(raw);
        }
        return new GitRunner.Result(0, out.toString(), "");
    }

    private GitRunner.Result runCreateSwitch(Path dir, String name, String startSha) {
        GitRunner.Result r = startSha == null
                ? git.run(dir, "switch", "-c", name)
                : git.run(dir, "switch", "-c", name, startSha);
        if (!r.ok() && isUnknownSwitchCommand(r)) {
            r = startSha == null
                    ? git.run(dir, "checkout", "-b", name)
                    : git.run(dir, "checkout", "-b", name, startSha);
        }
        return r;
    }

    private GitRunner.Result runSwitch(Path dir, boolean createTrack, String localName, String remoteRef) {
        GitRunner.Result r = createTrack
                ? git.run(dir, "switch", "-c", localName, "--track", remoteRef)
                : git.run(dir, "switch", localName);
        if (!r.ok() && isUnknownSwitchCommand(r)) {
            r = createTrack
                    ? git.run(dir, "checkout", "-b", localName, "--track", remoteRef)
                    : git.run(dir, "checkout", localName);
        }
        return r;
    }

    static boolean isUnknownSwitchCommand(GitRunner.Result r) {
        String t = r == null ? "" : r.text().toLowerCase(Locale.ROOT);
        return t.contains("is not a git command") || t.contains("unknown command")
                || t.contains("不是 git 指令") || t.contains("'switch' is not");
    }

    /** 把常見的切換失敗改成看得懂的中文；其他情況回傳原始輸出。 */
    static String explainSwitchFailure(GitRunner.Result r) {
        String raw = r == null ? "" : r.text();
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("would be overwritten")
                || lower.contains("commit your changes or stash")
                || lower.contains("please commit your changes")
                || lower.contains("please commit or stash")
                || (lower.contains("local changes") && lower.contains("overwritten"))
                || lower.contains("uncommitted changes")) {
            return "有衝突的未提交變更，請先 stash 或提交";
        }
        if (lower.contains("already exists")) {
            return "本機已有同名分支，無法再從遠端建立";
        }
        if (lower.contains("did not match") || lower.contains("invalid reference")
                || lower.contains("unknown revision") || lower.contains("invalid pathspec")) {
            return "找不到這個分支";
        }
        if (lower.contains("you need to resolve your current index")
                || lower.contains("you have not concluded your merge")
                || lower.contains("unmerged")
                || lower.contains("you are in the middle of")) {
            return "目前還有未完成的合併或衝突，請先處理後再切換";
        }
        return raw.isEmpty() ? "切換分支失敗" : raw;
    }

}
