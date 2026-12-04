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
 * 只呼叫本機 {@code git} CLI（#1279）。白名單子命令，禁止 force／hard／clean 等破壞性參數，
 * 不會主動連外（只有使用者按下 fetch／pull 時才會碰遠端）。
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
            "status", "rev-parse", "fetch", "pull", "stash", "diff", "format-patch", "apply", "log", "branch", "version"));
    private static final Set<String> FORBIDDEN_FLAGS = new HashSet<>(Arrays.asList(
            "--force", "-f", "--force-with-lease", "--hard", "--mirror", "--delete", "-D", "--prune-tags", "clean"));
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
