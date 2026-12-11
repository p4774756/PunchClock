package com.example.plugin.classicgames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 一個執行中的遊戲（獨立原生視窗）。輸出寫進日誌檔，不顯示任何主控台視窗。 */
final class GameProcess {

    /** 啟動外部程式；測試可換成假的。 */
    interface Launcher {
        Process start(List<String> command, Path workDir, Path logFile) throws IOException;

        /** 帶額外環境變數啟動（例如 macOS 的 DYLD_LIBRARY_PATH）；預設忽略環境變數。 */
        default Process start(List<String> command, Path workDir, Path logFile, Map<String, String> env)
                throws IOException {
            return start(command, workDir, logFile);
        }
    }

    static final Launcher SYSTEM = new Launcher() {
        @Override
        public Process start(List<String> command, Path workDir, Path logFile) throws IOException {
            return start(command, workDir, logFile, Map.of());
        }

        @Override
        public Process start(List<String> command, Path workDir, Path logFile, Map<String, String> env)
                throws IOException {
            Files.createDirectories(logFile.toAbsolutePath().getParent());
            ProcessBuilder pb = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.to(logFile.toFile()));
            if (workDir != null) {
                pb.directory(workDir.toFile());
            }
            if (env != null && !env.isEmpty()) {
                pb.environment().putAll(env);
            }
            Process p = pb.start();
            p.getOutputStream().close();
            return p;
        }
    };

    /** 遊戲結束通知（在背景執行緒呼叫）。 */
    interface ExitListener {
        void exited(GameProcess process, int exitCode);
    }

    private final Process process;
    private volatile boolean stopRequested;
    private volatile boolean exited;

    private GameProcess(Process process) {
        this.process = process;
    }

    /** 啟動並在背景等它結束；結束時（背景執行緒）呼叫 {@code onExit}。 */
    static GameProcess start(Launcher launcher, List<String> command, Path workDir, Path logFile, ExitListener onExit)
            throws IOException {
        return start(launcher, command, workDir, logFile, Map.of(), onExit);
    }

    /** 同上，並帶額外環境變數（會蓋過繼承來的同名變數）。 */
    static GameProcess start(Launcher launcher, List<String> command, Path workDir, Path logFile,
                             Map<String, String> env, ExitListener onExit) throws IOException {
        Process p = launcher.start(command, workDir, logFile, env);
        GameProcess gp = new GameProcess(p);
        Thread watcher = new Thread(() -> {
            int code;
            try {
                code = p.waitFor();
            } catch (InterruptedException e) {
                return;
            }
            gp.exited = true;
            onExit.exited(gp, code);
        }, "classicgames-watch");
        watcher.setDaemon(true);
        watcher.start();
        return gp;
    }

    boolean isRunning() {
        return process.isAlive();
    }

    /** 已經結束（結束通知送出前就會設好）。 */
    boolean hasExited() {
        return exited;
    }

    boolean stopRequested() {
        return stopRequested;
    }

    long pid() {
        try {
            return process.pid();
        } catch (UnsupportedOperationException e) {
            return -1;
        }
    }

    /** 先請它正常結束，3 秒沒結束再強制結束。會等待，不要在事件緒呼叫。 */
    void stop() {
        stopRequested = true;
        process.destroy();
        try {
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(3, TimeUnit.SECONDS);
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
    }
}
