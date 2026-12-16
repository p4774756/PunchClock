package com.example.plugin.gittools;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 只呼叫本機 {@code git} CLI（#1279、#1432）。白名單子命令，禁止 force／hard／clean 等破壞性參數，
 * 不會主動連外（只有使用者按下 fetch／pull 時才會碰遠端）。
 * {@code switch}／{@code checkout} 只允許切換分支，不能還原檔案或丟棄變更。
 */
public final class GitRunner {

    /** 一次執行的結果。 */
    public static final class Result {
        public final int exit;
        public final String out;
        public final String err;

        Result(int exit, String out, String err) {
            this.exit = exit;
            this.out = out;
            this.err = err;
        }

        public boolean ok() {
            return exit == 0;
        }

        /** 給使用者看的合併輸出。 */
        public String text() {
            String o = out == null ? "" : out.trim();
            String e = err == null ? "" : err.trim();
            if (o.isEmpty()) {
                return e;
            }
            return e.isEmpty() ? o : o + "\n" + e;
        }
    }

    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
            "status", "rev-parse", "fetch", "pull", "stash", "diff", "format-patch", "apply", "log", "branch",
            "version", "switch", "checkout", "check-ref-format", "add", "commit", "push", "config", "rev-list",
            "remote", "reflog", "gc", "ls-files", "merge", "restore"));
    /** 作者設定只允許讀寫這兩個鍵（#1570）。 */
    static final Set<String> AUTHOR_KEYS = new HashSet<>(Arrays.asList("user.name", "user.email"));
    private static final Set<String> FORBIDDEN_FLAGS = new HashSet<>(Arrays.asList(
            "--force", "-f", "--force-with-lease", "--hard", "--mirror", "--delete", "-D", "--prune-tags", "clean"));
    /** 切換分支時允許的參數；不含 --detach、--discard-changes、-B、路徑還原等。 */
    private static final Set<String> SWITCH_FLAGS = new HashSet<>(Arrays.asList(
            "-b", "-c", "--track", "--guess", "--no-guess", "--quiet", "-q"));
    private static final Set<String> SWITCH_FORBIDDEN = new HashSet<>(Arrays.asList(
            ".", "--", "--detach", "--orphan", "--discard-changes", "-B", "--patch", "-p",
            "--ours", "--theirs", "--merge", "-m", "--conflict", "--force-create", "--ignore-other-worktrees"));
    static final long DEFAULT_TIMEOUT_SECONDS = 60;

    /**
     * 目前這條執行緒的即時輸出接收者（#1454）：背景執行緒在呼叫 git 之前設定，
     * git 每吐出一行（stdout／stderr）就即時回報，讓輸出區邊跑邊顯示，不必等整段結束。
     */
    private static final ThreadLocal<java.util.function.Consumer<String>> PROGRESS = new ThreadLocal<>();

    static void setProgress(java.util.function.Consumer<String> sink) {
        if (sink == null) {
            PROGRESS.remove();
        } else {
            PROGRESS.set(sink);
        }
    }

    private final String gitExecutable;
    private final long timeoutSeconds;
    /** 只有預設的 "git" 會自動尋找其他位置；測試指定的替代程式不會。 */
    private final boolean autoLocate;

    public GitRunner() {
        this("git");
    }

    public GitRunner(String gitExecutable) {
        this(gitExecutable, DEFAULT_TIMEOUT_SECONDS);
    }

    /** 測試用：可縮短逾時（秒）。 */
    GitRunner(String gitExecutable, long timeoutSeconds) {
        this.gitExecutable = gitExecutable;
        this.autoLocate = "git".equals(gitExecutable);
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
    }

    /** 檢查參數是否安全；不安全丟 {@link IllegalArgumentException}。 */
    static void check(List<String> args) {
        if (args.isEmpty() || !ALLOWED.contains(args.get(0))) {
            throw new IllegalArgumentException("不允許的 git 指令：" + (args.isEmpty() ? "" : args.get(0)));
        }
        if (isBranchDelete(args)) {
            return; // 刪除分支只有這兩種固定寫法（#1893），其餘 -D／--delete 一律照舊禁止
        }
        for (String a : args) {
            if (a.equals("--") && !args.get(0).equals("switch") && !args.get(0).equals("checkout")) {
                break; // 「--」之後都是檔名（例如檔名剛好叫 clean），不當成參數檢查
            }
            if (FORBIDDEN_FLAGS.contains(a)) {
                throw new IllegalArgumentException("不允許的參數：" + a);
            }
        }
        switch (args.get(0)) {
            case "add":
                checkAddArgs(args);
                break;
            case "commit":
                checkCommitArgs(args);
                break;
            case "push":
                checkPushArgs(args);
                break;
            case "config":
                checkConfigArgs(args);
                break;
            case "remote":
                // 只列出遠端名稱（清理瘦身要知道有沒有遠端，#1893）
                if (args.size() != 1) {
                    throw new IllegalArgumentException("不允許的 remote 參數");
                }
                break;
            case "reflog":
                // 清理瘦身只允許這一種固定寫法（#1893）
                if (!args.equals(Arrays.asList("reflog", "expire", "--expire=now", "--all"))) {
                    throw new IllegalArgumentException("不允許的 reflog 參數");
                }
                break;
            case "gc":
                if (!args.equals(Arrays.asList("gc", "--prune=now"))
                        && !args.equals(Arrays.asList("gc", "--prune=now", "--aggressive"))) {
                    throw new IllegalArgumentException("不允許的 gc 參數");
                }
                break;
            case "merge":
                checkMergeArgs(args);
                break;
            case "restore":
                checkRestoreArgs(args);
                break;
            case "ls-files":
                // 匯出未追蹤檔時列出未追蹤檔（只讀，#1903）
                if (!args.equals(Arrays.asList("ls-files", "--others", "--exclude-standard", "-z"))) {
                    throw new IllegalArgumentException("不允許的 ls-files 參數");
                }
                break;
            case "rev-list":
                if (!args.equals(Arrays.asList("rev-list", "--count", "HEAD", "--not", "--remotes"))
                        && !isIncomingCount(args)) {
                    throw new IllegalArgumentException("不允許的 rev-list 參數");
                }
                break;
            default:
                break;
        }
        if (args.get(0).equals("stash") && args.size() > 1) {
            checkStashArgs(args);
        }
        if (args.get(0).equals("switch") || args.get(0).equals("checkout")) {
            checkSwitchArgs(args);
        }
    }

    /**
     * 捨棄所選變更（#1922）只允許兩種固定寫法，路徑一定在 {@code --} 之後、至少一個：
     * {@code restore --source=HEAD --staged --worktree -- <路徑…>}（已追蹤檔案回到 HEAD）、
     * {@code restore --staged -- <路徑…>}（已暫存的新增檔案取消暫存）。不開放 --source 其他值、--ours／--theirs、--patch 等。
     */
    static void checkRestoreArgs(List<String> args) {
        boolean full = args.size() >= 6 && args.subList(0, 5).equals(
                Arrays.asList("restore", "--source=HEAD", "--staged", "--worktree", "--"));
        boolean unstage = args.size() >= 4 && args.subList(0, 3).equals(Arrays.asList("restore", "--staged", "--"));
        if (!full && !unstage) {
            throw new IllegalArgumentException("不允許的 restore 參數：" + String.join(" ", args.subList(1, args.size())));
        }
        for (String p : args.subList(full ? 5 : 3, args.size())) {
            if (p.isEmpty()) {
                throw new IllegalArgumentException("restore 的路徑不可空白");
            }
        }
    }

    static final String STASH_LIST_FORMAT = "--format=%gd%x1f%ct%x1f%gs";
    private static final java.util.regex.Pattern STASH_REF = java.util.regex.Pattern.compile("^stash@\\{\\d{1,4}\\}$");

    /**
     * stash：push（切換分支前暫存，既有）；#1585 起加上暫存清單的 list／show（只讀）與 apply／pop／drop（只能指定 stash@{N}）。
     */
    private static void checkStashArgs(List<String> args) {
        String sub = args.get(1);
        boolean ok;
        switch (sub) {
            case "push":
                ok = true;
                break;
            case "list":
                ok = args.size() == 3 && args.get(2).equals(STASH_LIST_FORMAT);
                break;
            case "apply":
            case "pop":
            case "drop":
                ok = args.size() == 3 && STASH_REF.matcher(args.get(2)).matches();
                break;
            case "show":
                // show -p [--include-untracked] --no-color stash@{N}
                ok = args.size() >= 5 && args.size() <= 6 && args.get(2).equals("-p")
                        && args.get(args.size() - 2).equals("--no-color")
                        && STASH_REF.matcher(args.get(args.size() - 1)).matches()
                        && (args.size() == 5 || args.get(3).equals("--include-untracked"));
                break;
            default:
                ok = false;
                break;
        }
        if (!ok) {
            throw new IllegalArgumentException("不允許的 stash 參數：" + String.join(" ", args.subList(1, args.size())));
        }
    }

    /**
     * 合併分支（#1916）只允許三種固定寫法：
     * {@code merge --no-ff --no-edit <分支>}、{@code merge --no-edit <分支>}（允許快轉）、{@code merge --abort}。
     * 不開放 -s／--strategy、-X／--strategy-option、--squash、--continue 等。
     */
    static void checkMergeArgs(List<String> args) {
        if (args.equals(Arrays.asList("merge", "--abort"))) {
            return;
        }
        String ref = null;
        if (args.size() == 4 && args.get(1).equals("--no-ff") && args.get(2).equals("--no-edit")) {
            ref = args.get(3);
        } else if (args.size() == 3 && args.get(1).equals("--no-edit")) {
            ref = args.get(2);
        }
        if (ref == null || !isSafeRef(ref)) {
            throw new IllegalArgumentException("不允許的 merge 參數：" + String.join(" ", args.subList(1, args.size())));
        }
    }

    /** {@code rev-list --count HEAD..<分支>}：合併前看會帶進來幾個 commit（只讀，#1916）。 */
    static boolean isIncomingCount(List<String> args) {
        if (args.size() != 3 || !args.get(1).equals("--count") || !args.get(2).startsWith("HEAD..")) {
            return false;
        }
        return isSafeRef(args.get(2).substring("HEAD..".length()));
    }

    /** add 只允許 {@code add -- <檔案…>}（#1570：只加勾選的檔案）。 */
    private static void checkAddArgs(List<String> args) {
        // add -N -- <檔案>：只在暫存索引副本上使用（匯出未追蹤檔，#1903）
        if (args.size() >= 4 && args.get(1).equals("-N") && args.get(2).equals("--")) {
            return;
        }
        if (args.size() < 3 || !args.get(1).equals("--")) {
            throw new IllegalArgumentException("add 只能指定檔案：git add -- <檔案>");
        }
    }

    /** commit 只允許 {@code commit -F <訊息檔> -- <檔案…>}；不允許 --amend、--no-verify 等。 */
    private static void checkCommitArgs(List<String> args) {
        // 合併中完成合併提交：commit -F <訊息檔>（不帶路徑，#1916）。部分提交在合併中本來就會被 git 拒絕
        if (args.size() == 3 && args.get(1).equals("-F") && !args.get(2).isEmpty() && !args.get(2).startsWith("-")) {
            return;
        }
        if (args.size() < 5 || !args.get(1).equals("-F") || !args.get(3).equals("--")) {
            throw new IllegalArgumentException("commit 只能提交指定檔案：git commit -F <訊息檔> -- <檔案>");
        }
    }

    /** push 只允許 {@code push} 或 {@code push -u origin <分支>}；不提供任何強制推送。 */
    private static void checkPushArgs(List<String> args) {
        if (args.size() == 1) {
            return;
        }
        if (args.size() == 4 && args.get(1).equals("-u") && isSafeRef(args.get(2)) && isSafeRef(args.get(3))) {
            return;
        }
        throw new IllegalArgumentException("不允許的 push 參數：" + String.join(" ", args.subList(1, args.size())));
    }

    /** {@code branch.<名稱>.remote}／{@code branch.<名稱>.merge}（#1636，只讀）。 */
    static boolean isBranchTrackingKey(String key) {
        if (key == null || !key.startsWith("branch.") || key.contains("\n")) {
            return false;
        }
        String rest;
        if (key.endsWith(".remote")) {
            rest = key.substring("branch.".length(), key.length() - ".remote".length());
        } else if (key.endsWith(".merge")) {
            rest = key.substring("branch.".length(), key.length() - ".merge".length());
        } else {
            return false;
        }
        return !rest.isEmpty();
    }

    /** config 只允許讀作者／遠端網址／目前分支的上游設定，以及只寫這個專案（--local）的作者。 */
    private static void checkConfigArgs(List<String> args) {
        if (args.size() == 4 && args.get(1).equals("--show-origin") && args.get(2).equals("--get")
                && AUTHOR_KEYS.contains(args.get(3))) {
            return;
        }
        if (args.size() == 3 && args.get(1).equals("--get") && args.get(2).equals("remote.origin.url")) {
            return;
        }
        // #1636「只 fetch 目前分支」：只讀目前分支追蹤的遠端與遠端分支名稱
        if (args.size() == 3 && args.get(1).equals("--get") && isBranchTrackingKey(args.get(2))) {
            return;
        }
        if (args.size() == 4 && args.get(1).equals("--local") && AUTHOR_KEYS.contains(args.get(2))) {
            return;
        }
        throw new IllegalArgumentException("不允許的 config 參數");
    }

    /**
     * 只允許切到分支（或從遠端建立追蹤分支），禁止還原檔案、分離 HEAD、丟棄變更。
     * 分支名稱必須符合 {@link #isSafeRef(String)}。
     */
    private static void checkSwitchArgs(List<String> args) {
        // 「切到這個 commit」與「回到上一個位置」只有這兩種固定寫法；其他 --detach 照舊禁止
        if (isDetachCheckout(args) || isPreviousCheckout(args)) {
            return;
        }
        int names = 0;
        for (int i = 1; i < args.size(); i++) {
            String a = args.get(i);
            if (SWITCH_FORBIDDEN.contains(a) || a.equals("--")) {
                throw new IllegalArgumentException("不允許的參數：" + a);
            }
            if (a.startsWith("-")) {
                if (!SWITCH_FLAGS.contains(a)) {
                    throw new IllegalArgumentException("不允許的參數：" + a);
                }
                continue;
            }
            if (!isSafeRef(a)) {
                throw new IllegalArgumentException("分支名稱不正確：" + a);
            }
            names++;
        }
        if (names < 1) {
            throw new IllegalArgumentException("請指定要切換的分支");
        }
    }

    private static final java.util.regex.Pattern COMMIT_HASH = java.util.regex.Pattern.compile("^[0-9a-f]{7,64}$");

    /** {@code checkout --detach <完整或短 hash>}：切到某個 commit（分離 HEAD），不帶其他參數。 */
    static boolean isDetachCheckout(List<String> args) {
        return args.size() == 3 && args.get(0).equals("checkout") && args.get(1).equals("--detach")
                && COMMIT_HASH.matcher(args.get(2)).matches();
    }

    /** {@code checkout -}：回到上一個分支／commit。 */
    static boolean isPreviousCheckout(List<String> args) {
        return args.size() == 2 && args.get(0).equals("checkout") && args.get(1).equals("-");
    }

    static boolean isCommitHash(String s) {
        return s != null && COMMIT_HASH.matcher(s).matches();
    }

    /**
     * 刪除分支（#1893）只允許兩種固定寫法：
     * {@code branch -d|-D <分支>}（刪本機分支），以及 {@code push <遠端> --delete <分支>}（刪遠端分支）。
     * 其他地方的 -D／--delete 照舊禁止。
     */
    static boolean isBranchDelete(List<String> args) {
        if (args.size() == 3 && args.get(0).equals("branch")
                && (args.get(1).equals("-d") || args.get(1).equals("-D"))) {
            return isSafeDeleteName(args.get(2));
        }
        if (args.size() == 4 && args.get(0).equals("push") && args.get(2).equals("--delete")) {
            return isSafeRef(args.get(1)) && isSafeDeleteName(args.get(3));
        }
        return false;
    }

    /** 要刪除的分支名稱：不是選項、沒有空白／控制字元／git 保留符號，也不含 ..。 */
    static boolean isSafeDeleteName(String name) {
        if (name == null || name.isEmpty() || name.length() > 200 || name.startsWith("-")
                || name.startsWith("/") || name.endsWith("/") || name.endsWith(".") || name.endsWith(".lock")) {
            return false;
        }
        if (name.contains("..") || name.contains("//") || name.contains("@{") || name.equals("@")) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= ' ' || c == 0x7f || "~^:?*[\\".indexOf(c) >= 0) {
                return false;
            }
        }
        return true;
    }

    /** 本機或遠端分支名稱（含斜線），不含路徑還原或選項。 */
    static boolean isSafeRef(String name) {
        if (name == null || name.isEmpty() || name.length() > 100) {
            return false;
        }
        if (name.startsWith("-") || name.startsWith("/") || name.startsWith(".")
                || name.endsWith("/") || name.endsWith(".")) {
            return false;
        }
        if (name.contains("..") || name.contains("//") || name.contains("@{") || name.contains("\\")
                || name.contains(" ")) {
            return false;
        }
        return name.matches("^[A-Za-z0-9][A-Za-z0-9._/-]*$");
    }

    /** 執行 {@code git <args>}，工作目錄為 dir。 */
    public Result run(Path dir, String... args) {
        return runWithTimeout(dir, timeoutSeconds, args);
    }

    /** 跟 {@link #run} 一樣，但逾時改成 seconds 秒（gc 這類可能很久的指令用，#1893）。 */
    public Result runWithTimeout(Path dir, long seconds, String... args) {
        return runEnv(dir, seconds, null, args);
    }

    /**
     * 跟 {@link #runWithTimeout} 一樣，但額外套用 env（例如 GIT_INDEX_FILE 指向暫存的索引副本，#1903）。
     * 找不到 git 執行檔時，自動改用找到的 git（#1903）。
     */
    Result runEnv(Path dir, long seconds, java.util.Map<String, String> env, String... args) {
        final long timeoutSeconds = Math.max(1, seconds);
        List<String> list = new ArrayList<>(Arrays.asList(args));
        check(list);
        String exe = autoLocate ? GitLocator.current() : gitExecutable;
        try {
            return start(exe, dir, timeoutSeconds, env, list);
        } catch (IOException first) {
            if (autoLocate) {
                String alt = GitLocator.fallbackAfterFailure(exe);
                if (alt != null) {
                    try {
                        return start(alt, dir, timeoutSeconds, env, list);
                    } catch (IOException second) {
                        return notFound(second);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return new Result(-1, "", "已中斷");
                    }
                }
                return notFound(first);
            }
            return new Result(-1, "", "找不到或無法執行 git：" + first.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "", "已中斷");
        }
    }

    private static Result notFound(IOException e) {
        return new Result(NOT_FOUND_EXIT, "", GitLocator.NOT_FOUND_MESSAGE + "（" + e.getMessage() + "）");
    }

    /** 找不到 git 執行檔時的結束代碼。 */
    public static final int NOT_FOUND_EXIT = -2;

    private static Result start(String exe, Path dir, long timeoutSeconds, java.util.Map<String, String> env,
                                List<String> list) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe);
        cmd.add("-c");
        cmd.add("core.quotepath=false");
        cmd.addAll(list);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        if (dir != null) {
            pb.directory(dir.toFile());
        }
        pb.environment().put("GIT_TERMINAL_PROMPT", "0");
        pb.environment().put("LC_ALL", "C.UTF-8");
        pb.environment().put("GIT_PAGER", "cat");
        if (env != null) {
            pb.environment().putAll(env);
        }
        Process p = pb.start();
        p.getOutputStream().close();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        java.util.function.Consumer<String> progress = PROGRESS.get();
        Thread t1 = pump(p.getInputStream(), out, progress);
        Thread t2 = pump(p.getErrorStream(), err, progress);
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return new Result(-1, "", "git 執行逾時（" + timeoutSeconds + " 秒），已中止");
        }
        t1.join(2000);
        t2.join(2000);
        return new Result(p.exitValue(), new String(out.toByteArray(), StandardCharsets.UTF_8),
                new String(err.toByteArray(), StandardCharsets.UTF_8));
    }

    private static Thread pump(InputStream in, ByteArrayOutputStream sink,
                               java.util.function.Consumer<String> progress) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[8192];
            StringBuilder pending = new StringBuilder();
            try {
                int n;
                while ((n = in.read(buf)) >= 0) {
                    synchronized (sink) {
                        sink.write(buf, 0, n);
                    }
                    if (progress != null) {
                        pending.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                        int nl;
                        while ((nl = indexOfLineEnd(pending)) >= 0) {
                            String line = pending.substring(0, nl).trim();
                            pending.delete(0, nl + 1);
                            if (!line.isEmpty()) {
                                progress.accept(line);
                            }
                        }
                    }
                }
                if (progress != null && pending.toString().trim().length() > 0) {
                    progress.accept(pending.toString().trim());
                }
            } catch (IOException ignored) {
                // 程序結束
            }
        }, "git-pump");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static int indexOfLineEnd(StringBuilder sb) {
        for (int i = 0; i < sb.length(); i++) {
            char c = sb.charAt(i);
            if (c == '\n' || c == '\r') {
                return i;
            }
        }
        return -1;
    }
}
