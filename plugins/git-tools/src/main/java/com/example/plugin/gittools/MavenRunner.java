package com.example.plugin.gittools;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 在專案資料夾執行 Maven（#1571）：優先用 mvnw／mvnw.cmd，沒有就用設定的 mvn 路徑或系統 mvn。
 * 參數逐個交給 ProcessBuilder，不拼成 shell 字串；停止時結束整個程序樹（只限這次啟動的程序）。
 */
final class MavenRunner {

    static final String MVN_PATH_KEY = "mvnPath";
    static final String JAVA_HOME_KEY = "javaHome";
    static final int HISTORY_MAX = 20;
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[0-9;?]*[A-Za-z]");

    private MavenRunner() {
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 像終端機一樣切參數：空白分隔，支援 "雙引號" 與 '單引號'，反斜線只在雙引號內跳脫引號。 */
    static List<String> splitArgs(String line) {
        List<String> out = new ArrayList<>();
        if (line == null) {
            return out;
        }
        StringBuilder cur = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else if (quote == '"' && c == '\\' && i + 1 < line.length()
                        && (line.charAt(i + 1) == '"' || line.charAt(i + 1) == '\\')) {
                    cur.append(line.charAt(++i));
                } else {
                    cur.append(c);
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
                inToken = true;
            } else if (Character.isWhitespace(c)) {
                if (inToken) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    inToken = false;
                }
            } else {
                cur.append(c);
                inToken = true;
            }
        }
        if (quote != 0) {
            throw new IllegalArgumentException("引號沒有成對");
        }
        if (inToken) {
            out.add(cur.toString());
        }
        return out;
    }

    /** Windows 的 .cmd 會經過 cmd.exe，這些字元會被當成指令符號，先擋下來。 */
    static String checkWindowsArgs(List<String> args) {
        for (String a : args) {
            for (char c : new char[] {'&', '|', '<', '>', '^', '%', '\n', '\r'}) {
                if (a.indexOf(c) >= 0) {
                    return "Windows 上參數不能含 & | < > ^ % 這些符號：" + a;
                }
            }
        }
        return null;
    }

    /** 從執行目錄往上找 mvnw（Windows 找 mvnw.cmd），最多找到專案根目錄為止。 */
    static Path findWrapper(Path workDir, Path projectRoot, boolean windows) {
        String name = windows ? "mvnw.cmd" : "mvnw";
        Path root = projectRoot == null ? workDir : projectRoot.toAbsolutePath().normalize();
        Path d = workDir.toAbsolutePath().normalize();
        while (d != null) {
            Path w = d.resolve(name);
            if (Files.isRegularFile(w)) {
                return w;
            }
            if (d.equals(root)) {
                break;
            }
            d = d.getParent();
            if (d != null && !d.startsWith(root)) {
                break;
            }
        }
        return null;
    }

    /** 要執行的完整指令（第一個是程式），參數原樣附上。 */
    static List<String> command(Path workDir, Path projectRoot, String mvnPath, List<String> args, boolean windows) {
        List<String> cmd = new ArrayList<>();
        Path wrapper = findWrapper(workDir, projectRoot, windows);
        if (wrapper != null) {
            cmd.add(wrapper.toString());
        } else if (mvnPath != null && !mvnPath.trim().isEmpty()) {
            cmd.add(mvnPath.trim());
        } else {
            cmd.add(windows ? "mvn.cmd" : "mvn");
        }
        cmd.addAll(args);
        return cmd;
    }

    /** 顯示用：程式只寫檔名。 */
    static String display(List<String> cmd) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cmd.size(); i++) {
            String a = i == 0 ? new File(cmd.get(0)).getName() : cmd.get(i);
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(a.isEmpty() || a.contains(" ") ? "\"" + a + "\"" : a);
        }
        return sb.toString();
    }

    static String stripAnsi(String s) {
        return s.indexOf('\u001B') < 0 ? s : ANSI.matcher(s).replaceAll("");
    }

    // ---- 歷史 ----

    static String historyKey(Path project) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(project.toAbsolutePath().normalize().toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("mvnHistory.");
            for (int i = 0; i < 10; i++) {
                sb.append(String.format("%02x", h[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "mvnHistory." + Integer.toHexString(project.toString().hashCode());
        }
    }

    static List<String> loadHistory(GitToolsPrefs prefs, Path project) {
        String raw = prefs.get(historyKey(project), "");
        List<String> out = new ArrayList<>();
        for (String l : raw.split("\n")) {
            if (!l.trim().isEmpty() && !out.contains(l)) {
                out.add(l);
            }
        }
        return out.size() > HISTORY_MAX ? new ArrayList<>(out.subList(0, HISTORY_MAX)) : out;
    }

    /** 新的放最前面；重複的移到最前面；最多 20 筆。 */
    static List<String> addHistory(GitToolsPrefs prefs, Path project, String args) {
        List<String> h = loadHistory(prefs, project);
        String a = args == null ? "" : args.trim().replace("\n", " ");
        if (!a.isEmpty()) {
            h.remove(a);
            h.add(0, a);
        }
        while (h.size() > HISTORY_MAX) {
            h.remove(h.size() - 1);
        }
        prefs.put(historyKey(project), String.join("\n", h));
        return Collections.unmodifiableList(h);
    }

    // ---- 執行 ----

    /** 一次執行。 */
    static final class Run {
        final Process process;
        final long startNanos;
        volatile boolean stopped;

        Run(Process process) {
            this.process = process;
            this.startNanos = System.nanoTime();
        }

        double seconds() {
            return (System.nanoTime() - startNanos) / 1e9;
        }

        /** 結束整個程序樹：先溫和結束子孫與本體，3 秒後還在就強制；回來前確認子孫都已結束（最多再等 5 秒）。 */
        void stop() {
            stopped = true;
            List<ProcessHandle> kids = new ArrayList<>();
            process.descendants().forEach(kids::add);
            for (ProcessHandle k : kids) {
                k.destroy();
            }
            process.destroy();
            try {
                if (!process.waitFor(3, TimeUnit.SECONDS)) {
                    for (ProcessHandle k : kids) {
                        k.destroyForcibly();
                    }
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            for (ProcessHandle k : kids) {
                if (k.isAlive()) {
                    k.destroyForcibly();
                }
            }
            // #1600 destroyForcibly 只送出結束要求，不會等程序真的結束；
            // 這裡有上限地等子孫結束，stop() 回來時整個程序樹才算停了。
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (System.nanoTime() < deadline) {
                boolean anyAlive = false;
                for (ProcessHandle k : kids) {
                    if (k.isAlive()) {
                        k.destroyForcibly();
                        anyAlive = true;
                    }
                }
                List<ProcessHandle> late = new ArrayList<>();
                process.descendants().forEach(late::add);
                for (ProcessHandle k : late) {
                    if (k.isAlive()) {
                        k.destroyForcibly();
                        anyAlive = true;
                    }
                }
                if (!anyAlive && !process.isAlive()) {
                    return;
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /**
     * 啟動並在背景讀輸出（stdout 與 stderr 合併，UTF-8）。onLine 在讀取執行緒呼叫；onExit 在程序結束後呼叫一次。
     */
    static Run start(List<String> cmd, Path workDir, String javaHome, Consumer<String> onLine,
                     java.util.function.IntConsumer onExit) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workDir.toFile());
        pb.redirectErrorStream(true);
        Map<String, String> env = pb.environment();
        if (javaHome != null && !javaHome.trim().isEmpty()) {
            env.put("JAVA_HOME", javaHome.trim());
        }
        // 讓 Maven／Java 用 UTF-8 輸出，中文才不會變亂碼（Windows 預設是系統碼頁）
        String opts = env.getOrDefault("MAVEN_OPTS", "");
        String utf8 = "-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8";
        env.put("MAVEN_OPTS", opts.isEmpty() ? utf8 : opts + " " + utf8);
        env.put("MAVEN_BATCH_ECHO", "off");
        Process p = pb.start();
        p.getOutputStream().close();
        Run run = new Run(p);
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    onLine.accept(stripAnsi(line));
                }
            } catch (IOException ignored) {
                // 程序被停止時串流會關閉
            }
            int code;
            try {
                code = p.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                code = -1;
            }
            onExit.accept(code);
        }, "git-tools-mvn");
        t.setDaemon(true);
        t.start();
        return run;
    }
}
