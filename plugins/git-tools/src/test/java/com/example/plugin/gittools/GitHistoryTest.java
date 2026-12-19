package com.example.plugin.gittools;

import javax.swing.SwingUtilities;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/** 測試共用工具：建立暫存 repo、執行 git、等待背景工作完成。 */
final class GitHistoryTest {

    private GitHistoryTest() {
    }

    static Path mergedRepo(Path dir) throws Exception {
        git(dir, "init", "-q", "-b", "main");
        config(dir);
        write(dir, "a.txt", "one\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "first");
        git(dir, "checkout", "-q", "-b", "feature");
        write(dir, "feat.txt", "feat\n");
        git(dir, "add", ".");
        git(dir, "commit", "-q", "-m", "feature work");
        git(dir, "checkout", "-q", "main");
        write(dir, "a.txt", "one\ntwo\n");
        git(dir, "commit", "-q", "-am", "main work");
        git(dir, "merge", "-q", "--no-ff", "feature", "-m", "合併 feature");
        git(dir, "tag", "v1");
        return dir;
    }

    static void config(Path dir) throws Exception {
        git(dir, "config", "user.email", "t@example.com");
        git(dir, "config", "user.name", "T");
        git(dir, "config", "commit.gpgsign", "false");
        git(dir, "config", "tag.gpgsign", "false");
    }

    static void write(Path dir, String name, String text) throws Exception {
        Files.write(dir.resolve(name), text.getBytes(StandardCharsets.UTF_8));
    }

    static void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException(String.join(" ", cmd) + "\n" + out);
        }
    }

    static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    static void waitUntil(Check check) throws Exception {
        long deadline = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < deadline) {
            AtomicReference<Boolean> ok = new AtomicReference<>(false);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    ok.set(check.ok());
                } catch (Exception e) {
                    ok.set(false);
                }
            });
            if (ok.get()) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("timeout");
    }

    interface Check {
        boolean ok() throws Exception;
    }
}
