package com.example.plugin.gittools;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Git 快捷與 Patch 動作（#1279、#1432）：全部經過 {@link GitRunner} 白名單。 */
public final class GitService {

    private static final Pattern REV = Pattern.compile("^[A-Za-z0-9_./~^@{}-]{1,100}$");

    private final GitRunner git;

    GitRunner runner() {
        return git;
    }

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
            throw new IOException(r.text().isEmpty() ? "無法讀取狀態" : r.text());
        }
        // 成功的 git status --branch 一定有「## 」開頭的分支列；沒有就代表狀態沒讀成功（#1903）
        if (!r.out.startsWith("## ")) {
            throw new IOException("無法讀取狀態" + (r.text().isEmpty() ? "" : "：" + r.text()));
        }
        return GitStatus.parse(r.out);
    }

    /** fetch 全部：{@code git fetch}，更新所有遠端分支資訊（看得到別人新建的遠端分支）。 */
    public GitRunner.Result fetch(Path dir) {
        return git.run(dir, "fetch");
    }

    /** 「分支」分頁的「抓取遠端」：{@code git fetch --prune}，順便清掉遠端已刪除的追蹤分支。沒有設定遠端時不連線。 */
    public GitRunner.Result fetchPrune(Path dir) {
        GitRunner.Result remotes = git.run(dir, "remote");
        if (remotes.ok() && remotes.out.trim().isEmpty()) {
            return new GitRunner.Result(-1, "", "這個專案沒有設定遠端（remote），沒有可抓取的遠端分支");
        }
        GitRunner.Result r = git.run(dir, "fetch", "--prune");
        if (!r.ok()) {
            return r;
        }
        String raw = r.text();
        return new GitRunner.Result(0, raw.isEmpty() ? "已抓取遠端，遠端分支清單已更新" : "已抓取遠端\n" + raw, "");
    }

    /**
     * 「只 fetch 目前分支」要用的遠端與遠端分支（#1636）。
     * {@link #ok()} 為 false 時 {@link #reason} 是給使用者看的中文原因（分離 HEAD、沒有上游…）。
     */
    public static final class CurrentFetch {
        public final String remote;
        public final String remoteBranch;
        public final String reason;

        private CurrentFetch(String remote, String remoteBranch, String reason) {
            this.remote = remote;
            this.remoteBranch = remoteBranch;
            this.reason = reason;
        }

        static CurrentFetch of(String remote, String remoteBranch) {
            return new CurrentFetch(remote, remoteBranch, null);
        }

        static CurrentFetch unavailable(String reason) {
            return new CurrentFetch(null, null, reason);
        }

        public boolean ok() {
            return reason == null;
        }

        /** {@code fetch <remote> <remoteBranch>}。 */
        public String[] args() {
            return new String[] {"fetch", remote, remoteBranch};
        }

        /** 例如 {@code origin/main}。 */
        public String display() {
            return remote + "/" + remoteBranch;
        }
    }

    static final String NO_UPSTREAM_TEXT = "目前分支沒有追蹤的遠端分支（上游），無法只 fetch 這個分支；可改用「fetch 全部」，或先 push 建立上游";
    static final String DETACHED_TEXT = "目前是分離 HEAD，沒有目前分支可以單獨 fetch；請先切換到分支，或改用「fetch 全部」";
    static final String GONE_TEXT = "目前分支追蹤的遠端分支已不存在，無法只 fetch 這個分支；可改用「fetch 全部」確認遠端狀態";

    /** 只看 status 就能先判斷能不能「只 fetch 目前分支」；回 null 表示可以，否則回原因（UI 停用按鈕用）。 */
    static String currentFetchBlocker(GitStatus st) {
        if (st == null) {
            return "還沒讀到目前分支";
        }
        if (st.detached) {
            return DETACHED_TEXT;
        }
        if (st.upstream == null || st.upstream.isEmpty()) {
            return NO_UPSTREAM_TEXT;
        }
        if (st.upstream.contains("（遠端已不存在）")) {
            return GONE_TEXT;
        }
        return null;
    }

    /**
     * 由 status 與 {@code branch.<b>.remote}／{@code branch.<b>.merge} 組出要 fetch 的遠端與遠端分支。
     * 上游是本機分支（remote 為 {@code .}）或 merge 不是 refs/heads/ 開頭時視為沒有可 fetch 的上游。
     */
    static CurrentFetch resolveCurrentFetch(GitStatus st, String remote, String merge) {
        String blocker = currentFetchBlocker(st);
        if (blocker != null) {
            return CurrentFetch.unavailable(blocker);
        }
        String r = remote == null ? "" : remote.trim();
        String m = merge == null ? "" : merge.trim();
        if (r.isEmpty() || r.equals(".") || r.startsWith("-") || m.isEmpty()) {
            return CurrentFetch.unavailable(NO_UPSTREAM_TEXT);
        }
        if (m.startsWith("refs/heads/")) {
            m = m.substring("refs/heads/".length());
        } else if (m.startsWith("refs/")) {
            return CurrentFetch.unavailable(NO_UPSTREAM_TEXT);
        }
        if (m.isEmpty() || m.startsWith("-")) {
            return CurrentFetch.unavailable(NO_UPSTREAM_TEXT);
        }
        return CurrentFetch.of(r, m);
    }

    /** 讀目前分支的上游設定，決定「只 fetch 目前分支」要抓哪個遠端分支。 */
    public CurrentFetch currentBranchFetch(Path dir) {
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return CurrentFetch.unavailable("讀不到目前分支：" + e.getMessage());
        }
        if (currentFetchBlocker(st) != null) {
            return resolveCurrentFetch(st, null, null);
        }
        GitRunner.Result remote = git.run(dir, "config", "--get", "branch." + st.branch + ".remote");
        GitRunner.Result merge = git.run(dir, "config", "--get", "branch." + st.branch + ".merge");
        return resolveCurrentFetch(st, remote.ok() ? remote.out : null, merge.ok() ? merge.out : null);
    }

    /**
     * 只 fetch 目前分支：{@code git fetch <remote> <remoteBranch>}，只更新目前分支追蹤的遠端分支（#1636）。
     * 分離 HEAD 或沒有上游時不呼叫 git，直接回中文原因（exit 1）。
     */
    public GitRunner.Result fetchCurrentBranch(Path dir) {
        CurrentFetch f = currentBranchFetch(dir);
        if (!f.ok()) {
            return new GitRunner.Result(1, "", f.reason);
        }
        return git.run(dir, f.args());
    }

    /** 只允許快轉合併，不會產生 merge commit 或覆蓋本機變更。 */
    public GitRunner.Result pull(Path dir) {
        return git.run(dir, "pull", "--ff-only");
    }

    /** 切換分支「先暫存再切」內部用（#1432）；不再提供手動 stash／stash pop 按鈕（#1545）。 */
    GitRunner.Result stash(Path dir) {
        return git.run(dir, "stash", "push", "--include-untracked", "-m", "SysHelper stash");
    }

    // ---- 分支分頁的 Pull／Push ----

    private static GitRunner.Result fail(String msg) {
        return new GitRunner.Result(-1, "", msg);
    }

    /** 專案設定的遠端名稱（{@code git remote}）。 */
    List<String> remoteNames(Path dir) {
        List<String> out = new ArrayList<>();
        GitRunner.Result r = git.run(dir, "remote");
        if (r.ok()) {
            for (String line : r.out.split("\r?\n")) {
                if (!line.trim().isEmpty()) {
                    out.add(line.trim());
                }
            }
        }
        return out;
    }

    /**
     * 「分支」分頁的 Pull：把目前分支的上游更新拉下來（{@code git pull --ff-only}，只允許快轉，不會產生合併衝突或合併提交）。
     * 分離 HEAD、沒有上游、沒有遠端時不執行並回中文原因；失敗時附上看得懂的說明。
     */
    public GitRunner.Result pullCurrent(Path dir) {
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return fail("無法讀取目前狀態：" + e.getMessage());
        }
        if (st.detached) {
            return fail("目前不在分支上（分離 HEAD），請先切換到分支再 Pull");
        }
        if (remoteNames(dir).isEmpty()) {
            return fail("這個專案沒有設定遠端（remote），沒有可 Pull 的內容");
        }
        if (st.upstream == null || st.upstream.isEmpty()) {
            return fail("目前分支「" + st.branch + "」沒有設定上游分支，無法 Pull；可以先 Push 建立上游，或改用 Fetch 後再處理");
        }
        if (st.upstream.contains("（遠端已不存在）")) {
            return fail("目前分支「" + st.branch + "」的上游 " + st.upstream.replace("（遠端已不存在）", "")
                    + " 在遠端已不存在，無法 Pull");
        }
        GitRunner.Result r = git.run(dir, "pull", "--ff-only");
        if (r.ok()) {
            String raw = r.text();
            String note = raw.toLowerCase(Locale.ROOT).contains("already up to date") ? "已經是最新，沒有新的 commit" : "已 Pull 更新 " + st.branch;
            return new GitRunner.Result(0, raw.isEmpty() ? note : note + "\n" + raw, "");
        }
        return new GitRunner.Result(r.exit, r.out, explainPullFailure(r));
    }

    static String explainPullFailure(GitRunner.Result r) {
        String raw = r == null ? "" : r.text();
        String low = raw.toLowerCase(Locale.ROOT);
        String msg;
        if (low.contains("not possible to fast-forward") || low.contains("diverging")) {
            msg = "本機與遠端各自有對方沒有的 commit，無法直接快轉更新，沒有變更任何檔案；請自行合併或 rebase 後再 Pull";
        } else if (low.contains("would be overwritten") || low.contains("commit your changes")
                || low.contains("please commit") || low.contains("local changes")) {
            msg = "有未提交的變更會被 Pull 覆蓋，沒有更新；請先提交或暫存這些變更";
        } else if (low.contains("conflict")) {
            msg = "Pull 發生衝突";
        } else if (low.contains("no tracking information")) {
            msg = "目前分支沒有設定上游分支，無法 Pull";
        } else {
            msg = "Pull 失敗";
        }
        return raw.isEmpty() || raw.equals(msg) ? msg : msg + "\n" + raw;
    }

    /**
     * 「分支」分頁的 Push：推送目前分支。有上游就 {@code git push}；
     * 沒有上游時選 origin（沒有 origin 而只有一個遠端就用那個遠端）執行 {@code git push -u <遠端> <分支>} 並設定上游。
     * 永遠不使用強制推送。
     */
    public GitRunner.Result pushCurrent(Path dir) {
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return fail("無法讀取目前狀態：" + e.getMessage());
        }
        if (st.detached) {
            return fail("目前不在分支上（分離 HEAD），請先切換到分支再 Push");
        }
        List<String> remotes = remoteNames(dir);
        if (remotes.isEmpty()) {
            return fail("這個專案沒有設定遠端（remote），無法 Push");
        }
        boolean hasUpstream = st.upstream != null && !st.upstream.isEmpty() && !st.upstream.contains("（遠端已不存在）");
        GitRunner.Result r;
        String target;
        if (hasUpstream) {
            r = git.run(dir, "push");
            target = st.upstream;
        } else {
            String remote = remotes.contains("origin") ? "origin" : remotes.size() == 1 ? remotes.get(0) : null;
            if (remote == null) {
                return fail("目前分支「" + st.branch + "」沒有上游，而且有多個遠端（" + String.join("、", remotes)
                        + "）但沒有 origin，不知道要推到哪一個");
            }
            if (!GitRunner.isSafeRef(remote) || !GitRunner.isSafeRef(st.branch)) {
                return fail("遠端或分支名稱不正確，無法 Push");
            }
            r = git.run(dir, "push", "-u", remote, st.branch);
            target = remote + "/" + st.branch;
        }
        if (r.ok()) {
            String raw = r.text();
            String note = raw.toLowerCase(Locale.ROOT).contains("everything up-to-date")
                    ? "遠端已經是最新，沒有需要 Push 的 commit"
                    : hasUpstream ? "已 Push " + st.branch + " 到 " + target
                    : "已 Push " + st.branch + " 到 " + target + "，並設定為上游";
            return new GitRunner.Result(0, raw.isEmpty() ? note : note + "\n" + raw, "");
        }
        if (isPushRejected(r)) {
            return new GitRunner.Result(r.exit, r.out, PUSH_REJECTED_TEXT + "\n" + r.text());
        }
        String raw = r.text();
        return new GitRunner.Result(r.exit, r.out, raw.isEmpty() ? "Push 失敗" : "Push 失敗\n" + raw);
    }

    /** 輸出區要顯示的 Push 指令（與 {@link #pushCurrent} 實際執行的一致）。 */
    public String pushCommandLabel(Path dir) {
        try {
            GitStatus st = parsedStatus(dir);
            if (st.detached) {
                return "push";
            }
            boolean hasUpstream = st.upstream != null && !st.upstream.isEmpty() && !st.upstream.contains("（遠端已不存在）");
            if (hasUpstream) {
                return "push";
            }
            List<String> remotes = remoteNames(dir);
            String remote = remotes.contains("origin") ? "origin" : remotes.size() == 1 ? remotes.get(0) : null;
            return remote == null ? "push" : "push -u " + remote + " " + st.branch;
        } catch (IOException e) {
            return "push";
        }
    }

    // ---- 歷史（#1545，只讀） ----

    private static final Pattern HASH = Pattern.compile("^[0-9a-f]{7,64}$");

    /**
     * 讀一頁歷史：{@code git log --topo-order}，all=true 時含所有本機／遠端分支（--all），否則只看目前分支；
     * 目前分支有追蹤中的上游（{@code @{u}}）時一併帶入，落後上游的提交也看得到（#1631）。
     * skip／limit 分頁；回傳依拓撲順序（子在父之前），可直接餵給 {@link GitGraph}。
     */
    public java.util.List<GitCommit> log(Path dir, boolean all, int skip, int limit) throws IOException {
        java.util.List<String> args = new ArrayList<>();
        args.add("log");
        args.add("--topo-order");
        args.add("--decorate=full");
        args.add("--no-color");
        args.add("--format=" + GitCommit.FORMAT);
        args.add("--skip=" + Math.max(0, skip));
        args.add("--max-count=" + Math.max(1, limit));
        if (all) {
            args.add("--all");
        } else {
            args.add("HEAD");
            String upstream = upstreamRef(dir);
            if (upstream != null) {
                args.add(upstream);
            }
        }
        GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
        if (!r.ok()) {
            String t = r.text().toLowerCase(Locale.ROOT);
            if (t.contains("does not have any commits") || t.contains("bad default revision")
                    || t.contains("unknown revision")) {
                return new ArrayList<>();
            }
            throw new IOException(r.text());
        }
        return GitCommit.parseLog(r.out);
    }

    /**
     * 目前分支追蹤中的上游完整 ref（例如 {@code refs/remotes/origin/main}）；
     * 沒設定上游、上游已不存在、分離 HEAD 或還沒有 commit 時回 null（#1631）。
     */
    String upstreamRef(Path dir) {
        GitRunner.Result name = git.run(dir, "rev-parse", "--symbolic-full-name", "@{u}");
        if (!name.ok()) {
            return null;
        }
        String ref = name.out == null ? "" : name.out.trim();
        if (ref.isEmpty() || ref.contains("\n") || !ref.startsWith("refs/")) {
            return null;
        }
        GitRunner.Result ok = git.run(dir, "rev-parse", "--verify", "--quiet", ref + "^{commit}");
        return ok.ok() ? ref : null;
    }

    /** 一個 commit 的完整訊息與變更檔案（merge 以第一個父 commit 為基準）。 */
    public static final class CommitDetail {
        public final String hash;
        public final String author;
        public final long time;
        public final String message;
        /** 每筆：狀態字（新增／修改／刪除／改名…）+ 路徑。 */
        public final java.util.List<String[]> files;

        CommitDetail(String hash, String author, long time, String message, java.util.List<String[]> files) {
            this.hash = hash;
            this.author = author;
            this.time = time;
            this.message = message;
            this.files = files;
        }
    }

    public CommitDetail commitDetail(Path dir, String hash) throws IOException {
        String h = hash == null ? "" : hash.trim();
        if (!HASH.matcher(h).matches()) {
            throw new IOException("commit 寫法不正確：" + h);
        }
        GitRunner.Result head = git.run(dir, "log", "-1", "--no-color", "--format=%H%x1f%an <%ae>%x1f%at%x1f%B", h);
        if (!head.ok()) {
            throw new IOException(head.text());
        }
        String[] f = head.out.split("\u001f", 4);
        if (f.length < 4) {
            throw new IOException("讀不到 commit：" + h);
        }
        long t;
        try {
            t = Long.parseLong(f[2].trim());
        } catch (NumberFormatException e) {
            t = 0;
        }
        GitRunner.Result names = git.run(dir, "log", "-1", "--no-color", "--format=", "--name-status",
                "-m", "--first-parent", h);
        if (!names.ok()) {
            throw new IOException(names.text());
        }
        return new CommitDetail(f[0].trim(), f[1].trim(), t, f[3].trim(), parseNameStatus(names.out));
    }

    static java.util.List<String[]> parseNameStatus(String out) {
        java.util.List<String[]> files = new ArrayList<>();
        if (out == null) {
            return files;
        }
        for (String line : out.split("\n")) {
            String l = line.replace("\r", "");
            if (l.trim().isEmpty()) {
                continue;
            }
            String[] p = l.split("\t");
            if (p.length < 2 || p[0].isEmpty()) {
                continue;
            }
            char k = p[0].charAt(0);
            String label;
            switch (k) {
                case 'A': label = "新增"; break;
                case 'M': label = "修改"; break;
                case 'D': label = "刪除"; break;
                case 'R': label = "改名"; break;
                case 'C': label = "複製"; break;
                case 'T': label = "類型"; break;
                default: label = String.valueOf(k); break;
            }
            String path = p.length >= 3 ? p[1] + " → " + p[2] : p[1];
            String oldPath = GitStatus.unquote(p[1]);
            String newPath = GitStatus.unquote(p.length >= 3 ? p[2] : p[1]);
            files.add(new String[] {label, path, oldPath, newPath});
        }
        return files;
    }

    /** 匯出 commit 用：回傳 {短 hash, 訊息首行}；rev 不合法或不存在丟 IOException。空白＝HEAD。 */
    public String[] commitSummary(Path dir, String rev) throws IOException {
        String v = normalizeRev(rev);
        if (!REV.matcher(v).matches() || v.startsWith("-")) {
            throw new IOException("commit 寫法不正確（可輸入 HEAD、HEAD~1、分支名或 SHA）");
        }
        GitRunner.Result r = git.run(dir, "log", "-1", "--no-color", "--format=%h%x1f%s", v + "^{commit}", "--");
        if (!r.ok()) {
            throw new IOException("找不到 commit：" + v);
        }
        String[] f = r.out.trim().split("\u001f", 2);
        return new String[] {f[0], f.length > 1 ? f[1] : ""};
    }

    /** 輸入框留空時當作 HEAD（#1545）。 */
    static String normalizeRev(String rev) {
        String v = rev == null ? "" : rev.trim();
        return v.isEmpty() ? "HEAD" : v;
    }

    /** 匯出 commit 的預設檔名：{@code <短 hash>-<訊息前幾個字>.patch}，例如 {@code 1a2b3c4-fix-login.patch}。 */
    static String patchFileName(String shortHash, String subject) {
        String h = shortHash == null ? "" : shortHash.replaceAll("[^0-9a-fA-F]", "");
        StringBuilder slug = new StringBuilder();
        String s = subject == null ? "" : subject.trim().toLowerCase(Locale.ROOT);
        boolean dash = false;
        int count = 0;
        for (int i = 0; i < s.length() && count < 24; ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isLetterOrDigit(cp)) {
                if (dash && slug.length() > 0) {
                    slug.append('-');
                    count++;
                }
                dash = false;
                slug.appendCodePoint(cp);
                count++;
            } else {
                dash = true;
            }
        }
        String base = h.isEmpty() ? "commit" : h;
        return slug.length() == 0 ? base + ".patch" : base + "-" + slug + ".patch";
    }

    /** 匯出未提交變更（含已暫存）為 patch；沒有變更回 null。 */
    public String diffOfWorkingTree(Path dir) throws IOException {
        GitRunner.Result head = git.run(dir, "rev-parse", "--verify", "HEAD");
        GitRunner.Result r = head.ok()
                ? git.run(dir, "diff", "--binary", "--no-ext-diff", "--no-textconv", "HEAD")
                : git.run(dir, "diff", "--binary", "--no-ext-diff", "--no-textconv", "--cached");
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return r.out.isEmpty() ? null : r.out;
    }

    /** 匯出工作區的結果（#1903）。 */
    public static final class WorkingPatch {
        /** patch 內容；沒有任何可匯出的變更時為 null。 */
        public final String patch;
        /** 包含的未追蹤檔數量。 */
        public final int untracked;

        WorkingPatch(String patch, int untracked) {
            this.patch = patch;
            this.untracked = untracked;
        }
    }

    /**
     * 匯出未提交變更；includeUntracked 為 true 時也包含未追蹤檔（遵守 .gitignore）（#1903）。
     * 做法：把索引檔複製到暫存檔，對暫存副本 {@code git add -N}，再用暫存副本 {@code git diff HEAD}，
     * 所以不會動到使用者真正的索引或工作區。
     */
    public WorkingPatch exportWorkingTree(Path dir, boolean includeUntracked) throws IOException {
        String base = diffOfWorkingTree(dir);
        if (!includeUntracked) {
            return new WorkingPatch(base, 0);
        }
        GitRunner.Result ls = git.run(dir, "ls-files", "--others", "--exclude-standard", "-z");
        if (!ls.ok()) {
            throw new IOException(ls.text());
        }
        List<String> files = new ArrayList<>();
        for (String f : ls.out.split("\u0000")) {
            if (!f.isEmpty() && (Files.isRegularFile(dir.resolve(f), java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(dir.resolve(f)))) {
                files.add(f);
            }
        }
        if (files.isEmpty()) {
            return new WorkingPatch(base, 0);
        }
        GitRunner.Result gp = git.run(dir, "rev-parse", "--git-path", "index");
        if (!gp.ok()) {
            throw new IOException(gp.text());
        }
        Path index = dir.resolve(gp.out.trim());
        Path tmpDir = Files.createTempDirectory("gittools-index");
        Path tmpIndex = tmpDir.resolve("index");
        try {
            if (Files.isRegularFile(index)) {
                Files.copy(index, tmpIndex);
            }
            java.util.Map<String, String> env = new java.util.HashMap<>();
            env.put("GIT_INDEX_FILE", tmpIndex.toAbsolutePath().toString());
            List<String> add = new ArrayList<>(Arrays.asList("add", "-N", "--"));
            add.addAll(files);
            GitRunner.Result a = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env, add.toArray(new String[0]));
            if (!a.ok()) {
                throw new IOException(a.text());
            }
            GitRunner.Result head = git.run(dir, "rev-parse", "--verify", "HEAD");
            String out;
            if (head.ok()) {
                GitRunner.Result d = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env,
                        "diff", "--binary", "--no-ext-diff", "--no-textconv", "HEAD");
                if (!d.ok()) {
                    throw new IOException(d.text());
                }
                out = d.out;
            } else {
                // 還沒有 commit：已暫存的在 --cached，intent-to-add 的新檔在未暫存 diff，兩段接起來
                GitRunner.Result c = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env,
                        "diff", "--binary", "--no-ext-diff", "--no-textconv", "--cached");
                GitRunner.Result u = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env,
                        "diff", "--binary", "--no-ext-diff", "--no-textconv");
                if (!c.ok() || !u.ok()) {
                    throw new IOException(c.ok() ? u.text() : c.text());
                }
                out = c.out + (c.out.isEmpty() || c.out.endsWith("\n") || u.out.isEmpty() ? "" : "\n") + u.out;
            }
            String patch = out.isEmpty() ? null : out;
            return new WorkingPatch(patch, files.size());
        } finally {
            try {
                Files.deleteIfExists(tmpIndex);
                Files.deleteIfExists(tmpDir);
            } catch (IOException ignored) {
                // 暫存檔清不掉不影響結果
            }
        }
    }

    /** 目前變更的檔案（含未追蹤檔，遵守 .gitignore）；用 -z 讀，含空白／中文的檔名也不會被跳脫。 */
    public List<GitStatus.Change> changedFiles(Path dir) throws IOException {
        GitRunner.Result r = git.run(dir, "status", "--porcelain=v1", "-z", "--untracked-files=all");
        if (!r.ok()) {
            throw new IOException(r.text().isEmpty() ? "無法讀取狀態" : r.text());
        }
        return GitStatus.parseZ(r.out);
    }

    /**
     * 只把勾選的變更檔案匯出成 patch。已追蹤檔用 {@code git diff HEAD -- <檔案>}（還沒有 commit 時用 --cached，
     * 再加上未暫存的差異）；勾選的未追蹤檔先在「索引的暫存副本」上 {@code git add -N}，再用同一個暫存副本 diff，
     * 所以使用者真正的索引與工作區都不會被動到。沒有可匯出的內容時 patch 為 null。
     */
    public WorkingPatch exportSelected(Path dir, List<GitStatus.Change> selected) throws IOException {
        java.util.LinkedHashSet<String> tracked = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> untracked = new java.util.LinkedHashSet<>();
        for (GitStatus.Change c : selected) {
            if (c.untracked()) {
                String f = c.newPath();
                if (Files.isRegularFile(dir.resolve(f), java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        || Files.isSymbolicLink(dir.resolve(f))) {
                    untracked.add(f);
                }
            } else {
                tracked.add(c.newPath());
                if (c.renamed()) {
                    tracked.add(c.oldPath());
                }
            }
        }
        boolean head = git.run(dir, "rev-parse", "--verify", "--quiet", "HEAD").ok();
        StringBuilder out = new StringBuilder();
        if (!tracked.isEmpty()) {
            if (head) {
                out.append(diffPaths(dir, null, tracked, "HEAD"));
            } else {
                appendPart(out, diffPaths(dir, null, tracked, "--cached"));
                appendPart(out, diffPaths(dir, null, tracked, null));
            }
        }
        if (!untracked.isEmpty()) {
            GitRunner.Result gp = git.run(dir, "rev-parse", "--git-path", "index");
            if (!gp.ok()) {
                throw new IOException(gp.text());
            }
            Path index = dir.resolve(gp.out.trim());
            Path tmpDir = Files.createTempDirectory("gittools-index");
            Path tmpIndex = tmpDir.resolve("index");
            try {
                if (Files.isRegularFile(index)) {
                    Files.copy(index, tmpIndex);
                }
                java.util.Map<String, String> env = new java.util.HashMap<>();
                env.put("GIT_INDEX_FILE", tmpIndex.toAbsolutePath().toString());
                List<String> add = new ArrayList<>(Arrays.asList("add", "-N", "--"));
                add.addAll(untracked);
                GitRunner.Result a = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env, add.toArray(new String[0]));
                if (!a.ok()) {
                    throw new IOException(a.text());
                }
                if (head) {
                    appendPart(out, diffPaths(dir, env, untracked, "HEAD"));
                } else {
                    appendPart(out, diffPaths(dir, env, untracked, null));
                }
            } finally {
                try {
                    Files.deleteIfExists(tmpIndex);
                    Files.deleteIfExists(tmpDir);
                } catch (IOException ignored) {
                    // 暫存檔清不掉不影響結果
                }
            }
        }
        String patch = out.length() == 0 ? null : out.toString();
        return new WorkingPatch(patch, untracked.size());
    }

    private static void appendPart(StringBuilder out, String part) {
        if (part == null || part.isEmpty()) {
            return;
        }
        if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
            out.append('\n');
        }
        out.append(part);
    }

    /** {@code git diff --binary [--cached|HEAD] -- <檔案…>}；路徑用 :(literal) 避免被當成萬用字元。 */
    private String diffPaths(Path dir, java.util.Map<String, String> env, java.util.Collection<String> paths,
                             String mode) throws IOException {
        List<String> args = new ArrayList<>(Arrays.asList("diff", "--binary", "--no-ext-diff", "--no-textconv"));
        if (mode != null) {
            args.add(mode);
        }
        args.add("--");
        for (String p : paths) {
            args.add(":(literal)" + p);
        }
        GitRunner.Result r = git.runEnv(dir, GitRunner.DEFAULT_TIMEOUT_SECONDS, env, args.toArray(new String[0]));
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return r.out;
    }

    /** 匯出指定 commit（含 format-patch 信頭）；rev 不合法或不存在丟 IOException。 */
    public String formatPatch(Path dir, String rev) throws IOException {
        String v = normalizeRev(rev);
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
            note = "已暫存目前變更，並從 " + dest.name + " 建立本機分支 " + dest.localName + " 後切換" + "\n要套回請到「暫存」分頁";
        } else if (mode == SwitchMode.STASH_FIRST) {
            note = "已暫存目前變更，並切換到 " + dest.localName + "\n要套回請到「暫存」分頁";
        } else if (createFromRemote) {
            note = "已從 " + dest.name + " 建立本機分支 " + dest.localName + "（追蹤 " + dest.name + "）並切換";
        } else if (dest.remote) {
            note = "本機已有 " + dest.localName + "，已切換到本機分支 " + dest.localName;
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

    // ---- 清理瘦身（#1893） ----

    static final long GC_TIMEOUT_SECONDS = 1800;

    /** 檔案大小的白話寫法：500 MB、1.5 MB、820 KB、0 B。 */
    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return Math.max(0, bytes) + " B";
        }
        String[] unit = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < unit.length - 1) {
            v /= 1024;
            i++;
        }
        String num = v >= 10 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
        if (num.endsWith(".0")) {
            num = num.substring(0, num.length() - 2);
        }
        return num + " " + unit[i];
    }

    /** 這個專案 .git 資料夾的大小（所有檔案加總）；找不到回 0。 */
    public long gitDirSize(Path dir) {
        Path gitDir = null;
        GitRunner.Result r = git.run(dir, "rev-parse", "--git-dir");
        if (r.ok() && !r.out.trim().isEmpty()) {
            gitDir = dir.resolve(r.out.trim()).normalize();
        }
        if (gitDir == null || !Files.isDirectory(gitDir)) {
            gitDir = dir.resolve(".git");
        }
        if (!Files.isDirectory(gitDir)) {
            return 0;
        }
        final long[] total = {0};
        try {
            Files.walkFileTree(gitDir, new java.nio.file.SimpleFileVisitor<Path>() {
                @Override
                public java.nio.file.FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a) {
                    if (a.isRegularFile()) {
                        total[0] += a.size();
                    }
                    return java.nio.file.FileVisitResult.CONTINUE;
                }

                @Override
                public java.nio.file.FileVisitResult visitFileFailed(Path f, IOException e) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // 算多少是多少
        }
        return total[0];
    }

    /** 「.git：500 MB → 250 MB」。 */
    public static String sizeSummary(long before, long after) {
        return ".git：" + formatSize(before) + " → " + formatSize(after);
    }

    /**
     * 清理瘦身：fetch --prune（沒有遠端就略過）→ reflog expire → gc --prune=now（可加 --aggressive）。
     * 每一步的標題與輸出都交給 log；任何一步失敗就停下來回傳失敗。成功時回傳的輸出是「.git：清理前 → 清理後」。
     * 本機分支、commit 與工作區的修改都不會被動到。
     */
    public GitRunner.Result cleanup(Path dir, boolean aggressive, java.util.function.Consumer<String> log) {
        long before = gitDirSize(dir);
        log.accept(".git 目前大小：" + formatSize(before));
        GitRunner.Result remotes = git.run(dir, "remote");
        if (!remotes.ok()) {
            return new GitRunner.Result(remotes.exit, "", "讀取遠端失敗：" + remotes.text());
        }
        if (remotes.out.trim().isEmpty()) {
            log.accept("沒有設定遠端（remote），略過 fetch --prune");
        } else {
            log.accept("$ git fetch --prune");
            GitRunner.Result f = git.runWithTimeout(dir, GC_TIMEOUT_SECONDS, "fetch", "--prune");
            if (!f.text().isEmpty()) {
                log.accept(f.text());
            }
            if (!f.ok()) {
                return new GitRunner.Result(f.exit, "", "fetch --prune 失敗，已停止，後面的步驟沒有執行（代碼 " + f.exit + "）");
            }
        }
        log.accept("$ git reflog expire --expire=now --all");
        GitRunner.Result e = git.runWithTimeout(dir, GC_TIMEOUT_SECONDS, "reflog", "expire", "--expire=now", "--all");
        if (!e.text().isEmpty()) {
            log.accept(e.text());
        }
        if (!e.ok()) {
            return new GitRunner.Result(e.exit, "", "reflog expire 失敗，已停止（代碼 " + e.exit + "）");
        }
        log.accept(aggressive ? "$ git gc --prune=now --aggressive（深度壓縮，較慢）" : "$ git gc --prune=now");
        GitRunner.Result g = aggressive
                ? git.runWithTimeout(dir, GC_TIMEOUT_SECONDS, "gc", "--prune=now", "--aggressive")
                : git.runWithTimeout(dir, GC_TIMEOUT_SECONDS, "gc", "--prune=now");
        if (!g.text().isEmpty()) {
            log.accept(g.text());
        }
        if (!g.ok()) {
            return new GitRunner.Result(g.exit, "", "gc 失敗（代碼 " + g.exit + "）");
        }
        long after = gitDirSize(dir);
        return new GitRunner.Result(0, "清理完成。" + sizeSummary(before, after), "");
    }

    // ---- 刪除分支（#1893） ----

    /** 可以刪的本機分支：排除目前所在的分支（分離 HEAD 時全部都能刪）。 */
    public static List<GitBranch> deletableBranches(List<GitBranch> local, String current) {
        List<GitBranch> out = new ArrayList<>();
        if (local == null) {
            return out;
        }
        for (GitBranch b : local) {
            if (b.remote || b.name.equals(current)) {
                continue;
            }
            out.add(b);
        }
        return out;
    }

    /**
     * 這個本機分支在遠端有沒有同名的分支（例如 feature/x ↔ origin/feature/x）。
     * 多個遠端都有時優先 origin，其次依清單順序第一個；沒有回 null。
     */
    public static GitBranch remoteCounterpart(List<GitBranch> remote, String branch) {
        if (remote == null || branch == null) {
            return null;
        }
        GitBranch first = null;
        for (GitBranch b : remote) {
            if (!b.remote || !b.localName.equals(branch) || b.name.indexOf('/') < 0) {
                continue;
            }
            if (b.name.startsWith("origin/")) {
                return b;
            }
            if (first == null) {
                first = b;
            }
        }
        return first;
    }

    /** {@code git branch -d} 因為分支還有沒合併的 commit 而拒絕。 */
    static boolean isNotFullyMerged(GitRunner.Result r) {
        return r != null && !r.ok() && r.text().toLowerCase(Locale.ROOT).contains("not fully merged");
    }

    /**
     * 刪除本機分支；可再一併刪遠端分支。
     * @param remoteRef 要一併刪除的遠端分支（例如 {@code origin/feature/x}）；null＝只刪本機
     * @param force false＝{@code branch -d}（沒合併會失敗，用 {@link #isNotFullyMerged} 判斷）；true＝{@code branch -D}
     * 遠端只在本機刪成功之後才刪，而且該遠端分支必須還在 {@code git branch -r} 的清單裡。
     */
    public GitRunner.Result deleteBranch(Path dir, String name, String remoteRef, boolean force) {
        String n = name == null ? "" : name.trim();
        if (!GitRunner.isSafeDeleteName(n)) {
            return new GitRunner.Result(-1, "", n.isEmpty() ? "請選擇要刪除的分支" : "分支名稱不正確：" + n);
        }
        GitRunner.Result head = git.run(dir, "rev-parse", "--abbrev-ref", "HEAD");
        if (head.ok() && head.out.trim().equals(n)) {
            return new GitRunner.Result(-1, "", "不能刪除目前所在的分支「" + n + "」，請先切換到別的分支");
        }
        if (!localBranchExists(dir, n)) {
            return new GitRunner.Result(-1, "", "找不到本機分支「" + n + "」");
        }
        String remote = null;
        String remoteBranch = null;
        if (remoteRef != null && !remoteRef.isBlank()) {
            int slash = remoteRef.indexOf('/');
            if (slash <= 0 || slash == remoteRef.length() - 1) {
                return new GitRunner.Result(-1, "", "遠端分支名稱不正確：" + remoteRef);
            }
            remote = remoteRef.substring(0, slash);
            remoteBranch = remoteRef.substring(slash + 1);
        }
        GitRunner.Result r = git.run(dir, "branch", force ? "-D" : "-d", n);
        if (!r.ok()) {
            return r;
        }
        StringBuilder out = new StringBuilder("已刪除本機分支 " + n);
        String raw = r.text();
        if (!raw.isEmpty()) {
            out.append("\n").append(raw);
        }
        if (remote == null) {
            return new GitRunner.Result(0, out.toString(), "");
        }
        boolean stillThere = false;
        try {
            for (GitBranch b : listRemoteBranches(dir)) {
                if (b.name.equals(remoteRef)) {
                    stillThere = true;
                    break;
                }
            }
        } catch (IOException ignored) {
            // 讀不到遠端清單就當作不存在，不硬刪
        }
        if (!stillThere) {
            out.append("\n找不到遠端分支 ").append(remoteRef).append("，沒有刪除遠端");
            return new GitRunner.Result(0, out.toString(), "");
        }
        GitRunner.Result p = git.run(dir, "push", remote, "--delete", remoteBranch);
        if (!p.ok()) {
            String why = p.text().isEmpty() ? "代碼 " + p.exit : p.text();
            return new GitRunner.Result(p.exit, out.toString(),
                    "本機分支已刪除，但刪除遠端分支 " + remoteRef + " 失敗：" + why);
        }
        out.append("\n已刪除遠端分支 ").append(remoteRef);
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


    // ---- 差異檢視、commit、push、作者（#1570） ----

    /** 未提交變更的差異：已暫存與未暫存兩段都看；未追蹤檔顯示全文；二進位只顯示大小。 */
    public GitDiff workingDiff(Path dir, GitStatus.Change c) throws IOException {
        String title = c.label() + "　" + c.newPath();
        Path file = dir.resolve(c.newPath());
        if (c.untracked()) {
            return GitDiff.untracked(title, file);
        }
        List<String[]> sections = new ArrayList<>();
        if (c.staged()) {
            GitRunner.Result r = c.renamed()
                    ? git.run(dir, "diff", "--no-color", "--no-ext-diff", "--no-textconv", "-M", "--cached", "--", c.oldPath(), c.newPath())
                    : git.run(dir, "diff", "--no-color", "--no-ext-diff", "--no-textconv", "--cached", "--", c.newPath());
            if (!r.ok()) {
                throw new IOException(r.text());
            }
            sections.add(new String[] {"── 已暫存的變更 ──", r.out});
        }
        if (c.unstaged()) {
            GitRunner.Result r = git.run(dir, "diff", "--no-color", "--no-ext-diff", "--no-textconv", "--", c.newPath());
            if (!r.ok()) {
                throw new IOException(r.text());
            }
            sections.add(new String[] {"── 未暫存的變更 ──", r.out});
        }
        return GitDiff.fromSections(title, sections, file);
    }

    /** 歷史 commit 裡某個檔案的差異；merge commit 對第一個 parent 比較。 */
    public GitDiff commitFileDiff(Path dir, String hash, String oldPath, String newPath) throws IOException {
        String h = hash == null ? "" : hash.trim();
        if (!HASH.matcher(h).matches()) {
            throw new IOException("commit 寫法不正確：" + h);
        }
        List<String> args = new ArrayList<>(java.util.Arrays.asList(
                "log", "-1", "-p", "-M", "-m", "--first-parent", "--no-color", "--no-ext-diff", "--no-textconv", "--format=", h, "--"));
        args.add(newPath);
        if (oldPath != null && !oldPath.equals(newPath)) {
            args.add(oldPath);
        }
        GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        List<String[]> sections = new ArrayList<>();
        sections.add(new String[] {null, r.out});
        String title = (oldPath != null && !oldPath.equals(newPath) ? oldPath + " → " : "") + newPath;
        return GitDiff.fromSections(title, sections, null);
    }

    /** commit 作者與設定來源。 */
    public static final class Author {
        public enum Source { LOCAL, GLOBAL, NONE }

        public final String name;
        public final String email;
        public final Source source;

        Author(String name, String email, Source source) {
            this.name = name;
            this.email = email;
            this.source = source;
        }

        public boolean complete() {
            return name != null && !name.isEmpty() && email != null && !email.isEmpty();
        }

        /** 例如「作者：小明 <a@b.c>（全域設定）」。 */
        public String display() {
            if (source == Source.NONE || !complete()) {
                String n = name == null || name.isEmpty() ? "（未設定名字）" : name;
                String e = email == null || email.isEmpty() ? "（未設定 email）" : email;
                return "作者：" + n + " <" + e + ">（尚未設定，commit 前會請你填寫）";
            }
            return "作者：" + name + " <" + email + ">（" + (source == Source.LOCAL ? "專案設定" : "全域設定") + "）";
        }
    }

    /** {@code git config --show-origin --get} 的一行：「file:路徑\t值」→ {來源, 值}；沒設定回 null。 */
    static String[] parseOrigin(String out) {
        if (out == null) {
            return null;
        }
        String line = out.trim();
        if (line.isEmpty()) {
            return null;
        }
        int tab = line.indexOf('\t');
        if (tab < 0) {
            return new String[] {"", line};
        }
        return new String[] {line.substring(0, tab), line.substring(tab + 1).trim()};
    }

    /** 來源是不是這個專案自己的設定（.git/config 或 worktree 的 config）。 */
    static boolean isLocalOrigin(String origin) {
        if (origin == null) {
            return false;
        }
        String o = origin.replace('\\', '/');
        if (o.startsWith("file:")) {
            o = o.substring(5);
        }
        return o.equals(".git/config") || o.endsWith("/.git/config") || o.endsWith(".git/config.worktree")
                || o.endsWith("/config.worktree") || (o.contains("/.git/worktrees/") && o.endsWith("/config"));
    }

    static Author.Source sourceOf(String[] name, String[] email) {
        if (name == null || email == null) {
            return Author.Source.NONE;
        }
        return isLocalOrigin(name[0]) || isLocalOrigin(email[0]) ? Author.Source.LOCAL : Author.Source.GLOBAL;
    }

    public Author author(Path dir) {
        String[] name = parseOrigin(configOut(dir, "user.name"));
        String[] email = parseOrigin(configOut(dir, "user.email"));
        return new Author(name == null ? null : name[1], email == null ? null : email[1], sourceOf(name, email));
    }

    private String configOut(Path dir, String key) {
        GitRunner.Result r = git.run(dir, "config", "--show-origin", "--get", key);
        return r.ok() ? r.out : null;
    }

    /** 只寫這個專案（git config --local），不動全域。 */
    public GitRunner.Result setLocalAuthor(Path dir, String name, String email) throws IOException {
        String n = name == null ? "" : name.trim();
        String e = email == null ? "" : email.trim();
        if (n.isEmpty() || e.isEmpty()) {
            throw new IOException("名字和 email 都要填");
        }
        if (n.contains("\n") || e.contains("\n") || !e.contains("@") || e.contains(" ")) {
            throw new IOException("email 格式不正確");
        }
        GitRunner.Result r = git.run(dir, "config", "--local", "user.name", n);
        if (!r.ok()) {
            return r;
        }
        return git.run(dir, "config", "--local", "user.email", e);
    }

    /** 要 git add 的路徑：只有工作區有變更（含未追蹤、刪除）的才需要加；只暫存過的不必再加。 */
    static List<String> pathsToAdd(List<GitStatus.Change> changes) {
        List<String> out = new ArrayList<>();
        for (GitStatus.Change c : changes) {
            if (c.unstaged() && !out.contains(c.newPath())) {
                out.add(c.newPath());
            }
        }
        return out;
    }

    /** commit 的 pathspec：勾選的檔案，更名時新舊路徑都列，讓 git 只提交這些檔案。 */
    static List<String> pathsToCommit(List<GitStatus.Change> changes) {
        List<String> out = new ArrayList<>();
        for (GitStatus.Change c : changes) {
            if (c.renamed() && !out.contains(c.oldPath())) {
                out.add(c.oldPath());
            }
            if (!out.contains(c.newPath())) {
                out.add(c.newPath());
            }
        }
        return out;
    }

    /** 只提交勾選的檔案：先 git add -- 勾選的檔案，再 git commit -F 訊息 -- 這些檔案（沒勾的不受影響）。 */
    public GitRunner.Result commitSelected(Path dir, List<GitStatus.Change> changes, String message) throws IOException {
        if (changes == null || changes.isEmpty()) {
            throw new IOException("請先勾選要提交的檔案");
        }
        if (message == null || message.trim().isEmpty()) {
            throw new IOException("請輸入 commit 訊息");
        }
        List<String> add = pathsToAdd(changes);
        if (!add.isEmpty()) {
            List<String> args = new ArrayList<>();
            args.add("add");
            args.add("--");
            args.addAll(add);
            GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
            if (!r.ok()) {
                return r;
            }
        }
        Path msg = Files.createTempFile("syshelper-commit-", ".txt");
        try {
            Files.write(msg, message.trim().concat("\n").getBytes(StandardCharsets.UTF_8));
            List<String> args = new ArrayList<>();
            args.add("commit");
            args.add("-F");
            args.add(msg.toString());
            args.add("--");
            args.addAll(pathsToCommit(changes));
            return git.run(dir, args.toArray(new String[0]));
        } finally {
            Files.deleteIfExists(msg);
        }
    }

    /** push 參數：有上游就 {@code push}；沒有上游用 {@code push -u origin <分支>}。永遠不加強制推送。 */
    static String[] pushArgs(GitStatus st) {
        if (st.upstream == null || st.upstream.isEmpty() || st.upstream.contains("（遠端已不存在）")) {
            return new String[] {"push", "-u", "origin", st.branch};
        }
        return new String[] {"push"};
    }

    public GitRunner.Result push(Path dir) throws IOException {
        GitStatus st = parsedStatus(dir);
        if (st.detached) {
            throw new IOException("目前是分離 HEAD，請先切換到分支再 push");
        }
        return git.run(dir, pushArgs(st));
    }

    /** push 被拒（遠端有新的 commit）。 */
    static boolean isPushRejected(GitRunner.Result r) {
        if (r == null || r.ok()) {
            return false;
        }
        String t = r.text().toLowerCase(Locale.ROOT);
        return t.contains("[rejected]") || t.contains("non-fast-forward") || t.contains("fetch first")
                || t.contains("updates were rejected") || t.contains("[remote rejected]");
    }

    static final String PUSH_REJECTED_TEXT = "push 被拒：遠端有你本機沒有的新 commit。請先按 pull 更新，再 push（不提供強制推送）。";

    /** 要 push 的 commit 數：有上游＝領先數；沒有上游＝還沒在任何遠端上的 commit 數；沒有 origin 回 -1。 */
    public int unpushedCount(Path dir, GitStatus st) {
        if (st.detached) {
            return 0;
        }
        if (st.upstream != null && !st.upstream.isEmpty() && !st.upstream.contains("（遠端已不存在）")) {
            return st.ahead;
        }
        GitRunner.Result url = git.run(dir, "config", "--get", "remote.origin.url");
        if (!url.ok() || url.out.trim().isEmpty()) {
            return -1;
        }
        GitRunner.Result r = git.run(dir, "rev-list", "--count", "HEAD", "--not", "--remotes");
        if (!r.ok()) {
            return 0;
        }
        try {
            return Integer.parseInt(r.out.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---- 暫存（stash）清單與套用（#1585） ----

    /** 一筆暫存。 */
    public static final class StashEntry {
        public final String ref;      // stash@{0}
        public final String branch;   // 暫存當下所在分支；解析不到為 ""
        public final String message;  // 使用者／SysHelper 寫的名稱；沒有就是 WIP 的 commit 摘要
        public final long time;       // 秒

        StashEntry(String ref, String branch, String message, long time) {
            this.ref = ref;
            this.branch = branch;
            this.message = message;
            this.time = time;
        }

        public int index() {
            return Integer.parseInt(ref.substring(ref.indexOf('{') + 1, ref.indexOf('}')));
        }

        @Override
        public String toString() {
            return ref + "　" + message;
        }
    }

    /** 解析 {@code git stash list --format=%gd%x1f%ct%x1f%gs}；%gs 是「On 分支: 訊息」或「WIP on 分支: hash 摘要」。 */
    static List<StashEntry> parseStashList(String out) {
        List<StashEntry> list = new ArrayList<>();
        if (out == null) {
            return list;
        }
        for (String line : out.split("\r?\n")) {
            String[] f = line.split("\u001f", 3);
            if (f.length < 3 || !f[0].startsWith("stash@{")) {
                continue;
            }
            long t;
            try {
                t = Long.parseLong(f[1].trim());
            } catch (NumberFormatException e) {
                t = 0;
            }
            String subject = f[2].trim();
            String branch = "";
            String msg = subject;
            String rest = null;
            if (subject.startsWith("WIP on ")) {
                rest = subject.substring(7);
            } else if (subject.startsWith("On ")) {
                rest = subject.substring(3);
            }
            if (rest != null) {
                int colon = rest.indexOf(": ");
                if (colon > 0) {
                    branch = rest.substring(0, colon);
                    msg = rest.substring(colon + 2);
                    if (subject.startsWith("WIP on ")) {
                        msg = "WIP：" + msg;
                    }
                }
            }
            list.add(new StashEntry(f[0].trim(), branch, msg, t));
        }
        return list;
    }

    public List<StashEntry> stashList(Path dir) throws IOException {
        GitRunner.Result r = git.run(dir, "stash", "list", GitRunner.STASH_LIST_FORMAT);
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        return parseStashList(r.out);
    }

    /** 某筆暫存的差異（含未追蹤檔；git 太舊不支援 --include-untracked 時退回只看已追蹤的）。 */
    public GitDiff stashDiff(Path dir, StashEntry e) throws IOException {
        GitRunner.Result r = git.run(dir, "stash", "show", "-p", "--include-untracked", "--no-color", e.ref);
        if (!r.ok() && r.text().toLowerCase(Locale.ROOT).contains("include-untracked")) {
            r = git.run(dir, "stash", "show", "-p", "--no-color", e.ref);
        }
        if (!r.ok()) {
            throw new IOException(r.text());
        }
        List<String[]> sections = new ArrayList<>();
        sections.add(new String[] {null, r.out});
        return GitDiff.fromSections(e.ref + "　" + e.message, sections, null);
    }

    private static void checkRef(String ref) throws IOException {
        if (ref == null || !ref.matches("^stash@\\{\\d{1,4}\\}$")) {
            throw new IOException("暫存名稱不正確");
        }
    }

    /** git stash apply：套用後保留 stash。 */
    public GitRunner.Result stashApply(Path dir, String ref) throws IOException {
        checkRef(ref);
        GitRunner.Result r = git.run(dir, "stash", "apply", ref);
        return r.ok() ? new GitRunner.Result(0, "已套用 " + ref + "（暫存仍保留）\n" + r.text(), "")
                : new GitRunner.Result(r.exit, r.out, explainApplyFailure(r, false));
    }

    /** git stash pop：成功才刪；衝突或失敗時 git 會保留 stash。 */
    public GitRunner.Result stashPop(Path dir, String ref) throws IOException {
        checkRef(ref);
        GitRunner.Result r = git.run(dir, "stash", "pop", ref);
        return r.ok() ? new GitRunner.Result(0, "已套用並刪除 " + ref + "\n" + r.text(), "")
                : new GitRunner.Result(r.exit, r.out, explainApplyFailure(r, true));
    }

    /** git stash drop：呼叫端要先請使用者確認。 */
    public GitRunner.Result stashDrop(Path dir, String ref) throws IOException {
        checkRef(ref);
        GitRunner.Result r = git.run(dir, "stash", "drop", ref);
        return r.ok() ? new GitRunner.Result(0, "已刪除 " + ref + "\n" + r.text(), "") : r;
    }

    static String explainApplyFailure(GitRunner.Result r, boolean pop) {
        String raw = r == null ? "" : r.text();
        String lower = raw.toLowerCase(Locale.ROOT);
        String keep = pop ? "暫存仍保留，沒有刪除" : "暫存仍保留";
        String head;
        if (lower.contains("conflict")) {
            head = "套用時有衝突，" + keep + "。請先解決衝突（或還原相關檔案）後再處理";
        } else if (lower.contains("would be overwritten") || lower.contains("local changes")
                || lower.contains("untracked working tree files")) {
            head = "目前有衝突的未提交變更，" + keep + "。請先提交或處理目前的變更後再套用";
        } else {
            head = "套用失敗，" + keep;
        }
        return raw.isEmpty() ? head : head + "\n" + raw;
    }

    // ---- 切到某個 commit（分離 HEAD）與回到分支 ----

    /** 目前 HEAD 的位置。 */
    public static final class HeadInfo {
        /** 在分支上時是分支名；分離 HEAD 時為 null。 */
        public final String branch;
        public final boolean detached;
        /** 短 hash（7 碼左右）。 */
        public final String shortHash;
        /** 完整 hash。 */
        public final String hash;
        /** HEAD commit 的訊息首行。 */
        public final String subject;

        HeadInfo(String branch, boolean detached, String shortHash, String hash, String subject) {
            this.branch = branch;
            this.detached = detached;
            this.shortHash = shortHash;
            this.hash = hash;
            this.subject = subject;
        }
    }

    public HeadInfo headInfo(Path dir) throws IOException {
        // 只多一次 git：%D 在分支上是「HEAD -> refs/heads/<分支>」，分離 HEAD 時只有「HEAD」
        GitRunner.Result r = git.run(dir, "log", "-1", "--no-color", "--decorate=full",
                "--format=%h%x1f%H%x1f%D%x1f%s", "HEAD", "--");
        if (!r.ok()) {
            // 還沒有任何 commit 的新分支
            return new HeadInfo(null, false, "", "", "");
        }
        String[] f = r.out.replace("\r\n", "\n").trim().split("\u001f", 4);
        String branch = null;
        for (String part : (f.length > 2 ? f[2] : "").split(",")) {
            String t = part.trim();
            if (t.startsWith("HEAD -> refs/heads/")) {
                branch = t.substring("HEAD -> refs/heads/".length());
            }
        }
        return new HeadInfo(branch, branch == null, f[0], f.length > 1 ? f[1] : "", f.length > 3 ? f[3] : "");
    }

    /** 有沒有已追蹤檔案的未提交變更（已暫存或未暫存）；未追蹤的新檔案不算。 */
    public static boolean hasTrackedChanges(GitStatus st) {
        if (st == null) {
            return false;
        }
        for (GitStatus.Change c : st.changes) {
            if (!c.untracked()) {
                return true;
            }
        }
        return false;
    }

    static int trackedChangeCount(GitStatus st) {
        int n = 0;
        if (st != null) {
            for (GitStatus.Change c : st.changes) {
                if (!c.untracked()) {
                    n++;
                }
            }
        }
        return n;
    }

    /** 切換結果：blocked＝因為有未提交變更而沒有執行。 */
    public static final class CheckoutResult {
        public final boolean ok;
        public final boolean blocked;
        public final String message;

        CheckoutResult(boolean ok, boolean blocked, String message) {
            this.ok = ok;
            this.blocked = blocked;
            this.message = message;
        }
    }

    static final String DIRTY_SUFFIX = "請先提交變更，或到「暫存」分頁暫存起來，再試一次。";

    /**
     * 切到某個 commit（{@code git checkout --detach <hash>}）。
     * 有已追蹤檔案的未提交變更時不執行（blocked）；未追蹤檔案不擋，但若會被覆蓋 git 會拒絕，照樣不切。
     * @return {@code previousBranch} 不在這裡處理；呼叫端在切之前先用 {@link #headInfo} 記下分支
     */
    public CheckoutResult checkoutCommit(Path dir, String hash, String shortHash) {
        if (!GitRunner.isCommitHash(hash)) {
            return new CheckoutResult(false, false, "commit hash 不正確：" + hash);
        }
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return new CheckoutResult(false, false, "無法讀取狀態：" + e.getMessage());
        }
        String label = shortHash == null || shortHash.isEmpty() ? hash.substring(0, Math.min(7, hash.length())) : shortHash;
        if (hasTrackedChanges(st)) {
            return new CheckoutResult(false, true, "工作區有 " + trackedChangeCount(st)
                    + " 個未提交的變更，不能切到 commit " + label + "。\n" + DIRTY_SUFFIX);
        }
        GitRunner.Result r = git.run(dir, "checkout", "--detach", hash);
        if (!r.ok()) {
            return new CheckoutResult(false, false, "切到 commit " + label + " 失敗：\n" + explainCheckoutFailure(r));
        }
        return new CheckoutResult(true, false, "已切到 commit " + label + "（不在分支上）");
    }

    /**
     * 回到分支：branch 不為空就切到那個分支；為空就用 {@code git checkout -} 回到上一個位置。
     * 一樣先擋已追蹤檔案的未提交變更。
     */
    public CheckoutResult returnToBranch(Path dir, String branch) {
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return new CheckoutResult(false, false, "無法讀取狀態：" + e.getMessage());
        }
        boolean known = branch != null && !branch.isEmpty();
        if (known && !GitRunner.isSafeRef(branch)) {
            known = false;
        }
        if (known && !localBranchExists(dir, branch)) {
            known = false;
        }
        String what = known ? "分支 " + branch : "原本的分支";
        if (hasTrackedChanges(st)) {
            return new CheckoutResult(false, true, "工作區有 " + trackedChangeCount(st)
                    + " 個未提交的變更，不能回到" + what + "。\n" + DIRTY_SUFFIX);
        }
        GitRunner.Result r = known ? git.run(dir, "checkout", branch) : git.run(dir, "checkout", "-");
        if (!r.ok()) {
            return new CheckoutResult(false, false, "回到" + what + "失敗：\n" + explainCheckoutFailure(r));
        }
        try {
            HeadInfo h = headInfo(dir);
            if (!h.detached && h.branch != null) {
                return new CheckoutResult(true, false, "已回到分支 " + h.branch);
            }
            return new CheckoutResult(true, false, "已切回上一個位置，但仍不在分支上（commit " + h.shortHash + "）");
        } catch (IOException e) {
            return new CheckoutResult(true, false, "已回到" + what);
        }
    }

    /** 把 git 的 checkout 錯誤翻成比較好懂的中文，並附上原文。 */
    static String explainCheckoutFailure(GitRunner.Result r) {
        String raw = r.text();
        String low = raw.toLowerCase(Locale.ROOT);
        String hint = null;
        if (low.contains("would be overwritten by checkout") || low.contains("would be overwritten by switch")) {
            hint = "有未提交的修改或未追蹤的檔案會被覆蓋，git 沒有切換。請先提交、暫存或移走這些檔案。";
        } else if (low.contains("did not match any file") || low.contains("invalid reference")) {
            hint = "找不到這個 commit 或分支。";
        }
        return hint == null ? raw : (raw.isEmpty() ? hint : hint + "\n" + raw);
    }

    // ---- 合併分支（#1916） ----

    /** 合併結果。 */
    public static final class MergeResult {
        public enum Kind { MERGED, FAST_FORWARD, UP_TO_DATE, CONFLICT, BLOCKED, FAILED }

        public final Kind kind;
        public final String message;
        /** 衝突的檔案（只有 CONFLICT 時有）。 */
        public final List<String> conflicts;

        MergeResult(Kind kind, String message, List<String> conflicts) {
            this.kind = kind;
            this.message = message;
            this.conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }

        public boolean ok() {
            return kind == Kind.MERGED || kind == Kind.FAST_FORWARD || kind == Kind.UP_TO_DATE;
        }
    }

    /** 合併中的狀態：MERGE_HEAD 存在。 */
    public static final class MergeState {
        public final boolean inProgress;
        /** 被合併進來的分支名稱（從 MERGE_MSG 讀；讀不到為空字串）。 */
        public final String from;
        /** 還沒解決的衝突檔案。 */
        public final List<String> conflicts;

        MergeState(boolean inProgress, String from, List<String> conflicts) {
            this.inProgress = inProgress;
            this.from = from == null ? "" : from;
            this.conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }
    }

    static boolean conflicted(GitStatus.Change c) {
        return "衝突".equals(c.label());
    }

    static List<String> conflictedFiles(GitStatus st) {
        return conflictedFiles(null, st);
    }

    /**
     * 還沒解決的衝突檔案。git 在使用者於編輯器改好衝突檔、但還沒 git add 之前，狀態仍是「衝突」；
     * 所以 dir 不為 null 時，若檔案內容已經沒有衝突標記（或已被刪除），就當作已解決（commit 時會自動加入暫存區）。
     */
    static List<String> conflictedFiles(Path dir, GitStatus st) {
        List<String> out = new ArrayList<>();
        if (st != null) {
            for (GitStatus.Change c : st.changes) {
                if (conflicted(c) && !out.contains(c.newPath())) {
                    if (dir != null && resolvedInWorkingTree(dir.resolve(c.newPath()))) {
                        continue;
                    }
                    out.add(c.newPath());
                }
            }
        }
        return out;
    }

    static boolean resolvedInWorkingTree(Path file) {
        try {
            if (!Files.exists(file)) {
                return true; // 已刪除：視為選擇刪除
            }
            if (!Files.isRegularFile(file)) {
                return false;
            }
            byte[] bytes = Files.readAllBytes(file);
            for (byte b : bytes) {
                if (b == 0) {
                    return false; // 二進位：無法判斷，仍當作未解決
                }
            }
            for (String line : new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n").split("\n")) {
                if (line.startsWith("<<<<<<< ") || line.equals("<<<<<<<") || line.startsWith(">>>>>>> ")
                        || line.equals(">>>>>>>")) {
                    return false;
                }
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private Path gitPath(Path dir, String name) throws IOException {
        // 一般情況直接看 .git 目錄／gitdir 檔，不必多跑一次 git（每次重新整理都會檢查 MERGE_HEAD，#1916）
        Path dotGit = dir.resolve(".git");
        try {
            if (Files.isDirectory(dotGit)) {
                return dotGit.resolve(name);
            }
            if (Files.isRegularFile(dotGit)) {
                String text = new String(Files.readAllBytes(dotGit), StandardCharsets.UTF_8).trim();
                if (text.startsWith("gitdir:")) {
                    Path gd = dir.resolve(text.substring("gitdir:".length()).trim()).normalize();
                    if (Files.isDirectory(gd)) {
                        return gd.resolve(name);
                    }
                }
            }
        } catch (IOException | RuntimeException ignore) {
            // 讀不到就改問 git
        }
        if (!Files.exists(dotGit)) {
            // 子目錄：往上層找 .git（找到工作目錄根目錄為止）
            for (Path up = dir.getParent(); up != null; up = up.getParent()) {
                Path g = up.resolve(".git");
                if (Files.isDirectory(g)) {
                    return g.resolve(name);
                }
                if (Files.exists(g)) {
                    break;
                }
            }
            // 找不到 .git：當作沒有這個檔案，不再多跑 git
            return dotGit.resolve(name);
        }
        GitRunner.Result gp = git.run(dir, "rev-parse", "--git-path", name);
        if (!gp.ok()) {
            throw new IOException(gp.text());
        }
        return dir.resolve(gp.out.trim()).normalize();
    }

    /** 讀合併中狀態（MERGE_HEAD）。 */
    public MergeState mergeState(Path dir) {
        try {
            if (!Files.exists(gitPath(dir, "MERGE_HEAD"))) {
                return new MergeState(false, "", List.of());
            }
            String from = "";
            Path msg = gitPath(dir, "MERGE_MSG");
            if (Files.isRegularFile(msg)) {
                String first = new String(Files.readAllBytes(msg), StandardCharsets.UTF_8).replace("\r\n", "\n");
                int nl = first.indexOf('\n');
                first = (nl >= 0 ? first.substring(0, nl) : first).trim();
                // 「Merge branch 'x'」「Merge remote-tracking branch 'origin/x'」「Merge tag 'x'」…
                java.util.regex.Matcher m = Pattern.compile("^Merge (?:remote-tracking )?\\S+ '(.+)'").matcher(first);
                from = m.find() ? m.group(1) : first;
            }
            List<String> conflicts;
            try {
                conflicts = conflictedFiles(dir, parsedStatus(dir));
            } catch (IOException e) {
                conflicts = List.of();
            }
            return new MergeState(true, from, conflicts);
        } catch (IOException e) {
            return new MergeState(false, "", List.of());
        }
    }

    /** 合併 branch 會帶進目前分支幾個 commit；讀不到回 -1。 */
    public int incomingCount(Path dir, String branch) {
        if (!GitRunner.isSafeRef(branch)) {
            return -1;
        }
        GitRunner.Result r = git.run(dir, "rev-list", "--count", "HEAD.." + branch);
        if (!r.ok()) {
            return -1;
        }
        try {
            return Integer.parseInt(r.out.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * 把 branch 合併進目前分支。allowFastForward＝false 時用 --no-ff（一定產生合併提交）。
     * 工作區有未提交變更（含未追蹤檔）時不執行；分離 HEAD、已在合併中也不執行。
     */
    public MergeResult merge(Path dir, String branch, boolean allowFastForward) {
        if (!GitRunner.isSafeRef(branch)) {
            return new MergeResult(MergeResult.Kind.FAILED, "分支名稱不正確：" + branch, null);
        }
        GitStatus st;
        try {
            st = parsedStatus(dir);
        } catch (IOException e) {
            return new MergeResult(MergeResult.Kind.FAILED, "無法讀取狀態：" + e.getMessage(), null);
        }
        if (mergeState(dir).inProgress) {
            return new MergeResult(MergeResult.Kind.BLOCKED,
                    "目前已經在合併中，請先完成合併（commit）或放棄合併。", null);
        }
        if (st.detached) {
            return new MergeResult(MergeResult.Kind.BLOCKED, "目前不在分支上（分離 HEAD），請先切換到分支再合併。", null);
        }
        if (!st.clean()) {
            return new MergeResult(MergeResult.Kind.BLOCKED, "工作區有 " + st.changes.size()
                    + " 個未提交的變更，不能合併。\n" + DIRTY_SUFFIX, null);
        }
        if (branch.equals(st.branch)) {
            return new MergeResult(MergeResult.Kind.BLOCKED, "不能把目前分支合併進自己。", null);
        }
        GitRunner.Result r = allowFastForward
                ? git.run(dir, "merge", "--no-edit", branch)
                : git.run(dir, "merge", "--no-ff", "--no-edit", branch);
        String text = r.text();
        if (r.ok()) {
            String low = text.toLowerCase(Locale.ROOT);
            if (low.contains("already up to date")) {
                return new MergeResult(MergeResult.Kind.UP_TO_DATE, "已經是最新：" + branch + " 沒有目前分支沒有的 commit。\n" + text, null);
            }
            if (low.contains("fast-forward")) {
                return new MergeResult(MergeResult.Kind.FAST_FORWARD, "已快轉到 " + branch + "：\n" + text, null);
            }
            return new MergeResult(MergeResult.Kind.MERGED, "已把 " + branch + " 合併進 " + st.branch + "：\n" + text, null);
        }
        MergeState ms = mergeState(dir);
        List<String> conflicts = conflictedFiles(dir, safeStatus(dir));
        if (ms.inProgress && !conflicts.isEmpty()) {
            return new MergeResult(MergeResult.Kind.CONFLICT, "合併 " + branch + " 發生衝突，已停在合併中。\n" + text, conflicts);
        }
        if (ms.inProgress) {
            // 其他原因停在合併中（例如合併提交訊息無法建立），一樣讓使用者可以放棄
            return new MergeResult(MergeResult.Kind.CONFLICT, "合併 " + branch + " 沒有完成，已停在合併中。\n" + text, conflicts);
        }
        return new MergeResult(MergeResult.Kind.FAILED, "合併 " + branch + " 失敗：\n" + text, null);
    }

    private GitStatus safeStatus(Path dir) {
        try {
            return parsedStatus(dir);
        } catch (IOException e) {
            return null;
        }
    }

    /** 放棄合併（git merge --abort），回到合併前的狀態。 */
    public GitRunner.Result abortMerge(Path dir) {
        return git.run(dir, "merge", "--abort");
    }

    /** git 預先準備的合併提交訊息（MERGE_MSG，去掉註解行）；沒有回空字串。 */
    public String mergeMessage(Path dir) {
        try {
            Path msg = gitPath(dir, "MERGE_MSG");
            if (!Files.isRegularFile(msg)) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (String line : new String(Files.readAllBytes(msg), StandardCharsets.UTF_8).replace("\r\n", "\n").split("\n")) {
                if (!line.startsWith("#")) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString().trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * 合併中完成合併提交：先把已解決的衝突檔案與其他已追蹤的變更加進暫存區，再 {@code git commit -F 訊息}（不帶路徑，
     * 因為合併中不能部分提交）。還有沒解決的衝突時不提交。訊息留空時用 git 準備的 MERGE_MSG。
     */
    public GitRunner.Result commitMerge(Path dir, String message) throws IOException {
        GitStatus st = parsedStatus(dir);
        List<String> conflicts = conflictedFiles(dir, st);
        if (!conflicts.isEmpty()) {
            throw new IOException("還有 " + conflicts.size() + " 個衝突檔案沒解決：\n" + String.join("\n", conflicts)
                    + "\n請在編輯器解決衝突並儲存後，再回來 commit。");
        }
        List<String> add = new ArrayList<>();
        for (GitStatus.Change c : st.changes) {
            if (!c.untracked() && (c.unstaged() || conflicted(c)) && !add.contains(c.newPath())) {
                add.add(c.newPath());
            }
            if (!c.untracked() && c.renamed() && !add.contains(c.oldPath())) {
                add.add(c.oldPath());
            }
        }
        if (!add.isEmpty()) {
            List<String> args = new ArrayList<>();
            args.add("add");
            args.add("--");
            args.addAll(add);
            GitRunner.Result r = git.run(dir, args.toArray(new String[0]));
            if (!r.ok()) {
                return r;
            }
        }
        String m = message == null ? "" : message.trim();
        if (m.isEmpty()) {
            m = mergeMessage(dir);
        }
        if (m.isEmpty()) {
            m = "Merge";
        }
        Path msg = Files.createTempFile("syshelper-merge-", ".txt");
        try {
            Files.write(msg, m.concat("\n").getBytes(StandardCharsets.UTF_8));
            return git.run(dir, "commit", "-F", msg.toString());
        } finally {
            Files.deleteIfExists(msg);
        }
    }
}
