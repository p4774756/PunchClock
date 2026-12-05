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
            "version", "switch", "checkout"));
    private static final Set<String> FORBIDDEN_FLAGS = new HashSet<>(Arrays.asList(
            "--force", "-f", "--force-with-lease", "--hard", "--mirror", "--delete", "-D", "--prune-tags", "clean"));
    /** 切換分支時允許的參數；不含 --detach、--discard-changes、-B、路徑還原等。 */
    private static final Set<String> SWITCH_FLAGS = new HashSet<>(Arrays.asList(
            "-b", "-c", "--track", "--guess", "--no-guess", "--quiet", "-q"));
    private static final Set<String> SWITCH_FORBIDDEN = new HashSet<>(Arrays.asList(
            ".", "--", "--detach", "--orphan", "--discard-changes", "-B", "--patch", "-p",
            "--ours", "--theirs", "--merge", "-m", "--conflict", "--force-create", "--ignore-other-worktrees"));
    private static final long TIMEOUT_SECONDS = 60;

    private final String gitExecutable;

    public GitRunner() {
        this("git");
    }

    public GitRunner(String gitExecutable) {
        this.gitExecutable = gitExecutable;
    }

    /** 檢查參數是否安全；不安全丟 {@link IllegalArgumentException}。 */
    static void check(List<String> args) {
        if (args.isEmpty() || !ALLOWED.contains(args.get(0))) {
            throw new IllegalArgumentException("不允許的 git 指令：" + (args.isEmpty() ? "" : args.get(0)));
        }
        for (String a : args) {
            if (FORBIDDEN_FLAGS.contains(a)) {
                throw new IllegalArgumentException("不允許的參數：" + a);
            }
        }
        if (args.get(0).equals("stash") && args.size() > 1) {
            String sub = args.get(1);
            if (!(sub.equals("push") || sub.equals("pop") || sub.equals("list") || sub.startsWith("-"))) {
                throw new IllegalArgumentException("不允許的 stash 子命令：" + sub);
            }
        }
        if (args.get(0).equals("switch") || args.get(0).equals("checkout")) {
            checkSwitchArgs(args);
        }
    }

    /**
     * 只允許切到分支（或從遠端建立追蹤分支），禁止還原檔案、分離 HEAD、丟棄變更。
     * 分支名稱必須符合 {@link #isSafeRef(String)}。
     */
    private static void checkSwitchArgs(List<String> args) {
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
        List<String> list = new ArrayList<>(Arrays.asList(args));
        check(list);
        List<String> cmd = new ArrayList<>();
        cmd.add(gitExecutable);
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
        try {
            Process p = pb.start();
            p.getOutputStream().close();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            Thread t1 = pump(p.getInputStream(), out);
            Thread t2 = pump(p.getErrorStream(), err);
            if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new Result(-1, "", "git 執行逾時（" + TIMEOUT_SECONDS + " 秒）");
            }
            t1.join(2000);
            t2.join(2000);
            return new Result(p.exitValue(), new String(out.toByteArray(), StandardCharsets.UTF_8),
                    new String(err.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new Result(-1, "", "找不到或無法執行 git：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "", "已中斷");
        }
    }

    private static Thread pump(InputStream in, ByteArrayOutputStream sink) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[8192];
            try {
                int n;
                while ((n = in.read(buf)) >= 0) {
                    synchronized (sink) {
                        sink.write(buf, 0, n);
                    }
                }
            } catch (IOException ignored) {
                // 程序結束
            }
        }, "git-pump");
        t.setDaemon(true);
        t.start();
        return t;
    }
}
