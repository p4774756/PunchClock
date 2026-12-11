package com.example.plugin.classicgames;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 執行一個短的外部指令（hdiutil、xattr、otool、tar…）。測試可換成假的，不真的執行。 */
interface CommandRunner {

    final class Result {
        final int exitCode;
        final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output == null ? "" : output;
        }

        boolean ok() {
            return exitCode == 0;
        }
    }

    Result run(List<String> command, long timeoutSeconds) throws IOException;

    /** 真的執行；逾時強制結束並回傳 exitCode -1。 */
    CommandRunner SYSTEM = (command, timeoutSeconds) -> {
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        p.getOutputStream().close(); // 不接受鍵盤輸入：要互動的指令直接失敗，不會卡住
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                in.transferTo(out);
            } catch (IOException ignored) {
                // 程式結束時串流關閉
            }
        }, "classicgames-cmd");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new Result(-1, "逾時");
            }
            reader.join(2000);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("被中斷", e);
        }
        String text;
        synchronized (out) {
            text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
        return new Result(p.exitValue(), text);
    };
}
